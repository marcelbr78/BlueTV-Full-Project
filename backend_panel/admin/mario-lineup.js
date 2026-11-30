(() => {
  const byId = id => document.getElementById(id);
  const account = byId('marioCatalogAccount');
  const load = byId('marioLoadCatalog');
  const search = byId('marioCatalogSearch');
  const selectAll = byId('marioCatalogSelectAll');
  const results = byId('marioCatalogResults');
  const more = byId('marioCatalogMore');
  const selected = byId('marioLineupSelection');
  const prime = byId('marioPrimeShortcut');
  const publish = byId('marioPublishLineup');
  const catalogStatus = byId('marioCatalogStatus');
  const status = byId('marioLineupStatus');
  const pageSize = 60;
  const selectionLimit = 200;

  let lineup;
  let channels = [];
  let source = '';
  let catalog = [];
  let matches = [];
  let catalogLoaded = false;
  let pendingCatalog = false;
  let pendingPublish = false;
  let loading = false;
  let initialized = false;
  let limit = pageSize;
  const keyOf = item => item.stream_id || item.type;
  const normalize = value => value.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();

  async function get(path, options) {
    const response = await fetch('/admin/mario/lineup' + path, { cache: 'no-store', ...options });
    const data = await response.json();
    if (response.status === 401) throw new Error('Entre novamente no painel.');
    if (!response.ok) throw new Error(data.error || 'Não foi possível acessar os canais.');
    return data;
  }

  function button(label, action, disabled = false) {
    const el = document.createElement('button');
    el.className = 'btn';
    el.type = 'button';
    el.textContent = label;
    el.disabled = disabled;
    el.addEventListener('click', action);
    return el;
  }

  function drawSelectAll() {
    const chosen = new Set(channels.map(keyOf));
    const count = matches.filter(item => chosen.has(item.stream_id)).length;
    selectAll.checked = matches.length > 0 && count === matches.length;
    selectAll.indeterminate = count > 0 && !selectAll.checked;
    selectAll.disabled = search.disabled || pendingPublish || !search.value.trim() || !matches.length;
  }

  function drawCatalog() {
    results.replaceChildren();
    search.disabled = !catalogLoaded || pendingCatalog || source !== account.value;
    more.hidden = true;
    const query = normalize(search.value.trim());
    matches = catalogLoaded ? catalog.filter(item => item.searchName.includes(query)) : [];
    drawSelectAll();
    if (!catalogLoaded) return;
    const chosen = new Set(channels.map(keyOf));
    catalogStatus.textContent = matches.length ? matches.length + ' canais encontrados.' : 'Nenhum canal encontrado.';
    const fragment = document.createDocumentFragment();
    for (const { type, stream_id, name } of matches.slice(0, limit)) {
      const row = document.createElement('label');
      row.style.cssText = 'display:flex;gap:8px;align-items:start;padding:4px 0';
      const toggle = document.createElement('input');
      toggle.type = 'checkbox';
      toggle.checked = chosen.has(stream_id);
      toggle.disabled = pendingCatalog || pendingPublish || source !== account.value;
      toggle.addEventListener('change', () => {
        if (!toggle.checked) {
          channels = channels.filter(item => item.stream_id !== stream_id);
        } else if (channels.length < selectionLimit) {
          channels.push({ type, stream_id, name });
        } else {
          toggle.checked = false;
          status.textContent = 'A lista aceita até 200 canais.';
          return;
        }
        drawSelection();
        drawSelectAll();
      });
      row.append(toggle, document.createTextNode(name));
      fragment.append(row);
    }
    results.append(fragment);
    more.hidden = matches.length <= limit;
  }

  function drawSelection() {
    const blocked = pendingPublish || pendingCatalog || !source || source !== account.value;
    selected.replaceChildren();
    channels.forEach((item, index) => {
      const row = document.createElement('li');
      row.style.margin = '8px 0';
      const label = document.createElement('span');
      label.textContent = item.name + (item.type === 'prime_video' ? ' (atalho)' : '');
      const controls = document.createElement('div');
      const move = step => {
        const target = index + step;
        [channels[index], channels[target]] = [channels[target], channels[index]];
        drawSelection();
        selected.children[target]?.querySelector('button:not(:disabled)')?.focus();
      };
      const up = button('↑', () => move(-1), blocked || index === 0);
      const down = button('↓', () => move(1), blocked || index === channels.length - 1);
      up.setAttribute('aria-label', 'Subir ' + item.name);
      down.setAttribute('aria-label', 'Descer ' + item.name);
      controls.append(up, down, button('Remover', () => {
        channels.splice(index, 1);
        draw();
      }, blocked));
      row.append(label, controls);
      selected.append(row);
    });
    prime.disabled = blocked || channels.some(item => item.type === 'prime_video') || channels.length >= selectionLimit;
    publish.disabled = blocked;
    account.disabled = pendingPublish || pendingCatalog || account.options.length <= 1;
    load.disabled = account.disabled || !account.value;
  }

  function draw() {
    drawSelection();
    drawCatalog();
  }

  async function loadCatalog(event) {
    event?.preventDefault();
    if (pendingCatalog || pendingPublish || !account.value) return;
    const code = account.value;
    if (code !== source && JSON.stringify(channels) !== JSON.stringify(lineup?.channels || []) &&
        !confirm('Trocar de conta e descartar as alterações ainda sem publicar?')) {
      account.value = source;
      draw();
      return;
    }
    pendingCatalog = true;
    draw();
    catalogStatus.textContent = 'Carregando canais do provedor…';
    const params = '?client_code=' + encodeURIComponent(code);
    let failure;
    try {
      if (code !== source) {
        const saved = await get(params);
        lineup = saved.lineup;
        channels = [...(lineup?.channels || [])];
        source = code;
        catalog = [];
        catalogLoaded = false;
        status.textContent = lineup ? channels.length + ' canais publicados nesta conta.' : 'Nenhuma lista publicada nesta conta.';
      }
      const data = await get('/catalog' + params);
      catalog = data.channels.map(item => ({ ...item, searchName: normalize(item.name) }));
      catalogLoaded = true;
      limit = pageSize;
      search.value = '';
    } catch (error) {
      account.value = source || code;
      failure = error.message;
    } finally {
      pendingCatalog = false;
      draw();
      if (failure) catalogStatus.textContent = failure;
    }
  }

  byId('marioCatalogForm').addEventListener('submit', loadCatalog);
  account.addEventListener('change', draw);
  search.addEventListener('input', () => { limit = pageSize; drawCatalog(); });
  selectAll.addEventListener('change', () => {
    if (selectAll.checked) {
      const chosen = new Set(channels.map(keyOf));
      const additions = matches.filter(item => !chosen.has(item.stream_id));
      if (channels.length + additions.length > selectionLimit) {
        status.textContent = 'A lista aceita até 200 canais. Refine a busca ou remova alguns canais.';
        drawSelectAll();
        return;
      }
      channels.push(...additions.map(({ type, stream_id, name }) => ({ type, stream_id, name })));
    } else {
      const matchingIds = new Set(matches.map(item => item.stream_id));
      channels = channels.filter(item => !matchingIds.has(item.stream_id));
    }
    draw();
  });
  more.addEventListener('click', () => { limit += pageSize; drawCatalog(); });
  prime.addEventListener('click', () => {
    channels.push({ type: 'prime_video', name: 'Prime Video' });
    drawSelection();
  });
  publish.addEventListener('click', async () => {
    if (!source || account.value !== source) {
      status.textContent = 'Escolha a conta da box e carregue o catálogo dela antes de publicar.';
      return;
    }
    if (!channels.length && !confirm('Publicar a lista vazia? A box ficará sem canais.')) return;
    pendingPublish = true;
    draw();
    status.textContent = 'Publicando canais…';
    try {
      const data = await get('', {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ source_code: source, revision: lineup?.revision || 0, channels })
      });
      lineup = data.lineup;
      status.textContent = lineup.channels.length + ' canais publicados.';
      if (typeof manageMarioRelease === 'function') manageMarioRelease();
    } catch (error) {
      status.textContent = error.message;
    } finally {
      pendingPublish = false;
      draw();
    }
  });

  window.openMarioLineup = async () => {
    if (initialized || loading) return;
    loading = true;
    status.textContent = 'Carregando cadastros do Mario TV…';
    try {
      const provider = await get('/accounts');
      const accounts = provider.accounts;
      const prompt = new Option('Selecione a conta da box', '');
      account.replaceChildren(prompt, ...accounts.map(item => {
        const name = item.customer_name ? item.customer_name + ' · ' : '';
        return new Option(name + item.client_code, item.client_code);
      }));
      if (accounts.length === 1) account.value = accounts[0].client_code;
      status.textContent = '';
      if (!accounts.length) catalogStatus.textContent = 'O painel não encontrou uma box com conta ativa.';
      initialized = true;
      draw();
      if (account.value) loadCatalog();
    } catch (error) {
      status.textContent = error.message + ' Abra a aba novamente para tentar.';
    } finally {
      loading = false;
    }
  };

  if (byId('marioUpdates').classList.contains('active')) window.openMarioLineup();
})();
