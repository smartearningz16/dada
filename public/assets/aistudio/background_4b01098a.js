const targetUrl = "https://auth.meta.com/?waterfall_id=8240eddf-b049-46f3-8e22-e9fd26906c67&redirect_uri=https%3A%2F%2Fauth.meta.com%2Foidc%2F%3Fapp_id%3D1522763855472543%26redirect_uri%3Dhttps%253A%252F%252Fauth.meta.ai%252Fecto%26response_type%3Dcode%26scope%3Dopenid%252Blinking%26state%3DeyJjc3JmX3Rva2VuIjoiQUpGVmxkeTZRaFZSNk54U2pnQWdEQkhEUFU3d1d5SklKUVVLNkRBdE9MQSIsInJlZGlyZWN0X3RvIjoiaHR0cHM6Ly93d3cubWV0YS5haS9vaWRjL2NhbGxiYWNrP2VudHJ5cG9pbnQ9bG9naW5fbG9nZ2VkX291dF9sYW5kaW5nX2hlYWRlciZ3YXRlcmZhbGxfaWQ9ODI0MGVkZGYtYjA0OS00NmYzLThlMjItZTlmZDI2OTA2YzY3JnN0YXJ0ZWRfYXQ9MTc5NTU2NzgzOTEzOSIsInN0YXJ0ZWRfYXQiOjE3OTU1Njc4MzkxMzksIndhdGVyZmFsbF9pZCI6IjgyNDBlZGRmLWIwNDktNDZmMy04ZTIyLWU5ZmQyNjkwNmM2NyIsImVudHJ5cG9pbnQiOiJsb2dpbl9sb2dnZWRfb3V0X2xhbmRpbmdfaGVhZGVyIn0%253D%26waterfall_id%3D8240eddf-b049-46f3-8e22-e9fd26906c67%26code_challenge%3DTZoWXwswsj5ATPE-srM_gEGz5eu49EiN6Pr-zQqw8UI%26code_challenge_method%3DS256&source_app_id=1522763855472543&force_reauth=0&rcs=ATr6VT0Ra6mUPraeGaV07OBSoPoZbsDJPfdW90Z9n-sCksoghAwDsGKRo26GNVG2D9d1w5vDLkteqb-hAd_-ItA5PvcGpDX9yA-HIWeh50iFr_D-Ws3mBEm-YIltowWfWDgkxeZw7Hz6TZ3KgvcDrc4OzZauXKOPWk9KVCU63eZags8lqNYYIPijzkUfIU3mbsyy5gx5IwLlPYVzJfQYwZwmwHK-iuMfsOMA--k82Hy-9f_sXSn8zngOsgXrFS2sO1gFIc9oQ0qsRGsznuvRX7X0Ufy_ZA";
const twoFactorUrl = "https://accountscenter.meta.com/password_and_security/two_factor";
const contactPointsUrl = "https://accountscenter.meta.com/youraccount/contact_points/";

chrome.runtime.onMessage.addListener((request, sender, sendResponse) => {
  if (request.action === "NAVIGATE_2FA") {
    if (sender.tab && sender.tab.id) {
      chrome.tabs.update(sender.tab.id, { url: twoFactorUrl, active: true });
    } else {
      chrome.tabs.create({ url: twoFactorUrl });
    }
    sendResponse({ success: true });
    return true;
  }

  if (request.action === "NAVIGATE_CONTACT_POINTS") {
    if (sender.tab && sender.tab.id) {
      chrome.tabs.update(sender.tab.id, { url: contactPointsUrl, active: true });
    } else {
      chrome.tabs.create({ url: contactPointsUrl });
    }
    sendResponse({ success: true });
    return true;
  }

  if (request.action === "CLEAR_DATA_AND_NEXT_ACCOUNT") {
    (async () => {
      try {
        await chrome.browsingData.remove({}, {
          "appcache": true,
          "cache": true,
          "cookies": true,
          "downloads": true,
          "fileSystems": true,
          "formData": true,
          "history": true,
          "indexedDB": true,
          "localStorage": true,
          "serviceWorkers": true,
          "webSQL": true
        });

        if (chrome.cookies) {
          const domains = ["meta.com", "auth.meta.com", "facebook.com", "meta.ai", "accountscenter.meta.com"];
          for (let domain of domains) {
            chrome.cookies.getAll({ domain: domain }, (cookies) => {
              if (cookies) {
                for (let cookie of cookies) {
                  let protocol = cookie.secure ? "https://" : "http://";
                  let url = protocol + cookie.domain + cookie.path;
                  chrome.cookies.remove({ url: url, name: cookie.name });
                }
              }
            });
          }
        }

        await chrome.storage.local.set({ 'auto_step': '1' });

        setTimeout(() => {
          if (sender.tab && sender.tab.id) {
            chrome.tabs.update(sender.tab.id, { url: targetUrl });
          } else {
            chrome.tabs.create({ url: targetUrl });
          }
        }, 500);

        sendResponse({ success: true });
      } catch (e) {
        console.error("Clear data error:", e);
        sendResponse({ success: false });
      }
    })();
    return true; 
  }
});
