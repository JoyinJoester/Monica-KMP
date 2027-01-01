function closeIcon() {
  const ns = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(ns, 'svg');
  svg.setAttribute('viewBox', '0 0 32 32');
  svg.setAttribute('aria-hidden', 'true');
  const path = document.createElementNS(ns, 'path');
  path.setAttribute('d', 'M9 9L23 23 M23 9L9 23');
  path.setAttribute('stroke', 'currentColor');
  path.setAttribute('stroke-width', '2.8');
  path.setAttribute('stroke-linecap', 'round');
  svg.append(path);
  return svg;
}

function createHintControls(root, locale, label, closeLabel) {
  const style = document.createElement('style');
  style.textContent = `
    :host {
      all: initial !important;
      display: block !important;
      position: fixed !important;
      left: var(--monica-x) !important;
      top: var(--monica-y) !important;
      z-index: 2147483647 !important;
      width: max-content !important;
      max-width: calc(100vw - 16px) !important;
    }
    .group {
      --ink: #163467; --main: #dce7ff; --hover: #ccdcff;
      --muted: #48546d; --surface: #edf1fa; --rim: #fbfcff;
      display: inline-flex;
      gap: 3px;
      padding: 3px;
      border-radius: 20px;
      background: var(--rim);
      box-shadow: 0 1px 3px #0b204322, 0 4px 12px #0b204312;
      vertical-align: top;
    }
    button {
      display: flex;
      align-items: center;
      justify-content: center;
      min-height: 38px;
      border: none;
      padding: 0;
      cursor: pointer;
      font: 500 14px/20px system-ui, 'Microsoft YaHei UI', sans-serif;
      transition: background-color 150ms, border-radius 220ms cubic-bezier(.2,0,0,1);
    }
    .action {
      gap: 8px;
      padding-inline: 9px 14px;
      background: var(--main);
      color: var(--ink);
      border-radius: 17px 6px 6px 17px;
    }
    .close {
      width: 38px;
      color: var(--muted);
      background: var(--surface);
      border-radius: 6px 17px 17px 6px;
    }
    [dir=rtl] .action { border-radius: 6px 17px 17px 6px }
    [dir=rtl] .close { border-radius: 17px 6px 6px 17px }
    img { display: block; width: 32px; height: 28px; object-fit: contain; flex: none; transition: transform 220ms cubic-bezier(.2,0,0,1) }
    .close svg { width: 23px; height: 23px }
    .group button:hover { background: var(--hover); border-radius: 16px }
    .action:hover img { transform: scale(1.06) }
    .group button:active { border-radius: 10px }
    .group.compact {
      border-radius: 50%;
      box-shadow: none;
      background: transparent;
    }
    .group.compact .action {
      width: 38px;
      height: 38px;
      padding: 0;
      border-radius: 50%;
      background: transparent;
      transition: none;
    }
    .compact .close, .compact span, .compact img { display: none }
    .compact .action::before {
      content: "";
      width: 10px;
      height: 10px;
      border-radius: 50%;
      background: var(--ink);
      box-shadow: 0 0 0 6px var(--main);
      transition: transform 150ms ease-out;
    }
    .compact .action:hover::before { transform: scale(1.25) }
    .compact .action:active::before { transform: scale(.95) }
    @media (prefers-color-scheme: dark) {
      .group {
        --ink: #e4edff; --main: #284773; --hover: #3a5a88;
        --muted: #c1cbe1; --surface: #303848; --rim: #191f2c;
      }
    }
    @media (prefers-reduced-motion: reduce) {
      button, img, .compact .action::before { transition: none }
      .action:hover img, .compact .action:is(:hover, :active)::before { transform: none }
    }
  `;
  const group = document.createElement('div');
  group.className = 'group';
  group.dir = locale.startsWith('ar') ? 'rtl' : 'ltr';
  group.lang = locale;
  const button = document.createElement('button');
  button.className = 'action';
  button.title = 'Monica · ' + label;
  button.setAttribute('aria-label', button.title);
  const text = document.createElement('span');
  text.textContent = label;
  const icon = document.createElement('img');
  icon.alt = '';
  icon.draggable = false;
  // Original palette from JoyinJoester/monica-ico, exported without a backplate.
  icon.src = chrome.runtime.getURL('monica-color.svg');
  button.append(icon, text);
  const cancel = document.createElement('button');
  cancel.className = 'close';
  cancel.setAttribute('aria-label', closeLabel);
  cancel.title = closeLabel;
  cancel.append(closeIcon());
  for (const control of [button, cancel]) {
    control.type = 'button';
    control.tabIndex = -1;
    control.addEventListener('mousedown', event => event.preventDefault());
  }
  group.append(button, cancel);
  root.append(style, group);
  return { group, button, cancel };
}

// Runs only in the extension's isolated world. The page never receives account data in this UI.
function installFillHints(resolve, prepare, activeField) {
  if (window !== window.top || !window.isSecureContext) return;
  const locale = chrome.i18n.getUILanguage().replaceAll('_', '-');
  const strings = popupStrings(locale);
  let enabled = false;
  let busy = false;
  let dismiss = () => {};

  function show(input) {
    dismiss();
    if (!enabled || busy || !document.hasFocus() || document.hidden) return;
    const initial = resolve(input);
    if (!initial) return;
    const { action, target } = initial;
    const form = input.form;
    const url = location.href;
    const host = document.createElement('div');
    const root = host.attachShadow({ mode: 'closed' });
    const { group, button, cancel } = createHintControls(root, locale, strings[action], strings.close);
    document.documentElement.append(host);
    const events = new AbortController();
    const options = { capture: true, signal: events.signal };
    const close = () => {
      events.abort();
      clearInterval(check);
      host.remove();
      if (dismiss === close) dismiss = () => {};
    };
    dismiss = close;
    function position() {
      if (!host.isConnected || !input.isConnected || input !== activeField() || input.readOnly || input.matches(':disabled') ||
          location.href !== url || !document.hasFocus()) return close();
      const box = input.getBoundingClientRect();
      if (!box.width || !box.height || box.bottom <= 0 || box.top >= innerHeight || box.right <= 0 || box.left >= innerWidth) return close();
      const spaceRight = innerWidth - box.right;
      const spaceLeft = box.left;
      const compact = Math.max(spaceLeft, spaceRight) < fullWidth + 16;
      group.classList.toggle('compact', compact);
      const { width, height } = host.getBoundingClientRect();
      let x, y = box.top + (box.height - height) / 2;
      if (spaceRight >= width + 16) x = box.right + 8;
      else if (spaceLeft >= width + 16) x = box.left - width - 8;
      else {
        // With no side margin, keep the small button near the trailing corner.
        x = Math.min(box.right - width, innerWidth - width - 4);
        y = box.top >= height / 2 + 4 ? box.top - height / 2 : box.bottom - height / 2;
      }
      if (y < 0 || y + height > innerHeight) return close();
      host.style.setProperty('--monica-x', Math.round(x) + 'px', 'important');
      host.style.setProperty('--monica-y', Math.round(y) + 'px', 'important');
    }
    const fullWidth = host.getBoundingClientRect().width;
    const check = setInterval(position, 300);
    position();
    window.addEventListener('scroll', position, options);
    window.addEventListener('resize', position, options);
    window.addEventListener('blur', close, { signal: events.signal });
    window.addEventListener('pagehide', close, options);
    document.addEventListener('visibilitychange', close, options);
    input.addEventListener('blur', close, options);
    input.addEventListener('input', close, options);
    input.addEventListener('keydown', event => { if (event.key === 'Escape') close(); }, options);
    cancel.addEventListener('click', event => {
      event.stopPropagation();
      close();
    });
    button.addEventListener('click', async event => {
      if (!event.isTrusted || !enabled || busy || !host.isConnected || url !== location.href || !document.hasFocus()) return;
      event.stopPropagation();
      const current = resolve(input);
      close();
      if (input.form !== form || current?.action !== action || Object.keys(target).length !== Object.keys(current.target).length ||
          !Object.keys(target).every(key => target[key] === current.target[key])) return;
      busy = true;
      try { await prepare(action, crypto.randomUUID(), target); }
      catch { /* The extension popup also provides connection diagnostics. */ }
      finally { busy = false; }
    });
  }

  let revision = 0;
  async function refresh() {
    const expected = ++revision;
    enabled = false;
    dismiss();
    try {
      const state = await chrome.storage.local.get(['enabled', 'fillHints']);
      if (expected !== revision) return;
      enabled = state.enabled === true && state.fillHints !== false;
      if (enabled) show(activeField());
    } catch { /* The extension may have been reloaded. */ }
  }
  chrome.storage.onChanged.addListener((changes, area) => {
    if (area === 'local' && (changes.enabled || changes.fillHints)) void refresh();
  });
  window.addEventListener('focusin', event => {
    if (event.isTrusted) show(event.composedPath()[0]);
  }, true);
  void refresh();
}
