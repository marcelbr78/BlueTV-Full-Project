const express = require('express');
const { baseChannels, normalizePremiereChannels } = require('./sports-channels');
const { completePublishedSerieA } = require('./services/brasileirao-agenda');
const { extractAgendaPhoto, supportedImage } = require('./services/agenda-photo');
const sportsCatalog = require('./services/sports-catalog');
const sportsStandings = require('./services/sports-standings');
const { isReady: xtreamReady, getAllNames } = require('./services/xtream');
const { loadXtreamLiveChannels } = require('./services/xtream-account');

const clientCodePattern = /^[A-Z0-9][A-Z0-9+(). -]{0,39}$/;

function serverChannelNames(values) {
  const names = new Map();
  for (const value of values) {
    const name = typeof value === 'string' ? value.trim() : '';
    if (name && name.length <= 100 && !names.has(name.toLowerCase())) names.set(name.toLowerCase(), name);
  }
  return [...names.values()].sort((a, b) => a.localeCompare(b, 'pt-BR', { numeric: true }));
}

function isCalendarDate(value) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const date = new Date(value);
  return Number.isFinite(+date) && date.toISOString().slice(0, 10) === value;
}

function channelName(channel) {
  return typeof channel === 'string' ? channel : channel?.name;
}

function normalizeTeam(value) {
  return String(value || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '')
    .toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();
}

function safeTeamLogo(value) {
  try {
    const url = new URL(value);
    if (url.protocol !== 'https:') return '';
    if (url.hostname === 'img.thesports.com') return url.href;
    if (url.hostname === 'media.api-sports.io' && /^\/football\/teams\/[\w.-]+$/i.test(url.pathname)) return url.href;
    if (url.hostname === 'conteudo.cbf.com.br' && /^\/clubes\/\d+\/escudo\.(?:jpg|png|webp)$/i.test(url.pathname)) return url.href;
    return '';
  } catch {
    return '';
  }
}

function normalizeChannels(values) {
  if (!Array.isArray(values) || values.length > 150) throw new TypeError('Informe até 150 canais.');
  const unique = new Map();
  for (const value of values) {
    if (typeof value !== 'string' || !value.trim() || value.trim().length > 100) {
      throw new TypeError('Cada canal deve ter um nome de até 100 caracteres.');
    }
    const name = value.trim();
    if (!unique.has(name.toLowerCase())) unique.set(name.toLowerCase(), name);
  }
  return normalizePremiereChannels([...unique.values()]);
}

async function readPublishedAgenda(db, date) {
  const row = await db.get('SELECT matches FROM sports_agenda_manual WHERE date = ?', [date]);
  return row ? JSON.parse(row.matches) : null;
}

function registerSportsAdmin(app, db, requireAuth, requireApiKey, getAutomaticAgenda, todayStr, getAgendaDraft) {
  async function savedChannels() {
    const row = await db.get('SELECT channels FROM sports_channels WHERE id = 1');
    return row ? normalizePremiereChannels(JSON.parse(row.channels)) : baseChannels;
  }
  async function calendar(date, published, preferDraft = false) {
    const draft = await getAgendaDraft(date);
    if (published !== null && !(preferDraft && draft)) {
      return { date, manual: true, draft_available: Boolean(draft), matches: completePublishedSerieA(date, published) };
    }
    return {
      date, manual: false, draft: Boolean(draft), source: draft?.source ?? null,
      matches: await getAutomaticAgenda(date, draft?.matches)
    };
  }

  const route = (action) => async (req, res) => {
    res.set('Cache-Control', 'no-store');
    try {
      await action(req, res);
    } catch (error) {
      if (error instanceof TypeError) return res.status(400).json({ error: error.message });
      console.error('Erro na configuração de jogos:', error.code || error.name);
      res.status(500).json({ error: 'Não foi possível acessar a configuração de jogos.' });
    }
  };

  app.get('/app/sports/channels', requireApiKey, route(async (_req, res) => {
    res.json({ channels: await savedChannels() });
  }));

  app.get('/admin/sports/channels', requireAuth, route(async (_req, res) => {
    res.json({ channels: await savedChannels(), suggestions: baseChannels });
  }));

  app.get('/admin/sports/server-sources', requireAuth, route(async (_req, res) => {
    const accounts = await db.all(`
      SELECT ar.client_code, ar.customer_name
      FROM app_requests ar JOIN xtream_credentials xc ON xc.id = ar.xtream_id
      WHERE ar.status = 'ok' AND (ar.device_model IS NULL OR ar.device_model NOT LIKE 'MarioTV - %')
        AND xc.host <> '' AND xc.username <> '' AND xc.password <> ''
      ORDER BY ar.customer_name, ar.client_code`);
    const sources = xtreamReady() ? [{ id: 'reference', label: 'Servidor de referência' }] : [];
    for (const account of accounts) {
      sources.push({ id: 'client:' + account.client_code,
        label: (account.customer_name?.trim() || 'Cliente BlueTV') + ' · ' + account.client_code });
    }
    res.json({ sources });
  }));

  app.get('/admin/sports/server-channels', requireAuth, route(async (req, res) => {
    const source = typeof req.query.source === 'string' ? req.query.source : '';
    if (source === 'reference') {
      if (!xtreamReady()) return res.status(503).json({ error: 'O servidor de referência não está disponível.' });
      return res.json({ channels: serverChannelNames(getAllNames()) });
    }
    const code = source.startsWith('client:') ? source.slice(7) : '';
    if (!clientCodePattern.test(code)) return res.status(400).json({ error: 'Escolha um servidor da lista.' });
    const account = await db.get(`
      SELECT xc.host, xc.username, xc.password
      FROM app_requests ar JOIN xtream_credentials xc ON xc.id = ar.xtream_id
      WHERE ar.client_code = ? AND ar.status = 'ok'
        AND (ar.device_model IS NULL OR ar.device_model NOT LIKE 'MarioTV - %')
        AND xc.host <> '' AND xc.username <> '' AND xc.password <> ''`, [code]);
    if (!account) return res.status(404).json({ error: 'Esse servidor BlueTV não está disponível.' });
    const { channels, error } = await loadXtreamLiveChannels(account);
    if (error) return res.status(502).json({ error });
    res.json({ channels: serverChannelNames(channels.map(channel => channel.name)) });
  }));

  app.get('/admin/sports/competitions', requireAuth, route(async (_req, res) => {
    res.json({ competitions: sportsCatalog.competitions, dynamicAvailable: sportsCatalog.dynamicAvailable });
  }));

  app.get('/admin/sports/teams', requireAuth, route(async (req, res) => {
    const competition = typeof req.query.competition === 'string' ? req.query.competition.trim() : '';
    if (!competition || competition.length > 120) return res.status(400).json({ error: 'Selecione um campeonato.' });
    const catalog = await sportsCatalog.getTeams(competition);
    let standingTeams = [];
    let logoSource = catalog.source;
    try {
      const standings = await sportsStandings.getCompetitionStandings(competition, todayStr().slice(0, 4));
      if (standings?.available && Array.isArray(standings.teams)) {
        standingTeams = standings.teams;
        logoSource = standings.source || logoSource;
      }
    } catch (error) {
      console.warn('Escudos da tabela indisponíveis:', error.code || error.name);
    }
    const logos = new Map(standingTeams.map(team => [normalizeTeam(team.club), safeTeamLogo(team.logo)]));
    const teams = new Map();
    const selectedTeams = standingTeams.length
      ? standingTeams.map(team => ({ name: team.club, logo: team.logo }))
      : (catalog.teams || []);
    for (const team of selectedTeams) {
      if (!team?.name) continue;
      const key = normalizeTeam(team.name);
      const existing = teams.get(key);
      teams.set(key, {
        id: team.id ?? existing?.id ?? null,
        name: existing?.name || team.name,
        logo: safeTeamLogo(team.logo) || logos.get(key) || existing?.logo || ''
      });
    }
    res.json({ teams: [...teams.values()].sort((a, b) => a.name.localeCompare(b.name, 'pt-BR')),
      source: catalog.source, logoSource });
  }));

  app.put('/admin/sports/channels', requireAuth, route(async (req, res) => {
    const channels = normalizeChannels(req.body?.channels);
    await db.run('INSERT OR REPLACE INTO sports_channels (id, channels) VALUES (1, ?)', [JSON.stringify(channels)]);
    res.json({ channels });
  }));

  app.get('/admin/sports/calendar', requireAuth, route(async (req, res) => {
    const date = req.query.date || todayStr();
    if (!isCalendarDate(date)) return res.status(400).json({ error: 'Selecione uma data válida.' });
    const published = await readPublishedAgenda(db, date);
    res.json(await calendar(date, published, req.query.draft === '1'));
  }));

  app.post('/admin/sports/calendar/:date/image', requireAuth,
    express.raw({ type: 'image/*', limit: '8mb' }), route(async (req, res) => {
      const { date } = req.params;
      const type = (req.get('content-type') || '').split(';', 1)[0].trim().toLowerCase();
      if (!isCalendarDate(date)) return res.status(400).json({ error: 'Selecione uma data válida.' });
      if (!['image/jpeg', 'image/png', 'image/webp'].includes(type)) {
        return res.status(415).json({ error: 'Envie uma foto JPG, PNG ou WebP.' });
      }
      if (!supportedImage(req.body, type)) {
        return res.status(400).json({ error: 'O arquivo não parece ser uma imagem válida.' });
      }
      const matches = await extractAgendaPhoto(req.body);
      if (!matches.length) {
        return res.status(422).json({ error: 'Não reconheci jogos nessa foto. Tente uma imagem mais nítida e completa.' });
      }
      res.json({ date, matches });
    }));

  app.put('/admin/sports/calendar/:date', requireAuth, route(async (req, res) => {
    const { date } = req.params;
    const values = req.body?.matches;
    if (!isCalendarDate(date) || !Array.isArray(values) || values.length > 120) {
      return res.status(400).json({ error: 'Informe uma data válida e até 120 jogos.' });
    }
    const previous = (await calendar(date, await readPublishedAgenda(db, date))).matches;
    const byMatch = new Map(previous.map(match => [match.time + '|' + match.match, match]));
    const keys = new Set();
    const ids = new Set();
    let nextId = Math.max(0, ...previous.map(match => Number.isSafeInteger(match.id) ? match.id : 0)) + 1;
    const matches = values.map(entry => {
      const match = typeof entry?.match === 'string' ? entry.match.trim() : '';
      const league = typeof entry?.league === 'string' ? entry.league.trim() : '';
      const time = typeof entry?.time === 'string' ? entry.time : '';
      if (!match || match.length > 180 || league.length > 120 || !/^([01]\d|2[0-3]):[0-5]\d$/.test(time)) {
        throw new TypeError('Preencha o jogo e o horário de cada partida.');
      }
      const key = time + '|' + match;
      if (keys.has(key)) throw new TypeError('Já existe uma partida igual nesse horário.');
      keys.add(key);
      const original = byMatch.get(key);
      const originalChannels = new Map((Array.isArray(original?.channels) ? original.channels : [])
        .map(channel => [(channelName(channel) || '').toLowerCase(), channel]));
      const channels = normalizeChannels(entry.channels).map(name => originalChannels.get(name.toLowerCase()) ?? name);
      const id = original?.id > 0 && !ids.has(original.id) ? original.id : nextId++;
      ids.add(id);
      const homeLogo = entry.homeLogo === undefined ? safeTeamLogo(original?.homeLogo) : safeTeamLogo(entry.homeLogo);
      const awayLogo = entry.awayLogo === undefined ? safeTeamLogo(original?.awayLogo) : safeTeamLogo(entry.awayLogo);
      return { leagueLogo: '', ...original, id, match, league, time, channels, homeLogo, awayLogo };
    }).sort((a, b) => a.time.localeCompare(b.time));
    await db.run(
      'INSERT OR REPLACE INTO sports_agenda_manual (date, matches) VALUES (?, ?)',
      [date, JSON.stringify(matches)]
    );
    res.json({ date, manual: true, draft_available: Boolean(await getAgendaDraft(date)), matches });
  }));

  app.delete('/admin/sports/calendar/:date', requireAuth, route(async (req, res) => {
    const { date } = req.params;
    if (!isCalendarDate(date)) return res.status(400).json({ error: 'Selecione uma data válida.' });
    await db.run('DELETE FROM sports_agenda_manual WHERE date = ?', [date]);
    res.json(await calendar(date, null));
  }));
}

module.exports = { readPublishedAgenda, registerSportsAdmin };
