let emailList = [];
let emailIndex = 0;
let savedPassword = "";
let isProcessing = false;
let lastClickedTime = 0;

function syncStorage() {
  chrome.storage.local.get(['email_list', 'email_index', 'saved_pass'], (res) => {
    if (res.email_list) emailList = res.email_list;
    if (res.email_index !== undefined) emailIndex = parseInt(res.email_index);
    if (res.saved_pass) savedPassword = res.saved_pass;
  });
}

syncStorage();

chrome.storage.onChanged.addListener((changes, areaName) => {
  if (areaName !== 'local') return;
  if (changes.email_list) emailList = changes.email_list.newValue || [];
  if (changes.email_index !== undefined) emailIndex = parseInt(changes.email_index.newValue) || 0;
  if (changes.saved_pass) savedPassword = changes.saved_pass.newValue || "";
  isProcessing = false;
});

// React Safe State Input Setter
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

// Multi-event Pointer/Touch/Mouse Safe Click
function safeClick(element) {
  if (!element) return false;
  const now = Date.now();
  if (now - lastClickedTime < 700) return false;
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
  const opts = { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy };

  try {
    if (typeof TouchEvent !== 'undefined') {
      const touch = new Touch({ identifier: Date.now(), target: element, clientX: cx, clientY: cy });
      element.dispatchEvent(new TouchEvent('touchstart', { ...opts, touches: [touch], targetTouches: [touch], changedTouches: [touch] }));
      element.dispatchEvent(new TouchEvent('touchend', { ...opts, touches: [], targetTouches: [], changedTouches: [touch] }));
    }
  } catch(e){}

  try {
    if (typeof PointerEvent !== 'undefined') {
      element.dispatchEvent(new PointerEvent('pointerdown', opts));
      element.dispatchEvent(new PointerEvent('pointerup', opts));
    }
    element.dispatchEvent(new MouseEvent('mousedown', opts));
    element.dispatchEvent(new MouseEvent('mouseup', opts));
    element.dispatchEvent(new MouseEvent('click', opts));
  } catch(e){}

  try { element.click(); } catch(e){}
  return true;
}

// Text-based element search
function findClickableByText(textToFind) {
  const targetText = textToFind.toLowerCase().trim();
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;

  while ((node = walker.nextNode())) {
    const txt = node.textContent.replace(/\s+/g, ' ').trim().toLowerCase();
    if (txt === targetText || (targetText.length > 5 && txt.includes(targetText))) {
      let el = node.parentElement;
      let clickable = el.closest('button, div[role="button"], a, div[tabindex], span[role="button"]') || el;
      const rect = clickable.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) {
        return clickable;
      }
    }
  }
  return null;
}

// Main Automation Loop
const interval = setInterval(() => {
  if (isProcessing) return;

  const bodyText = (document.body.innerText || '').toLowerCase();

  // STEP 1: Email Screen ("Mobile number or email")
  if (bodyText.includes("mobile number or email") || bodyText.includes("log in or create an account")) {
    const inputs = document.querySelectorAll('input');
    let targetInput = null;
    for (let input of inputs) {
      if (input.type === 'text' || input.type === 'tel' || input.type === 'email' || !input.type) {
        targetInput = input;
        break;
      }
    }

    if (targetInput && emailList.length > 0 && emailIndex < emailList.length) {
      const currentEmail = emailList[emailIndex];
      if (targetInput.value !== currentEmail) {
        isProcessing = true;
        console.log(`📧 Step 1: Filling Email (${emailIndex + 1}/${emailList.length}):`, currentEmail);
        setReactInputValue(targetInput, currentEmail);

        setTimeout(() => {
          const continueBtn = findClickableByText("Continue");
          if (continueBtn) {
            console.log("✅ Step 1: Clicking 'Continue'...");
            safeClick(continueBtn);
          }
          setTimeout(() => { isProcessing = false; }, 1000);
        }, 400);
        return;
      } else {
        const continueBtn = findClickableByText("Continue");
        if (continueBtn) {
          isProcessing = true;
          console.log("✅ Step 1: Retrying click 'Continue'...");
          safeClick(continueBtn);
          setTimeout(() => { isProcessing = false; }, 1000);
          return;
        }
      }
    }
  }

  // STEP 2: Code Screen ("Enter your code to sign up") -> Click "Use password instead"
  if (bodyText.includes("enter your code to sign up") || bodyText.includes("use password instead")) {
    const usePasswordBtn = findClickableByText("Use password instead");
    if (usePasswordBtn) {
      isProcessing = true;
      console.log("✅ Step 2: Clicking 'Use password instead'...");
      safeClick(usePasswordBtn);
      setTimeout(() => { isProcessing = false; }, 1000);
      return;
    }
  }

  // STEP 3: Password Screen ("Enter your password") -> Fill Password -> Click "Next"
  if (bodyText.includes("enter your password") || bodyText.includes("to log in, enter the password")) {
    const passInput = document.querySelector('input[type="password"]') || document.querySelector('input');
    if (passInput) {
      isProcessing = true;
      if (passInput.value !== savedPassword) {
        console.log("🔑 Step 3: Filling Password...");
        setReactInputValue(passInput, savedPassword);
      }

      setTimeout(() => {
        const nextBtn = findClickableByText("Next");
        if (nextBtn) {
          console.log("✅ Step 3: Clicking 'Next' after Password...");
          safeClick(nextBtn);
        }
        setTimeout(() => { isProcessing = false; }, 1000);
      }, 400);
      return;
    }
  }

}, 800);
