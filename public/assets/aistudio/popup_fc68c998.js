document.addEventListener('DOMContentLoaded', () => {
  chrome.storage.local.get(['saved_device_name'], (res) => {
    if (res.saved_device_name) {
      document.getElementById('deviceName').value = res.saved_device_name;
    }
  });
});

document.getElementById('startBtn').addEventListener('click', async () => {
  const deviceName = document.getElementById('deviceName').value.trim() || "Smart Earning Z";

  await chrome.storage.local.set({
    'auto_2fa_step': '1',
    'saved_device_name': deviceName,
    'captured_secret_key': ''
  });

  document.getElementById('status').innerText = "Status: Running...";

  chrome.runtime.sendMessage({ action: "START_2FA_SETUP" });
});
