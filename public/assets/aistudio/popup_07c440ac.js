document.addEventListener('DOMContentLoaded', () => {
  chrome.storage.local.get(['email_list_raw', 'saved_pass'], (res) => {
    if (res.email_list_raw) document.getElementById('emailList').value = res.email_list_raw;
    if (res.saved_pass) document.getElementById('password').value = res.saved_pass;
  });
});

document.getElementById('startBtn').addEventListener('click', () => {
  const rawEmails = document.getElementById('emailList').value;
  const password = document.getElementById('password').value.trim();

  const emailArray = rawEmails.split('\n').map(e => e.trim()).filter(e => e.length > 3);

  if (emailArray.length === 0) {
    alert("অনুগ্রহ করে অন্তত ১টি ইমেইল দিন!");
    return;
  }

  chrome.storage.local.set({
    'email_list_raw': rawEmails,
    'email_list': emailArray,
    'email_index': 0,
    'saved_pass': password
  }, () => {
    document.getElementById('status').innerText = `Running... (1/${emailArray.length})`;
    chrome.runtime.sendMessage({ action: "START_MUSE_AUTOMATION" });
  });
});
