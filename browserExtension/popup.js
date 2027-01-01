const locale = chrome.i18n.getUILanguage().replaceAll('_', '-');
const strings = popupStrings(locale);
document.documentElement.lang = locale;
document.documentElement.dir = locale.startsWith('ar') ? 'rtl' : 'ltr';
const enabled = document.querySelector('#enabled');
const hints = document.querySelector('#hints');
document.querySelector('#hintLabel').textContent = strings.hints;
const status = document.querySelector('#status');
const message = document.querySelector('#message');
const actions = [...document.querySelectorAll('button')];
for (const id of ['integration', 'help', 'fill', 'otp', 'save']) document.getElementById(id).textContent = strings[id];
function busy(value) {
  enabled.disabled = value;
  hints.disabled = value || !enabled.checked;
  for (const button of actions) button.disabled = value || !enabled.checked;
}
async function refresh() {
  try {
    const state = await chrome.runtime.sendMessage({ type: 'extension_state' });
    hints.checked = (await chrome.storage.local.get('fillHints')).fillHints !== false;
    enabled.checked = state.enabled === true;
    status.textContent = state.connected ? strings.connected : strings.idle;
  } catch {
    enabled.checked = false;
    status.textContent = strings.error;
  }
  busy(false);
}
hints.addEventListener('change', async () => {
  busy(true);
  message.textContent = '';
  try { await chrome.storage.local.set({ fillHints: hints.checked }); }
  catch { message.textContent = strings.error; }
  finally { await refresh(); }
});
enabled.addEventListener('change', async () => {
  busy(true);
  message.textContent = '';
  try { await chrome.runtime.sendMessage({ type: 'set_enabled', enabled: enabled.checked }); }
  catch { message.textContent = strings.error; }
  finally { await refresh(); }
});
for (const button of actions) button.addEventListener('click', async () => {
  busy(true);
  message.textContent = '';
  try {
    const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
    if (!tab?.id) throw new Error();
    const result = await chrome.tabs.sendMessage(tab.id, {
      type: 'prepare_fill', id: crypto.randomUUID(), action: button.id
    }, { frameId: 0 });
    if (result?.completed) window.close();
    else message.textContent = result?.invalidFields ? strings.fields : strings.error;
  } catch { message.textContent = strings.error; }
  finally { busy(false); }
});
void refresh();
