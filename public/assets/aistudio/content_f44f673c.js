function generateRandomBDNumber() {
  const prefixes = ['17', '18', '19', '16', '15', '13'];
  const randomPrefix = prefixes[Math.floor(Math.random() * prefixes.length)];
  let randomDigits = '';
  for (let i = 0; i < 8; i++) {
    randomDigits += Math.floor(Math.random() * 10);
  }
  return `${randomPrefix}${randomDigits}`;
}

let step = 1;
let savedPassword = 'MyStrongPass@2024';
let emailList = [];
let emailIndex = 0;
let current2FAPhone = '';
let isProcessing = false;
let checkCount = 0;
const maxChecks = 5000;

function syncStateFromStorage(res) {
  if (!res) return;
  if (res.auto_step !== undefined) step = parseFloat(res.auto_step);
  if (res.saved_pass !== undefined) savedPassword = res.saved_pass;
  if (res.email_list !== undefined) emailList = res.email_list;
  if (res.email_index !== undefined) emailIndex = parseInt(res.email_index);
  if (res.current_2fa_phone !== undefined) current2FAPhone = res.current_2fa_phone;
}

chrome.storage.local.get(['auto_step', 'saved_pass', 'email_list', 'email_index', 'current_2fa_phone'], (res) => {
  syncStateFromStorage(res);
});

chrome.storage.onChanged.addListener((changes, areaName) => {
  if (areaName !== 'local') return;
  if (changes.auto_step) step = parseFloat(changes.auto_step.newValue);
  if (changes.saved_pass) savedPassword = changes.saved_pass.newValue;
  if (changes.email_list) emailList = changes.email_list.newValue || [];
  if (changes.email_index !== undefined) emailIndex = parseInt(changes.email_index.newValue) || 0;
  if (changes.current_2fa_phone !== undefined) current2FAPhone = changes.current_2fa_phone.newValue || '';
  isProcessing = false;
  checkCount = 0;
});

function setStep(s) {
  step = s;
  chrome.storage.local.set({ 'auto_step': s.toString() });
}

function findElementByText(textToFind) {
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    if (node.textContent.replace(/\s+/g, ' ').trim().toLowerCase().includes(textToFind.toLowerCase())) {
      return node.parentElement;
    }
  }
  return null;
}

function findClickableByText(textToFind) {
  const target = findElementByText(textToFind);
  if (!target) return null;
  const clickable = target.closest('button, div[role="button"], a, div[tabindex], label');
  if (clickable) {
    const rect = clickable.getBoundingClientRect();
    if (rect.width > 0 && rect.height > 0) return clickable;
  }
  const rect = target.getBoundingClientRect();
  if (rect.width > 0 && rect.height > 0) return target;
  return null;
}

function findEnterPasswordButton() {
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    const text = node.textContent.replace(/\s+/g, ' ').trim().toLowerCase();
    if (text === 'enter password instead' || text.includes('enter password instead') || text.includes('enter password')) {
      let cur = node.parentElement;
      let best = cur;
      while (cur && cur !== document.body) {
        const rect = cur.getBoundingClientRect();
        if (rect.width > 120 && rect.height >= 36 && rect.height <= 90) {
          best = cur;
          break;
        }
        if (cur.matches && cur.matches('button, [role="button"], a, [tabindex]')) {
          const r = cur.getBoundingClientRect();
          if (r.width > 0 && r.height > 0) return cur;
        }
        cur = cur.parentElement;
      }
      const r = best.getBoundingClientRect();
      if (r.width > 0 && r.height > 0) return best;
    }
  }

  const allElements = document.querySelectorAll('button, div[role="button"], a, div[tabindex], span, div');
  for (let el of allElements) {
    const text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
    if (text === 'enter password instead' || text.includes('enter password instead')) {
      const btn = el.closest('button, div[role="button"], a, div[tabindex]') || el;
      const rect = btn.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) return btn;
    }
  }
  return null;
}

function findGetStartedButton() {
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    if (node.textContent.trim().toLowerCase().includes("get started")) {
      let el = node.parentElement;
      let btn = el.closest('button, div[role="button"], a, div[tabindex]') || el;
      const rect = btn.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) return btn;
    }
  }
  return null;
}

function findNextButton() {
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    if (node.textContent.trim().toLowerCase() === "next") {
      let el = node.parentElement;
      let btn = el.closest('button, div[role="button"], a, div[tabindex]') || el;
      const rect = btn.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) return btn;
    }
  }
  const elements = document.querySelectorAll('button, div[role="button"]');
  for (let el of elements) {
    if (el.innerText && el.innerText.trim().toLowerCase() === 'next') {
      const rect = el.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) return el;
    }
  }
  return null;
}

function findSMSOptionElement() {
  const radios = document.querySelectorAll('div[role="radio"]');
  if (radios.length >= 2) {
    return radios[1];
  }
  
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    const text = node.textContent.trim().toLowerCase();
    if (text.includes("sms or whatsapp") || text.includes("telephone number")) {
      let el = node.parentElement;
      return el.closest('div[role="radio"], div[tabindex], label') || el;
    }
  }
  return null;
}

function isSMSOptionSelected() {
  const radios = document.querySelectorAll('div[role="radio"]');
  if (radios.length >= 2) {
    return radios[1].getAttribute('aria-checked') === 'true';
  }

  const smsEl = findSMSOptionElement();
  if (smsEl) {
    if (smsEl.getAttribute('aria-checked') === 'true') return true;
    const radioChild = smsEl.querySelector('[aria-checked="true"]');
    if (radioChild) return true;
  }
  return false;
}

function findContinueButton() {
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    if (node.textContent.trim().toLowerCase() === 'continue') {
      let el = node.parentElement;
      let btn = el.closest('button, div[role="button"], a, div[tabindex]') || el;
      const rect = btn.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) return btn;
    }
  }
  return null;
}

function findConfirmOrContinueButton() {
  const elements = document.querySelectorAll('div[role="button"], button');
  for (let el of elements) {
    if (el.innerText) {
      const text = el.innerText.trim().toLowerCase();
      if (text === 'confirm' || text === 'continue' || text === 'next') {
        const rect = el.getBoundingClientRect();
        if (rect.width > 0 && rect.height > 0) return el;
      }
    }
  }
  return null;
}

function findTopEmailItem() {
  const emailRegex = /[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}/;
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    const txt = node.textContent.trim();
    if (emailRegex.test(txt)) {
      let cur = node.parentElement;
      let best = cur;
      while (cur && cur !== document.body) {
        if (cur.matches && cur.matches('button, div[role="button"], a, div[tabindex]')) {
          const rect = cur.getBoundingClientRect();
          if (rect.width > 0 && rect.height > 0) return cur;
        }
        const rect = cur.getBoundingClientRect();
        if (rect.width > 120 && rect.height >= 36 && rect.height <= 150) {
          best = cur;
        }
        cur = cur.parentElement;
      }
      const r = best.getBoundingClientRect();
      if (r.width > 0 && r.height > 0) return best;
      return node.parentElement;
    }
  }

  const allNodes = document.querySelectorAll('div, span, a, button');
  for (let el of allNodes) {
    const txt = (el.textContent || '').trim();
    if (txt.length <= 80 && emailRegex.test(txt)) {
      const btn = el.closest('button, div[role="button"], a, div[tabindex]') || el;
      const rect = btn.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) return btn;
    }
  }
  return null;
}

function findDeleteConfirmButton() {
  const elements = document.querySelectorAll('button, div[role="button"], a');
  for (let el of elements) {
    if (el.innerText && el.innerText.trim().toLowerCase() === 'delete') {
      const rect = el.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) return el;
    }
  }
  return findClickableByText("delete");
}

function finishAccountAndMoveNext() {
  const nextIndex = emailIndex + 1;
  isProcessing = true;
  setStep(99);
  chrome.storage.local.set({ 'email_index': nextIndex, 'current_2fa_phone': '', 'auto_step': '1' }, () => {
    setTimeout(() => {
      if (nextIndex < emailList.length) {
        console.log(`🔄 Moving to next email (${nextIndex + 1}/${emailList.length}). Clearing cookies...`);
        chrome.runtime.sendMessage({ action: "CLEAR_DATA_AND_NEXT_ACCOUNT" });
      } else {
        console.log("🏁 All emails processed!");
        chrome.storage.local.remove(['auto_step']);
      }
    }, 1500);
  });
}

function normalClick(element) {
  if (!element) return;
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
    if (typeof PointerEvent !== 'undefined') {
      element.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
    }
    element.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
    if (typeof PointerEvent !== 'undefined') {
      element.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
    }
    element.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
  } catch(e){}
  try { element.click(); } catch(e){}
}

function setReactInputValue(input, value) {
  input.focus();
  const nativeInputValueSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value")?.set;
  if (nativeInputValueSetter) {
    nativeInputValueSetter.call(input, value);
  } else {
    input.value = value;
  }
  input.dispatchEvent(new Event('input', { bubbles: true }));
  input.dispatchEvent(new Event('change', { bubbles: true }));
  input.dispatchEvent(new Event('blur', { bubbles: true }));
}

const interval = setInterval(() => {
    checkCount++;
    if (isProcessing || step === 99) return;
    if (checkCount >= maxChecks) {
        checkCount = 0;
    }

    if (step === 1) {
        const targetElement = findElementByText("use mobile number or email");
        if (targetElement) {
            isProcessing = true;
            console.log("✅ Clicking 'Use mobile number or email...'");
            normalClick(targetElement);
            setTimeout(() => {
                setStep(2);
                isProcessing = false;
                checkCount = 0;
            }, 500);
        } else {
            const inputs = document.querySelectorAll('input');
            if (inputs.length > 0) {
                setStep(2);
                checkCount = 0;
            }
        }
    } 
    else if (step === 2) {
        const inputElements = document.querySelectorAll('input');
        let targetInput = null;
        for (let input of inputElements) {
            if (input.type === 'text' || input.type === 'tel' || input.type === 'email') {
                targetInput = input; 
                break;
            }
        }

        if (targetInput && emailList.length > 0 && emailIndex < emailList.length) {
            isProcessing = true;
            const currentEmail = emailList[emailIndex];
            console.log(`📧 [${emailIndex + 1}/${emailList.length}] Filling Email:`, currentEmail);
            
            setReactInputValue(targetInput, currentEmail);
            
            setTimeout(() => {
                const continueBtn = findContinueButton();
                if (continueBtn) {
                    console.log("✅ Clicking Continue after Email input");
                    normalClick(continueBtn);
                }
                setTimeout(() => {
                    setStep(3); 
                    isProcessing = false;
                    checkCount = 0;
                }, 500);
            }, 400);
        }
    } 
    else if (step === 3) {
        const passwordInput = document.querySelector('input[type="password"]');
        if (passwordInput) {
            console.log("✅ Password input detected!");
            setStep(4);
            checkCount = 0;
        } else {
            const passwordInsteadBtn = findEnterPasswordButton();
            if (passwordInsteadBtn) {
                isProcessing = true;
                console.log("✅ Clicking 'Enter password instead'...");
                const activeInp = document.querySelector('input[type="text"], input[type="tel"], input[type="number"]');
                if (activeInp) {
                    try { activeInp.blur(); } catch(e){}
                }
                normalClick(passwordInsteadBtn);
                setTimeout(() => {
                    const rect = passwordInsteadBtn.getBoundingClientRect();
                    const hitEl = document.elementFromPoint(rect.left + rect.width / 2, rect.top + rect.height / 2);
                    if (hitEl && hitEl !== passwordInsteadBtn) {
                        normalClick(hitEl);
                    }
                    isProcessing = false;
                }, 650);
            }
        }
    }
    else if (step === 4) {
        const passwords = document.querySelectorAll('input[type="password"]');
        if (passwords.length > 0) {
            const passInput = passwords[0];
            if (!passInput.value) {
                isProcessing = true;
                console.log("✅ Filling Password:", savedPassword);
                setReactInputValue(passInput, savedPassword);
                
                setTimeout(() => {
                    const continueBtn = findContinueButton() || findConfirmOrContinueButton();
                    if (continueBtn) {
                        console.log("✅ Clicking Continue after Password input");
                        normalClick(continueBtn);
                    }
                    setTimeout(() => {
                        setStep(5);
                        isProcessing = false;
                        checkCount = 0;
                    }, 500);
                }, 400);
            }
        }
    }
    else if (step === 5) {
        isProcessing = true;
        console.log("⏳ Waiting 2.0 seconds for session authorization...");
        setTimeout(() => {
            console.log("🚀 Navigating to 2FA link now...");
            setStep(6);
            chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
            isProcessing = false;
        }, 2000);
    }
    else if (step === 6) {
        const screenText = (document.body.innerText || '').toLowerCase();
        if (screenText.includes("sms or whatsapp") || screenText.includes("choose how you want")) {
            console.log("✅ Verified: Moved to 2FA Choice screen!");
            setStep(7);
            checkCount = 0;
        } else {
            const getStartedBtn = findGetStartedButton();
            if (getStartedBtn) {
                isProcessing = true;
                console.log("⏳ Clicking 'Get started'...");
                normalClick(getStartedBtn);
                setTimeout(() => {
                    isProcessing = false;
                }, 650);
            }
        }
    }
    else if (step === 7) {
        const screenText = (document.body.innerText || '').toLowerCase();
        if (screenText.includes("add phone number") || document.querySelector('input[type="tel"], input[name="phone_number"]')) {
            console.log("✅ Screen Verified: Moved to Add Phone Number screen!");
            setStep(8);
            checkCount = 0;
            return;
        }

        if (isSMSOptionSelected()) {
            console.log("✅ SMS or WhatsApp is CONFIRMED SELECTED! Clicking Continue...");
            isProcessing = true;
            const continueBtn = findContinueButton() || findConfirmOrContinueButton();
            if (continueBtn) {
                normalClick(continueBtn);
                setTimeout(() => {
                    isProcessing = false;
                }, 800);
            } else {
                isProcessing = false;
            }
        } else {
            isProcessing = true;
            console.log("⏳ Selecting SMS option...");
            const smsInfoEl = findSMSOptionElement();
            if (smsInfoEl) {
                normalClick(smsInfoEl);
            }
            const radios = document.querySelectorAll('div[role="radio"]');
            if (radios.length >= 2) {
                normalClick(radios[1]);
            }
            setTimeout(() => {
                isProcessing = false;
            }, 800);
        }
    }
    else if (step === 8) {
        const phoneInput = document.querySelector('input[type="tel"], input[type="text"], input[name="phone_number"], input[autocomplete="tel"]');
        if (phoneInput) {
            isProcessing = true;
            
            if (!phoneInput.value || phoneInput.value.trim().length < 5) {
                const randomBDNum = generateRandomBDNumber();
                current2FAPhone = randomBDNum;
                chrome.storage.local.set({ 'current_2fa_phone': current2FAPhone });
                console.log("✅ Filling Valid 10-Digit BD Phone Number:", randomBDNum);
                setReactInputValue(phoneInput, randomBDNum);
            }

            setTimeout(() => {
                const nextBtn = findNextButton() || findConfirmOrContinueButton();
                if (nextBtn) {
                    console.log("✅ Next button found! Clicking Next...");
                    normalClick(nextBtn);

                    setTimeout(() => {
                        console.log("🚀 Navigating to Contact Points...");
                        setStep(9);
                        chrome.runtime.sendMessage({ action: "NAVIGATE_CONTACT_POINTS" });
                        isProcessing = false;
                        checkCount = 0;
                    }, 1500);
                } else {
                    isProcessing = false;
                }
            }, 750);
        }
    }
    else if (step === 9) {
        if (window.location.href.includes("contact_points") || (document.body.innerText || '').toLowerCase().includes("contact info")) {
            const addContactBtn = findClickableByText("add new contact info");
            if (addContactBtn) {
                isProcessing = true;
                console.log("✅ Clicking 'Add new contact info'...");
                normalClick(addContactBtn);
                setTimeout(() => {
                    setStep(10);
                    isProcessing = false;
                    checkCount = 0;
                }, 550);
            }
        }
    }
    else if (step === 10) {
        const addMobileBtn = findClickableByText("add mobile number");
        if (addMobileBtn) {
            isProcessing = true;
            console.log("✅ Clicking 'Add mobile number'...");
            normalClick(addMobileBtn);
            setTimeout(() => {
                setStep(11);
                isProcessing = false;
                checkCount = 0;
            }, 650);
        }
    }
    else if (step === 11) {
        const phoneInput = document.querySelector('input[type="tel"], input[type="text"], input[name="phone_number"], input[autocomplete="tel"]');
        if (phoneInput) {
            isProcessing = true;
            const numToUse = current2FAPhone || generateRandomBDNumber();
            if (!phoneInput.value || phoneInput.value.trim() !== numToUse) {
                console.log("✅ Filling same 2FA phone number:", numToUse);
                setReactInputValue(phoneInput, numToUse);
            }

            setTimeout(() => {
                const nextBtn = findNextButton() || findConfirmOrContinueButton();
                if (nextBtn) {
                    console.log("✅ Clicking Next on Add mobile number...");
                    normalClick(nextBtn);
                    setTimeout(() => {
                        console.log("🚀 Navigating back to Contact Points...");
                        setStep(12);
                        chrome.runtime.sendMessage({ action: "NAVIGATE_CONTACT_POINTS" });
                        isProcessing = false;
                        checkCount = 0;
                    }, 1500);
                } else {
                    isProcessing = false;
                }
            }, 650);
        }
    }
    else if (step === 12) {
        if (window.location.href.includes("contact_points") || (document.body.innerText || '').toLowerCase().includes("contact info")) {
            const emailItem = findTopEmailItem();
            if (emailItem) {
                isProcessing = true;
                console.log("✅ Clicking top email item...");
                normalClick(emailItem);
                setTimeout(() => {
                    const rect = emailItem.getBoundingClientRect();
                    const hitEl = document.elementFromPoint(rect.left + rect.width / 2, rect.top + rect.height / 2);
                    if (hitEl && hitEl !== emailItem) {
                        normalClick(hitEl);
                    }
                    setTimeout(() => {
                        const bodyTxt = (document.body.innerText || '').toLowerCase();
                        if (!bodyTxt.includes("delete email address") && bodyTxt.includes("@")) {
                            const retryItem = findTopEmailItem();
                            if (retryItem) {
                                normalClick(retryItem);
                            }
                        }
                        setStep(13);
                        isProcessing = false;
                        checkCount = 0;
                    }, 350);
                }, 550);
            }
        }
    }
    else if (step === 13) {
        const deleteEmailBtn = findClickableByText("delete email address");
        if (deleteEmailBtn) {
            isProcessing = true;
            console.log("✅ Clicking 'Delete email address'...");
            normalClick(deleteEmailBtn);
            setTimeout(() => {
                setStep(14);
                isProcessing = false;
                checkCount = 0;
            }, 650);
        } else if (checkCount % 12 === 0 && (document.body.innerText || '').toLowerCase().includes("contact info")) {
            const retryItem = findTopEmailItem();
            if (retryItem) {
                normalClick(retryItem);
            }
        }
    }
    else if (step === 14) {
        const confirmDeleteBtn = findDeleteConfirmButton();
        if (confirmDeleteBtn) {
            isProcessing = true;
            console.log("✅ Clicking 'Delete' confirmation...");
            normalClick(confirmDeleteBtn);
            setTimeout(() => {
                setStep(15);
                isProcessing = false;
                checkCount = 0;
            }, 800);
        }
    }
    else if (step === 15) {
        const passInput = document.querySelector('input[type="password"]');
        if (passInput) {
            isProcessing = true;
            if (!passInput.value) {
                console.log("✅ Filling password for email deletion...");
                setReactInputValue(passInput, savedPassword);
            }

            setTimeout(() => {
                const continueBtn = findContinueButton() || findConfirmOrContinueButton();
                if (continueBtn) {
                    console.log("✅ Clicking Continue after password...");
                    normalClick(continueBtn);
                }
                finishAccountAndMoveNext();
            }, 650);
        } else if ((document.body.innerText || '').toLowerCase().includes("contact info") && !(document.body.innerText || '').includes("@")) {
            isProcessing = true;
            finishAccountAndMoveNext();
        }
    }
}, 400);
