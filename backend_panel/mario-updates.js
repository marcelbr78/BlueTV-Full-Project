const { createHash, randomUUID } = require('node:crypto');
const { Readable } = require('node:stream');
const { pipeline } = require('node:stream/promises');
const ApkReader = require('@devicefarmer/adbkit-apkreader');
const express = require('express');

const LINEUP_REQUIRED_FROM = 11;
const CHUNK_BYTES = 512 * 1024;
const MAX_APK_BYTES = 32 * 1024 * 1024;
const MAX_NOTES_BYTES = 64 * 1024;
const FILE_ID = /^[a-f0-9-]{36}$/;
const validVersion = (code, name) => Number.isSafeInteger(code) && code >= 10 && code <= 2100000000 &&
  typeof name === 'string' && /^1\.0\.\d{3,}$/.test(name);
const versionFromNotes = notes => ({
  code: Number(notes.match(/^\s*(?:C[oó]digo|VersionCode):[ \t]*(\d+)[ \t]*$/im)?.[1]),
  name: notes.match(/^\s*Vers[aã]o:[ \t]*(1\.0\.\d{3,})[ \t]*$/im)?.[1]
});

module.exports = function registerMarioUpdates(app, db, requireAuth, requireApiKey, ready = Promise.resolve()) {
  const read = () => db.get('SELECT version_code, version_name, apk_url, sha256 FROM mario_update WHERE id = 1');
  const archive = code => db.get('SELECT * FROM mario_releases WHERE version_code = ?', [code]);
  const newestArchive = () => db.get('SELECT * FROM mario_releases ORDER BY version_code DESC LIMIT 1');
  const eligible = `
    FROM mario_client_lineups ml JOIN app_requests ar ON ar.client_code = ml.source_code
    WHERE ar.status = 'ok' AND ar.device_model LIKE 'MarioTV - %'`;
  // Versions 1.0.009 and 1.0.010 request the Mario release without a box code.
  // Offer it once their registered boxes have a lineup, so upgrading preserves access to channels.
  const legacyLineups = () => db.get(`
    SELECT COUNT(*) AS devices, COUNT(ml.source_code) AS configured
    FROM app_requests ar LEFT JOIN mario_client_lineups ml ON ml.source_code = ar.client_code
    WHERE ar.status = 'ok' AND ar.device_model LIKE 'MarioTV - %'
      AND ar.apk_version IN ('1.0.009', '1.0.010')`);

  async function releaseState() {
    const release = await read();
    if (!release || release.version_code < LINEUP_REQUIRED_FROM) return { release, waiting_for_lineup: false };
    const [firstLineup, legacy] = await Promise.all([
      db.get('SELECT 1 ' + eligible + ' LIMIT 1'),
      legacyLineups()
    ]);
    return {
      release,
      waiting_for_lineup: !firstLineup,
      waiting_for_legacy_lineup: legacy.configured < legacy.devices
    };
  }

  async function adminState() {
    const [status, history] = await Promise.all([
      releaseState(),
      db.all(`SELECT version_code, version_name, sha256, apk_size, notes, created_at
        FROM mario_releases ORDER BY version_code DESC LIMIT 100`)
    ]);
    return { ...status, history };
  }

  async function publish(code, name, url, hash, fileId = null, size = null, notes = null) {
    const [inserted] = await db.batch([
      {
        sql: `INSERT INTO mario_releases (version_code, version_name, apk_url, sha256, file_id, apk_size, notes, created_at)
          SELECT ?, ?, ?, ?, ?, ?, ?, ?
          WHERE NOT EXISTS (SELECT 1 FROM mario_releases WHERE version_code >= ?)
            AND NOT EXISTS (SELECT 1 FROM mario_update WHERE version_code >= ?)`,
        args: [code, name, url, hash, fileId, size, notes, Date.now(), code, code]
      },
      {
        sql: `INSERT INTO mario_update (id, version_code, version_name, apk_url, sha256)
          SELECT 1, version_code, version_name, apk_url, sha256
          FROM mario_releases WHERE version_code = ? AND changes() = 1
          ON CONFLICT (id) DO UPDATE SET version_code = excluded.version_code,
            version_name = excluded.version_name, apk_url = excluded.apk_url, sha256 = excluded.sha256`,
        args: [code]
      }
    ]);
    return inserted.rowsAffected === 1;
  }

  const respond = handler => async (req, res) => {
    res.set('Cache-Control', 'no-store');
    try {
      await ready;
      await handler(req, res);
    } catch (error) {
      console.error('Erro ao gerenciar atualização do Mario TV:', error.code || error.name);
      if (res.headersSent) return res.destroy();
      res.status(500).json({ error: 'Não foi possível acessar a atualização.' });
    }
  };
  const conflict = res => res.status(409).json({ error: 'Use um código superior ao da última versão registrada.' });

  async function storeApk(req, res, apk, code, name, hash, notes = null) {
    const current = await newestArchive();
    if (current && code <= current.version_code) return conflict(res);
    const fileId = randomUUID();
    const url = new URL('/app/mario/apk/' + fileId, 'https://' + req.get('host')).href;
    let committed = false;
    try {
      for (let offset = 0; offset < apk.length; offset += CHUNK_BYTES) {
        await db.run('INSERT INTO mario_update_chunks (file_id, chunk_index, data) VALUES (?, ?, ?)', [
          fileId, offset / CHUNK_BYTES, apk.subarray(offset, offset + CHUNK_BYTES)
        ]);
      }
      committed = await publish(code, name, url, hash, fileId, apk.length, notes);
      if (!committed) return conflict(res);
    } finally {
      if (!committed) await db.run('DELETE FROM mario_update_chunks WHERE file_id = ?', [fileId]);
    }
    res.json(await adminState());
  }

  async function sendApk(req, res, release) {
    if (!release) return res.sendStatus(404);
    if (!release.file_id) return res.redirect(release.apk_url);
    const { file_id: fileId, apk_size: size, version_name: version } = release;
    const etag = '"' + release.sha256 + '"';
    const ifRange = req.get('If-Range');
    const requested = !ifRange || ifRange === etag ? req.range(size) : undefined;
    res.set({ 'Accept-Ranges': 'bytes', ETag: etag });
    if (requested === -1) return res.set('Content-Range', `bytes */${size}`).status(416).end();
    const range = requested?.type === 'bytes' && requested.length === 1 ? requested[0] : null;
    const start = range?.start ?? 0;
    const end = range?.end ?? size - 1;
    res.attachment('MarioTV-' + version + '.apk');
    res.set({ 'Content-Type': 'application/vnd.android.package-archive', 'Content-Length': String(end - start + 1) });
    if (range) res.set('Content-Range', `bytes ${start}-${end}/${size}`).status(206);
    if (req.method === 'HEAD') return res.end();
    async function* chunks() {
      for (let index = Math.floor(start / CHUNK_BYTES); index <= Math.floor(end / CHUNK_BYTES) && !res.destroyed; index++) {
        const part = await db.get('SELECT data FROM mario_update_chunks WHERE file_id = ? AND chunk_index = ?', [fileId, index]);
        if (!part) throw new Error('Missing APK chunk');
        const offset = index * CHUNK_BYTES;
        yield Buffer.from(part.data).subarray(Math.max(0, start - offset), end - offset + 1);
      }
    }
    await pipeline(Readable.from(chunks()), res);
  }

  app.get('/app/mario/update', requireApiKey, respond(async (req, res) => {
    const release = await read();
    if (release?.version_code >= LINEUP_REQUIRED_FROM) {
      const code = String(req.query.client_code ?? '').trim().toUpperCase();
      if (code) {
        if (!await db.get('SELECT 1 ' + eligible + ' AND ml.source_code = ?', [code])) {
          return res.json({ release: null });
        }
      } else {
        const legacy = await legacyLineups();
        if (!legacy.devices || legacy.configured < legacy.devices) return res.json({ release: null });
      }
    }
    res.json({ release });
  }));

  app.get('/app/mario/apk/:fileId', respond(async (req, res) => {
    const fileId = req.params.fileId;
    if (!FILE_ID.test(fileId)) return res.sendStatus(404);
    const release = await db.get(`SELECT m.* FROM mario_releases m
      JOIN mario_update u ON u.version_code = m.version_code AND u.apk_url = m.apk_url
      WHERE m.file_id = ?`, [fileId]);
    await sendApk(req, res, release);
  }));

  app.get('/admin/mario/update', requireAuth, respond(async (req, res) => {
    res.json(await adminState());
  }));

  app.get('/admin/mario/apk/latest', requireAuth, respond(async (req, res) => {
    const release = await read();
    await sendApk(req, res, release ? await archive(release.version_code) : await newestArchive());
  }));

  app.get('/admin/mario/apk/:versionCode', requireAuth, respond(async (req, res) => {
    const code = Number(req.params.versionCode);
    await sendApk(req, res, Number.isSafeInteger(code) && await archive(code));
  }));

  app.get('/admin/mario/update/:versionCode/notes', requireAuth, respond(async (req, res) => {
    const code = Number(req.params.versionCode);
    const release = Number.isSafeInteger(code) && await archive(code);
    if (!release?.notes) return res.sendStatus(404);
    res.attachment('MarioTV-' + release.version_name + '.txt').type('text/plain').send(release.notes);
  }));

  app.post('/admin/mario/update/files', requireAuth,
    express.raw({ type: 'multipart/form-data', limit: MAX_APK_BYTES + 2 * MAX_NOTES_BYTES }),
    respond(async (req, res) => {
      let files;
      try {
        files = await new Request('http://localhost', {
          method: 'POST', headers: { 'Content-Type': req.get('Content-Type') }, body: req.body
        }).formData();
      } catch {
        return res.status(400).json({ error: 'Selecione o APK e o TXT do Mario TV.' });
      }
      const apkFile = files.get('apk');
      const notesFile = files.get('notes');
      if (typeof apkFile?.arrayBuffer !== 'function' || typeof notesFile?.text !== 'function' ||
          apkFile.size < 8 || apkFile.size > MAX_APK_BYTES || notesFile.size < 1 || notesFile.size > MAX_NOTES_BYTES) {
        return res.status(400).json({ error: 'Envie o APK de até 32 MB e o TXT da versão.' });
      }
      const notes = await notesFile.text();
      const { code, name } = versionFromNotes(notes);
      if (!validVersion(code, name)) {
        return res.status(400).json({ error: 'O TXT precisa conter a Versão e o Código do APK.' });
      }
      const apk = Buffer.from(await apkFile.arrayBuffer());
      const manifest = await ApkReader.open(apk).then(reader => reader.readManifest()).catch(() => null);
      if (manifest?.package !== 'com.os4u.mario' || manifest.versionCode !== code || manifest.versionName !== name) {
        return res.status(400).json({ error: 'O APK precisa ser do Mario TV e corresponder à versão e ao código do TXT.' });
      }
      const hash = createHash('sha256').update(apk).digest('hex');
      const previous = await archive(code);
      if (previous) {
        if (previous.sha256 !== hash || previous.version_name !== name || (previous.notes && previous.notes !== notes)) {
          return conflict(res);
        }
        await db.run('UPDATE mario_releases SET notes = ? WHERE version_code = ? AND notes IS NULL', [notes, code]);
        return res.json(await adminState());
      }
      await storeApk(req, res, apk, code, name, hash, notes);
    }));

  app.post('/admin/mario/update/upload', requireAuth,
    express.raw({ type: 'application/octet-stream', limit: MAX_APK_BYTES }), respond(async (req, res) => {
      const code = Number(req.get('x-version-code'));
      const name = req.get('x-version-name');
      const apk = req.body;
      if (!validVersion(code, name) || !Buffer.isBuffer(apk) || apk.length < 8 || apk.readUInt32LE(0) !== 0x04034b50) {
        return res.status(400).json({ error: 'Informe a versão e envie um APK válido.' });
      }
      await storeApk(req, res, apk, code, name, createHash('sha256').update(apk).digest('hex'));
    }));

  app.post('/admin/mario/update', requireAuth, respond(async (req, res) => {
    const { version_code: code, version_name: name, apk_url: address, sha256 } = req.body || {};
    let url;
    if (typeof address === 'string' && address.length <= 2048) {
      try { url = new URL(address); } catch {}
    }
    if (!validVersion(code, name) || !url || url.protocol !== 'https:' || url.username || url.password || url.hash ||
        typeof sha256 !== 'string' || !/^[a-f0-9]{64}$/i.test(sha256)) {
      return res.status(400).json({ error: 'Informe o código da versão, o nome 1.0.XXX, o link HTTPS direto e o SHA-256 do APK.' });
    }
    if (!await publish(code, name, url.href, sha256.toLowerCase())) return conflict(res);
    res.json(await adminState());
  }));

  app.delete('/admin/mario/update', requireAuth, respond(async (req, res) => {
    await db.run('DELETE FROM mario_update WHERE id = 1');
    res.json(await adminState());
  }));
};
