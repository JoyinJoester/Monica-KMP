(() => {
  const namespace = 'MonicaKmpCredentialV2';
  const pending = new Map();
  const idOkay = id => typeof id === 'string' && /^[A-Za-z0-9_-]{16,128}$/.test(id);
  const send = data => window.postMessage({ namespace, direction: 'response', ...data }, location.origin);
  window.addEventListener('message', async event => {
    const data = event.data;
    if (event.source !== window || event.origin !== location.origin || data?.namespace !== namespace || data.direction !== 'request' || !idOkay(data.id)) return;
    if (data.type === 'cancel') { void chrome.runtime.sendMessage({ type: 'cancel', id: data.id }).catch(() => {}); return; }
    if (!['state', 'credential'].includes(data.type) || data.type === 'credential' && !['passkey_create', 'passkey_get'].includes(data.operation)) return;
    if (pending.has(data.id) || pending.size >= 4) return;
    const owned = { url: location.href }; pending.set(data.id, owned);
    try {
      const result = data.type === 'state' ? await chrome.runtime.sendMessage({ type: 'extension_state' }) :
        await chrome.runtime.sendMessage({ type: 'credential_request', id: data.id, operation: data.operation, options: data.options });
      if (pending.get(data.id) === owned && location.href === owned.url) send({ id: data.id, result });
    } catch { if (pending.get(data.id) === owned) send({ id: data.id, result: { ok: false, error: 'connection_unavailable' } }); }
    finally { if (pending.get(data.id) === owned) pending.delete(data.id); }
  });
  window.addEventListener('pagehide', () => { for (const id of pending.keys()) void chrome.runtime.sendMessage({ type: 'cancel', id }).catch(() => {}); pending.clear(); });

  const nativeValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
  const visible = input => input instanceof HTMLInputElement && input.isConnected && !input.disabled && !input.readOnly && input.getClientRects().length > 0 && getComputedStyle(input).visibility !== 'hidden';
  const inputValue = input => nativeValue.get.call(input);
  function loginTargets() {
    const passwords = [...document.querySelectorAll('input[type="password"]')].filter(input => visible(input) && input.autocomplete !== 'new-password');
    const active = document.activeElement;
    const password = passwords.find(input => input === active || input.form && input.form === active?.form) || (passwords.length === 1 ? passwords[0] : undefined);
    if (!password) throw new Error('Select the login form first');
    const scope = password.form || password.parentElement;
    const candidates = [...scope.querySelectorAll('input')].filter(input => visible(input) && ['text', 'email', 'tel'].includes(input.type));
    const named = candidates.filter(input => input.autocomplete === 'username' || input.type === 'email');
    const username = candidates.includes(active) ? active : named.length === 1 ? named[0] : candidates.length === 1 ? candidates[0] : undefined;
    if (!username) throw new Error('Select the account field first');
    return { username, password, form: password.form, url: location.href, usernameType: username.type,
      usernameValue: inputValue(username), passwordValue: inputValue(password) };
  }
  async function fill(target, id) {
    const result = await chrome.runtime.sendMessage({ type: 'fill_request', id, operation: 'fill_login', options: {
      usernameId: crypto.randomUUID(), passwordId: crypto.randomUUID(), fields: ['username', 'password'] } });
    if (!result?.ok || typeof result.result?.username !== 'string' || typeof result.result?.password !== 'string') return;
    if (location.href !== target.url || !visible(target.username) || !visible(target.password) || target.password.type !== 'password' ||
        target.username.type !== target.usernameType || target.password.form !== target.form || target.username.form !== target.form ||
        inputValue(target.username) !== target.usernameValue || inputValue(target.password) !== target.passwordValue) return;
    // Both native setters run before events: page callbacks cannot redirect the second setter.
    nativeValue.set.call(target.username, result.result.username);
    nativeValue.set.call(target.password, result.result.password);
    for (const field of [target.username, target.password]) if (field.isConnected) {
      field.dispatchEvent(new Event('input', { bubbles: true })); field.dispatchEvent(new Event('change', { bubbles: true }));
    }
    // No submit(), requestSubmit(), Enter, Tab, clipboard or persisted credential data.
  }
  chrome.runtime.onMessage.addListener((message, sender, reply) => {
    if (sender.id !== chrome.runtime.id || message?.type !== 'prepare_fill' || !idOkay(message.id)) return false;
    try {
      const target = loginTargets();
      void fill(target, message.id).catch(() => {});
      reply({ queued: true });
    } catch { reply({ queued: false, error: '请先点击当前登录表单的账号或密码输入框。' }); }
    return false;
  });
})();
