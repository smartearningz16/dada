const targetUrl = "https://auth.meta.com/?waterfall_id=8240eddf-b049-46f3-8e22-e9fd26906c67&redirect_uri=https%3A%2F%2Fauth.meta.com%2Foidc%2F%3Fapp_id%3D1522763855472543%26redirect_uri%3Dhttps%253A%252F%252Fauth.meta.ai%252Fecto%26response_type%3Dcode%26scope%3Dopenid%252Blinking%26state%3DeyJjc3JmX3Rva2VuIjoiQUpGVmxkeTZRaFZSNk54U2pnQWdEQkhEUFU3d1d5SklKUVVLNkRBdE9MQSIsInJlZGlyZWN0X3RvIjoiaHR0cHM6Ly93d3cubWV0YS5haS9vaWRjL2NhbGxiYWNrP2VudHJ5cG9pbnQ9bG9naW5fbG9nZ2VkX291dF9sYW5kaW5nX2hlYWRlciZ3YXRlcmZhbGxfaWQ9ODI0MGVkZGYtYjA0OS00NmYzLThlMjItZTlmZDI2OTA2YzY3JnN0YXJ0ZWRfYXQ9MTc5NTU2NzgzOTEzOSIsInN0YXJ0ZWRfYXQiOjE3OTU1Njc4MzkxMzksIndhdGVyZmFsbF9pZCI6IjgyNDBlZGRmLWIwNDktNDZmMy04ZTIyLWU5ZmQyNjkwNmM2NyIsImVudHJ5cG9pbnQiOiJsb2dpbl9sb2dnZWRfb3V0X2xhbmRpbmdfaGVhZGVyIn0%253D%26waterfall_id%3D8240eddf-b049-46f3-8e22-e9fd26906c67%26code_challenge%3DTZoWXwswsj5ATPE-srM_gEGz5eu49EiN6Pr-zQqw8UI%26code_challenge_method%3DS256&source_app_id=1522763855472543&force_reauth=0&rcs=ATr6VT0Ra6mUPraeGaV07OBSoPoZbsDJPfdW90Z9n-sCksoghAwDsGKRo26GNVG2D9d1w5vDLkteqb-hAd_-ItA5PvcGpDX9yA-HIWeh50iFr_D-Ws3mBEm-YIltowWfWDgkxeZw7Hz6TZ3KgvcDrc4OzZauXKOPWk9KVCU63eZags8lqNYYIPijzkUfIU3mbsyy5gx5IwLlPYVzJfQYwZwmwHK-iuMfsOMA--k82Hy-9f_sXSn8zngOsgXrFS2sO1gFIc9oQ0qsRGsznuvRX7X0Ufy_ZA";

chrome.runtime.onMessage.addListener((request, sender, sendResponse) => {
  if (request.action === "CLEAR_DATA_AND_REBOOT") {
    (async () => {
      try {
        // ১. ব্রাউজারের ক্যুকি, ক্যাশ এবং সাইট ডাটা ক্লিয়ার করা
        await chrome.browsingData.remove({}, {
          "cookies": true,
          "cache": true,
          "localStorage": true,
          "indexedDB": true
        });

        // ২. স্টেপকে ১ এ রিসেট করা
        await chrome.storage.local.set({ 'auto_step': '1' });

        // ৩. ট্যাব রিপ্রেশ/নতুন লিংকে নিয়ে যাওয়া
        if (sender.tab && sender.tab.id) {
          chrome.tabs.update(sender.tab.id, { url: targetUrl });
        } else {
          chrome.tabs.create({ url: targetUrl });
        }
        sendResponse({ success: true });
      } catch (e) {
        console.error("Clear data error:", e);
        sendResponse({ success: false });
      }
    })();
    return true; 
  }
});
