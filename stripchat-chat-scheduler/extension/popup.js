(() => {
  const { fromUrl, parseSettings } = globalThis.ChatSchedulerRooms;
  const scope = 'stripchat-scheduler';
  const roomsList = document.querySelector('#rooms');
  const template = document.querySelector('#room-template');
  const message = document.querySelector('#message');
  const stopAll = document.querySelector('#stop-all');
  const cards = [];
  let stoppingAll = false;
  let polling = false;

  async function send(tabId, action, extras = {}) {
    let result;
    try {
      result = await chrome.tabs.sendMessage(tabId, { scope, action, ...extras });
    } catch {
      throw new Error('无法连接该标签页。请刷新直播间后重试。');
    }
    if (!result?.ok) throw new Error(result?.error || '直播间没有返回任务状态。');
    return result.status;
  }

  function render(card) {
    const { status, busy, field, seconds, stop, start, description } = card;
    const running = status?.state === 'running';
    field.disabled = seconds.disabled = busy || running || stoppingAll;
    start.hidden = !busy && running;
    start.disabled = busy || stoppingAll;
    stop.hidden = !running;
    stop.disabled = busy || stoppingAll;
    if (running) {
      const remaining = Math.max(0, Math.ceil((status.nextAt - Date.now()) / 1000));
      description.textContent = `运行中 · 约 ${remaining} 秒后发送 · 页面已受理 ${status.count} 条`;
    } else {
      description.textContent = status?.detail || '未运行';
    }
  }

  async function refresh(card) {
    if (card.busy) return;
    const generation = card.generation;
    const settled = await Promise.allSettled(card.tabs.map(tab => send(tab.id, 'status')));
    if (card.busy || generation !== card.generation) return;
    const known = settled.flatMap((result, index) =>
      result.status === 'fulfilled' ? [{ status: result.value, tab: card.tabs[index] }] : []);
    const active = known.find(item => item.status.state === 'running');
    const entry = active || known.find(item => item.tab.id === card.target?.id) || known[0];
    if (entry) card.target = entry.tab;
    card.status = entry?.status || { detail: settled[0]?.reason?.message || '' };
    render(card);
  }

  function action(card, task) {
    if (card.pending) return card.pending;
    card.generation++;
    card.busy = true;
    card.error.textContent = '';
    render(card);
    card.pending = Promise.resolve().then(task).catch(error => {
      card.error.textContent = error.message;
    }).finally(() => {
      card.busy = false;
      card.pending = null;
      render(card);
    });
    return card.pending;
  }

  async function stopRoom(card) {
    const settled = await Promise.allSettled(card.tabs.map(tab => send(tab.id, 'stop')));
    const result = settled.find(item => item.status === 'fulfilled');
    if (!result) throw settled[0].reason;
    card.status = { state: 'idle', detail: '已停止。' };
  }

  function addCard(group, settings) {
    const node = template.content.firstElementChild.cloneNode(true);
    const card = {
      ...group, node, target: group.tabs[0], generation: 0,
      description: node.querySelector('.status'), field: node.querySelector('.comment'),
      seconds: node.querySelector('.interval'), start: node.querySelector('.start'),
      stop: node.querySelector('.stop'), error: node.querySelector('.error')
    };
    node.querySelector('h2').textContent = card.name;
    if (settings) {
      card.field.value = settings.text;
      card.seconds.value = settings.seconds;
    }
    node.addEventListener('submit', event => {
      event.preventDefault();
      if (stoppingAll) return;
      void action(card, async () => {
        const config = parseSettings({ text: card.field.value, seconds: card.seconds.value });
        await chrome.storage.local.set({ [`room:${card.key}`]: config });
        card.status = await send(card.target.id, 'start', { key: card.key, settings: config });
      });
    });
    card.stop.addEventListener('click', () => void action(card, () => stopRoom(card)));
    cards.push(card);
    roomsList.append(node);
    render(card);
  }

  async function poll() {
    if (polling || stoppingAll) return;
    polling = true;
    try {
      await Promise.all(cards.map(refresh));
    } finally {
      polling = false;
    }
  }

  stopAll.addEventListener('click', async () => {
    stoppingAll = true;
    stopAll.disabled = true;
    for (const card of cards) render(card);
    await Promise.all(cards.map(async card => {
      await card.pending;
      await action(card, () => stopRoom(card));
    }));
    stoppingAll = false;
    stopAll.disabled = false;
    for (const card of cards) render(card);
  });

  async function init() {
    const tabs = await chrome.tabs.query({ url: 'https://*.stripchat.com/*' });
    const groups = new Map();
    tabs.sort((a, b) => Number(b.active) - Number(a.active));
    for (const tab of tabs) {
      const room = fromUrl(tab.url);
      if (!room || tab.id === undefined) continue;
      if (!groups.has(room.key)) groups.set(room.key, { ...room, tabs: [] });
      groups.get(room.key).tabs.push(tab);
    }
    if (!groups.size) {
      message.textContent = '先在 Chrome 中打开直播间，再重新打开这个面板。';
      return;
    }
    const settings = await chrome.storage.local.get([...groups.keys()].map(key => `room:${key}`));
    for (const group of groups.values()) addCard(group, settings[`room:${group.key}`]);
    await poll();
    stopAll.disabled = false;
    setInterval(() => void poll(), 1000);
  }

  init().catch(error => { message.textContent = error.message; });
})();
