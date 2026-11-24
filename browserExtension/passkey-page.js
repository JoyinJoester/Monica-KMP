(() => {
  if (!navigator.credentials || !window.PublicKeyCredential) return;
  const namespace = 'MonicaKmpCredentialV2';
  const pending = new Map();
  const original = { create: navigator.credentials.create.bind(navigator.credentials), get: navigator.credentials.get.bind(navigator.credentials) };
  const encoded = value => {
    const bytes = value instanceof ArrayBuffer ? new Uint8Array(value) : ArrayBuffer.isView(value) ? new Uint8Array(value.buffer, value.byteOffset, value.byteLength) : undefined;
    if (!bytes || bytes.length > 65_536) throw new TypeError('Invalid credential binary data');
    let text = ''; for (const byte of bytes) text += String.fromCharCode(byte);
    return btoa(text).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
  };
  const decoded = text => {
    if (typeof text !== 'string' || !/^[A-Za-z0-9_-]*={0,2}$/.test(text)) throw new TypeError('Invalid credential response');
    return Uint8Array.from(atob(text.replaceAll('-', '+').replaceAll('_', '/')), char => char.charCodeAt(0)).buffer;
  };
  function rpc(type, data = {}, signal, timeout = 120_000) {
    if (signal?.aborted) return Promise.reject(new DOMException('Request aborted', 'AbortError'));
    const id = crypto.randomUUID();
    return new Promise((resolve, reject) => {
      const abort = () => {
        window.postMessage({ namespace, direction: 'request', type: 'cancel', id }, location.origin);
        finish(id, undefined, new DOMException('Request aborted', 'AbortError'));
      };
      const timer = setTimeout(() => { window.postMessage({ namespace, direction: 'request', type: 'cancel', id }, location.origin); finish(id, undefined, new DOMException('Credential request timed out', 'NotAllowedError')); }, timeout);
      pending.set(id, { resolve, reject, timer, signal, abort });
      signal?.addEventListener('abort', abort, { once: true });
      window.postMessage({ namespace, direction: 'request', type, id, ...data }, location.origin);
    });
  }
  function finish(id, result, error) {
    const request = pending.get(id); if (!request) return;
    pending.delete(id); clearTimeout(request.timer); request.signal?.removeEventListener('abort', request.abort);
    if (error) request.reject(error); else request.resolve(result);
  }
  window.addEventListener('message', event => {
    if (event.source === window && event.origin === location.origin && event.data?.namespace === namespace && event.data.direction === 'response') finish(event.data.id, event.data.result);
  });
  function options(publicKey, create) {
    const result = { ...publicKey, challenge: encoded(publicKey.challenge) };
    if (create) result.user = { ...publicKey.user, id: encoded(publicKey.user?.id) };
    const descriptors = create ? 'excludeCredentials' : 'allowCredentials';
    if (publicKey[descriptors] !== undefined) result[descriptors] = publicKey[descriptors].map(value => ({ ...value, id: encoded(value.id) }));
    if (create) result.rp = { ...publicKey.rp, id: publicKey.rp?.id || location.hostname };
    else result.rpId = publicKey.rpId || location.hostname;
    return result;
  }
  function credential(value, create) {
    if (!value || value.type !== 'public-key' || !value.id || !value.response) throw new TypeError('Invalid credential response');
    const response = Object.create(create ? window.AuthenticatorAttestationResponse?.prototype || Object.prototype : window.AuthenticatorAssertionResponse?.prototype || Object.prototype);
    const fields = { clientDataJSON: decoded(value.response.clientDataJSON) };
    if (create) fields.attestationObject = decoded(value.response.attestationObject);
    else { fields.authenticatorData = decoded(value.response.authenticatorData); fields.signature = decoded(value.response.signature); fields.userHandle = value.response.userHandle == null ? null : decoded(value.response.userHandle); }
    for (const [name, data] of Object.entries(fields)) Object.defineProperty(response, name, { enumerable: true, value: data });
    if (create) Object.defineProperties(response, {
      getTransports: { value: () => [...(value.response.transports || [])] },
      getPublicKey: { value: () => value.response.publicKey ? decoded(value.response.publicKey) : null },
      getPublicKeyAlgorithm: { value: () => value.response.publicKeyAlgorithm },
      getAuthenticatorData: { value: () => decoded(value.response.authenticatorData) },
    });
    const result = Object.create(window.PublicKeyCredential.prototype);
    for (const [name, data] of Object.entries({ id: value.id, rawId: decoded(value.rawId), type: 'public-key', response, authenticatorAttachment: value.authenticatorAttachment || null }))
      Object.defineProperty(result, name, { enumerable: true, value: data });
    Object.defineProperties(result, {
      getClientExtensionResults: { value: () => structuredClone(value.clientExtensionResults || {}) },
      toJSON: { value: () => structuredClone(value) },
    });
    return result;
  }
  for (const method of ['create', 'get']) Object.defineProperty(navigator.credentials, method, { configurable: true, value: async request => {
    if (!request?.publicKey || request.mediation === 'conditional') return original[method](request);
    const state = await rpc('state', {}, request.signal, 1500).catch(error => { if (error.name === 'AbortError') throw error; return { enabled: false }; });
    if (!state?.enabled) return original[method](request);
    const response = await rpc('credential', { operation: method === 'create' ? 'passkey_create' : 'passkey_get', options: options(request.publicKey, method === 'create') }, request.signal,
      Math.min(120_000, Math.max(1000, request.publicKey.timeout || 120_000)));
    if (!response?.ok) throw new DOMException('Monica could not complete this request. Return to Monica or try again.', response?.error === 'cancelled' ? 'AbortError' : 'NotAllowedError');
    return credential(response.result, method === 'create');
  } });
})();
