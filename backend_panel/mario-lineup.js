const { loadXtreamLiveChannels } = require('./services/xtream-account');

const CLIENT_CODE = /^[A-Z0-9][A-Z0-9+(). -]{0,39}$/;
const STREAM_ID = /^\d{1,20}$/;
const PRIME_VIDEO = { type: 'prime_video', name: 'Prime Video' };
const MAX_CHANNELS = 200;

function validateChannels(items) {
  if (!Array.isArray(items) || items.length > MAX_CHANNELS) return null;
  const seen = new Set();
  const channels = [];
  for (const item of items) {
    if (item?.type === 'prime_video' && !seen.has(PRIME_VIDEO.type)) {
      channels.push(PRIME_VIDEO);
      seen.add(PRIME_VIDEO.type);
    } else if (item?.type === 'stream' && typeof item.stream_id === 'string' &&
        STREAM_ID.test(item.stream_id) && !seen.has(item.stream_id) &&
        typeof item.name === 'string' && item.name.trim() && item.name.length <= 200) {
      channels.push({ type: 'stream', stream_id: item.stream_id, name: item.name.trim() });
      seen.add(item.stream_id);
    } else {
      return null;
    }
  }
  return channels;
}

module.exports = function registerMarioLineup(app, db, requireAuth, requireApiKey) {
  const configuredAccounts = `
    FROM app_requests ar JOIN xtream_credentials xc ON xc.id = ar.xtream_id
    WHERE ar.status = 'ok' AND ar.device_model LIKE 'MarioTV - %'
      AND xc.host <> '' AND xc.username <> '' AND xc.password <> ''`;
  const accountFor = code => db.get(
    `SELECT xc.host, xc.username, xc.password ${configuredAccounts} AND ar.client_code = ?`, [code]
  );

  const read = async code => {
    const row = await db.get(`
      SELECT ml.source_code, ml.channels, ml.revision, ml.updated_at
      FROM mario_client_lineups ml
      JOIN app_requests ar ON ar.client_code = ml.source_code
      WHERE ml.source_code = ? AND ar.status = 'ok' AND ar.device_model LIKE 'MarioTV - %'`, [code]);
    return row ? { ...row, channels: JSON.parse(row.channels) } : null;
  };

  const route = (label, handler) => async (req, res) => {
    res.set('Cache-Control', 'no-store');
    try {
      await handler(req, res);
    } catch (error) {
      console.error('Mario TV, ' + label + ':', error.code || error.name);
      res.status(500).json({ error: 'Não foi possível acessar os canais do Mario TV.' });
    }
  };

  app.get('/app/mario/lineup', requireApiKey, route('consultar lista', async (req, res) => {
    const code = String(req.query.client_code ?? '').trim().toUpperCase();
    if (!CLIENT_CODE.test(code)) return res.json({ lineup: null });
    const lineup = await read(code);
    res.json({ lineup: lineup ? { channels: lineup.channels, revision: lineup.revision } : null });
  }));

  app.get('/admin/mario/lineup', requireAuth, route('consultar painel', async (req, res) => {
    const code = String(req.query.client_code ?? '').trim().toUpperCase();
    res.json({ lineup: CLIENT_CODE.test(code) ? await read(code) : null });
  }));

  app.get('/admin/mario/lineup/accounts', requireAuth, route('listar contas', async (req, res) => {
    const accounts = await db.all(`
      SELECT ar.client_code, ar.customer_name, 1 AS mario
      ${configuredAccounts}
      ORDER BY ar.last_seen DESC NULLS LAST, ar.updated_at DESC`);
    res.json({ accounts });
  }));

  app.get('/admin/mario/lineup/catalog', requireAuth, route('consultar catálogo', async (req, res) => {
    const code = String(req.query.client_code ?? '').trim().toUpperCase();
    if (!CLIENT_CODE.test(code)) return res.status(400).json({ error: 'Escolha a conta da box.' });
    const account = await accountFor(code);
    if (!account) return res.status(404).json({ error: 'Essa conta está sem acesso ativo ao provedor.' });
    const { channels, error } = await loadXtreamLiveChannels(account);
    if (error) return res.status(502).json({ error });
    res.json({ channels });
  }));

  app.put('/admin/mario/lineup', requireAuth, route('publicar lista', async (req, res) => {
    const { source_code: source, revision } = req.body || {};
    const code = typeof source === 'string' ? source.trim().toUpperCase() : '';
    const channels = validateChannels(req.body?.channels);
    if (!channels || !Number.isSafeInteger(revision) || revision < 0 ||
        !CLIENT_CODE.test(code)) {
      return res.status(400).json({ error: 'Confira a conta e a lista de canais antes de publicar.' });
    }
    if (!await accountFor(code)) {
      return res.status(404).json({ error: 'Selecione um cadastro ativo do Mario TV.' });
    }

    const result = await db.run(`
      INSERT INTO mario_client_lineups (source_code, channels, revision, updated_at)
      VALUES (?, ?, 1, ?)
      ON CONFLICT (source_code) DO UPDATE SET channels = excluded.channels,
        revision = mario_client_lineups.revision + 1, updated_at = excluded.updated_at
      WHERE mario_client_lineups.revision = ?`, [code, JSON.stringify(channels), Date.now(), revision]);
    if (!result.rowsAffected) {
      return res.status(409).json({ error: 'A lista publicada mudou. Recarregue a aba antes de publicar de novo.' });
    }
    res.json({ lineup: await read(code) });
  }));
};
