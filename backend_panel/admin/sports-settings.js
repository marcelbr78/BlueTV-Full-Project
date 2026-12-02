(() => {
  const field = id => document.getElementById(id);
  const dateInput = field('sportsDate');
  const catalogInput = field('sportsCatalog');
  const catalogStatus = field('sportsCatalogStatus');
  const games = field('sportsGames');
  const status = field('sportsStatus');
  const publish = field('sportsPublish');
  const add = field('sportsAdd');
  const reset = field('sportsReset');
  const sync = field('sportsSync');
  const viewDraft = field('sportsViewDraft');
  const photoInput = field('sportsImageFile');
  const extractPhoto = field('sportsImageExtract');
  const photoStatus = field('sportsImageStatus');
  const suggest = field('sportsCatalogSuggestions');
  const serverPicker = field('sportsServerPicker');
  const serverSource = field('sportsServerSource');
  const serverLoad = field('sportsServerLoad');
  const serverSearch = field('sportsServerSearch');
  const serverResults = field('sportsServerResults');
  const serverMore = field('sportsServerMore');
  const serverAdd = field('sportsServerAdd');
  const serverStatus = field('sportsServerStatus');
  let serverSourcesLoaded = false;
  let serverChannels = [];
  let serverLimit = 80;
  const serverSelected = new Set();
  let catalog = [];
  let suggestions = [];
  let loadedDate = '';
  let loaded = false;
  let busy = false;
  let dirty = false;
  let photoImportDate = '';
  const day = new Intl.DateTimeFormat('sv-SE', {
    timeZone: 'America/Sao_Paulo', year: 'numeric', month: '2-digit', day: '2-digit'
  });
  let competitionCatalog = [];
  let dynamicTeamCatalog = false;
  const teamCatalogPromises = new Map();
  function normalizeLabel(value) {
    return String(value || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();
  }
  function findCompetition(value) {
    const key = normalizeLabel(value);
    return competitionCatalog.find(item => normalizeLabel(item.name) === key) ||
      (key.startsWith('premier league') ? competitionCatalog.find(item => item.name === 'Premier League') : null) ||
      (key === 'serie a' ? competitionCatalog.find(item => item.name === 'Serie A (Itália)') : null);
  }

  async function request(path, method = 'GET', data) {
    const response = await fetch(path.startsWith('/') ? path : '/admin/sports/' + path, {
      method,
      ...(data && { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) })
    });
    if (response.status === 401) logout();
    const result = await response.json();
    if (!response.ok) throw new Error(result.error || 'Não foi possível salvar a configuração.');
    return result;
  }

  function setBusy(value) {
    busy = value;
    for (const button of [dateInput, field('sportsToday'), field('sportsTomorrow')]) button.disabled = value;
    for (const button of [add, publish, reset, sync, viewDraft]) button.disabled = value || !loaded;
    photoInput.disabled = value || !loaded;
    extractPhoto.disabled = value || !loaded || !photoInput.files?.length;
  }

  function create(tag, text) {
    const node = document.createElement(tag);
    if (text) node.textContent = text;
    return node;
  }

  function input(label, type, value, maxLength, required = true, dataField = '') {
    const row = create('label', label);
    row.className = 'sports-field';
    const control = create('input');
    Object.assign(control, { type, value: value || '', required, className: 'filter-input' });
    if (maxLength) control.maxLength = maxLength;
    if (dataField) control.dataset.field = dataField;
    row.append(control);
    return row;
  }

  function competitionField(value) {
    const row = create('div');
    row.className = 'sports-field sports-field-league';
    const select = create('select');
    select.className = 'filter-input';
    select.dataset.field = 'league-choice';
    select.id = 'sports-competition-' + Math.random().toString(36).slice(2);
    const placeholder = create('option', 'Selecione um campeonato');
    placeholder.value = '';
    select.append(placeholder);
    const groups = new Map();
    for (const competition of competitionCatalog) {
      if (!groups.has(competition.group)) {
        const group = create('optgroup');
        group.label = competition.group;
        groups.set(competition.group, group);
        select.append(group);
      }
      const option = create('option', competition.name);
      option.value = competition.name;
      groups.get(competition.group).append(option);
    }
    const other = create('option', 'Outro campeonato (digitar)');
    other.value = '__custom__';
    select.append(other);

    const label = create('label', 'Campeonato');
    label.htmlFor = select.id;
    const custom = create('input');
    Object.assign(custom, { type: 'text', value: '', className: 'filter-input', maxLength: 120,
      placeholder: 'Digite o nome do campeonato' });
    custom.dataset.field = 'league-custom';
    custom.setAttribute('aria-label', 'Nome do campeonato personalizado');
    const match = findCompetition(value);
    if (match) select.value = match.name;
    else if (value) {
      select.value = '__custom__';
      custom.value = value;
    }
    custom.hidden = select.value !== '__custom__';
    row.append(label, select, custom);
    return row;
  }

  function leagueForCard(card) {
    const choice = card.querySelector('[data-field="league-choice"]');
    return choice.value === '__custom__' ? card.querySelector('[data-field="league-custom"]').value.trim() : choice.value;
  }

  function teamPickerField(labelText, value, dataField) {
    const row = create('div');
    row.className = 'sports-field sports-team-field';
    const controlId = 'sports-team-' + Math.random().toString(36).slice(2);
    const label = create('label', labelText);
    label.htmlFor = controlId;
    const picker = create('div');
    picker.className = 'sports-team-picker';
    picker.dataset.picker = dataField;
    const toolbar = create('div');
    toolbar.className = 'sports-team-search';
    const control = create('input');
    Object.assign(control, { type: 'text', value: value || '', required: true, maxLength: 90,
      className: 'filter-input', placeholder: '⌕  Pesquise ou digite o time' });
    Object.assign(control.dataset, { field: dataField, role: 'team-search' });
    control.id = controlId;
    control.autocomplete = 'off';
    const toggle = create('button', '▾');
    Object.assign(toggle, { type: 'button', className: 'sports-team-toggle' });
    toggle.setAttribute('aria-label', 'Abrir lista de times');
    const list = create('div');
    Object.assign(list, { className: 'sports-team-list', hidden: true, role: 'listbox' });
    toolbar.append(control, toggle);
    picker.append(toolbar, list);
    row.append(label, picker);

    const drawList = (term = '') => {
      const card = picker.closest('.sports-match');
      const needle = normalizeLabel(term);
      const teams = card?.teamOptions || [];
      const filtered = teams.filter(team => !needle || normalizeLabel(team.name).includes(needle));
      list.replaceChildren();
      if (!filtered.length) {
        list.append(create('p', term ? 'Nenhum resultado. Você pode manter o nome digitado.' : 'Nenhum time carregado. Digite o nome manualmente.'));
      } else {
        for (const team of filtered) {
          const option = create('button');
          Object.assign(option, { type: 'button', className: 'sports-team-option', role: 'option' });
          option.append(teamMark(team.name, validLogo(team.logo)), create('span', team.name));
          option.addEventListener('click', () => {
            control.value = team.name;
            const card = picker.closest('.sports-match');
            const side = picker.dataset.picker;
            if (card && side) {
              card.dataset[side] = team.name;
              card.dataset[side + 'Logo'] = validLogo(team.logo);
            }
            control.dispatchEvent(new Event('input', { bubbles: true }));
            list.hidden = true;
          });
          list.append(option);
        }
      }
      list.hidden = false;
    };
    control.addEventListener('focus', () => drawList(''));
    control.addEventListener('click', () => { if (list.hidden) drawList(''); });
    control.addEventListener('input', () => drawList(control.value));
    toggle.addEventListener('click', () => list.hidden ? drawList('') : (list.hidden = true));
    picker.drawList = drawList;
    return row;
  }

  document.addEventListener('pointerdown', event => {
    if (!event.target.closest('.sports-team-picker')) {
      document.querySelectorAll('.sports-team-list:not([hidden])').forEach(list => { list.hidden = true; });
    }
  });

  function validLogo(value) {
    try {
      const url = new URL(value);
      return url.protocol === 'https:' && ['img.thesports.com', 'media.api-sports.io', 'conteudo.cbf.com.br'].includes(url.hostname)
        ? url.href : '';
    } catch {
      return '';
    }
  }

  function teamMark(name, logo) {
    const safeName = name.trim() || 'Time';
    if (logo) {
      const image = create('img');
      Object.assign(image, { src: logo, alt: '', loading: 'lazy', className: 'sports-team-logo' });
      image.addEventListener('error', () => {
        const fallback = create('span', safeName.split(/\s+/).slice(0, 2).map(part => part[0]).join('').toUpperCase());
        fallback.className = 'sports-team-fallback';
        image.replaceWith(fallback);
      }, { once: true });
      return image;
    }
    const fallback = create('span', safeName.split(/\s+/).slice(0, 2).map(part => part[0]).join('').toUpperCase());
    fallback.className = 'sports-team-fallback';
    return fallback;
  }

  function renderMatchPreview(card) {
    const homeField = card.querySelector('[data-field="home"]');
    const awayField = card.querySelector('[data-field="away"]');
    const timeField = card.querySelector('[data-field="time"]');
    const home = homeField.value.trim() || 'Time da casa';
    const away = awayField.value.trim() || 'Adversário';
    const normalizeTeam = value => value.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim();
    const homeLogo = normalizeTeam(home) === normalizeTeam(card.dataset.home || '') ? card.dataset.homeLogo : '';
    const awayLogo = normalizeTeam(away) === normalizeTeam(card.dataset.away || '') ? card.dataset.awayLogo : '';
    const preview = card.querySelector('.sports-match-preview');
    const meta = create('div');
    meta.className = 'sports-preview-meta';
    meta.append(create('span', timeField.value || '--:--'));
    meta.firstElementChild.className = 'sports-preview-time';
    meta.append(create('span', leagueForCard(card) || 'Campeonato não informado'));
    meta.lastElementChild.className = 'sports-preview-league';

    const teams = create('div');
    teams.className = 'sports-preview-teams';
    const homeTeam = create('div');
    homeTeam.className = 'sports-preview-team';
    homeTeam.append(teamMark(home, validLogo(homeLogo)), create('span', home));
    homeTeam.lastElementChild.className = 'sports-team-name';
    const awayTeam = create('div');
    awayTeam.className = 'sports-preview-team';
    awayTeam.append(teamMark(away, validLogo(awayLogo)), create('span', away));
    awayTeam.lastElementChild.className = 'sports-team-name';
    teams.append(homeTeam, create('span', 'VS'), awayTeam);
    teams.children[1].className = 'sports-preview-vs';

    const channels = create('div');
    channels.className = 'sports-preview-channels';
    const selected = [...card.querySelectorAll('input[type="checkbox"]:checked')].map(control => control.value);
    if (selected.length) {
      selected.forEach(name => {
        const chip = create('span', name);
        chip.className = 'sports-channel-chip';
        channels.append(chip);
      });
    } else {
      const empty = create('span', 'Selecione os canais desta partida');
      empty.className = 'sports-channel-empty';
      channels.append(empty);
    }
    preview.replaceChildren(meta, teams, channels);
  }

  function renderMatch(match) {
    const card = create('article');
    card.className = 'sports-match';
    const sides = typeof match.match === 'string' ? match.match.split(/\s+(?:x|×|vs\.?|versus)\s+/i, 2) : [];
    const home = match.home || sides[0] || '';
    const away = match.away || sides[1] || '';
    card.dataset.homeLogo = validLogo(match.homeLogo);
    card.dataset.awayLogo = validLogo(match.awayLogo);
    card.dataset.home = home;
    card.dataset.away = away;
    const preview = create('div');
    preview.className = 'sports-match-preview';
    const details = create('div');
    details.className = 'sports-match-fields';
    const league = match.league || '';
    const leagueField = competitionField(league);
    const timeField = input('Horário de Brasília', 'time', match.time, null, true, 'time');
    timeField.classList.add('sports-field-time');
    details.append(
      leagueField,
      timeField,
      teamPickerField('Time da casa', home, 'home'),
      teamPickerField('Time visitante', away, 'away')
    );
    const teamStatus = create('p');
    teamStatus.className = 'sports-team-catalog-status';
    teamStatus.setAttribute('role', 'status');
    details.append(teamStatus);

    const options = create('div');
    options.className = 'sports-channel-options';
    options.hidden = true;
    const selected = (match.channels || []).map(channel => typeof channel === 'string' ? channel : channel?.name)
      .filter(Boolean);
    const choices = new Map([...catalog, ...selected].map(name => [name.toLowerCase(), name]));
    for (const [key, name] of choices) {
      const label = create('label');
      label.className = 'sports-channel-option';
      const check = create('input');
      Object.assign(check, {
        type: 'checkbox', value: name, checked: selected.some(channel => channel.toLowerCase() === key)
      });
      label.append(check, document.createTextNode(' ' + name));
      options.append(label);
    }
    const remove = create('button', 'Remover jogo');
    Object.assign(remove, { type: 'button', className: 'btn btn-sm btn-edit' });
    remove.classList.add('sports-remove');
    remove.addEventListener('click', () => {
      card.remove();
      dirty = true;
      showEmpty();
    });
    const channelEditor = create('div');
    channelEditor.className = 'sports-channel-editor';
    const picker = create('div');
    picker.className = 'sports-channel-picker';
    const toggle = create('button', 'Selecionar canais ▾');
    Object.assign(toggle, { type: 'button', className: 'filter-input sports-channel-toggle' });
    toggle.setAttribute('aria-expanded', 'false');
    toggle.setAttribute('aria-label', 'Abrir canais de transmissão');
    const selectedList = create('div');
    selectedList.className = 'sports-channel-selected';
    const search = create('input');
    Object.assign(search, { type: 'search', className: 'filter-input sports-channel-search',
      placeholder: '⌕  Buscar canal pelo nome', autocomplete: 'off' });
    search.setAttribute('aria-label', 'Buscar canal de transmissão');
    const empty = create('p', 'Nenhum canal encontrado.');
    empty.className = 'sports-channel-no-results';
    empty.hidden = true;
    const dropdown = create('div');
    dropdown.className = 'sports-channel-dropdown';
    dropdown.hidden = true;
    dropdown.append(search, options, empty);
    const refresh = () => {
      const checked = [...options.querySelectorAll('input:checked')];
      toggle.textContent = checked.length ? checked.length + (checked.length === 1 ? ' canal selecionado ▾' : ' canais selecionados ▾') : 'Selecionar canais ▾';
      selectedList.replaceChildren();
      for (const control of checked) {
        const chip = create('button', control.value + ' ×');
        Object.assign(chip, { type: 'button', className: 'sports-channel-selected-chip' });
        chip.setAttribute('aria-label', 'Remover canal ' + control.value);
        chip.addEventListener('click', () => {
          control.checked = false;
          control.dispatchEvent(new Event('change', { bubbles: true }));
        });
        selectedList.append(chip);
      }
    };
    const filter = () => {
      const term = normalizeLabel(search.value);
      let visible = 0;
      for (const label of options.children) {
        label.hidden = Boolean(term) && !normalizeLabel(label.textContent).includes(term);
        if (!label.hidden) visible++;
      }
      empty.hidden = visible > 0;
    };
    const close = () => {
      dropdown.hidden = true;
      toggle.setAttribute('aria-expanded', 'false');
    };
    toggle.addEventListener('click', () => {
      if (!dropdown.hidden) return close();
      document.querySelectorAll('.sports-channel-dropdown:not([hidden])').forEach(open => {
        open.hidden = true;
        open.parentElement.querySelector('.sports-channel-toggle')?.setAttribute('aria-expanded', 'false');
      });
      dropdown.hidden = false;
      options.hidden = false;
      toggle.setAttribute('aria-expanded', 'true');
      search.value = '';
      filter();
      search.focus();
    });
    search.addEventListener('input', filter);
    dropdown.addEventListener('keydown', event => {
      if (event.key === 'Escape') { close(); toggle.focus(); }
    });
    options.addEventListener('change', refresh);
    picker.append(toggle, dropdown);
    channelEditor.append(create('p', 'Canais de transmissão'), picker, selectedList);
    channelEditor.firstElementChild.className = 'sports-channel-title';
    refresh();
    card.append(preview, details, channelEditor, remove);
    loadTeamCatalog(card);
    renderMatchPreview(card);
    games.append(card);
  }

  function refreshTeamPickers(card) {
    for (const picker of card.querySelectorAll('.sports-team-picker')) {
      if (!picker.classList.contains('sports-team-picker')) continue;
      if (!picker.querySelector('.sports-team-list').hidden) picker.drawList(picker.querySelector('[data-role="team-search"]').value);
    }
  }

  async function loadTeamCatalog(card) {
    const competitionName = leagueForCard(card);
    const competition = findCompetition(competitionName);
    const status = card.querySelector('.sports-team-catalog-status');
    const requestId = Number(card.dataset.teamRequest || 0) + 1;
    card.dataset.teamRequest = String(requestId);
    card.dataset.loadedCompetition = competition?.name || '';
    card.teamOptions = (competition?.fallback || []).map(name => ({ id: null, name, logo: '' }));
    refreshTeamPickers(card);
    if (!competition) {
      status.textContent = competitionName
        ? 'Para esse campeonato, digite os times manualmente.'
        : 'Selecione um campeonato para carregar os clubes correspondentes.';
      return;
    }
    status.textContent = 'Carregando a lista de times de ' + competition.name + '…';
    let pending = teamCatalogPromises.get(competition.name);
    if (!pending) {
      pending = request('/admin/sports/teams?competition=' + encodeURIComponent(competition.name))
        .catch(() => null);
      teamCatalogPromises.set(competition.name, pending);
    }
    const result = await pending;
    if (card.dataset.teamRequest !== String(requestId) || normalizeLabel(leagueForCard(card)) !== normalizeLabel(competition.name)) return;
    if (result?.teams?.length) {
      card.teamOptions = result.teams;
      const badgeCount = result.teams.filter(team => validLogo(team.logo)).length;
      const badgeText = badgeCount ? ' ' + badgeCount + (badgeCount === 1 ? ' escudo disponível.' : ' escudos disponíveis.') :
        ' Os escudos não estão disponíveis para esta lista.';
      status.textContent = result.source === 'api-football'
        ? result.teams.length + ' clubes carregados do catálogo atualizado.' + badgeText
        : dynamicTeamCatalog
          ? result.teams.length + ' sugestões locais; o catálogo online não respondeu. Você também pode digitar outro time.' + badgeText
          : result.teams.length + ' clubes disponíveis.' + badgeText;
      if (result.logoSource === 'SportScore') {
        const credit = create('a', 'Powered by SportScore');
        Object.assign(credit, { href: 'https://sportscore.com/', target: '_blank', rel: 'noopener noreferrer' });
        status.append(document.createTextNode(' '), credit);
      }
    } else {
      status.textContent = 'Não foi possível carregar a lista. Você pode digitar o nome do time.';
    }
    refreshTeamPickers(card);
  }

  function showEmpty() {
    const previous = games.querySelector('.empty');
    if (games.querySelector('article')) previous?.remove();
    else if (!previous) {
      const empty = create('p', 'Nenhum jogo nesta data.');
      empty.className = 'empty';
      games.append(empty);
    }
    renderByChannel();
  }

  function renderByChannel() {
    const panel = field('sportsByChannel');
    const byChannel = new Map();
    for (const match of readMatches().sort((a, b) => a.time.localeCompare(b.time))) {
      if (!match.match.trim()) continue;
      const channels = match.channels.length ? match.channels : ['Canal a confirmar'];
      for (const name of channels) {
        if (!byChannel.has(name)) byChannel.set(name, []);
        byChannel.get(name).push(match);
      }
    }
    panel.replaceChildren();
    for (const [name, matches] of [...byChannel].sort((a, b) => a[0].localeCompare(b[0], 'pt-BR', { numeric: true }))) {
      const group = create('div');
      group.style.marginBottom = '8px';
      const list = create('ul');
      list.style.paddingLeft = '24px';
      matches.forEach(match => list.append(create('li', [match.time, match.match].filter(Boolean).join(' · '))));
      group.append(create('strong', name), list);
      panel.append(group);
    }
    if (!byChannel.size) panel.textContent = 'Nenhum jogo nesta data.';
  }

  function readMatches() {
    return [...games.querySelectorAll('article')].map(card => {
      const home = card.querySelector('[data-field="home"]').value.trim();
      const away = card.querySelector('[data-field="away"]').value.trim();
      const league = leagueForCard(card);
      const time = card.querySelector('[data-field="time"]').value;
      const channels = [...card.querySelectorAll('.sports-channel-options input:checked')].map(control => control.value);
      const homeLogo = normalizeLabel(home) === normalizeLabel(card.dataset.home) ? card.dataset.homeLogo : '';
      const awayLogo = normalizeLabel(away) === normalizeLabel(card.dataset.away) ? card.dataset.awayLogo : '';
      return { match: [home, away].filter(Boolean).join(' x '), league, time, channels, homeLogo, awayLogo };
    });
  }

  function combinePhotoMatches(previous, incoming) {
    const combined = [...previous];
    const indexes = new Map(combined.map((match, index) => [
      normalizeLabel([match.time, match.league, match.match].join('|')), index
    ]));
    for (const match of incoming) {
      const key = normalizeLabel([match.time, match.league, match.match].join('|'));
      const index = indexes.get(key);
      if (index === undefined) {
        indexes.set(key, combined.length);
        combined.push(match);
        continue;
      }
      const existing = combined[index];
      combined[index] = {
        ...existing,
        league: existing.league || match.league,
        channels: [...new Map([...(existing.channels || []), ...(match.channels || [])]
          .map(channel => [normalizeLabel(channel), channel])).values()]
      };
    }
    return combined;
  }

  function renderAgenda(data) {
    loaded = true;
    loadedDate = data.date;
    dateInput.value = data.date;
    dirty = false;
    const source = field('sportsSource');
    source.textContent = data.manual ? 'Agenda manual publicada.' :
      data.draft ? 'Rascunho importado. Confira os jogos e canais antes de publicar. ' : 'Agenda automática.';
    if (data.draft && data.source) {
      const url = new URL(data.source);
      if (url.protocol === 'https:' && url.hostname === 'setenosesportes.com.br') {
        const link = create('a', 'Ver publicação original');
        Object.assign(link, { href: url.href, target: '_blank', rel: 'noopener noreferrer' });
        source.append(link);
      }
    }
    reset.hidden = !data.manual;
    viewDraft.hidden = !data.draft_available;
    games.replaceChildren();
    data.matches.forEach(renderMatch);
    showEmpty();
  }

  async function loadAgenda(date, preferDraft = false) {
    if (!date || busy) return;
    if (dirty && !confirm('Descartar as alterações ainda não publicadas?')) {
      dateInput.value = loadedDate;
      return;
    }
    photoImportDate = '';
    loaded = false;
    setBusy(true);
    status.textContent = 'Carregando agenda…';
    try {
      const data = await request('calendar?date=' + encodeURIComponent(date) + (preferDraft ? '&draft=1' : ''));
      renderAgenda(data);
      status.textContent = '';
    } catch (error) {
      status.textContent = error.message;
    } finally {
      setBusy(false);
    }
  }

  window.openSportsSettings = async () => {
    if (loaded || busy) return;
    try {
      const data = await request('channels');
      catalog = data.channels;
      suggestions = data.suggestions;
      suggest.disabled = !suggestions.length;
      catalogInput.value = catalog.join('\n');
      const sports = await request('/admin/sports/competitions');
      competitionCatalog = sports.competitions || [];
      dynamicTeamCatalog = Boolean(sports.dynamicAvailable);
    } catch (error) {
      catalogStatus.textContent = error.message;
    }
    await loadAgenda(day.format(new Date()));
  };

  suggest.addEventListener('click', () => {
    const existing = catalogInput.value.split(/\r?\n/).map(name => name.trim()).filter(Boolean);
    const known = new Set(existing.map(name => name.toLowerCase()));
    catalogInput.value = [...existing, ...suggestions.filter(name => !known.has(name.toLowerCase()))].join('\n');
    catalogStatus.textContent = 'Confira a lista e selecione Salvar canais.';
  });

  function drawServerChannels() {
    serverResults.replaceChildren();
    const term = normalizeLabel(serverSearch.value);
    const matches = serverChannels.filter(name => normalizeLabel(name).includes(term));
    for (const name of matches.slice(0, serverLimit)) {
      const row = create('label');
      const check = create('input');
      Object.assign(check, { type: 'checkbox', checked: serverSelected.has(name) });
      check.addEventListener('change', () => {
        if (check.checked) serverSelected.add(name);
        else serverSelected.delete(name);
        serverAdd.disabled = !serverSelected.size;
        serverStatus.textContent = serverSelected.size + ' canal(is) selecionado(s). Clique em Adicionar selecionados à lista.';
      });
      row.append(check, document.createTextNode(name));
      serverResults.append(row);
    }
    if (!matches.length) serverResults.append(create('p', 'Nenhum canal encontrado.'));
    serverMore.hidden = matches.length <= serverLimit;
    if (!serverSelected.size) serverStatus.textContent = matches.length + ' canal(is) encontrado(s). Selecione os que deseja adicionar.';
  }

  serverPicker.addEventListener('toggle', async () => {
    if (!serverPicker.open || serverSourcesLoaded) return;
    try {
      const data = await request('server-sources');
      serverSource.replaceChildren();
      serverSource.append(create('option', 'Selecione um servidor'));
      serverSource.firstElementChild.value = '';
      for (const source of data.sources || []) {
        const option = create('option', source.label);
        option.value = source.id;
        serverSource.append(option);
      }
      serverSourcesLoaded = true;
      serverSource.disabled = !(data.sources || []).length;
      serverStatus.textContent = (data.sources || []).length
        ? 'Selecione um servidor e clique em Carregar canais.'
        : 'Nenhum servidor BlueTV com canais está disponível.';
    } catch (error) {
      serverStatus.textContent = error.message;
    }
  });

  serverSource.addEventListener('change', () => {
    serverChannels = [];
    serverSelected.clear();
    serverSearch.value = '';
    serverSearch.disabled = true;
    serverResults.replaceChildren();
    serverMore.hidden = true;
    serverAdd.disabled = true;
    serverLoad.disabled = !serverSource.value;
    serverStatus.textContent = serverSource.value ? 'Clique em Carregar canais.' : 'Selecione um servidor.';
  });

  serverLoad.addEventListener('click', async () => {
    if (!serverSource.value) return;
    const source = serverSource.value;
    serverLoad.disabled = true;
    serverSource.disabled = true;
    serverStatus.textContent = 'Carregando canais do servidor…';
    try {
      const data = await request('server-channels?source=' + encodeURIComponent(source));
      if (source !== serverSource.value) return;
      serverChannels = Array.isArray(data.channels) ? data.channels : [];
      serverSelected.clear();
      serverSearch.value = '';
      serverSearch.disabled = !serverChannels.length;
      serverAdd.disabled = true;
      serverLimit = 80;
      drawServerChannels();
    } catch (error) {
      serverChannels = [];
      serverResults.replaceChildren();
      serverSearch.disabled = true;
      serverStatus.textContent = error.message;
    } finally {
      serverSource.disabled = false;
      serverLoad.disabled = false;
    }
  });

  serverSearch.addEventListener('input', () => { serverLimit = 80; drawServerChannels(); });
  serverMore.addEventListener('click', () => { serverLimit += 80; drawServerChannels(); });
  serverAdd.addEventListener('click', () => {
    const existing = catalogInput.value.split(/\r?\n/).map(name => name.trim()).filter(Boolean);
    const known = new Set(existing.map(name => name.toLowerCase()));
    const added = [...serverSelected].filter(name => !known.has(name.toLowerCase()));
    if (known.size + added.length > 150) {
      serverStatus.textContent = 'A lista aceita até 150 canais. Remova alguns antes de adicionar mais.';
      return;
    }
    if (added.length) catalogInput.value = [...existing, ...added].join('\n');
    catalogStatus.textContent = added.length ? 'Lista alterada. Clique em Salvar canais para publicar.' : '';
    serverSelected.clear();
    serverAdd.disabled = true;
    drawServerChannels();
    serverStatus.textContent = added.length
      ? added.length + ' canal(is) acrescentado(s). Clique em Salvar canais para publicar a lista.'
      : 'Esses canais já estão na lista.';
  });

  sync.addEventListener('click', async () => {
    if (!loaded || busy) return;
    setBusy(true);
    status.textContent = 'Buscando a programação…';
    try {
      const data = await request('/admin/agenda-sync', 'POST', { date: loadedDate });
      if (!dirty) renderAgenda(await request('calendar?date=' + encodeURIComponent(loadedDate)));
      status.textContent = data.count + ' jogos encontrados na fonte. Confira o calendário antes de publicar.';
    } catch (error) {
      status.textContent = error.message;
    } finally {
      setBusy(false);
    }
  });

  photoInput.addEventListener('change', () => {
    const files = [...(photoInput.files || [])];
    photoStatus.textContent = files.length ? files.length + (files.length === 1 ? ' foto selecionada.' : ' fotos selecionadas.') + ' Toque em “Extrair fotos” para reunir os jogos no rascunho.' :
      'Revise os dados extraídos e publique quando estiverem corretos.';
    extractPhoto.disabled = !loaded || busy || !files.length;
  });

  extractPhoto.addEventListener('click', async () => {
    const files = [...(photoInput.files || [])];
    if (!loaded || busy || !files.length) return;
    if (files.length > 4) {
      photoStatus.textContent = 'Selecione no máximo quatro fotos por vez.';
      return;
    }
    if (files.some(file => file.size > 8 * 1024 * 1024)) {
      photoStatus.textContent = 'Cada foto precisa ter até 8 MB.';
      return;
    }
    if (files.some(file => !['image/jpeg', 'image/png', 'image/webp'].includes(file.type))) {
      photoStatus.textContent = 'Use fotos JPG, PNG ou WebP.';
      return;
    }
    const appending = photoImportDate === loadedDate;
    if (dirty && !appending && !confirm('Substituir a agenda atual pelos jogos extraídos das fotos?')) return;

    setBusy(true);
    photoStatus.textContent = 'Lendo ' + files.length + (files.length === 1 ? ' foto' : ' fotos') + ' e reunindo os jogos…';
    try {
      const extracted = [];
      const failures = [];
      for (let index = 0; index < files.length; index += 1) {
        const file = files[index];
        photoStatus.textContent = 'Lendo foto ' + (index + 1) + ' de ' + files.length + ': ' + file.name;
        try {
          const response = await fetch('/admin/sports/calendar/' + encodeURIComponent(loadedDate) + '/image', {
            method: 'POST',
            headers: { 'Content-Type': file.type },
            body: file
          });
          const result = await response.json().catch(() => ({}));
          if (response.status === 401) logout();
          if (!response.ok) throw new Error(result.error || 'não foi possível ler');
          extracted.push(...(result.matches || []));
        } catch (error) {
          failures.push(file.name + ': ' + error.message);
        }
      }
      if (!extracted.length) throw new Error(failures.join(' · ') || 'Não reconheci jogos nas fotos.');
      const previous = appending ? readMatches() : [];
      const matches = combinePhotoMatches(previous, extracted);
      renderAgenda({ date: loadedDate, manual: false, draft: true, draft_available: false, matches });
      photoImportDate = loadedDate;
      dirty = true;
      const count = extracted.length;
      status.textContent = matches.length + (matches.length === 1 ? ' jogo no rascunho.' : ' jogos no rascunho.') +
        (appending ? ' Novos jogos acrescentados às fotos anteriores.' : '');
      photoStatus.textContent = count + (count === 1 ? ' jogo reconhecido' : ' jogos reconhecidos') + ' em ' + files.length +
        (files.length === 1 ? ' foto.' : ' fotos.') + (failures.length ? ' Algumas fotos falharam: ' + failures.join(' · ') : '') +
        ' Revise e publique a agenda quando estiver correta.';
      photoInput.value = '';
      games.scrollIntoView({ behavior: 'smooth', block: 'start' });
    } catch (error) {
      photoStatus.textContent = error.message;
    } finally {
      setBusy(false);
    }
  });

  field('sportsCatalogForm').addEventListener('submit', async event => {
    event.preventDefault();
    const button = event.currentTarget.querySelector('button');
    button.disabled = true;
    try {
      const channels = catalogInput.value.split(/\r?\n/).map(name => name.trim()).filter(Boolean);
      const data = await request('channels', 'PUT', { channels });
      catalog = data.channels;
      catalogInput.value = catalog.join('\n');
      if (loaded) {
        const draft = readMatches();
        games.replaceChildren();
        draft.forEach(renderMatch);
        showEmpty();
      }
      catalogStatus.textContent = catalog.length
        ? catalog.length + ' canal(is) salvo(s). Abra novamente Jogos → Canais de Jogos no app para atualizar.'
        : 'Lista publicada sem canais. Adicione os nomes para preencher Canais de Jogos no app.';
    } catch (error) {
      catalogStatus.textContent = error.message;
    } finally {
      button.disabled = false;
    }
  });

  viewDraft.addEventListener('click', () => loadAgenda(loadedDate, true));
  dateInput.addEventListener('change', () => loadAgenda(dateInput.value));
  field('sportsToday').addEventListener('click', () => loadAgenda(day.format(new Date())));
  field('sportsTomorrow').addEventListener('click', () => loadAgenda(day.format(new Date(Date.now() + 86_400_000))));
  games.addEventListener('input', event => {
    if (event.target.matches('.sports-channel-search')) return;
    dirty = true;
    const card = event.target.closest('.sports-match');
    if (card) {
      if (event.target.matches('[data-field="league-choice"]')) {
        const custom = card.querySelector('[data-field="league-custom"]');
        custom.hidden = event.target.value !== '__custom__';
        loadTeamCatalog(card);
      } else if (event.target.matches('[data-field="league-custom"]')) loadTeamCatalog(card);
      renderMatchPreview(card);
    }
    renderByChannel();
  });
  games.addEventListener('change', event => {
    const card = event.target.closest('.sports-match');
    if (!card) return;
    dirty = true;
    if (event.target.matches('[data-field="league-choice"]')) {
      const custom = card.querySelector('[data-field="league-custom"]');
      custom.hidden = event.target.value !== '__custom__';
      loadTeamCatalog(card);
    } else if (event.target.matches('[data-field="league-custom"]')) loadTeamCatalog(card);
    renderMatchPreview(card);
    renderByChannel();
  });

  document.addEventListener('pointerdown', event => {
    if (event.target.closest('.sports-channel-picker')) return;
    document.querySelectorAll('.sports-channel-dropdown:not([hidden])').forEach(dropdown => {
      dropdown.hidden = true;
      dropdown.parentElement.querySelector('.sports-channel-toggle')?.setAttribute('aria-expanded', 'false');
    });
  });

  add.addEventListener('click', () => {
    renderMatch({});
    showEmpty();
    dirty = true;
    games.lastElementChild.querySelector('[data-field="home"]')?.focus();
  });

  async function updateAgenda(method) {
    if (!loaded || busy) return;
    const matches = readMatches();
    if (method === 'DELETE' && !confirm('Retirar a agenda manual e restaurar a agenda automática deste dia?')) return;
    if (method === 'PUT' && !matches.length && !confirm('Publicar este dia sem jogos?')) return;
    setBusy(true);
    try {
      const data = await request('calendar/' + encodeURIComponent(loadedDate), method,
        method === 'PUT' ? { matches } : undefined);
      renderAgenda(data);
      status.textContent = method === 'PUT' ? 'Agenda publicada.' : 'Agenda automática restaurada.';
    } catch (error) {
      status.textContent = error.message;
    } finally {
      setBusy(false);
    }
  }

  field('sportsGamesForm').addEventListener('submit', event => {
    event.preventDefault();
    updateAgenda('PUT');
  });
  reset.addEventListener('click', () => updateAgenda('DELETE'));
})();
