const enabled = document.querySelector('#enabled'), fill = document.querySelector('#fill');
const status = document.querySelector('#status'), message = document.querySelector('#message');
async function refresh() {
  try {
    const state = await chrome.runtime.sendMessage({ type: 'extension_state' });
    enabled.checked = state.enabled === true; fill.disabled = !enabled.checked;
    status.textContent = state.connected ? '已连接到 Monica' : '选择填充或网站登录时连接 Monica';
  } catch { status.textContent = '暂时无法连接，请重新打开扩展。'; fill.disabled = true; }
}
enabled.addEventListener('change', async () => {
  enabled.disabled = true;
  try { await chrome.runtime.sendMessage({ type: 'set_enabled', enabled: enabled.checked }); await refresh(); }
  finally { enabled.disabled = false; }
});
fill.addEventListener('click', async () => {
  fill.disabled = true; message.textContent = '';
  try {
    const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
    if (!tab?.id) throw new Error();
    const result = await chrome.tabs.sendMessage(tab.id, { type: 'prepare_fill', id: crypto.randomUUID() }, { frameId: 0 });
    if (result?.queued) window.close(); else message.textContent = result?.error || '请在当前页面打开登录表单。';
  } catch { message.textContent = '此页面暂时无法填充，请打开网站的登录页面。'; }
  finally { fill.disabled = !enabled.checked; }
});
void refresh();
