const pending = new Map();
let port, connecting, pingTimer, idleTimer;
let connectionGeneration = 0;
const failure = code => ({ ok: false, error: code });
const idOkay = id => typeof id === 'string' && /^[A-Za-z0-9_-]{16,128}$/.test(id);

async function documentContext(sender) {
  if (sender.id !== chrome.runtime.id || !sender.tab || sender.frameId !== 0 || !sender.documentId) throw new Error('untrusted_document');
  const tab = await chrome.tabs.get(sender.tab.id);
  const frame = await chrome.webNavigation.getFrame({ tabId: sender.tab.id, frameId: 0 });
  if (!tab.active || !frame || frame.documentId !== sender.documentId || tab.url !== frame.url) throw new Error('document_changed');
  const url = new URL(frame.url);
  // sender.url can retain the initial path after a same-document navigation.
  // Browser-owned document ID and origins bind the sender; getFrame/tab URL
  // supplies the current path for a new lease. Earlier leases stay revoked.
  if (sender.origin !== url.origin || new URL(sender.url).origin !== url.origin) throw new Error('document_changed');
  if (url.username || url.password || !(url.protocol === 'https:' || url.protocol === 'http:' && url.hostname === 'localhost')) throw new Error('unsupported_site');
  return { tabId: sender.tab.id, frameId: 0, documentId: sender.documentId, url: frame.url, origin: url.origin };
}
async function current(context) {
  try {
    const tab = await chrome.tabs.get(context.tabId);
    const frame = await chrome.webNavigation.getFrame({ tabId: context.tabId, frameId: 0 });
    return tab.active && !!frame && frame.documentId === context.documentId && frame.url === context.url && tab.url === context.url;
  } catch { return false; }
}
function finish(id, response) {
  const request = pending.get(id);
  if (!request) return;
  pending.delete(id); clearTimeout(request.timer); clearInterval(request.observer);
  request.resolve(response);
  if (!pending.size) { clearTimeout(idleTimer); idleTimer = setTimeout(() => disconnect(), 15_000); }
}
function cancel(id, code = 'cancelled') {
  if (!pending.has(id)) return;
  try { port?.postMessage({ type: 'cancel', id }); } catch { }
  finish(id, failure(code));
}
function disconnect() {
  connectionGeneration++;
  for (const id of [...pending.keys()]) cancel(id, 'disconnected');
  clearInterval(pingTimer); clearTimeout(idleTimer);
  const previous = port; port = undefined; connecting = undefined;
  try { previous?.disconnect(); } catch { }
}
async function connect() {
  if (port) return port;
  if (connecting) return connecting;
  const generation = ++connectionGeneration;
  connecting = new Promise(async (resolve, reject) => {
    let next, timer;
    try {
      const config = await (await fetch(chrome.runtime.getURL('native-config.json'))).json();
      if (!/^[a-z0-9_]+(?:\.[a-z0-9_]+)+$/.test(config.host)) throw new Error('invalid_native_host');
      if (generation !== connectionGeneration) throw new Error('disconnected');
      next = chrome.runtime.connectNative(config.host);
      timer = setTimeout(() => { try { next.disconnect(); } catch { } reject(new Error('connection_timeout')); }, 4_000);
      next.onMessage.addListener(async message => {
        if (generation !== connectionGeneration) {
          clearTimeout(timer);
          next.disconnect();
          reject(new Error('disconnected'));
          return;
        }
        if (message?.type === 'ready' && message.version === 2) {
          clearTimeout(timer); port = next; connecting = undefined;
          clearInterval(pingTimer); pingTimer = setInterval(() => { try { port?.postMessage({ type: 'ping' }); } catch { disconnect(); } }, 5_000);
          resolve(next); return;
        }
        if (message?.type === 'pong') return;
        if (message?.type !== 'result' || !idOkay(message.id)) return;
        const request = pending.get(message.id);
        if (!request) return;
        // Await browser-owned identity again before the result reaches an exact document.
        const valid = await current(request.context);
        if (pending.get(message.id) !== request) return;
        finish(message.id, valid ? message : failure('document_changed'));
      });
      next.onDisconnect.addListener(() => {
        clearTimeout(timer); void chrome.runtime.lastError;
        if (port === next) { port = undefined; clearInterval(pingTimer); for (const id of [...pending.keys()]) finish(id, failure('disconnected')); }
        if (generation === connectionGeneration) connecting = undefined;
        reject(new Error('disconnected'));
      });
    } catch (error) {
      clearTimeout(timer);
      if (generation === connectionGeneration) connecting = undefined;
      reject(error);
    }
  });
  return connecting;
}
async function requestCredential(sender, message) {
  if (!idOkay(message.id) || pending.has(message.id) || pending.size >= 4 || !['passkey_create', 'passkey_get', 'fill_login', 'save_login'].includes(message.operation)) return failure('invalid_request');
  if (!message.options || typeof message.options !== 'object' || Array.isArray(message.options) || JSON.stringify(message.options).length > 65_536) return failure('invalid_request');
  if (!(await chrome.storage.local.get('enabled')).enabled) return failure('disabled');
  const context = await documentContext(sender);
  const native = await connect();
  if (!(await chrome.storage.local.get('enabled')).enabled || native !== port) return failure('disabled');
  if (!(await current(context))) return failure('document_changed');
  if (native !== port) return failure('disconnected');
  if (pending.has(message.id) || pending.size >= 4) return failure('duplicate_request');
  clearTimeout(idleTimer);
  return new Promise(resolve => {
    const owned = { context, resolve, timer: undefined, observer: undefined };
    pending.set(message.id, owned);
    owned.timer = setTimeout(() => cancel(message.id, 'timeout'), 120_000);
    owned.observer = setInterval(async () => {
      if (pending.get(message.id) !== owned) return;
      if (!(await current(context))) { cancel(message.id, 'document_changed'); return; }
      if (pending.get(message.id) === owned) {
        try { native.postMessage({ type: 'observe', id: message.id, context }); } catch { cancel(message.id, 'disconnected'); }
      }
    }, 500);
    try { native.postMessage({ type: 'request', context, request: { version: 2, id: message.id, operation: message.operation, options: message.options } }); }
    catch { cancel(message.id, 'disconnected'); }
  });
}
chrome.runtime.onMessage.addListener((message, sender, reply) => {
  const popup = sender.id === chrome.runtime.id && sender.url === chrome.runtime.getURL('popup.html');
  if (message?.type === 'extension_state') {
    chrome.storage.local.get('enabled').then(state => reply({ enabled: state.enabled === true, connected: !!port })); return true;
  }
  if (message?.type === 'set_enabled' && popup) {
    chrome.storage.local.set({ enabled: message.enabled === true }).then(() => { if (!message.enabled) disconnect(); reply({ ok: true }); }); return true;
  }
  if (message?.type === 'cancel' && idOkay(message.id)) {
    const owned = pending.get(message.id);
    if (owned && sender.id === chrome.runtime.id && sender.tab?.id === owned.context.tabId && sender.documentId === owned.context.documentId) cancel(message.id);
    reply({ ok: true }); return false;
  }
  if (message?.type === 'credential_request' && ['passkey_create', 'passkey_get'].includes(message.operation) ||
      message?.type === 'fill_request' && ['fill_login', 'save_login'].includes(message.operation)) {
    requestCredential(sender, message).then(reply, () => reply(failure('connection_unavailable'))); return true;
  }
  return false;
});
function navigation(details) {
  if (details.frameId !== 0) return;
  for (const [id, request] of pending) if (request.context.tabId === details.tabId) cancel(id, 'document_changed');
}
chrome.webNavigation.onCommitted.addListener(navigation);
chrome.webNavigation.onHistoryStateUpdated.addListener(navigation);
chrome.webNavigation.onReferenceFragmentUpdated.addListener(navigation);
chrome.tabs.onRemoved.addListener(tabId => { for (const [id, request] of pending) if (request.context.tabId === tabId) cancel(id, 'document_changed'); });
chrome.tabs.onActivated.addListener(({tabId}) => {
  for (const [id, request] of pending) if (request.context.tabId !== tabId) {
    // Confirm the browser-owned state rather than treating another window's
    // active-tab event as a navigation in the requesting window.
    void current(request.context).then(valid => {
      if (!valid && pending.get(id) === request) cancel(id, 'document_changed');
    }, () => cancel(id, 'document_changed'));
  }
});
chrome.storage.onChanged.addListener((changes, area) => { if (area === 'local' && changes.enabled?.newValue !== true && changes.enabled) disconnect(); });
