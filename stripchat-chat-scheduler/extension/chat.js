(() => {
  const { fromUrl, parseSettings } = globalThis.ChatSchedulerRooms;
  const publicLabels = /^(公共(消息|信息|聊天)|公开(消息|信息|聊天)|发送公开消息|public (message|chat)|send (a )?public message)(\.\.\.|…)?$/i;
  const sendLabels = /^(发送(消息)?|send( message)?)$/i;
  const fieldsSelector = 'textarea, input:not([type]), input[type="text"], [contenteditable="true"]';
  const pauseText = '请打开该房间的公开聊天室，并让输入框和发送按钮可见。';
  let current = null;
  let status = { state: 'idle', detail: '' };

  function labelMatches(node, pattern) {
    const labelledBy = (node.getAttribute('aria-labelledby') || '').split(/\s+/).filter(Boolean)
      .map(id => document.getElementById(id)?.textContent || '').join(' ');
    return [
      node.getAttribute('aria-label'), node.getAttribute('placeholder'),
      node.getAttribute('aria-placeholder'), node.getAttribute('data-placeholder'),
      node.getAttribute('title'), labelledBy, [...(node.labels || [])].map(label => label.textContent).join(' '),
      node.matches('button, [role="button"]') ? node.textContent : ''
    ].some(value => pattern.test((value || '').trim()));
  }

  function visible(node) {
    if (!node || !node.isConnected || node.closest('[inert], [aria-hidden="true"]')) return false;
    const rect = node.getBoundingClientRect();
    const style = getComputedStyle(node);
    return rect.width > 0 && rect.height > 0 && style.visibility === 'visible';
  }

  function reachable(node) {
    if (!visible(node)) return false;
    const rect = node.getBoundingClientRect();
    const top = document.elementFromPoint(rect.left + rect.width / 2, rect.top + rect.height / 2);
    return top === node || node.contains(top);
  }

  function publicChat() {
    const fields = [...document.querySelectorAll(fieldsSelector)]
      .filter(node => visible(node) && labelMatches(node, publicLabels));
    if (fields.length !== 1 || !reachable(fields[0])) throw new Error(pauseText);
    const field = fields[0];
    if (field.readOnly || field.disabled || field.getAttribute('aria-disabled') === 'true') {
      throw new Error('公开聊天室暂时无法输入。');
    }
    // Search from the input outward, stopping before another editor or the page body.
    for (let parent = field.parentElement; parent && parent !== document.body; parent = parent.parentElement) {
      const editors = [...parent.querySelectorAll(fieldsSelector)].filter(visible);
      if (editors.length !== 1) break;
      const buttons = [...parent.querySelectorAll('button, [role="button"]')]
        .filter(node => visible(node) && labelMatches(node, sendLabels));
      if (buttons.length > 1) break;
      if (buttons.length === 1) return { field, button: buttons[0] };
    }
    throw new Error(pauseText);
  }

  function valueOf(field) {
    return field.isContentEditable ? field.textContent || '' : field.value;
  }

  function updateField(field, value) {
    if (field.isContentEditable) {
      field.textContent = value;
    } else {
      const type = field.tagName === 'TEXTAREA' ? HTMLTextAreaElement : HTMLInputElement;
      Object.getOwnPropertyDescriptor(type.prototype, 'value').set.call(field, value);
    }
    field.dispatchEvent(new InputEvent('input', {
      bubbles: true, composed: true, inputType: value ? 'insertText' : 'deleteContentBackward',
      data: value || null
    }));
  }

  const wait = milliseconds => new Promise(resolve => setTimeout(resolve, milliseconds));
  const inRoom = key => fromUrl(location.href)?.key === key;

  function finish(state, detail, key = current?.key) {
    if (current) clearTimeout(current.timer);
    status = { state, detail, key, count: current?.count ?? status.count ?? 0 };
    current = null;
  }

  function schedule(job) {
    const delay = job.seconds * 1000;
    job.nextAt = Date.now() + delay;
    job.timer = setTimeout(() => void tick(job), delay);
  }

  async function tick(job) {
    if (current !== job) return;
    let filled = false;
    let clicked = false;
    let field;
    try {
      if (!inRoom(job.key)) throw new Error('标签页已切换直播间。');
      const chat = publicChat();
      field = chat.field;
      if (valueOf(field)) throw new Error('聊天框有草稿，请处理后重新启动。');

      filled = true;
      updateField(field, job.text);
      // Give controlled inputs a chance to enable or replace the send button.
      for (let attempt = 0; attempt <= 4; attempt++) {
        if (current !== job || !inRoom(job.key)) break;
        const activeChat = publicChat();
        if (activeChat.field !== field || valueOf(field) !== job.text) break;
        const button = activeChat.button;
        if (!button.matches(':disabled, [aria-disabled="true"]') && reachable(button)) {
          clicked = true;
          button.click();
          break;
        }
        if (attempt < 4) await wait(75);
      }

      if (!clicked) throw new Error('发送按钮不可用，或聊天框已发生变化。');
      // A cleared composer indicates the page accepted the action, not server delivery.
      for (let attempt = 0; attempt < 5 && current === job && field.isConnected && valueOf(field); attempt++) {
        await wait(150);
      }
      if (current !== job) return;
      if (!inRoom(job.key)) throw new Error('标签页已切换直播间。');
      if (!field.isConnected || valueOf(field)) {
        throw new Error('已点击发送，但无法确认页面受理，请查看聊天室。');
      }
      job.count++;
      schedule(job);
    } catch (error) {
      if (filled && !clicked && field?.isConnected && inRoom(job.key) && valueOf(field) === job.text) {
        updateField(field, '');
      }
      if (current === job) finish('paused', error.message);
    }
  }

  chrome.runtime.onMessage.addListener((message, sender, respond) => {
    if (sender.id !== chrome.runtime.id || message?.scope !== 'stripchat-scheduler') return;
    const room = fromUrl(location.href);
    if (current && current.key !== room?.key) finish('paused', '标签页已切换直播间。');
    try {
      if (message.action === 'start') {
        if (!room || room.key !== message.key) throw new Error('标签页当前不在指定的直播间。');
        if (current) throw new Error('该标签页已有任务在运行。');
        const settings = parseSettings(message.settings);
        const { field } = publicChat();
        if (valueOf(field)) throw new Error('聊天框有草稿，请先处理。');
        current = { ...settings, key: room.key, count: 0 };
        schedule(current);
      }
      if (message.action === 'stop' && current) finish('idle', '已停止。');
      respond({
        ok: true,
        status: current
          ? { state: 'running', key: current.key, count: current.count, nextAt: current.nextAt }
          : status.key === room?.key ? status : { state: 'idle', detail: '' }
      });
    } catch (error) {
      respond({ ok: false, error: error.message });
    }
  });

  window.addEventListener('pagehide', () => {
    if (current) finish('paused', '标签页已离开，请重新启动。');
  });
})();
