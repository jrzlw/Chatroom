const state = {
  me: null,
  source: null,
  users: [],
  seen: new Set(),
};

const els = {
  login: document.getElementById('login'),
  loginForm: document.getElementById('login-form'),
  nickname: document.getElementById('nickname'),
  loginHint: document.getElementById('login-hint'),
  me: document.getElementById('me'),
  meName: document.getElementById('me-name'),
  meId: document.getElementById('me-id'),
  meAvatar: document.getElementById('me-avatar'),
  logout: document.getElementById('logout'),
  onlineList: document.getElementById('online-list'),
  onlineCount: document.getElementById('online-count'),
  status: document.getElementById('status'),
  messages: document.getElementById('messages'),
  composer: document.getElementById('composer'),
  input: document.getElementById('input'),
  send: document.getElementById('send'),
  searchForm: document.getElementById('search-form'),
  search: document.getElementById('search'),
  back: document.getElementById('back'),
  results: document.getElementById('results'),
  resultsTitle: document.getElementById('results-title'),
  resultsCount: document.getElementById('results-count'),
  resultsList: document.getElementById('results-list'),
};

async function api(path, options = {}) {
  const init = { credentials: 'same-origin', ...options };
  if (typeof init.body === 'string') {
    init.headers = { 'Content-Type': 'application/json', ...(init.headers || {}) };
  }
  const response = await fetch(path, init);
  if (!response.ok) {
    let message = `请求失败（HTTP ${response.status}）`;
    try {
      const data = await response.json();
      if (data && data.error) {
        message = data.error;
      }
    } catch {
      /* keep the status based message */
    }
    throw new Error(message);
  }
  if (response.status === 204) {
    return null;
  }
  return response.json();
}

async function boot() {
  try {
    state.me = await api('/api/me');
    enterRoom();
  } catch {
    els.login.hidden = false;
    els.nickname.focus();
  }
}

function enterRoom() {
  els.login.hidden = true;
  els.me.hidden = false;
  els.composer.hidden = false;
  els.meName.textContent = state.me.name;
  els.meId.textContent = '#' + state.me.id;
  els.meAvatar.textContent = initial(state.me.name);
  document.title = `${state.me.name} · CSC1004 ChatRoom`;
  connectStream();
  loadHistory();
  loadUsers();
}

function connectStream() {
  if (state.source) {
    state.source.close();
  }
  const source = new EventSource('/api/stream');
  state.source = source;

  source.addEventListener('open', () => setStatus('已连接', 'ok'));
  source.addEventListener('hello', () => setStatus('已连接', 'ok'));
  source.addEventListener('presence', (event) => {
    try {
      const data = JSON.parse(event.data);
      state.users = Array.isArray(data.users) ? data.users : [];
      renderUsers();
    } catch {
      /* ignore malformed frame */
    }
  });
  source.addEventListener('message', (event) => {
    try {
      addMessage(JSON.parse(event.data));
    } catch {
      /* ignore malformed frame */
    }
  });
  source.addEventListener('error', () => setStatus('连接中断，正在重连…', 'warn'));
}

async function loadHistory() {
  try {
    const data = await api('/api/messages?limit=200');
    els.messages.textContent = '';
    state.seen.clear();
    const messages = data.messages || [];
    if (!messages.length) {
      els.messages.appendChild(emptyState('还没有消息，说点什么吧。'));
    } else {
      for (const message of messages) {
        addMessage(message, true);
      }
    }
    scrollToBottom(true);
  } catch (error) {
    setStatus('历史加载失败：' + error.message, 'warn');
  }
}

async function loadUsers() {
  try {
    const data = await api('/api/users');
    state.users = data.users || [];
    renderUsers();
  } catch {
    /* the presence event will update the list later */
  }
}

function addMessage(message, forceScroll = false) {
  const key = message.msgId > 0
    ? `id:${message.msgId}`
    : `t:${message.senderId}:${message.time}:${message.content}`;
  if (state.seen.has(key)) {
    return;
  }
  state.seen.add(key);

  const stick = isNearBottom();
  const placeholder = els.messages.querySelector('.empty');
  if (placeholder) {
    placeholder.remove();
  }
  els.messages.appendChild(renderMessage(message));
  while (els.messages.children.length > 400) {
    els.messages.firstElementChild.remove();
  }
  if (forceScroll || stick) {
    scrollToBottom(true);
  }
}

function renderMessage(message) {
  const article = document.createElement('article');
  article.className = 'message'
    + (message.system ? ' system' : '')
    + (state.me && message.senderId === state.me.id ? ' self' : '');

  const meta = document.createElement('div');
  meta.className = 'meta';

  const sender = document.createElement('span');
  sender.className = 'sender';
  sender.textContent = message.system ? '系统' : message.sender;
  meta.appendChild(sender);

  if (!message.system) {
    const uid = document.createElement('span');
    uid.className = 'uid';
    uid.textContent = '#' + message.senderId;
    meta.appendChild(uid);
  }

  const time = document.createElement('time');
  time.dateTime = new Date(message.time).toISOString();
  time.textContent = formatTime(message.time);
  meta.appendChild(time);

  const content = document.createElement('div');
  content.className = 'content';
  content.textContent = message.content;

  article.append(meta, content);
  return article;
}

function renderUsers() {
  els.onlineCount.textContent = String(state.users.length);
  els.onlineList.textContent = '';
  for (const user of state.users) {
    const item = document.createElement('li');
    item.className = 'user' + (state.me && user.id === state.me.id ? ' me' : '');

    const avatar = document.createElement('span');
    avatar.className = 'avatar';
    avatar.textContent = initial(user.name);
    const hue = hueFor(user.name);
    avatar.style.background = `linear-gradient(135deg, hsl(${hue} 55% 42%), hsl(${(hue + 40) % 360} 55% 32%))`;

    const name = document.createElement('span');
    name.className = 'name';
    name.textContent = user.name;

    const uid = document.createElement('span');
    uid.className = 'uid';
    uid.textContent = '#' + user.id;

    item.append(avatar, name, uid);
    els.onlineList.appendChild(item);
  }
}

els.loginForm.addEventListener('submit', async (event) => {
  event.preventDefault();
  const name = els.nickname.value.trim();
  if (!name) {
    els.loginHint.textContent = '请输入昵称';
    return;
  }
  els.loginHint.textContent = '';
  const button = els.loginForm.querySelector('button');
  button.disabled = true;
  try {
    state.me = await api('/api/login', {
      method: 'POST',
      body: JSON.stringify({ name }),
    });
    enterRoom();
  } catch (error) {
    els.loginHint.textContent = error.message;
  } finally {
    button.disabled = false;
  }
});

els.logout.addEventListener('click', async () => {
  try {
    await api('/api/logout', { method: 'POST' });
  } catch {
    /* the cookie will expire on its own */
  }
  if (state.source) {
    state.source.close();
  }
  location.reload();
});

els.composer.addEventListener('submit', async (event) => {
  event.preventDefault();
  const content = els.input.value;
  if (!content.trim()) {
    return;
  }
  els.send.disabled = true;
  try {
    await api('/api/messages', {
      method: 'POST',
      body: JSON.stringify({ content }),
    });
    els.input.value = '';
    resizeInput();
    els.input.focus();
  } catch (error) {
    setStatus('发送失败：' + error.message, 'warn');
  } finally {
    els.send.disabled = false;
  }
});

els.input.addEventListener('keydown', (event) => {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    els.composer.requestSubmit();
  }
});

els.input.addEventListener('input', resizeInput);

els.searchForm.addEventListener('submit', async (event) => {
  event.preventDefault();
  const raw = els.search.value.trim();
  if (!raw) {
    showChat();
    return;
  }
  const fromMatch = raw.match(/^from:(\S+)\s*(.*)$/i);
  let url;
  let title;
  if (fromMatch) {
    const sender = fromMatch[1];
    const keyword = fromMatch[2] || '';
    url = `/api/search?sender=${encodeURIComponent(sender)}&q=${encodeURIComponent(keyword)}`;
    title = `来自 ${sender} 的消息`;
  } else {
    url = `/api/search?q=${encodeURIComponent(raw)}`;
    title = `“${raw}” 的搜索结果`;
  }
  try {
    const data = await api(url);
    showResults(data.messages || [], title);
  } catch (error) {
    setStatus('搜索失败：' + error.message, 'warn');
  }
});

els.search.addEventListener('keydown', (event) => {
  if (event.key === 'Escape') {
    els.search.value = '';
    showChat();
  }
});

els.back.addEventListener('click', showChat);

document.addEventListener('keydown', (event) => {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault();
    els.search.focus();
  }
});

function showResults(messages, title) {
  els.messages.hidden = true;
  els.results.hidden = false;
  els.composer.hidden = true;
  els.back.hidden = false;
  els.resultsTitle.textContent = title;
  els.resultsCount.textContent = `${messages.length} 条`;
  els.resultsList.textContent = '';
  if (!messages.length) {
    els.resultsList.appendChild(emptyState('没有找到匹配的消息。'));
    return;
  }
  for (const message of messages) {
    els.resultsList.appendChild(renderMessage(message));
  }
}

function showChat() {
  els.messages.hidden = false;
  els.results.hidden = true;
  els.back.hidden = true;
  els.composer.hidden = false;
  els.search.value = '';
  els.input.focus();
}

function setStatus(text, kind = '') {
  els.status.textContent = text;
  if (kind) {
    els.status.dataset.kind = kind;
  } else {
    delete els.status.dataset.kind;
  }
}

function emptyState(text) {
  const div = document.createElement('div');
  div.className = 'empty';
  div.textContent = text;
  return div;
}

function initial(name) {
  const text = (name || '').trim();
  return text ? text.slice(0, 1).toUpperCase() : '?';
}

function hueFor(name) {
  let hash = 0;
  for (const char of name || '') {
    hash = (hash * 31 + char.codePointAt(0)) % 360;
  }
  return hash;
}

function formatTime(millis) {
  const date = new Date(millis);
  if (Number.isNaN(date.getTime())) {
    return '';
  }
  const time = date.toLocaleTimeString('zh-CN', {
    hour12: false,
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  });
  return date.toDateString() === new Date().toDateString()
    ? time
    : `${date.getMonth() + 1}/${date.getDate()} ${time}`;
}

function isNearBottom() {
  const element = els.messages;
  return element.scrollHeight - element.scrollTop - element.clientHeight < 90;
}

function scrollToBottom(force = false) {
  if (force || isNearBottom()) {
    els.messages.scrollTop = els.messages.scrollHeight;
  }
}

function resizeInput() {
  els.input.style.height = 'auto';
  els.input.style.height = `${Math.min(els.input.scrollHeight, 160)}px`;
}

boot();
