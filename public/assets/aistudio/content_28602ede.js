// Main World Script Injection for Direct Clipboard Interception
const script = document.createElement('script');
script.textContent = `
  (function() {
    const handleCopyText = (text) => {
      if (text && typeof text === 'string') {
        const clean = text.replace(/[^A-Z2-7]/gi, '').toUpperCase();
        if (clean.length >= 16 && clean.length <= 32) {
          window.postMessage({ type: 'META_2FA_SECRET_KEY_CAPTURED', key: clean }, '*');
        }
      }
    };

    if (navigator.clipboard && navigator.clipboard.writeText) {
      const origWriteText = navigator.clipboard.writeText;
      navigator.clipboard.writeText = function(text) {
        handleCopyText(text);
        return origWriteText.apply(this, arguments);
      };
    }

    const origExecCommand = document.execCommand;
    document.execCommand = function(command) {
      if (command === 'copy') {
        const sel = window.getSelection().toString();
        handleCopyText(sel);
      }
      return origExecCommand.apply(this, arguments);
    };
  })();
`;
(document.head || document.documentElement).appendChild(script);
script.remove();

// Top UI Banner Display Function
function showSecretBanner(key) {
  if (!key) return;
  let banner = document.getElementById('meta-2fa-top-banner');
  if (!banner) {
    banner = document.createElement('div');
    banner.id = 'meta-2fa-top-banner';
    banner.style.cssText = `
      position: fixed;
      top: 0;
      left: 0;
      width: 100%;
      background: #1877f2;
      color: #ffffff;
      font-family: sans-serif;
      font-weight: bold;
      font-size: 14px;
      text-align: center;
      padding: 10px 5px;
      z-index: 9999999;
      box-shadow: 0px 4px 12px rgba(0,0,0,0.4);
      letter-spacing: 0.5px;
    `;
    document.body.appendChild(banner);
  }
  banner.innerHTML = `🔑 Secret Key Captured: <span style="color: #ffeb3b; font-size: 16px; margin-left: 5px;">${key}</span>`;
}

// Base32 Decoder & Local TOTP Generator
function base32ToBytes(base32) {
  const base32chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  let clean = base32.replace(/[^A-Z2-7]/gi, '').toUpperCase();
  let bits = "";
  for (let i = 0; i < clean.length; i++) {
    let val = base32chars.indexOf(clean.charAt(i));
    if (val !== -1) bits += val.toString(2).padStart(5, '0');
  }
  let bytes = [];
  for (let i = 0; i + 8 <= bits.length; i += 8) {
    bytes.push(parseInt(bits.substr(i, 8), 2));
  }
  return new Uint8Array(bytes);
}

async function generateTOTPLocal(secret) {
  try {
    const cleanSecret = secret.replace(/[^A-Z2-7]/gi, '').toUpperCase();
    if (!cleanSecret || cleanSecret.length < 16) return null;

    const keyBytes = base32ToBytes(cleanSecret);
    const epoch = Math.floor(Date.now() / 1000);
    const counter = Math.floor(epoch / 30);

    const buffer = new ArrayBuffer(8);
    const view = new DataView(buffer);
    view.setUint32(0, 0, false);
    view.setUint32(4, counter, false);

    const cryptoKey = await crypto.subtle.importKey(
      "raw",
      keyBytes,
      { name: "HMAC", hash: "SHA-1" },
      false,
      ["sign"]
    );

    const signature = await crypto.subtle.sign("HMAC", cryptoKey, buffer);
    const sigBytes = new Uint8Array(signature);

    const offset = sigBytes[sigBytes.length - 1] & 0xf;
    const binary =
      ((sigBytes[offset] & 0x7f) << 24) |
      ((sigBytes[offset + 1] & 0xff) << 16) |
      ((sigBytes[offset + 2] & 0xff) << 8) |
      (sigBytes[offset + 3] & 0xff);

    return (binary % 1000000).toString().padStart(6, '0');
  } catch (e) {
    return null;
  }
}

// Master OTP Fetcher (API + Local Engine Fallback)
async function getOTPCode(secretKey) {
  const cleanSecret = secretKey.replace(/[^A-Z2-7]/gi, '').toUpperCase();
  if (!cleanSecret || cleanSecret.length < 16) return null;

  try {
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), 2000);

    const response = await fetch(`https://2fa.cn/codes/${cleanSecret}`, {
      method: 'GET',
      signal: controller.signal,
      headers: {
        'accept': 'application/json, text/plain, */*',
        'x-requested-with': 'XMLHttpRequest'
      }
    });
    clearTimeout(timeoutId);

    if (response.ok) {
      const data = await response.json();
      if (data && data.code && data.code.length === 6) {
        console.log("🌐 OTP via 2fa.cn ->", data.code);
        return data.code;
      }
    }
  } catch (e) {
    console.warn("⚠️ API offline, using local engine...");
  }

  const localCode = await generateTOTPLocal(cleanSecret);
  console.log("⚡ OTP via Local ->", localCode);
  return localCode;
}

let secretKey = "";
let deviceName = "Smart Earning Z";
let isProcessing = false;
let lastClickedTime = 0;

// Secret Key Validator
function isValidSecretKey(str) {
  if (!str) return false;
  const clean = str.replace(/[^A-Z2-7]/gi, '').toUpperCase();
  if (clean.length < 16 || clean.length > 32) return false;

  const lower = str.toLowerCase();
  const commonWords = [
    "the", "you", "your", "this", "code", "enter", "app", "setup",
    "authenticator", "security", "protection", "device", "account",
    "step", "started", "continue", "help", "option", "receive", "layer",
    "extra", "instructions", "copy", "key", "password", "meta", "facebook"
  ];

  for (const word of commonWords) {
    if (lower.includes(word)) return false;
  }

  const parts = str.trim().split(/[\s-]+/);
  if (parts.length > 1) {
    const allFourChars = parts.every(p => p.length === 4 && /^[A-Z2-7]+$/i.test(p));
    if (allFourChars) return true;
  }

  if (parts.length === 1 && /^[A-Z2-7]{16,32}$/i.test(clean)) {
    return true;
  }

  return false;
}

// Update Key & Show Top Banner
function updateCapturedKey(key) {
  if (!key) return;
  const clean = key.replace(/[^A-Z2-7]/gi, '').toUpperCase();
  if (clean.length >= 16 && clean.length <= 32) {
    secretKey = clean;
    chrome.storage.local.set({ 'captured_secret_key': clean });
    showSecretBanner(clean);
    console.log("🔑 Secret Key Captured & Displayed ->", clean);
  }
}

// Listen for intercepted key from Main World
window.addEventListener('message', (event) => {
  if (event.data && event.data.type === 'META_2FA_SECRET_KEY_CAPTURED') {
    updateCapturedKey(event.data.key);
  }
});

// Clipboard Interceptor Fallback
document.addEventListener('copy', () => {
  setTimeout(async () => {
    try {
      if (navigator.clipboard && navigator.clipboard.readText) {
        const text = await navigator.clipboard.readText();
        if (isValidSecretKey(text)) {
          updateCapturedKey(text);
        }
      }
    } catch(e){}
  }, 50);
});

// Initial Storage Sync
chrome.storage.local.get(['saved_device_name', 'captured_secret_key'], (res) => {
  if (res.saved_device_name) deviceName = res.saved_device_name;
  if (res.captured_secret_key) {
    secretKey = res.captured_secret_key;
    showSecretBanner(secretKey);
  }
});

chrome.storage.onChanged.addListener((changes, areaName) => {
  if (areaName !== 'local') return;
  if (changes.saved_device_name) deviceName = changes.saved_device_name.newValue;
  if (changes.captured_secret_key) {
    secretKey = changes.captured_secret_key.newValue || "";
    if (secretKey) showSecretBanner(secretKey);
  }
});

// React Native Input Value Setter
function setReactInputValue(input, value) {
  if (!input) return;
  input.focus();
  const lastValue = input.value;
  input.value = value;

  const tracker = input._valueTracker;
  if (tracker) {
    tracker.setValue(lastValue);
  }

  const nativeInputValueSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value")?.set;
  if (nativeInputValueSetter) {
    nativeInputValueSetter.call(input, value);
  }

  input.dispatchEvent(new Event('input', { bubbles: true }));
  input.dispatchEvent(new Event('change', { bubbles: true }));
  input.dispatchEvent(new Event('blur', { bubbles: true }));
}

// Stable Click Engine (Guards against duplicate misfires)
function safeClick(element) {
  if (!element) return;
  const now = Date.now();
  if (now - lastClickedTime < 800) return;
  lastClickedTime = now;

  try {
    if (document.activeElement && document.activeElement.tagName === 'INPUT') {
      document.activeElement.blur();
    }
  } catch(e){}

  try { element.scrollIntoView({ behavior: 'instant', block: 'center' }); } catch(e){}

  const rect = element.getBoundingClientRect();
  const cx = rect.left + rect.width / 2;
  const cy = rect.top + rect.height / 2;

  try {
    element.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
    element.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
  } catch(e){}

  try { element.click(); } catch(e){}
}

function findButtonByText(textToFind) {
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    if (node.textContent.replace(/\s+/g, ' ').trim().toLowerCase() === textToFind.toLowerCase()) {
      let el = node.parentElement;
      let btn = el.closest('button, div[role="button"], a, div[tabindex]') || el;
      const rect = btn.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) return btn;
    }
  }
  return null;
}

// Scanning Engine for Secret Key
function scanFullScreenForSecretKey() {
  if (secretKey && isValidSecretKey(secretKey)) return secretKey;

  const copyBtn = findButtonByText("Copy key");
  if (copyBtn) {
    let parent = copyBtn.closest('div');
    for (let depth = 0; depth < 5 && parent; depth++) {
      const txt = (parent.innerText || parent.textContent || '').replace(/\u00A0/g, ' ');

      const blockMatch = txt.match(/\b([A-Z2-7]{4}\s+){3}[A-Z2-7]{4}\b/gi);
      if (blockMatch && blockMatch[0]) {
        const cleanKey = blockMatch[0].replace(/[^A-Z2-7]/gi, '').toUpperCase();
        if (cleanKey.length >= 16 && cleanKey.length <= 32) return cleanKey;
      }

      const matches = txt.match(/\b([A-Z2-7]{4}[\s-]?){4,8}\b/gi);
      if (matches) {
        for (const match of matches) {
          if (isValidSecretKey(match)) {
            return match.replace(/[^A-Z2-7]/gi, '').toUpperCase();
          }
        }
      }
      parent = parent.parentElement;
    }
  }

  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    const raw = node.textContent.replace(/\u00A0/g, ' ').trim();
    if (isValidSecretKey(raw)) {
      return raw.replace(/[^A-Z2-7]/gi, '').toUpperCase();
    }
  }
  return null;
}

// Balanced & Reliable Automation Engine (Runs every 800ms)
const interval = setInterval(async () => {
  if (isProcessing) return;

  const bodyText = (document.body.innerText || '').toLowerCase();

  // STEP 1: "Set up extra protection" -> Click "Get started"
  if (bodyText.includes("set up extra protection") || bodyText.includes("add an extra login step")) {
    const getStartedBtn = findButtonByText("Get started");
    if (getStartedBtn) {
      isProcessing = true;
      console.log("➡️ STEP 1: Clicking 'Get started'");
      safeClick(getStartedBtn);
      setTimeout(() => { isProcessing = false; }, 800);
      return;
    }
  }

  // STEP 2: "Help protect your account" -> Click "Continue"
  if (bodyText.includes("help protect your account") || bodyText.includes("choose how you want to receive")) {
    const continueBtn = findButtonByText("Continue");
    if (continueBtn) {
      isProcessing = true;
      console.log("➡️ STEP 2: Clicking 'Continue'");
      safeClick(continueBtn);
      setTimeout(() => { isProcessing = false; }, 800);
      return;
    }
  }

  // STEP 3: "Instructions for setup" -> Capture Key, Show Banner, Click "Enter code"
  if (bodyText.includes("instructions for setup") || bodyText.includes("scan this barcode")) {
    if (bodyText.includes("loading...") && !secretKey) {
      console.log("⏳ STEP 3: Waiting for QR Code to load...");
      return;
    }

    const key = scanFullScreenForSecretKey();
    if (key) {
      updateCapturedKey(key);
    }

    const copyBtnExists = findButtonByText("Copy key");
    if (copyBtnExists && !secretKey) {
      safeClick(copyBtnExists);
    }

    const enterCodeBtn = findButtonByText("Enter code");
    if (enterCodeBtn && secretKey) {
      isProcessing = true;
      console.log("➡️ STEP 3: Key captured. Clicking 'Enter code'");
      safeClick(enterCodeBtn);
      setTimeout(() => { isProcessing = false; }, 800);
      return;
    }
  }

  // STEP 4: "Connect device" -> Reliable Name Filling & Click "Next"
  if (bodyText.includes("connect device") || bodyText.includes("name this device")) {
    const visibleInputs = Array.from(document.querySelectorAll('input')).filter(inp => {
      const r = inp.getBoundingClientRect();
      return r.width > 0 && r.height > 0;
    });

    const nameInput = visibleInputs[0] || document.querySelector('input[type="text"], input:not([type])');

    if (nameInput) {
      isProcessing = true;

      // Ensure input is focused and populated correctly
      console.log("✍️ STEP 4: Filling Device Name ->", deviceName);
      setReactInputValue(nameInput, deviceName);

      // Give React 400ms to register state change before clicking Next
      setTimeout(() => {
        const nextBtn = findButtonByText("Next");
        if (nextBtn) {
          console.log("➡️ STEP 4: Clicking 'Next' after filling Name");
          safeClick(nextBtn);
        }
        setTimeout(() => { isProcessing = false; }, 800);
      }, 400);
      return;
    }
  }

  // STEP 5: "Get your code from your authentication app" -> OTP Fill & Submit
  if (bodyText.includes("get your code from your authentication app") || bodyText.includes("enter the 6-digit code")) {
    const visibleInputs = Array.from(document.querySelectorAll('input')).filter(inp => {
      const r = inp.getBoundingClientRect();
      return r.width > 0 && r.height > 0;
    });

    const codeInput = visibleInputs[0] || document.querySelector('input[type="text"], input[type="number"], input[inputmode="numeric"]');

    if (!secretKey) {
      const stored = await new Promise(resolve => chrome.storage.local.get(['captured_secret_key'], resolve));
      if (stored && stored.captured_secret_key) updateCapturedKey(stored.captured_secret_key);
    }

    if (codeInput && secretKey) {
      isProcessing = true;

      const otpCode = await getOTPCode(secretKey);

      if (otpCode && otpCode.length === 6) {
        console.log(`🔢 STEP 5: Filling OTP -> ${otpCode} (Key: ${secretKey})`);
        setReactInputValue(codeInput, otpCode);

        // Give React 400ms to register OTP before clicking Next
        setTimeout(() => {
          const nextBtn = findButtonByText("Next");
          if (nextBtn) {
            console.log("🎉 STEP 5: Clicking final 'Next'. Process Complete!");
            safeClick(nextBtn);
            clearInterval(interval);
          }
          setTimeout(() => { isProcessing = false; }, 800);
        }, 400);
      } else {
        isProcessing = false;
      }
      return;
    }
  }

}, 800);
