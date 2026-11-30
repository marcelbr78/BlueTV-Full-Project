(() => {
  const byId = id => document.getElementById(id);
  const account = byId('marioCatalogAccount');
  const load = byId('marioLoadCatalog');
  const search = byId('marioCatalogSearch');
  const results = byId('marioCatalogResults');
  const more = byId('marioCatalogMore');
  const selected = byId('marioLineupSelection');
  const prime = byId('marioPrimeShortcut');
  const publish = byId('marioPublishLineup');
  const catalogStatus = byId('marioCatalogStatus');
  const status = byId('marioLineupStatus');
  const pageSize = 60;

  let lineup;
  let channels = [];
  let source = '';
  let catalog = [];
  let catalogLoaded = false;
  let pendingCatalog = false;
  let pendingPublish = false;
  let loading = false;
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

  function drawCatalog() {
    results.replaceChildren();
    search.disabled = !catalogLoaded || pendingCatalog;
    more.hidden = true;
    if (!catalogLoaded) return;
    const query = normalize(search.value.trim());
    const matches = catalog.filter(item => item.searchName.includes(query));
    const chosen = new Set(channels.map(keyOf));
    catalogStatus.textContent = matches.length ? matches.length + ' canais encontrados.' : 'Nenhum canal encontrado.';
    const fragment = document.createDocumentFragment();
    for (const { type, stream_id, name } of matches.slice(0, limit)) {
      const row = document.createElement('label');
      row.style.cssText = 'display:flex;gap:8px;align-items:start;padding:4px 0';
      const toggle = document.createElement('input');
      toggle.type = 'checkbox';
      toggle.checked = chosen.has(stream_id);
      toggle.disabled = pendingCatalog || pendingPublish;
      toggle.addEventListener('change', () => {
        if (!toggle.checked) {
          channels = channels.filter(item => item.stream_id !== stream_id);
        } else if (channels.length < 200) {
          channels.push({ type, stream_id, name });
        } else {
          toggle.checked = false;
          status.textContent = 'A lista aceita até 200 canais.';
          return;
        }
        drawSelection();
      });
      row.append(toggle, document.createTextNode(name));
      fragment.append(row);
    }
    results.append(fragment);
    more.hidden = matches.length <= limit;
  }

  function drawSelection() {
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
      const up = button('↑', () => move(-1), pendingPublish || index === 0);
      const down = button('↓', () => move(1), pendingPublish || index === channels.length - 1);
      up.setAttribute('aria-label', 'Subir ' + item.name);
      down.setAttribute('aria-label', 'Descer ' + item.name);
      controls.append(up, down, button('Remover', () => {
        channels.splice(index, 1);
        draw();
      }, pendingPublish));
      row.append(label, controls);
      selected.append(row);
    });
    prime.disabled = pendingPublish || channels.some(item => item.type === 'prime_video') || channels.length >= 200;
    publish.disabled = pendingPublish || pendingCatalog;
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
    if (code !== source && channels.some(item => item.type === 'stream') &&
        !confirm('Trocar de conta e retirar os canais marcados do rascunho?')) {
      account.value = source;
      return;
    }
    pendingCatalog = true;
    draw();
    catalogStatus.textContent = 'Carregando canais do provedor…';
    try {
      const data = await get('/catalog?client_code=' + encodeURIComponent(code));
      if (code !== source) channels = channels.filter(item => item.type !== 'stream');
      source = code;
      catalog = data.channels.map(item => ({ ...item, searchName: normalize(item.name) }));
      catalogLoaded = true;
      limit = pageSize;
      search.value = '';
    } catch (error) {
      account.value = source || code;
      catalogStatus.textContent = error.message;
    } finally {
      pendingCatalog = false;
      drawSelection();
      if (catalogLoaded) drawCatalog();
    }
  }

  byId('marioCatalogForm').addEventListener('submit', loadCatalog);
  account.addEventListener('change', () => { load.disabled = !account.value; });
  search.addEventListener('input', () => { limit = pageSize; drawCatalog(); });
  more.addEventListener('click', () => { limit += pageSize; drawCatalog(); });
  prime.addEventListener('click', () => {
    channels.push({ type: 'prime_video', name: 'Prime Video' });
    drawSelection();
  });
  publish.addEventListener('click', async () => {
    const target = channels.some(item => item.type === 'stream') ? source : account.value;
    if (!target || account.value !== target) {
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
        body: JSON.stringify({ source_code: target, revision: lineup?.revision || 0, channels })
      });
      lineup = data.lineup;
      source = lineup.source_code;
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
    if (lineup !== undefined || loading) return;
    loading = true;
    status.textContent = 'Carregando lista publicada…';
    try {
      const [saved, provider] = await Promise.all([get(''), get('/accounts')]);
      lineup = saved.lineup;
      source = lineup?.source_code || '';
      channels = [...(lineup?.channels || [])];
      const accounts = provider.accounts;
      const prompt = new Option('Selecione a conta da box', '');
      account.replaceChildren(prompt, ...accounts.map(item => {
        const name = item.customer_name ? item.customer_name + ' · ' : '';
        return new Option((item.mario ? 'Mario TV · ' : '') + name + item.client_code, item.client_code);
      }));
      const marioAccounts = accounts.filter(item => item.mario);
      if (accounts.some(item => item.client_code === source)) {
        account.value = source;
      } else if (!source && accounts.length === 1) {
        account.value = accounts[0].client_code;
      } else if (!source && marioAccounts.length === 1) {
        account.value = marioAccounts[0].client_code;
      }
      status.textContent = lineup ? channels.length + ' canais publicados.' : 'Nenhuma lista publicada.';
      if (!accounts.length) catalogStatus.textContent = 'O painel não encontrou uma box com conta ativa.';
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
