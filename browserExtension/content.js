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
  const inputValue = input => nativeValue.get.call(input);
  function visible(input) {
    if (!(input instanceof HTMLInputElement) || !input.isConnected || input.matches(':disabled') || input.readOnly ||
        input.closest('[inert]') || !input.getClientRects().length) return false;
    const style = getComputedStyle(input);
    return style.visibility === 'visible' && style.opacity !== '0' &&
      (!input.checkVisibility || input.checkVisibility({ checkOpacity: true, checkVisibilityCSS: true }));
  }
  function purpose(input) {
    const tokens = input.autocomplete.trim().toLowerCase().split(/\s+/);
    return tokens.at(-1) === 'webauthn' ? tokens.at(-2) : tokens.at(-1);
  }
  function single(inputs) {
    if (inputs.length > 1) throw new Error('ambiguous_fields');
    return inputs[0];
  }
  function activeField() {
    let active = document.activeElement;
    while (active?.shadowRoot?.activeElement) active = active.shadowRoot.activeElement;
    return active;
  }
  function targets(action) {
    const active = activeField();
    const root = active?.getRootNode() ?? document;
    const all = [...root.querySelectorAll('input')].filter(visible);
    const focused = all.includes(active);
    const fields = focused ? all.filter(field => field.form === active.form) : all;
    if (action === 'otp') {
      const codes = fields.filter(field => ['text', 'tel', 'number', 'password'].includes(field.type) && purpose(field) === 'one-time-code');
      const otp = single(codes);
      if (!otp || otp.maxLength > 0 && otp.maxLength < 4) throw new Error('select_code');
      return { otp };
    }
    const passwords = fields.filter(field => field.type === 'password' &&
      ['', 'on', 'off', 'current-password', 'new-password'].includes(purpose(field)));
    if (new Set(passwords.map(input => input.form)).size > 1) throw new Error('select_form');
    const fresh = passwords.filter(field => purpose(field) === 'new-password');
    const current = passwords.filter(field => purpose(field) !== 'new-password');
    let password;
    if (action === 'save' && passwords.length === 2 && passwords.every(field => ['', 'on', 'off'].includes(purpose(field)))) {
      if (inputValue(passwords[0]) !== inputValue(passwords[1])) throw new Error('check_password');
      password = passwords[0];
    } else if (action === 'save' && fresh.length) {
      if (fresh.length > 2 || fresh.some(field => field.form !== fresh[0].form || inputValue(field) !== inputValue(fresh[0]))) {
        throw new Error('check_password');
      }
      password = fresh[0];
    } else {
      if (fresh.length) throw new Error('new_password_form');
      password = single(current);
    }
    const text = fields.filter(field => ['text', 'email', 'tel'].includes(field.type) &&
      (!password || field.form === password.form) && ['', 'username', 'email', 'on', 'off', 'tel'].includes(purpose(field)));
    if (!focused && password && all.some(field => purpose(field) === 'username' && field.form !== password.form)) {
      throw new Error('select_form');
    }
    const named = text.filter(field => purpose(field) === 'username');
    const emails = text.filter(field => field.type === 'email' || purpose(field) === 'email');
    const username = single(named.length ? named : emails.length ? emails :
      text.includes(active) ? [active] : password ? text : []);
    if (!username && !password || action === 'save' && !password) throw new Error('select_form');
    if (focused && active !== username && !passwords.includes(active)) throw new Error('select_form');
    return { ...(username && { username }), ...(password && { password }) };
  }
  // Focus alone must never read a field value or start a native request.
  function hintTarget(input) {
    if (!(input instanceof HTMLInputElement) || input !== activeField() || !visible(input)) return null;
    const hint = purpose(input);
    const action = hint === 'one-time-code' ? 'otp' : 'fill';
    if (action === 'fill' && !['text', 'email', 'tel', 'password'].includes(input.type)) return null;
    try {
      const target = targets(action);
      if (!Object.values(target).includes(input)) return null;
      if (target.username === input && !target.password && hint !== 'username' &&
          ![input.name, input.id].some(name => /^(user[_-]?name|login|loginfmt|login[_-]?id|user[_-]?id)$/i.test(name))) return null;
      return { action, target };
    } catch { return null; } // Ambiguous forms remain available for manual review.
  }
  function prepare(action, id, target = targets(action)) {
    if (action === 'save') {
      const password = inputValue(target.password);
      const username = target.username && inputValue(target.username).trim();
      if (!password || password.length > 4096 || username?.length > 4096 || target.username && !username) throw new Error('check_fields');
      const options = username ? { username, password } : { password };
      return chrome.runtime.sendMessage({ type: 'fill_request', operation: 'save_login', id, options })
        .then(response => response?.ok === true && response.result?.saved === true);
    }
    const url = location.href;
    const fields = Object.keys(target);
    const snapshots = fields.map(key => {
      const field = target[key];
      return { key, field, form: field.form, root: field.getRootNode(), type: field.type, purpose: purpose(field), value: inputValue(field) };
    });
    const options = { fields };
    for (const key of fields) options[key + 'Id'] = crypto.randomUUID();
    return chrome.runtime.sendMessage({ type: 'fill_request', id, operation: 'fill_login', options }).then(response => {
      if (!response?.ok) return false;
      if (!response.result || url !== location.href || Object.keys(response.result).length !== fields.length) return false;
      const values = response.result;
      for (const item of snapshots) {
        const { field, key } = item;
        if (!visible(field) || field.getRootNode() !== item.root || field.type !== item.type || field.form !== item.form || purpose(field) !== item.purpose ||
            inputValue(field) !== item.value || typeof values[key] !== 'string' || !values[key] ||
            field.maxLength > 0 && values[key].length > field.maxLength) return false;
      }
      // Set every approved field before calling into any page event handler.
      for (const { field, key } of snapshots) nativeValue.set.call(field, values[key]);
      for (const { field } of snapshots) if (field.isConnected) {
        field.dispatchEvent(new Event('input', { bubbles: true, composed: true }));
        field.dispatchEvent(new Event('change', { bubbles: true }));
      }
      return true;
    });
  }
  installFillHints(hintTarget, prepare, activeField);
  chrome.runtime.onMessage.addListener((message, sender, reply) => {
    if (sender.id !== chrome.runtime.id || sender.url !== chrome.runtime.getURL('popup.html') ||
        message?.type !== 'prepare_fill' || !idOkay(message.id)) return false;
    const action = message.action ?? 'fill';
    if (!['fill', 'save', 'otp'].includes(action)) return false;
    try {
      // The popup may close when the desktop dialog gains focus. Complete the
      // action in this document and only report a boolean back to the popup.
      prepare(action, message.id).then(completed => reply({ completed }), () => reply({ completed: false }));
      return true;
    } catch {
      reply({ invalidFields: true });
      return false;
    }
  });
})();
