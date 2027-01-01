import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { runInNewContext } from 'node:vm';
const strings = readFileSync(new URL('../browserExtension/strings.js', import.meta.url), 'utf8');
const popupStrings = runInNewContext(strings + '\npopupStrings');

const script = readFileSync(new URL('../browserExtension/content.js', import.meta.url), 'utf8');
const installFillHints = () => {};
const popup = { id: 'extension', url: 'chrome-extension://extension/popup.html' };
class Input {
  constructor(type, autocomplete, initial = '') {
    Object.assign(this, { type, autocomplete, isConnected: true, form: null, value: initial, events: [] });
  }
  get value() { return this.text; }
  set value(value) { this.text = value; }
  matches() { return false; }
  closest() { return null; }
  getClientRects() { return [1]; }
  dispatchEvent(event) { this.events.push(event.type); }
}
function page(...fields) {
  let listener, resolve, hintFor;
  const requests = [];
  const replies = [];
  const location = { origin: 'https://example.test', href: 'https://example.test/login' };
  const events = {};
  const window = { addEventListener: (key, callback) => { events[key] = callback; } };
  const document = { activeElement: fields[0], querySelectorAll: () => fields };
  for (const field of fields) field.getRootNode = () => document;
  const chrome = { runtime: {
    id: popup.id, getURL: () => popup.url, onMessage: { addListener: callback => { listener = callback; } },
    sendMessage(message) {
      requests.push(structuredClone(message));
      return new Promise(done => { resolve = done; });
    }
  } };
  runInNewContext(script, { chrome, document, installFillHints: identify => { hintFor = identify; },
    location, window, HTMLInputElement: Input, crypto, Event, getComputedStyle: () => ({ visibility: 'visible' }) });
  return {
    location, requests, replies,
    hint: () => hintFor(document.activeElement)?.action,
    act(action, sender = popup) {
      return listener({ type: 'prepare_fill', action, id: crypto.randomUUID() }, sender, response => replies.push(structuredClone(response)));
    },
    fromPage(operation) {
      return events.message({ origin: location.origin, source: window, data: { namespace: 'MonicaKmpCredentialV2',
        direction: 'request', type: 'credential', id: crypto.randomUUID(), operation } });
    },
    async finish(result, ok = true) {
      resolve({ ok, result });
      await new Promise(done => setImmediate(done));
    }
  };
}

test('focus identifies unambiguous login and OTP fields without requesting credentials', () => {
  const login = new Input('text', 'username webauthn');
  const password = new Input('password', 'current-password');
  const code = new Input('tel', 'one-time-code');
  const split = Object.assign(new Input('email', ''), { name: 'loginfmt' });
  for (const fields of [[login], [split], [login, password], [password], [code]]) {
    const tab = page(...fields);
    assert.equal(tab.hint(), fields[0] === code ? 'otp' : 'fill');
    assert.deepEqual(tab.requests, []);
  }
  for (const fields of [[new Input('search', '')], [new Input('email', 'email')], [new Input('text', '')],
    [new Input('password', 'new-password')], [login, password, new Input('password', '')],
    [Object.assign(new Input('password', ''), { readOnly: true })]]) {
    const tab = page(...fields);
    assert.equal(tab.hint(), undefined);
    assert.deepEqual(tab.requests, []);
  }
});

test('page messages cannot initiate login operations', async () => {
  const tab = page(new Input('password', 'current-password', 'test'));
  for (const operation of ['save_login', 'fill_login']) await tab.fromPage(operation);
  assert.equal(tab.act('save', { id: popup.id, url: tab.location.href }), false);
  assert.equal(tab.requests.length, 0);
});

test('popup gets only a completion signal and can report unavailable connections', async () => {
  for (const action of ['fill', 'save']) {
    for (const ok of [true, false]) {
      const tab = page(new Input('password', 'current-password', 'sample'));
      assert.equal(tab.act(action), true);
      assert.deepEqual(tab.replies, []);
      await tab.finish(action === 'fill' ? { password: 'synthetic' } : { saved: true }, ok);
      assert.deepEqual(tab.replies, [{ completed: ok }]);
    }
  }
  const empty = page();
  assert.equal(empty.act('save'), false);
  assert.deepEqual(empty.replies, [{ invalidFields: true }]);
});

test('combined and split forms request only the fields present', async () => {
  for (const names of [['username'], ['password'], ['username', 'password'], ['otp']]) {
    const fields = { username: new Input('email', 'username'), password: new Input('password', 'current-password'),
      otp: new Input('tel', 'one-time-code') };
    const tab = page(...names.map(name => fields[name]));
    assert.equal(tab.act(names.includes('otp') ? 'otp' : 'fill'), true);
    assert.deepEqual(tab.requests[0].options.fields, names);
    await tab.finish(Object.fromEntries(names.map(name => [name, '123456'])));
    for (const name of names) {
      assert.equal(fields[name].value, '123456');
      assert.deepEqual(fields[name].events, ['input', 'change']);
    }
  }
});

test('navigation, edits, replacement and changed purposes cancel the whole fill', async () => {
  for (const change of [(tab, input) => { tab.location.href += '#changed'; },
    (_, input) => { input.value = 'mine'; }, (_, input) => { input.isConnected = false; },
    (_, input) => { input.autocomplete = 'new-password'; }, (_, input) => { input.type = 'text'; }]) {
    const user = new Input('email', 'username'), password = new Input('password', 'current-password');
    const tab = page(user, password);
    assert.equal(tab.act('fill'), true);
    change(tab, password);
    await tab.finish({ username: 'account', password: 'test' });
    assert.equal(user.value, '');
    assert.equal(password.events.length, 0);
  }
});

test('registration and changes propose only matching new passwords on request', () => {
  const email = new Input('email', 'username', 'demo@example.test');
  const old = new Input('password', 'current-password', 'old');
  const fresh = new Input('password', 'new-password', 'fresh');
  const repeat = new Input('password', 'new-password', 'mismatch');
  const tab = page(email, old, fresh, repeat);
  assert.equal(tab.act('fill'), false);
  assert.equal(tab.act('save'), false);
  assert.equal(tab.requests.length, 0);
  repeat.value = fresh.value;
  assert.equal(tab.act('save'), true);
  assert.equal(tab.requests[0].operation, 'save_login');
  assert.deepEqual(tab.requests[0].options, { username: email.value, password: 'fresh' });
  const change = page(old, fresh);
  assert.equal(change.act('save'), true);
  assert.deepEqual(change.requests[0].options, { password: 'fresh' });
  assert.equal(page(email, fresh).act('save'), true);
  assert.equal(page(old, new Input('password', '', 'other')).act('save'), false);
});

test('username hints support WebAuthn and duplicate unmarked registration fields must agree', async () => {
  const user = new Input('text', 'section-login username webauthn');
  const split = page(user);
  assert.equal(split.act('fill'), true);
  await split.finish({ username: 'demo' });
  assert.equal(user.value, 'demo');
  const repeat = new Input('password', '', 'different');
  const registration = page(user, new Input('password', '', 'sample'), repeat);
  assert.equal(registration.act('save'), false);
  repeat.value = 'sample';
  assert.equal(registration.act('save'), true);
  assert.deepEqual(registration.requests[0].options, { username: 'demo', password: 'sample' });
});

const background = readFileSync(new URL('../browserExtension/background.js', import.meta.url), 'utf8');
function worker() {
  const signal = () => ({ addListener(callback) { this.fire = callback; } });
  const url = 'https://example.test/login';
  const tab = { id: 7, active: true, url };
  const sender = { id: popup.id, tab, frameId: 0, documentId: 'document', url, origin: new URL(url).origin };
  const nativeMessages = [];
  const port = { onMessage: signal(), onDisconnect: signal(), postMessage: m => nativeMessages.push(structuredClone(m)), disconnect() {} };
  const chrome = {
    runtime: { id: popup.id, onMessage: signal(), getURL: path => 'chrome-extension://extension/' + path, connectNative: () => port },
    storage: { local: { get: async () => ({ enabled: true }) }, onChanged: signal() },
    tabs: { get: async () => tab, onRemoved: signal(), onActivated: signal() },
    webNavigation: { getFrame: async () => ({ documentId: sender.documentId, url: tab.url }),
      onCommitted: signal(), onHistoryStateUpdated: signal(), onReferenceFragmentUpdated: signal() }
  };
  const noop = () => {};
  runInNewContext(background, { chrome, URL, fetch: async () => ({ json: async () => ({ host: 'test.host' }) }),
    setTimeout: noop, clearTimeout: noop, setInterval: noop, clearInterval: noop });
  const id = crypto.randomUUID();
  const request = { type: 'fill_request', operation: 'save_login', id, options: { username: 'demo', password: 'proposal' } };
  const response = new Promise(resolve => chrome.runtime.onMessage.fire(request, sender, resolve));
  return { chrome, port, id, response, nativeMessages, tab };
}
const tick = () => new Promise(resolve => setImmediate(resolve));

test('a navigation revokes a pending save and a late response cannot complete it', async () => {
  const { chrome, port, id, response, nativeMessages, tab } = worker();
  await tick();
  await port.onMessage.fire({ type: 'ready', version: 2 });
  await tick();
  assert.equal(nativeMessages[0].request.operation, 'save_login');
  chrome.webNavigation.onHistoryStateUpdated.fire({ frameId: 0, tabId: tab.id });
  assert.deepEqual(nativeMessages[1], { type: 'cancel', id });
  await port.onMessage.fire({ type: 'result', id, ok: true, result: { saved: true } });
  assert.equal((await response).error, 'document_changed');
});

test('disabling during connection drops the proposal before sending it to the app', async () => {
  const { chrome, port, response, nativeMessages } = worker();
  await tick();
  chrome.storage.local.get = async () => ({ enabled: false });
  chrome.storage.onChanged.fire({ enabled: { newValue: false } }, 'local');
  await port.onMessage.fire({ type: 'ready', version: 2 });
  assert.equal((await response).ok, false);
  assert.equal(nativeMessages.length, 0);
});

test('passkey registration and assertion still use the page bridge, conditional UI stays native', async () => {
  const requests = [];
  const listeners = [];
  const location = { hostname: 'example.test', origin: 'https://example.test', href: 'https://example.test/login' };
  const window = {
    PublicKeyCredential: class {},
    addEventListener(type, callback) { if (type === 'message') listeners.push(callback); },
    postMessage(data, target) {
      assert.equal(target, location.origin);
      queueMicrotask(() => listeners.forEach(listener => listener({ source: window, origin: target, data })));
    }
  };
  const navigator = { credentials: { create: () => 'native', get: () => 'native' } };
  const chrome = { runtime: { onMessage: { addListener() {} }, async sendMessage(message) {
    if (message.type === 'extension_state') return { enabled: true };
    requests.push(structuredClone(message));
    return { ok: true, result: { id: 'AQ', rawId: 'AQ', type: 'public-key', response: {
      clientDataJSON: 'Ag', attestationObject: 'Aw', authenticatorData: 'BA', signature: 'BQ'
    } } };
  } } };
  const shared = { window, navigator, location, crypto, DOMException, setTimeout, clearTimeout, btoa, atob, structuredClone };
  runInNewContext(script, { ...shared, chrome, HTMLInputElement: Input, installFillHints });
  runInNewContext(readFileSync(new URL('../browserExtension/passkey-page.js', import.meta.url), 'utf8'), shared);
  const challenge = new Uint8Array([1, 2, 3]);
  const registered = await navigator.credentials.create({ publicKey: { challenge, user: { id: challenge } } });
  assert.equal(registered.id, 'AQ');
  assert.equal(requests[0].operation, 'passkey_create');
  assert.equal(requests[0].options.rp.id, location.hostname);
  const assertion = await navigator.credentials.get({ publicKey: { challenge } });
  assert.equal(new Uint8Array(assertion.response.signature)[0], 5);
  assert.equal(requests[1].operation, 'passkey_get');
  assert.equal(requests[1].options.rpId, location.hostname);
  assert.equal(await navigator.credentials.get({ publicKey: { challenge }, mediation: 'conditional' }), 'native');
  assert.equal(requests.length, 2);
});

test('every app locale has complete popup actions and feedback', () => {
  for (const locale of 'en ar de es fr id it ja ko lzh pl pt pt-BR ru tr vi zh zh-CN zh-TW zh-HK'.split(' ')) {
    const labels = popupStrings(locale);
    assert.equal(Object.keys(labels).length, 11);
    if (locale !== 'en') assert.notEqual(labels.close, popupStrings('en').close);
    if (locale !== 'en') assert.notEqual(labels.hints, popupStrings('en').hints);
    assert.ok(Object.values(labels).every(value => value?.trim()));
    if (locale !== 'en') assert.notDeepEqual(labels, popupStrings('en'));
  }
});
