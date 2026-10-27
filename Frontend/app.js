(() => {
  const API_DEFAULT = 'http://127.0.0.1:8000';
  const $ = (selector, root = document) => root.querySelector(selector);
  const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];
  const state = { token: localStorage.getItem('ledger_token'), user: null, accounts: [], selected: null, entries: [], cursor: null, hasMore: false, filters: { from: '', to: '' }, authMode: 'login', editingEntry: null };
  const authScreen = $('#auth-screen');
  const dashboard = $('#dashboard');
  const content = $('#content-area');
  const toastEl = $('#toast');
  let toastTimer;

  const apiBase = () => ($('#api-base').value || API_DEFAULT).trim().replace(/\/+$/, '');
  const escapeHtml = (value) => String(value ?? '').replace(/[&<>"']/g, (char) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[char]));
  const amount = (value) => Number(value || 0).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  const dateLabel = (value) => new Date(value).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' });
  const localDateTime = () => { const date = new Date(); date.setMinutes(date.getMinutes() - date.getTimezoneOffset()); return date.toISOString().slice(0, 16); };
  const errorMessage = (body, fallback) => {
    const detail = body?.detail;
    if (typeof detail === 'string') return detail;
    if (Array.isArray(detail)) return detail.map((item) => item.msg).join('. ');
    return fallback;
  };
  const request = async (path, options = {}) => {
    const headers = new Headers(options.headers || {});
    if (state.token) headers.set('Authorization', `Bearer ${state.token}`);
    if (options.body && !(options.body instanceof FormData)) headers.set('Content-Type', 'application/json');
    let response;
    try {
      response = await fetch(`${apiBase()}/api/v1${path}`, { ...options, headers });
    } catch {
      throw new Error('Could not reach the API. Check that the backend is running and the API address is correct.');
    }
    if (response.status === 401 && state.token) {
      signOut(false);
      throw new Error('Your session expired. Please sign in again.');
    }
    if (!response.ok) {
      let body = {};
      try { body = await response.json(); } catch { /* Keep the fallback message. */ }
      throw new Error(errorMessage(body, `Request failed (${response.status}).`));
    }
    return response.status === 204 ? null : response.json();
  };
  const notify = (message) => {
    toastEl.textContent = message;
    toastEl.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toastEl.classList.remove('show'), 3200);
  };

  function showAuth(message = '') {
    dashboard.classList.add('hidden');
    authScreen.classList.remove('hidden');
    $('#auth-error').textContent = message;
    renderAuthMode();
  }
  function renderAuthMode() {
    const registering = state.authMode === 'register';
    $('#auth-kicker').textContent = registering ? 'A FRESH START' : 'WELCOME BACK';
    $('#auth-title').textContent = registering ? 'Create your account' : 'Sign in to Ledger';
    $('#auth-subtitle').textContent = registering ? 'Set up your private workspace in a moment.' : 'Pick up right where you left off.';
    $('#username-field').classList.toggle('hidden', !registering);
    $('#auth-form [name="username"]').required = registering;
    $('#auth-form [name="password"]').autocomplete = registering ? 'new-password' : 'current-password';
    $('#auth-submit').innerHTML = registering ? 'Create account <span aria-hidden="true">↗</span>' : 'Sign in <span aria-hidden="true">↗</span>';
    $('#auth-switch-copy').textContent = registering ? 'Already have an account?' : 'New to Ledger?';
    $('#auth-switch').textContent = registering ? 'Sign in' : 'Create an account';
  }
  function signOut(showMessage = true) {
    state.token = null; state.user = null; state.accounts = []; state.selected = null;
    localStorage.removeItem('ledger_token');
    showAuth(showMessage ? '' : 'Your session has ended. Please sign in again.');
  }

  async function startDashboard() {
    $('#auth-error').textContent = '';
    authScreen.classList.add('hidden');
    dashboard.classList.remove('hidden');
    content.innerHTML = '<div class="loading-state">Opening your ledger<span class="loading-dots">...</span></div>';
    try {
      state.user = await request('/auth/me');
      await refreshAccounts();
      renderDashboard();
    } catch (error) {
      if (state.token) showAuth(error.message);
    }
  }
  async function refreshAccounts() {
    state.accounts = await request('/accounts');
    if (!state.accounts.some((account) => account.account_id === state.selected)) state.selected = null;
    renderProfile();
    renderAccountNav();
  }
  function renderProfile() {
    $('#profile-name').textContent = state.user?.username || 'Your account';
    $('#profile-email').textContent = state.user?.email || '';
    $('#profile-avatar').textContent = (state.user?.username || 'L').trim().slice(0, 1).toUpperCase();
  }
  function renderAccountNav() {
    const nav = $('#account-nav');
    $('[data-view="overview"]').classList.toggle('active', state.selected === null);
    nav.innerHTML = state.accounts.map((account) => `<button class="account-link ${state.selected === account.account_id ? 'selected' : ''}" type="button" data-account="${account.account_id}"><span class="account-glyph">${escapeHtml(account.name.trim().slice(0, 1).toUpperCase())}</span><span class="account-link-name">${escapeHtml(account.name)}</span></button>`).join('');
    $$('.account-link', nav).forEach((button) => button.addEventListener('click', () => selectAccount(Number(button.dataset.account))));
  }
  function heading(title, subtitle, actions = '') {
    return `<div class="page-heading"><div><p class="eyebrow">${state.selected ? 'ACCOUNT LEDGER' : 'YOUR FINANCIAL OVERVIEW'}</p><h1>${title}</h1><p>${subtitle}</p></div>${actions ? `<div class="heading-actions">${actions}</div>` : ''}</div>`;
  }
  function stat(label, value) { return `<div class="stat-card"><span class="stat-label">${label}</span><span class="stat-value">${value}</span></div>`; }

  async function renderDashboard() {
    renderAccountNav();
    const active = state.accounts.find((account) => account.account_id === state.selected);
    $('#page-crumb').textContent = active?.name || 'Overview';
    $('#add-account-top').classList.toggle('hidden', Boolean(active));
    if (!active) { renderOverview(); return; }
    renderAccount();
  }
  function renderOverview() {
    const total = state.accounts.reduce((sum, account) => sum + Number(account.current_balance), 0);
    const count = state.accounts.length;
    const cards = state.accounts.map((account) => `<a class="account-card" href="#account-${account.account_id}" data-open-account="${account.account_id}"><div class="account-card-top"><span class="account-glyph">${escapeHtml(account.name.trim().slice(0, 1).toUpperCase())}</span><span class="account-arrow">↗</span></div><div><div class="account-card-name">${escapeHtml(account.name)}</div><div class="account-card-balance">${amount(account.current_balance)}</div></div></a>`).join('');
    const actions = '<button class="button button-primary button-small" type="button" data-action="new-account">＋ New account</button>';
    content.innerHTML = `${heading('Overview', 'A clear view of everything you’re keeping track of.', actions)}<div class="stats-grid">${stat('Total balance', amount(total))}${stat('Accounts', count)}${stat('Updated', new Date().toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' }))}</div><div class="section-heading"><div><h2>Your accounts</h2><p>Choose an account to see its ledger.</p></div></div>${count ? `<div class="accounts-grid">${cards}</div>` : `<div class="empty-state"><div class="empty-state-inner"><div class="empty-mark">＋</div><h2>Start with an account</h2><p>Create an account to give your income and expenses a place to live.</p><button class="button button-primary button-small" type="button" data-action="new-account">Create your first account <span aria-hidden="true">↗</span></button></div></div>`}`;
    $$('[data-open-account]').forEach((link) => link.addEventListener('click', (event) => { event.preventDefault(); selectAccount(Number(link.dataset.openAccount)); }));
    $$('[data-action="new-account"]').forEach((button) => button.addEventListener('click', openAccountDialog));
  }
  async function selectAccount(id) {
    state.selected = id; state.entries = []; state.cursor = null; state.hasMore = false; state.filters = { from: '', to: '' };
    await renderDashboard();
  }
  async function loadEntries(append = false) {
    const query = new URLSearchParams({ limit: '50' });
    if (state.filters.from) query.set('from_date', state.filters.from);
    if (state.filters.to) query.set('to_date', state.filters.to);
    if (append && state.cursor) query.set('cursor', state.cursor);
    const page = await request(`/accounts/${state.selected}/entries?${query}`);
    state.entries = append ? [...state.entries, ...page.items] : page.items;
    state.cursor = page.next_cursor;
    state.hasMore = page.has_more;
  }
  async function renderAccount(entriesAlreadyLoaded = false) {
    const account = state.accounts.find((item) => item.account_id === state.selected);
    if (!account) { state.selected = null; renderOverview(); return; }
    content.innerHTML = '<div class="loading-state">Loading account entries<span class="loading-dots">...</span></div>';
    try { if (!entriesAlreadyLoaded) await loadEntries(); }
    catch (error) { content.innerHTML = `<div class="empty-state"><div class="empty-state-inner"><h2>Could not load this ledger</h2><p>${escapeHtml(error.message)}</p><button class="button button-outline button-small" type="button" data-retry>Try again</button></div></div>`; $('[data-retry]').addEventListener('click', renderAccount); return; }
    const actions = '<button class="button button-outline button-small" type="button" data-action="rename-account">Rename</button><button class="button button-primary button-small" type="button" data-action="new-entry">＋ Add entry</button>';
    const rows = state.entries.map((entry) => `<tr><td class="date-cell">${escapeHtml(dateLabel(entry.entry_date))}</td><td class="details-cell">${escapeHtml(entry.details)}</td><td class="number-cell credit-cell">${Number(entry.credit) ? amount(entry.credit) : '—'}</td><td class="number-cell debit-cell">${Number(entry.debit) ? amount(entry.debit) : '—'}</td><td class="number-cell balance-cell">${amount(entry.balance)}</td><td class="entry-actions"><button class="icon-button" type="button" data-edit-entry="${entry.entry_id}" aria-label="Edit ${escapeHtml(entry.details)}" title="Edit entry">✎</button><button class="icon-button" type="button" data-delete-entry="${entry.entry_id}" aria-label="Delete ${escapeHtml(entry.details)}" title="Delete entry">×</button></td></tr>`).join('');
    content.innerHTML = `${heading(escapeHtml(account.name), 'Every transaction, in the order it happened.', actions)}<div class="account-summary"><div><span class="balance-label">Current balance</span><p class="account-balance">${amount(account.current_balance)}</p><p class="account-meta">Opening balance ${amount(account.initial_balance)} · Created ${new Date(account.created_at).toLocaleDateString(undefined, { dateStyle: 'medium' })}</p></div><button class="button button-outline button-small" type="button" data-action="delete-account">Delete account</button></div><div class="section-heading"><div><h2>Transactions</h2><p>${state.entries.length ? `${state.entries.length}${state.hasMore ? '+' : ''} entries shown` : 'Your ledger, one line at a time.'}</p></div><div class="entry-toolbar"><label class="field">From<input type="date" id="filter-from" value="${state.filters.from}" /></label><label class="field">To<input type="date" id="filter-to" value="${state.filters.to}" /></label><button class="button button-outline" type="button" data-action="filter">Apply</button><button class="button button-outline" type="button" data-action="clear-filter">Clear</button></div></div><div class="table-wrap"><table class="ledger-table"><thead><tr><th>Date</th><th>Details</th><th class="number-cell">Credit</th><th class="number-cell">Debit</th><th class="number-cell">Balance</th><th></th></tr></thead><tbody>${rows || '<tr><td class="table-empty" colspan="6">No entries in this view. Add one to get started.</td></tr>'}</tbody></table></div>${state.hasMore ? '<div class="load-more"><button class="button button-outline" type="button" data-action="load-more">Load more entries</button></div>' : ''}`;
    $$('[data-action="new-entry"]').forEach((button) => button.addEventListener('click', () => openEntryDialog()));
    $('[data-action="rename-account"]').addEventListener('click', renameAccount);
    $('[data-action="delete-account"]').addEventListener('click', deleteAccount);
    $('[data-action="filter"]').addEventListener('click', applyFilters);
    $('[data-action="clear-filter"]').addEventListener('click', clearFilters);
    $('[data-action="load-more"]')?.addEventListener('click', loadMore);
    $$('[data-edit-entry]').forEach((button) => button.addEventListener('click', () => openEntryDialog(state.entries.find((entry) => entry.entry_id === Number(button.dataset.editEntry)))));
    $$('[data-delete-entry]').forEach((button) => button.addEventListener('click', () => deleteEntry(Number(button.dataset.deleteEntry))));
  }
  async function loadMore() { try { await loadEntries(true); await renderAccount(true); } catch (error) { notify(error.message); } }
  async function applyFilters() {
    state.filters.from = $('#filter-from').value; state.filters.to = $('#filter-to').value;
    if (state.filters.from && state.filters.to && state.filters.from > state.filters.to) { notify('The start date must be on or before the end date.'); return; }
    await renderAccount();
  }
  async function clearFilters() { state.filters = { from: '', to: '' }; await renderAccount(); }

  function openAccountDialog() {
    $('#account-dialog-title').textContent = 'New account';
    const form = $('#account-form'); form.reset(); form.elements.initial_balance.value = '0.00';
    $('#account-error').textContent = '';
    $('#account-dialog').showModal();
    form.elements.name.focus();
  }
  function openEntryDialog(entry = null) {
    state.editingEntry = entry;
    const form = $('#entry-form'); form.reset();
    $('#entry-dialog-title').textContent = entry ? 'Edit entry' : 'Add an entry';
    form.elements.details.value = entry?.details || '';
    form.elements.kind.value = Number(entry?.debit || 0) ? 'debit' : 'credit';
    form.elements.amount.value = entry ? (Number(entry.credit) || Number(entry.debit)) : '';
    form.elements.entry_date.value = entry ? (() => { const date = new Date(entry.entry_date); date.setMinutes(date.getMinutes() - date.getTimezoneOffset()); return date.toISOString().slice(0, 16); })() : localDateTime();
    $('#entry-error').textContent = '';
    $('#entry-dialog').showModal();
    form.elements.details.focus();
  }
  async function renameAccount() {
    const account = state.accounts.find((item) => item.account_id === state.selected);
    const name = window.prompt('Choose a name for this account:', account.name);
    if (name === null) return;
    if (!name.trim()) { notify('Account name cannot be blank.'); return; }
    try { await request(`/accounts/${state.selected}`, { method: 'PATCH', body: JSON.stringify({ name: name.trim() }) }); await refreshAccounts(); await renderDashboard(); notify('Account name updated.'); }
    catch (error) { notify(error.message); }
  }
  async function deleteAccount() {
    const account = state.accounts.find((item) => item.account_id === state.selected);
    if (!window.confirm(`Delete “${account.name}” and all of its ledger entries? This cannot be undone.`)) return;
    try { await request(`/accounts/${state.selected}`, { method: 'DELETE' }); state.selected = null; await refreshAccounts(); await renderDashboard(); notify('Account deleted.'); }
    catch (error) { notify(error.message); }
  }
  async function deleteEntry(id) {
    const entry = state.entries.find((item) => item.entry_id === id);
    if (!window.confirm(`Delete “${entry.details}”? This cannot be undone.`)) return;
    try { await request(`/accounts/${state.selected}/entries/${id}`, { method: 'DELETE' }); await refreshAccounts(); await renderDashboard(); notify('Entry deleted.'); }
    catch (error) { notify(error.message); }
  }

  $('#auth-switch').addEventListener('click', () => { state.authMode = state.authMode === 'login' ? 'register' : 'login'; $('#auth-error').textContent = ''; renderAuthMode(); });
  $('#auth-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const form = event.currentTarget; const data = new FormData(form); const registering = state.authMode === 'register';
    const payload = { email: data.get('email'), password: data.get('password') };
    if (registering) payload.username = data.get('username');
    const button = $('#auth-submit'); button.disabled = true; $('#auth-error').textContent = '';
    try {
      const result = await request(registering ? '/auth/register' : '/auth/login', { method: 'POST', body: JSON.stringify(payload) });
      state.token = result.access_token; state.user = result.user; localStorage.setItem('ledger_token', state.token);
      await startDashboard();
    } catch (error) { $('#auth-error').textContent = error.message; }
    finally { button.disabled = false; }
  });
  $('#account-form').addEventListener('submit', async (event) => {
    event.preventDefault(); const form = event.currentTarget; const button = $('button[type="submit"]', form); button.disabled = true; $('#account-error').textContent = '';
    try {
      const data = new FormData(form);
      const result = await request('/accounts', { method: 'POST', body: JSON.stringify({ name: data.get('name'), initial_balance: data.get('initial_balance') || '0.00' }) });
      $('#account-dialog').close(); await refreshAccounts(); state.selected = result.account_id; await renderDashboard(); notify('Account created.');
    } catch (error) { $('#account-error').textContent = error.message; }
    finally { button.disabled = false; }
  });
  $('#entry-form').addEventListener('submit', async (event) => {
    event.preventDefault(); const form = event.currentTarget; const button = $('button[type="submit"]', form); button.disabled = true; $('#entry-error').textContent = '';
    try {
      const data = new FormData(form); const debit = data.get('kind') === 'debit';
      const payload = { details: data.get('details'), credit: debit ? '0.00' : data.get('amount'), debit: debit ? data.get('amount') : '0.00', entry_date: new Date(data.get('entry_date')).toISOString() };
      const id = state.editingEntry?.entry_id;
      await request(`/accounts/${state.selected}/entries${id ? `/${id}` : ''}`, { method: id ? 'PUT' : 'POST', body: JSON.stringify(payload) });
      $('#entry-dialog').close(); await refreshAccounts(); await renderDashboard(); notify(id ? 'Entry updated.' : 'Entry added.');
    } catch (error) { $('#entry-error').textContent = error.message; }
    finally { button.disabled = false; }
  });
  $('#add-account-shortcut').addEventListener('click', openAccountDialog);
  $('[data-view="overview"]').addEventListener('click', () => { state.selected = null; renderDashboard(); });
  $('#add-account-sidebar').addEventListener('click', openAccountDialog);
  $('#add-account-top').addEventListener('click', openAccountDialog);
  $('#logout-button').addEventListener('click', () => signOut(true));
  $$('[data-close]').forEach((button) => button.addEventListener('click', () => $(`#${button.dataset.close}`).close()));
  $$('.dialog').forEach((dialog) => dialog.addEventListener('click', (event) => { if (event.target === dialog) dialog.close(); }));

  $('#api-base').value = localStorage.getItem('ledger_api_base') || API_DEFAULT;
  $('#api-base').addEventListener('change', () => localStorage.setItem('ledger_api_base', apiBase()));
  if (state.token) startDashboard(); else showAuth();
})();
