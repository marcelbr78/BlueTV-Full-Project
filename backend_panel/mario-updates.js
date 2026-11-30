const { URL } = require('node:url');
const { createHash, randomUUID } = require('node:crypto');
const { Readable } = require('node:stream');
const { pipeline } = require('node:stream/promises');
const express = require('express');

const LINEUP_REQUIRED_FROM = 11;
const CHUNK_BYTES = 512 * 1024;
const MAX_APK_BYTES = 32 * 1024 * 1024;
const FILE_ID = /^[a-f0-9-]{36}$/;
const validVersion = (code, name) => Number.isSafeInteger(code) && code >= 10 && code <= 2100000000 &&
  typeof name === 'string' && /^1\.0\.\d{3,}$/.test(name);

module.exports = function registerMarioUpdates(app, db, requireAuth, requireApiKey) {
  const read = () => db.get('SELECT version_code, version_name, apk_url, sha256 FROM mario_update WHERE id = 1');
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
  const releaseState = async () => {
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
  };
  const save = (code, name, url, hash) => db.run(
    `INSERT INTO mario_update (id, version_code, version_name, apk_url, sha256)
     VALUES (1, ?, ?, ?, ?)
     ON CONFLICT (id) DO UPDATE SET version_code = excluded.version_code,
       version_name = excluded.version_name, apk_url = excluded.apk_url, sha256 = excluded.sha256
     WHERE excluded.version_code >= mario_update.version_code`, [code, name, url, hash]
  );

  const respond = async (req, res, action) => {
    res.set('Cache-Control', 'no-store');
    try {
      await action();
    } catch (error) {
      console.error('Erro ao gerenciar atualização do Mario TV:', error.code || error.name);
      if (res.headersSent) return res.destroy();
      res.status(500).json({ error: 'Não foi possível acessar a atualização.' });
    }
  };

  app.get('/app/mario/update', requireApiKey, (req, res) => respond(req, res, async () => {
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

  app.get('/admin/mario/update', requireAuth, (req, res) => respond(req, res, async () => {
    res.json(await releaseState());
  }));

  app.get('/admin/mario/apk/latest', requireAuth, (req, res) => respond(req, res, async () => {
    const release = await read();
    if (!release) return res.sendStatus(404);
    res.redirect(release.apk_url);
  }));

  app.get('/app/mario/apk/:fileId', (req, res) => respond(req, res, async () => {
    const fileId = req.params.fileId;
    if (!FILE_ID.test(fileId)) return res.sendStatus(404);
    const release = await read();
    if (!release?.apk_url.endsWith('/app/mario/apk/' + fileId)) return res.sendStatus(404);
    const details = await db.get(
      'SELECT count(*) AS chunks, sum(length(data)) AS bytes FROM mario_update_chunks WHERE file_id = ?', [fileId]
    );
    if (!details.chunks) return res.sendStatus(404);
    res.type('application/vnd.android.package-archive');
    res.attachment('MarioTV-' + release.version_name + '.apk');
    res.set('Content-Length', String(details.bytes));
    if (req.method === 'HEAD') return res.end();
    async function* chunks() {
      for (let index = 0; index < details.chunks && !res.destroyed; index++) {
        const part = await db.get('SELECT data FROM mario_update_chunks WHERE file_id = ? AND chunk_index = ?', [fileId, index]);
        if (!part) throw new Error('Missing APK chunk');
        yield Buffer.from(part.data);
      }
    }
    await pipeline(Readable.from(chunks()), res);
  }));

  app.post('/admin/mario/update/upload', requireAuth,
    express.raw({ type: 'application/octet-stream', limit: MAX_APK_BYTES }), (req, res) => respond(req, res, async () => {
      const code = Number(req.get('x-version-code'));
      const name = req.get('x-version-name');
      const apk = req.body;
      if (!validVersion(code, name) || !Buffer.isBuffer(apk) || apk.length < 8 || apk.readUInt32LE(0) !== 0x04034b50) {
        return res.status(400).json({ error: 'Informe a versão e envie um APK válido.' });
      }
      const fileId = randomUUID();
      const url = new URL('/app/mario/apk/' + fileId, 'https://' + req.get('host')).href;
      const hash = createHash('sha256').update(apk).digest('hex');
      const previous = await read();
      let committed = false;
      try {
        for (let offset = 0; offset < apk.length; offset += CHUNK_BYTES) {
          await db.run('INSERT INTO mario_update_chunks (file_id, chunk_index, data) VALUES (?, ?, ?)', [
            fileId, offset / CHUNK_BYTES, apk.subarray(offset, offset + CHUNK_BYTES)
          ]);
        }
        const result = await save(code, name, url, hash);
        if (!result.rowsAffected) return res.status(409).json({ error: 'Já existe uma versão mais recente.' });
        committed = true;
      } finally {
        if (!committed) await db.run('DELETE FROM mario_update_chunks WHERE file_id = ?', [fileId]);
      }
      await removeStoredFile(previous?.apk_url);
      res.json(await releaseState());
    }));

  async function removeStoredFile(url) {
    const id = url?.split('/app/mario/apk/').pop();
    if (id && FILE_ID.test(id)) {
      await db.run(`DELETE FROM mario_update_chunks WHERE file_id = ?
        AND NOT EXISTS (SELECT 1 FROM mario_update WHERE apk_url LIKE ?)`, [id, '%/app/mario/apk/' + id]).catch(error =>
        console.error('Erro ao remover APK anterior do Mario TV:', error.code || error.name)
      );
    }
  }

  app.post('/admin/mario/update', requireAuth, (req, res) => respond(req, res, async () => {
    const { version_code: code, version_name: name, apk_url: address, sha256 } = req.body || {};
    let url;
    if (typeof address === 'string' && address.length <= 2048) {
      try { url = new URL(address); } catch {}
    }
    if (!validVersion(code, name) || !url || url.protocol !== 'https:' || url.username || url.password || url.hash ||
        typeof sha256 !== 'string' || !/^[a-f0-9]{64}$/i.test(sha256)) {
      return res.status(400).json({ error: 'Informe o código da versão, o nome 1.0.XXX, o link HTTPS direto e o SHA-256 do APK.' });
    }
    const previous = await read();
    const result = await save(code, name, url.href, sha256.toLowerCase());
    if (result.rowsAffected === 0) {
      return res.status(409).json({ error: 'Já existe uma versão publicada com código superior.' });
    }
    if (previous?.apk_url !== url.href) await removeStoredFile(previous?.apk_url);
    res.json(await releaseState());
  }));

  app.delete('/admin/mario/update', requireAuth, (req, res) => respond(req, res, async () => {
    const previous = await read();
    await db.run('DELETE FROM mario_update WHERE id = 1');
    await removeStoredFile(previous?.apk_url);
    res.json({ release: null });
  }));
};
