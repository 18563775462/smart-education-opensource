const { strict: assert } = require('node:assert');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');
const vm = require('node:vm');

const scripts = ['rooms.js', 'chat.js'].map(file =>
  readFileSync(join(__dirname, '..', 'extension', file), 'utf8'));

function makeClock() {
  const timers = new Map();
  let now = 0;
  let id = 0;
  return {
    Date: { now: () => now },
    setTimeout(callback, delay) {
      timers.set(++id, { callback, at: now + delay });
      return id;
    },
    clearTimeout: key => timers.delete(key),
    async advance(milliseconds) {
      const end = now + milliseconds;
      for (;;) {
        const next = [...timers].sort(([, a], [, b]) => a.at - b.at)[0];
        if (!next || next[1].at > end) break;
        now = next[1].at;
        timers.delete(next[0]);
        next[1].callback();
        await Promise.resolve();
      }
      now = end;
    }
  };
}

function makeRoom(clock, key) {
  const sent = [];
  const location = { href: `https://zh.stripchat.com/${key}` };
  const attributes = new Map([['placeholder', '公共信息']]);
  const body = {};
  let dispatch;
  let pagehide;
  let acceptSend = true;
  class TextArea {
    #value = '';
    get value() { return this.#value; }
    set value(value) { this.#value = value; }
  }
  const field = Object.assign(new TextArea(), {
    tagName: 'TEXTAREA',
    isConnected: true,
    closest: () => null,
    matches: () => false,
    getAttribute: name => attributes.get(name) ?? null,
    getBoundingClientRect: () => ({ left: 0, top: 0, width: 80, height: 20 }),
    dispatchEvent: () => {}
  });
  const button = {
    isConnected: true,
    textContent: '发送',
    closest: () => null,
    matches: selector => selector === 'button, [role="button"]',
    getAttribute: () => null,
    getBoundingClientRect: () => ({ left: 80, top: 0, width: 20, height: 20 }),
    click() {
      sent.push(field.value);
      if (acceptSend) field.value = '';
    }
  };
  field.parentElement = {
    parentElement: body,
    querySelectorAll: selector => selector.startsWith('button') ? [button] : [field]
  };
  const context = vm.createContext({
    ...clock, URL, location,
    HTMLTextAreaElement: TextArea,
    InputEvent: class {},
    getComputedStyle: () => ({ visibility: 'visible' }),
    document: { body, querySelectorAll: () => [field], elementFromPoint: x => x < 80 ? field : button },
    window: { addEventListener: (_, callback) => { pagehide = callback; } },
    chrome: { runtime: { id: 'fixture', onMessage: { addListener: listener => { dispatch = listener; } } } }
  });
  for (const script of scripts) vm.runInContext(script, context);
  function command(action, extras) {
    let result;
    dispatch({ scope: 'stripchat-scheduler', action, ...extras }, { id: 'fixture' }, value => {
      result = value;
    });
    return result;
  }
  return {
    sent, location, field, attributes,
    start: (seconds, text, target = key) => command('start', { key: target, settings: { seconds, text } }),
    stop: () => command('stop'),
    status: () => command('status').status,
    leave: () => pagehide(),
    rejectSend: () => { acceptSend = false; },
    rooms: context.ChatSchedulerRooms
  };
}

test('two rooms run on independent intervals and can be stopped independently', async () => {
  const clock = makeClock();
  const a = makeRoom(clock, 'alpha');
  const b = makeRoom(clock, 'beta');
  assert.equal(a.start(2, '第一间').ok, true);
  assert.equal(b.start(3, '第二间').ok, true);
  assert.equal(a.start(1, '重复启动').ok, false);
  await clock.advance(1999);
  assert.deepEqual(a.sent, []);
  await clock.advance(2001);
  assert.deepEqual(a.sent, ['第一间', '第一间']);
  assert.deepEqual(b.sent, ['第二间']);
  assert.equal(a.status().count, 2);
  a.stop();
  await clock.advance(2000);
  assert.deepEqual(a.sent, ['第一间', '第一间']);
  assert.deepEqual(b.sent, ['第二间', '第二间']);
});

test('changing rooms or leaving a page cancels pending sends', async () => {
  const clock = makeClock();
  const a = makeRoom(clock, 'alpha');
  const b = makeRoom(clock, 'beta');
  assert.equal(a.start(1, '旧房间').ok, true);
  assert.equal(b.start(1, '离开页面').ok, true);
  a.location.href = 'https://zh.stripchat.com/charlie';
  b.leave();
  await clock.advance(2000);
  assert.deepEqual(a.sent, []);
  assert.deepEqual(b.sent, []);
  assert.equal(a.start(1, '发错房间').ok, false);
  assert.equal(b.status().state, 'paused');
});

test('an existing draft or private composer blocks sending', async () => {
  const clock = makeClock();
  const room = makeRoom(clock, 'alpha');
  assert.equal(room.start(1, '定时评论').ok, true);
  room.field.value = '手动草稿';
  await clock.advance(1000);
  assert.equal(room.field.value, '手动草稿');
  assert.equal(room.status().state, 'paused');
  room.field.value = '';
  room.attributes.set('placeholder', '私人消息');
  assert.equal(room.start(1, '定时评论').ok, false);
  assert.deepEqual(room.sent, []);
});

test('an unacknowledged click pauses without repeating the comment', async () => {
  const clock = makeClock();
  const room = makeRoom(clock, 'alpha');
  room.rejectSend();
  room.start(1, '定时评论');
  await clock.advance(8000);
  assert.deepEqual(room.sent, ['定时评论']);
  assert.equal(room.status().state, 'paused');
  assert.equal(room.status().count, 0);
});

test('room URL and interval validation reject unrelated destinations', () => {
  const { rooms, start } = makeRoom(makeClock(), 'alpha');
  assert.equal(rooms.fromUrl('https://zh.stripchat.com/IOirett_Y?view=1').key, 'ioirett_y');
  for (const url of [
    'https://stripchat.com.example.test/alpha',
    'https://zh.stripchat.com/login',
    'https://zh.stripchat.com/alpha/profile',
    'http://zh.stripchat.com/alpha'
  ]) assert.equal(rooms.fromUrl(url), null);
  assert.equal(start(0, '评论').ok, false);
  assert.equal(start(1.5, '评论').ok, false);
  assert.equal(start(1, ' ').ok, false);
});
