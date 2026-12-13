const twoFactorUrl = "https://accountscenter.meta.com/password_and_security/two_factor";

chrome.runtime.onMessage.addListener((request, sender, sendResponse) => {
  if (request.action === "START_2FA_SETUP") {
    chrome.tabs.create({ url: twoFactorUrl }, (tab) => {
      sendResponse({ success: true, tabId: tab.id });
    });
    return true;
  }
});
