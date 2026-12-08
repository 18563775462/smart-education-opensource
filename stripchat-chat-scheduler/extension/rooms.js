(() => {
  const reserved = new Set((
    'about account become-a-model blog broadcast categories chat checkout contacts cookies-policy ' +
    'dmca favorites girls guys couples trans help home login logout messages notifications ' +
    'parental-control privacy profile search settings signup tags terms top videos watch-history 2257'
  ).split(/\s+/));

  function fromUrl(value) {
    let url;
    try {
      url = new URL(value);
    } catch {
      return null;
    }
    if (url.protocol !== 'https:' || !/(^|\.)stripchat\.com$/.test(url.hostname)) return null;
    const match = /^\/([a-z\d_-]{1,64})\/?$/i.exec(url.pathname);
    if (!match || reserved.has(match[1].toLowerCase())) return null;
    return { name: match[1], key: match[1].toLowerCase() };
  }

  function parseSettings(value) {
    const text = typeof value?.text === 'string' ? value.text.trim() : '';
    const seconds = Number(value?.seconds);
    if (!text || text.length > 500 || /[\r\n]/.test(text)) {
      throw new Error('请输入一行评论，长度为 1–500 字符。');
    }
    if (!Number.isInteger(seconds) || seconds < 1 || seconds > 86400) {
      throw new Error('间隔须为 1–86400 秒的整数。');
    }
    return { text, seconds };
  }

  globalThis.ChatSchedulerRooms = { fromUrl, parseSettings };
})();
