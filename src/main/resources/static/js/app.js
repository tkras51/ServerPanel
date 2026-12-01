'use strict';

const state = {
  user: null,
  servers: [],
  current: null,
  tab: 'overview',
  path: '',
  socket: null,
  socketServerId: null,
  reconnectTimer: null,
  consoleLines: [],
};

const $ = (selector, root = document) => root.querySelector(selector);

const escapeHtml = (value) => String(value ?? '').replace(/[&<>"']/g, (character) => ({
  '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
}[character]));

const canOperate = () => Boolean(state.user) && state.user.role !== 'VIEWER';
const isAdmin = () => Boolean(state.user) && state.user.role === 'ADMIN';

/* ------------------------------------------------------------------ api */

async function api(path, options = {}) {
  const headers = options.body instanceof FormData
    ? {}
    : { 'Content-Type': 'application/json', ...(options.headers || {}) };
  const response = await fetch('/api' + path, {
    credentials: 'same-origin',
    ...options,
    headers,
  });
  if (response.status === 401) {
    showLogin();
    throw new Error('Your session has expired');
  }
  if (!response.ok) {
    let message = response.statusText || 'Request failed';
    try {
      const body = await response.json();
      message = body.detail || body.message
        || (body.errors ? Object.values(body.errors).join(', ') : message);
    } catch (ignored) { /* not JSON */ }
    throw new Error(message);
  }
  if (response.status === 204) return null;
  const type = response.headers.get('content-type') || '';
  return type.includes('application/json') ? response.json() : response.text();
}

/* --------------------------------------------------------------- helpers */

function toast(message, isError = false) {
  const node = document.createElement('div');
  node.className = 'toast' + (isError ? ' error' : '');
  node.textContent = message;
  document.body.append(node);
  setTimeout(() => node.remove(), isError ? 5000 : 3000);
}

function formatBytes(value) {
  const bytes = Number(value) || 0;
  if (bytes < 1024) return bytes + ' B';
  const units = ['KB', 'MB', 'GB', 'TB'];
  let size = bytes / 1024;
  let index = 0;
  while (size >= 1024 && index < units.length - 1) {
    size /= 1024;
    index++;
  }
  return size.toFixed(size >= 10 ? 0 : 1) + ' ' + units[index];
}

function formatDuration(seconds) {
  const total = Math.max(0, Math.floor(Number(seconds) || 0));
  const days = Math.floor(total / 86400);
  const hours = Math.floor((total % 86400) / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  if (days > 0) return `${days}d ${hours}h`;
  if (hours > 0) return `${hours}h ${minutes}m`;
  if (minutes > 0) return `${minutes}m ${total % 60}s`;
  return `${total}s`;
}

function formatTime(value) {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '—' : date.toLocaleString();
}

function statusOf(server) {
  return (server && server.runtime && server.runtime.status) || 'STOPPED';
}

/* ----------------------------------------------------------------- views */

function showLogin() {
  closeSocket();
  state.user = null;
  state.current = null;
  state.servers = [];
  $('#app-view').classList.add('hidden');
  $('#login-view').classList.remove('hidden');
  $('#login-form').reset();
}

function showApp() {
  $('#login-view').classList.add('hidden');
  $('#app-view').classList.remove('hidden');
  $('#current-user').textContent = state.user.username;
  $('#current-role').textContent = state.user.role;
  $('#manage-users').classList.toggle('hidden', !isAdmin());
  loadServers().catch((error) => toast(error.message, true));
  loadSystem().catch(() => {});
}

async function boot() {
  try {
    const data = await api('/auth/me');
    state.user = data.user;
    showApp();
  } catch (ignored) {
    showLogin();
  }
}

/* ----------------------------------------------------------------- login */

async function onLogin(event) {
  event.preventDefault();
  const form = event.currentTarget;
  const error = $('#login-error');
  error.classList.add('hidden');
  const button = $('button[type="submit"]', form);
  button.disabled = true;
  try {
    const data = await api('/auth/login', {
      method: 'POST',
      body: JSON.stringify({
        username: form.username.value.trim(),
        password: form.password.value,
      }),
    });
    state.user = data.user;
    showApp();
  } catch (exception) {
    error.textContent = exception.message;
    error.classList.remove('hidden');
  } finally {
    button.disabled = false;
  }
}

async function logout() {
  try {
    await api('/auth/logout', { method: 'POST' });
  } catch (ignored) { /* already signed out */ }
  showLogin();
}

/* ---------------------------------------------------------------- servers */

async function loadServers() {
  const data = await api('/servers');
  state.servers = data.servers;
  renderServerList();
  if (state.current) {
    const refreshed = state.servers.find((server) => server.id === state.current.id);
    if (refreshed) {
      const statusChanged = statusOf(refreshed) !== statusOf(state.current);
      state.current = refreshed;
      if (statusChanged) renderHeader();
      renderOverview();
    }
  }
}

function renderServerList() {
  const list = $('#server-list');
  list.innerHTML = state.servers.map((server) => {
    const status = statusOf(server);
    const active = state.current && state.current.id === server.id ? ' active' : '';
    return `<button class="server-item${active}" data-server="${server.id}">
      <span class="dot ${status.toLowerCase()}"></span>
      <span class="name">${escapeHtml(server.name)}</span>
    </button>`;
  }).join('');
  if (!state.servers.length) {
    list.innerHTML = '<p class="muted" style="padding:8px 4px">No servers yet.</p>';
  }
}

function selectServer(id) {
  const server = state.servers.find((entry) => entry.id === id);
  if (!server) return;
  if (state.current && state.current.id === id && state.socket) return;
  state.current = server;
  state.path = '';
  state.consoleLines = [];
  $('#console-output').textContent = '';
  $('#empty-state').classList.add('hidden');
  $('#server-panel').classList.remove('hidden');
  renderServerList();
  renderHeader();
  connectSocket();
  switchTab('overview');
}

function renderHeader() {
  const server = state.current;
  if (!server) return;
  const runtime = server.runtime || {};
  const status = runtime.status || 'STOPPED';
  $('#server-title').textContent = server.name;
  $('#server-subtitle').textContent =
    `${server.type} · port ${server.port} · ${server.memoryMb} MB · ${server.jarFile}`;

  const actions = [];
  if (canOperate()) {
    if (status === 'STOPPED' || status === 'CRASHED') {
      actions.push('<button class="btn primary" data-action="start">Start</button>');
    } else {
      actions.push('<button class="btn ghost" data-action="restart">Restart</button>');
      actions.push('<button class="btn ghost" data-action="stop">Stop</button>');
      actions.push('<button class="btn danger" data-action="kill">Kill</button>');
    }
  }
  actions.push(`<span class="pill ${status.toLowerCase()}">${escapeHtml(status)}</span>`);
  $('#server-actions').innerHTML = actions.join('');
}

async function serverAction(action) {
  if (!state.current) return;
  const server = state.current;
  if (action === 'kill' && !confirm(`Force-kill ${server.name}? Unsaved world data may be lost.`)) {
    return;
  }
  try {
    const data = await api(`/servers/${server.id}/${action}`, { method: 'POST' });
    server.runtime = data.runtime;
    renderHeader();
    renderOverview();
    toast(`${action[0].toUpperCase() + action.slice(1)} requested`);
  } catch (error) {
    toast(error.message, true);
  }
}

function renderOverview() {
  const server = state.current;
  if (!server) return;
  const runtime = server.runtime || {};
  const status = runtime.status || 'STOPPED';
  const tps = Number(runtime.tps || 0);
  const cpu = Math.max(0, Number(runtime.cpuLoad || 0));

  const stats = [
    ['Status', `<span class="pill ${status.toLowerCase()}">${escapeHtml(status)}</span>`],
    ['Players', `${runtime.players || 0}<small> / ${runtime.maxPlayers || 0}</small>`],
    ['TPS', status === 'RUNNING' ? tps.toFixed(1) : '—'],
    ['CPU', status === 'RUNNING' ? `${(cpu * 100).toFixed(0)}<small>%</small>` : '—'],
    ['Memory', runtime.memoryBytes ? formatBytes(runtime.memoryBytes) : '—'],
    ['Uptime', status === 'RUNNING' ? formatDuration(runtime.uptimeSeconds) : '—'],
  ];

  $('#stat-grid').innerHTML = stats.map(([label, value]) => `
    <div class="stat">
      <div class="label">${label}</div>
      <div class="value">${value}</div>
    </div>`).join('');

  const details = [
    ['Directory', server.directory],
    ['Jar file', server.jarFile],
    ['Java flags', server.javaArgs || '(none)'],
    ['Port', String(server.port)],
    ['Autostart', server.autoStart ? 'Yes' : 'No'],
    ['PID', runtime.pid ? String(runtime.pid) : '—'],
    ['Created', formatTime(server.createdAt)],
  ];
  $('#instance-details').innerHTML = details
    .map(([term, value]) => `<dt>${term}</dt><dd>${escapeHtml(value)}</dd>`)
    .join('');
}

/* ---------------------------------------------------------------- console */

function connectSocket() {
  closeSocket();
  if (!state.current) return;
  const protocol = location.protocol === 'https:' ? 'wss' : 'ws';
  const socket = new WebSocket(`${protocol}://${location.host}/ws/console?serverId=${state.current.id}`);
  state.socket = socket;
  state.socketServerId = state.current.id;
  setConnection('connecting');

  socket.onopen = () => setConnection('live');
  socket.onmessage = (event) => {
    let payload;
    try {
      payload = JSON.parse(event.data);
    } catch (ignored) {
      return;
    }
    handleSocketMessage(payload);
  };
  socket.onclose = () => {
    setConnection('disconnected');
    if (state.socket !== socket) return;
    state.socket = null;
    if (state.current && state.current.id === state.socketServerId) {
      state.reconnectTimer = setTimeout(connectSocket, 3000);
    }
  };
}

function closeSocket() {
  if (state.reconnectTimer) {
    clearTimeout(state.reconnectTimer);
    state.reconnectTimer = null;
  }
  if (state.socket) {
    const socket = state.socket;
    state.socket = null;
    socket.onclose = null;
    socket.close();
  }
}

function setConnection(status) {
  const pill = $('#console-connection');
  const labels = { live: 'live', connecting: 'connecting', disconnected: 'disconnected' };
  pill.textContent = labels[status] || status;
  pill.className = 'pill ' + (status === 'live' ? 'running' : 'stopped');
}

function handleSocketMessage(payload) {
  const data = payload.data || {};
  switch (payload.type) {
    case 'history':
      state.consoleLines = Array.isArray(data.lines) ? data.lines.slice() : [];
      renderConsole();
      break;
    case 'line':
      appendConsoleLine(data.line);
      break;
    case 'notice':
      appendConsoleLine(`[panel] ${data.message}`);
      break;
    case 'status':
      updateRuntime(data);
      break;
    default:
      break;
  }
}

function updateRuntime(runtime) {
  if (!state.current) return;
  const previousStatus = statusOf(state.current);
  state.current.runtime = runtime;
  if (previousStatus !== runtime.status) {
    renderHeader();
    renderServerList();
  }
  if (state.tab === 'overview') renderOverview();
}

function renderConsole() {
  const output = $('#console-output');
  output.textContent = state.consoleLines.join('\n');
  output.scrollTop = output.scrollHeight;
}

function appendConsoleLine(line) {
  if (line === undefined || line === null) return;
  const output = $('#console-output');
  const nearBottom = output.scrollHeight - output.scrollTop - output.clientHeight < 60;
  state.consoleLines.push(String(line));
  if (state.consoleLines.length > 1500) {
    state.consoleLines.splice(0, state.consoleLines.length - 1500);
  }
  output.textContent = state.consoleLines.join('\n');
  if (nearBottom) output.scrollTop = output.scrollHeight;
}

async function sendCommand(event) {
  event.preventDefault();
  const input = $('#console-command');
  const command = input.value.trim();
  if (!command || !state.current) return;
  if (state.socket && state.socket.readyState === WebSocket.OPEN) {
    state.socket.send(JSON.stringify({ type: 'command', command }));
    input.value = '';
  } else {
    try {
      await api(`/servers/${state.current.id}/command`, {
        method: 'POST',
        body: JSON.stringify({ command }),
      });
      input.value = '';
    } catch (error) {
      toast(error.message, true);
    }
  }
}

/* ------------------------------------------------------------------ files */

async function loadFiles() {
  if (!state.current) return;
  try {
    const data = await api(`/servers/${state.current.id}/files?path=${encodeURIComponent(state.path)}`);
    renderBreadcrumb();
    renderFileRows(data.entries);
  } catch (error) {
    toast(error.message, true);
  }
}

function renderBreadcrumb() {
  const parts = state.path ? state.path.split('/') : [];
  const crumbs = ['<button data-crumb="">server root</button>'];
  let accumulated = '';
  parts.forEach((part) => {
    accumulated = accumulated ? `${accumulated}/${part}` : part;
    crumbs.push(`<span>/</span><button data-crumb="${escapeHtml(accumulated)}">${escapeHtml(part)}</button>`);
  });
  $('#breadcrumb').innerHTML = crumbs.join('');
}

function renderFileRows(entries) {
  const body = $('#file-rows');
  if (!entries.length) {
    body.innerHTML = '<tr><td colspan="4" class="muted">This directory is empty.</td></tr>';
    return;
  }
  body.innerHTML = entries.map((entry) => {
    const actions = entry.directory
      ? `<button class="link" data-action="delete" data-path="${escapeHtml(entry.path)}">Delete</button>`
      : `<button class="link" data-action="edit" data-path="${escapeHtml(entry.path)}">Edit</button>
         <a class="link" href="/api/servers/${state.current.id}/files/download?path=${encodeURIComponent(entry.path)}">Download</a>
         <button class="link" data-action="rename" data-path="${escapeHtml(entry.path)}">Rename</button>
         <button class="link" data-action="delete" data-path="${escapeHtml(entry.path)}">Delete</button>`;
    return `<tr>
      <td>
        <button class="file-name" data-action="open" data-path="${escapeHtml(entry.path)}" data-directory="${entry.directory}">
          <span class="icon">${entry.directory ? '📁' : '📄'}</span>${escapeHtml(entry.name)}
        </button>
      </td>
      <td>${entry.directory ? '—' : formatBytes(entry.size)}</td>
      <td>${formatTime(entry.modified)}</td>
      <td class="row-actions">${canOperate() ? actions : ''}</td>
    </tr>`;
  }).join('');
}

function joinPath(base, name) {
  return base ? `${base}/${name}` : name;
}

async function onFileAction(event) {
  const button = event.target.closest('[data-action]');
  if (!button) return;
  const action = button.dataset.action;
  const path = button.dataset.path || '';
  const directory = button.dataset.directory === 'true';
  if (action === 'open') {
    if (directory) {
      state.path = path;
      loadFiles();
    } else {
      openEditor(path);
    }
  } else if (action === 'edit') {
    openEditor(path);
  } else if (action === 'rename') {
    const name = path.split('/').pop();
    const next = prompt('New name', name);
    if (next && next !== name) {
      const target = joinPath(state.path, next.trim());
      try {
        await api(`/servers/${state.current.id}/files/rename`, {
          method: 'POST',
          body: JSON.stringify({ from: path, to: target }),
        });
        loadFiles();
      } catch (error) {
        toast(error.message, true);
      }
    }
  } else if (action === 'delete') {
    if (!confirm(`Delete ${path}? This cannot be undone.`)) return;
    try {
      await api(`/servers/${state.current.id}/files?path=${encodeURIComponent(path)}`, { method: 'DELETE' });
      loadFiles();
    } catch (error) {
      toast(error.message, true);
    }
  }
}

async function openEditor(path) {
  try {
    const data = await api(`/servers/${state.current.id}/files/content?path=${encodeURIComponent(path)}`);
    const textarea = document.createElement('textarea');
    textarea.className = 'editor';
    textarea.value = data.content;
    textarea.spellcheck = false;
    const modal = openModal(`Edit ${path}`, textarea, [
      { label: 'Cancel', variant: 'ghost', onClick: (close) => close() },
      {
        label: 'Save',
        variant: 'primary',
        onClick: async (close) => {
          try {
            await api(`/servers/${state.current.id}/files/content`, {
              method: 'PUT',
              body: JSON.stringify({ path, content: textarea.value }),
            });
            close();
            toast('File saved');
            loadFiles();
          } catch (error) {
            toast(error.message, true);
          }
        },
      },
    ]);
    modal.modal.classList.add('wide');
  } catch (error) {
    toast(error.message, true);
  }
}

async function uploadSelected(event) {
  const input = event.target;
  if (!input.files || !input.files.length || !state.current) return;
  const form = new FormData();
  form.append('file', input.files[0]);
  try {
    await api(`/servers/${state.current.id}/files/upload?path=${encodeURIComponent(state.path)}`, {
      method: 'POST',
      body: form,
    });
    toast(`Uploaded ${input.files[0].name}`);
    loadFiles();
  } catch (error) {
    toast(error.message, true);
  } finally {
    input.value = '';
  }
}

async function createFolder() {
  if (!state.current) return;
  const name = prompt('Folder name');
  if (!name) return;
  try {
    await api(`/servers/${state.current.id}/files/mkdir`, {
      method: 'POST',
      body: JSON.stringify({ path: joinPath(state.path, name.trim()) }),
    });
    loadFiles();
  } catch (error) {
    toast(error.message, true);
  }
}

/* ---------------------------------------------------------------- backups */

async function loadBackups() {
  if (!state.current) return;
  try {
    const data = await api(`/servers/${state.current.id}/backups`);
    const body = $('#backup-rows');
    if (!data.backups.length) {
      body.innerHTML = '<tr><td colspan="4" class="muted">No backups yet.</td></tr>';
      return;
    }
    body.innerHTML = data.backups.map((backup) => `
      <tr>
        <td>${escapeHtml(backup.name)}</td>
        <td>${formatBytes(backup.sizeBytes)}</td>
        <td>${formatTime(backup.createdAt)}</td>
        <td class="row-actions">
          <a class="link" href="/api/servers/${state.current.id}/backups/${encodeURIComponent(backup.name)}/download">Download</a>
          ${canOperate() ? `<button class="link" data-backup="${escapeHtml(backup.name)}">Delete</button>` : ''}
        </td>
      </tr>`).join('');
  } catch (error) {
    toast(error.message, true);
  }
}

async function createBackup() {
  if (!state.current) return;
  const button = $('#create-backup');
  button.disabled = true;
  button.textContent = 'Creating…';
  try {
    await api(`/servers/${state.current.id}/backups`, { method: 'POST' });
    toast('Backup created');
    loadBackups();
  } catch (error) {
    toast(error.message, true);
  } finally {
    button.disabled = false;
    button.textContent = 'Create backup';
  }
}

async function onBackupAction(event) {
  const button = event.target.closest('[data-backup]');
  if (!button) return;
  const name = button.dataset.backup;
  if (!confirm(`Delete backup ${name}?`)) return;
  try {
    await api(`/servers/${state.current.id}/backups/${encodeURIComponent(name)}`, { method: 'DELETE' });
    loadBackups();
  } catch (error) {
    toast(error.message, true);
  }
}

/* --------------------------------------------------------------- settings */

function fillSettingsForm() {
  if (!state.current) return;
  const form = $('#settings-form');
  form.memoryMb.value = state.current.memoryMb;
  form.port.value = state.current.port;
  form.jarFile.value = state.current.jarFile;
  form.javaArgs.value = state.current.javaArgs || '';
  form.autoStart.checked = Boolean(state.current.autoStart);
  $('#settings-status').textContent = '';
  $('#danger-zone').classList.toggle('hidden', !isAdmin());
  form.querySelector('button[type="submit"]').disabled = !canOperate();
}

async function saveSettings(event) {
  event.preventDefault();
  if (!state.current || !canOperate()) return;
  const form = event.currentTarget;
  try {
    const updated = await api(`/servers/${state.current.id}`, {
      method: 'PATCH',
      body: JSON.stringify({
        memoryMb: Number(form.memoryMb.value),
        port: Number(form.port.value),
        jarFile: form.jarFile.value.trim(),
        javaArgs: form.javaArgs.value.trim(),
        autoStart: form.autoStart.checked,
      }),
    });
    state.current = updated;
    renderHeader();
    renderOverview();
    renderServerList();
    $('#settings-status').textContent = 'Saved.';
    toast('Settings saved');
  } catch (error) {
    toast(error.message, true);
  }
}

async function deleteServer() {
  if (!state.current || !isAdmin()) return;
  const server = state.current;
  if (!confirm(`Delete ${server.name}? This removes the instance from the panel.`)) return;
  const deleteFiles = $('#delete-files').checked;
  try {
    await api(`/servers/${server.id}?deleteFiles=${deleteFiles}`, { method: 'DELETE' });
    closeSocket();
    state.current = null;
    $('#server-panel').classList.add('hidden');
    $('#empty-state').classList.remove('hidden');
    $('#server-title').textContent = 'No server selected';
    $('#server-subtitle').textContent = '';
    $('#server-actions').innerHTML = '';
    await loadServers();
    toast('Server deleted');
  } catch (error) {
    toast(error.message, true);
  }
}

/* ------------------------------------------------------------- new server */

function openNewServer() {
  if (!canOperate()) {
    toast('Your role cannot create servers', true);
    return;
  }
  const form = document.createElement('form');
  form.className = 'form-grid';
  form.innerHTML = `
    <label>Name<input name="name" pattern="[A-Za-z0-9][A-Za-z0-9_-]{2,31}" required placeholder="survival"></label>
    <label>Type
      <select name="type">
        <option value="PAPER">Paper</option>
        <option value="SPIGOT">Spigot</option>
        <option value="FOLIA">Folia</option>
        <option value="FABRIC">Fabric</option>
      </select>
    </label>
    <label>Memory (MB)<input name="memoryMb" type="number" min="512" max="65536" value="2048" required></label>
    <label>Port<input name="port" type="number" min="1024" max="65535" value="25565" required></label>
    <label>Jar file<input name="jarFile" value="server.jar" required></label>
    <label>Extra Java flags<input name="javaArgs" placeholder="-XX:+UseG1GC"></label>
  `;
  const autoStart = document.createElement('label');
  autoStart.className = 'checkbox';
  autoStart.innerHTML = '<input type="checkbox" name="autoStart"> Start when the panel boots';
  form.append(autoStart);

  const modal = openModal('Create a server', form, [
    { label: 'Cancel', variant: 'ghost', onClick: (close) => close() },
    {
      label: 'Create',
      variant: 'primary',
      onClick: async (close) => {
        if (!form.reportValidity()) return;
        try {
          const created = await api('/servers', {
            method: 'POST',
            body: JSON.stringify({
              name: form.name.value.trim(),
              type: form.type.value,
              memoryMb: Number(form.memoryMb.value),
              port: Number(form.port.value),
              jarFile: form.jarFile.value.trim(),
              javaArgs: form.javaArgs.value.trim(),
              autoStart: form.autoStart.checked,
            }),
          });
          close();
          await loadServers();
          selectServer(created.id);
          toast(`Created ${created.name}`);
        } catch (error) {
          toast(error.message, true);
        }
      },
    },
  ]);
  modal.modal.classList.add('wide');
}

/* ------------------------------------------------------------------ users */

async function openUsers() {
  if (!isAdmin()) return;
  let data;
  try {
    data = await api('/users');
  } catch (error) {
    toast(error.message, true);
    return;
  }

  const container = document.createElement('div');
  const table = document.createElement('table');
  table.className = 'table';
  table.innerHTML = '<thead><tr><th>User</th><th>Role</th><th>Created</th><th></th></tr></thead>';
  const body = document.createElement('tbody');
  data.users.forEach((user) => {
    const row = document.createElement('tr');
    const roleOptions = ['VIEWER', 'OPERATOR', 'ADMIN']
      .map((role) => `<option value="${role}"${role === user.role ? ' selected' : ''}>${role}</option>`)
      .join('');
    row.innerHTML = `
      <td>${escapeHtml(user.username)}${user.id === state.user.id ? ' <span class="muted">(you)</span>' : ''}</td>
      <td><select data-user="${user.id}"${user.id === state.user.id ? ' disabled' : ''}>${roleOptions}</select></td>
      <td>${formatTime(user.createdAt)}</td>
      <td class="row-actions">${user.id === state.user.id ? ''
        : `<button class="link" data-delete-user="${user.id}" data-name="${escapeHtml(user.username)}">Delete</button>`}</td>`;
    body.append(row);
  });
  table.append(body);

  const createForm = document.createElement('form');
  createForm.className = 'form-grid';
  createForm.innerHTML = `
    <label>Username<input name="username" pattern="[A-Za-z0-9_.-]{3,32}" required></label>
    <label>Password<input name="password" type="password" minlength="10" required></label>
    <label>Role
      <select name="role">
        <option value="VIEWER">VIEWER</option>
        <option value="OPERATOR">OPERATOR</option>
        <option value="ADMIN">ADMIN</option>
      </select>
    </label>`;
  const createButton = document.createElement('button');
  createButton.className = 'btn primary';
  createButton.textContent = 'Add user';
  createButton.onclick = async (event) => {
    event.preventDefault();
    if (!createForm.reportValidity()) return;
    try {
      await api('/users', {
        method: 'POST',
        body: JSON.stringify({
          username: createForm.username.value.trim(),
          password: createForm.password.value,
          role: createForm.role.value,
        }),
      });
      close();
      openUsers();
      toast('User created');
    } catch (error) {
      toast(error.message, true);
    }
  };

  container.append(table, createForm, createButton);
  const modal = openModal('Panel users', container, [
    { label: 'Close', variant: 'ghost', onClick: (close) => close() },
  ]);
  modal.modal.classList.add('wide');
  const close = modal.close;

  table.addEventListener('change', async (event) => {
    const select = event.target.closest('[data-user]');
    if (!select) return;
    try {
      await api(`/users/${select.dataset.user}`, {
        method: 'PATCH',
        body: JSON.stringify({ role: select.value }),
      });
      toast('Role updated');
    } catch (error) {
      toast(error.message, true);
      close();
      openUsers();
    }
  });

  table.addEventListener('click', async (event) => {
    const button = event.target.closest('[data-delete-user]');
    if (!button) return;
    if (!confirm(`Delete user ${button.dataset.name}?`)) return;
    try {
      await api(`/users/${button.dataset.deleteUser}`, { method: 'DELETE' });
      close();
      openUsers();
      toast('User deleted');
    } catch (error) {
      toast(error.message, true);
    }
  });
}

/* ------------------------------------------------------------------ modal */

function openModal(title, body, actions = []) {
  const root = $('#modal-root');
  const backdrop = document.createElement('div');
  backdrop.className = 'modal-backdrop';
  const modal = document.createElement('div');
  modal.className = 'modal';

  const heading = document.createElement('h3');
  heading.textContent = title;
  modal.append(heading);

  if (typeof body === 'string') {
    const wrapper = document.createElement('div');
    wrapper.innerHTML = body;
    modal.append(wrapper);
  } else {
    modal.append(body);
  }

  const footer = document.createElement('div');
  footer.className = 'modal-actions';
  const close = () => backdrop.remove();
  const list = actions.length ? actions : [{ label: 'Close', variant: 'ghost' }];
  list.forEach((action) => {
    const button = document.createElement('button');
    button.className = 'btn ' + (action.variant || 'ghost');
    button.textContent = action.label;
    button.onclick = (event) => {
      event.preventDefault();
      if (action.onClick) action.onClick(close);
      else close();
    };
    footer.append(button);
  });
  modal.append(footer);
  backdrop.append(modal);
  backdrop.addEventListener('click', (event) => {
    if (event.target === backdrop) close();
  });
  document.addEventListener('keydown', function escape(event) {
    if (event.key === 'Escape') {
      close();
      document.removeEventListener('keydown', escape);
    }
  });
  root.append(backdrop);
  return { close, modal };
}

/* ------------------------------------------------------------- navigation */

function switchTab(tab) {
  state.tab = tab;
  document.querySelectorAll('.tab-button').forEach((button) => {
    button.classList.toggle('active', button.dataset.tab === tab);
  });
  ['overview', 'console', 'files', 'backups', 'settings'].forEach((name) => {
    const panel = $('#tab-' + name);
    if (panel) panel.classList.toggle('hidden', name !== tab);
  });
  if (tab === 'overview') renderOverview();
  if (tab === 'console') {
    renderConsole();
    $('#console-command').focus();
  }
  if (tab === 'files') loadFiles();
  if (tab === 'backups') loadBackups();
  if (tab === 'settings') fillSettingsForm();
}

/* ----------------------------------------------------------------- system */

async function loadSystem() {
  const system = await api('/system');
  const usedPercent = system.totalMemory > 0
    ? Math.round((1 - system.freeMemory / system.totalMemory) * 100) : 0;
  const diskPercent = system.diskTotal > 0
    ? Math.round((1 - system.diskFree / system.diskTotal) * 100) : 0;
  const cpuPercent = system.cpuLoad >= 0 ? Math.round(system.cpuLoad * 100) : 0;
  $('#system-summary').innerHTML = `
    ${meter('CPU', cpuPercent)}
    ${meter('Memory', usedPercent)}
    ${meter('Disk', diskPercent)}
    <div class="meter-label"><span>${system.processors} cores</span>
      <span>${formatBytes(system.freeMemory)} free</span></div>`;
}

function meter(label, percent) {
  return `<div>
    <div class="meter-label"><span>${label}</span><span>${percent}%</span></div>
    <div class="meter"><span style="width:${Math.min(100, Math.max(0, percent))}%"></span></div>
  </div>`;
}

/* ------------------------------------------------------------------- init */

document.addEventListener('DOMContentLoaded', () => {
  $('#login-form').addEventListener('submit', onLogin);
  $('#logout').addEventListener('click', logout);
  $('#new-server').addEventListener('click', openNewServer);
  $('#manage-users').addEventListener('click', openUsers);

  $('#server-list').addEventListener('click', (event) => {
    const item = event.target.closest('[data-server]');
    if (item) selectServer(Number(item.dataset.server));
  });

  $('#server-actions').addEventListener('click', (event) => {
    const button = event.target.closest('[data-action]');
    if (button) serverAction(button.dataset.action);
  });

  $('#tabs').addEventListener('click', (event) => {
    const button = event.target.closest('[data-tab]');
    if (button) switchTab(button.dataset.tab);
  });

  $('#console-form').addEventListener('submit', sendCommand);
  $('#file-rows').addEventListener('click', onFileAction);
  $('#breadcrumb').addEventListener('click', (event) => {
    const button = event.target.closest('[data-crumb]');
    if (button) {
      state.path = button.dataset.crumb;
      loadFiles();
    }
  });
  $('#upload-button').addEventListener('click', () => $('#upload-input').click());
  $('#upload-input').addEventListener('change', uploadSelected);
  $('#mkdir-button').addEventListener('click', createFolder);
  $('#create-backup').addEventListener('click', createBackup);
  $('#backup-rows').addEventListener('click', onBackupAction);
  $('#settings-form').addEventListener('submit', saveSettings);
  $('#delete-server').addEventListener('click', deleteServer);

  setInterval(() => {
    if (!state.current) return;
    api(`/servers/${state.current.id}`)
      .then((server) => {
        const previousStatus = statusOf(state.current);
        state.current = server;
        if (previousStatus !== statusOf(server)) renderHeader();
        if (state.tab === 'overview') renderOverview();
        renderServerList();
      })
      .catch(() => {});
  }, 8000);

  setInterval(() => loadSystem().catch(() => {}), 15000);
  setInterval(() => {
    if (!state.current) loadServers().catch(() => {});
  }, 20000);

  boot();
});
