const TARGET_URL = "https://muse.ai/";

function clearCookiesAndOpenTab(targetTabId = null) {
  chrome.browsingData.remove(
    { "since": 0 },
    {
      "cache": true,
      "cookies": true,
      "localStorage": true
    },
    () => {
      console.log("🧹 Browser data cleared!");
      if (targetTabId) {
        chrome.tabs.update(targetTabId, { url: TARGET_URL });
      } else {
        chrome.tabs.create({ url: TARGET_URL, active: true });
      }
    }
  );
}

chrome.runtime.onMessage.addListener((request, sender, sendResponse) => {
  if (request.action === "START_MUSE_AUTOMATION") {
    clearCookiesAndOpenTab(null);
    sendResponse({ success: true });
    return true;
  }

  if (request.action === "CLEAR_AND_NEXT") {
    const tabId = sender.tab ? sender.tab.id : null;
    clearCookiesAndOpenTab(tabId);
    sendResponse({ success: true });
    return true;
  }
});
