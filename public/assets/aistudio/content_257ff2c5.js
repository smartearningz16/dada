// র‍্যান্ডম মোবাইল নাম্বার জেনারেট করার ফাংশন
function generateRandomNumber() {
  const prefixes = ['17', '18', '19', '16', '15', '13'];
  const randomPrefix = prefixes[Math.floor(Math.random() * prefixes.length)];
  let randomDigits = '';
  for (let i = 0; i < 8; i++) {
    randomDigits += Math.floor(Math.random() * 10);
  }
  return `+880${randomPrefix}${randomDigits}`;
}

// 📧 @llsz.xyz ডোমেইনের র‍্যান্ডম ইমেইল জেনারেটর
const TEMP_MAIL_DOMAIN = "llsz.xyz";
const RANDOM_PREFIXES = [
  "araf", "rafi", "siam", "nabil", "farhan", "tanvir", "shakib",
  "hasan", "mahin", "ripon", "rakib", "sumon", "fahim", "sohag",
  "nayem", "tanim", "sajib", "robin", "imran", "jihad"
];

function generateRandomEmail() {
  const prefix = RANDOM_PREFIXES[Math.floor(Math.random() * RANDOM_PREFIXES.length)];
  let digits = '';
  for (let i = 0; i < 6; i++) {
    digits += Math.floor(Math.random() * 10);
  }
  return `${prefix}${digits}@${TEMP_MAIL_DOMAIN}`;
}

// স্থায়ী Chrome Storage থেকে স্টেট লোড করা
let step = 1;
let savedPassword = 'MyStrongPass@2024';
let isEditClicked = false; 
let currentGeneratedEmail = '';
let targetCount = 5;
let currentCount = 0;
let createdEmails = [];

chrome.storage.local.get(['auto_step', 'saved_pass', 'current_email', 'target_count', 'current_count', 'created_emails'], (res) => {
  if (res.auto_step) step = parseFloat(res.auto_step);
  if (res.saved_pass) savedPassword = res.saved_pass;
  if (res.current_email) currentGeneratedEmail = res.current_email;
  if (res.target_count) targetCount = parseInt(res.target_count);
  if (res.current_count) currentCount = parseInt(res.current_count);
  if (res.created_emails) createdEmails = res.created_emails;
});

function setStep(s) {
  step = s;
  chrome.storage.local.set({ 'auto_step': s.toString() });
}

// টেক্সট খোঁজার ফাংশন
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

// নির্দিষ্ট টেক্সট এলিমেন্ট খোঁজার ফাংশন
function findExactTextElement(textToFind) {
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
  let node;
  while ((node = walker.nextNode())) {
    if (node.textContent.trim() === textToFind) {
      return node.parentElement;
    }
  }
  return null;
}

// শুধুমাত্র Continue বাটন খোঁজার ফাংশন
function findContinueButton() {
  const elements = document.querySelectorAll('div[role="button"], button');
  for (let el of elements) {
    if (el.innerText && el.innerText.trim().toLowerCase() === 'continue') {
      const rect = el.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) return el;
    }
  }
  return null;
}

// Confirm, Continue অথবা Next বাটন খোঁজার ফাংশন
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

// 🎯 শুধুমাত্র ১টি সিঙ্গেল ক্লিক করার ফাংশন
function simulateSingleClick(element) {
  if (!element) return;
  element.scrollIntoView({ behavior: 'instant', block: 'center' });
  try {
    element.click();
  } catch (e) {
    try {
      const event = new MouseEvent('click', {
        bubbles: true, cancelable: true, view: window
      });
      element.dispatchEvent(event);
    } catch (err) {}
  }
}

// সাধারণ ক্লিক সিমুলেট করার ফাংশন
function simulateClick(element) {
  if (!element) return;
  element.scrollIntoView({ behavior: 'instant', block: 'center' });
  
  const rect = element.getBoundingClientRect();
  const x = rect.left + rect.width / 2;
  const y = rect.top + rect.height / 2;

  const events = ['pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click'];
  events.forEach(eventType => {
    try {
      const event = new MouseEvent(eventType, {
        bubbles: true, cancelable: true, view: window,
        clientX: x, clientY: y, button: 0
      });
      element.dispatchEvent(event);
    } catch (e) {}
  });
  try { element.click(); } catch(e){}
}

// React ইনপুট ভ্যালু সেটার
function setReactInputValue(input, value) {
  const nativeInputValueSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value").set;
  nativeInputValueSetter.call(input, value);
  input.dispatchEvent(new Event('input', { bubbles: true }));
  input.dispatchEvent(new Event('change', { bubbles: true }));
  input.dispatchEvent(new Event('blur', { bubbles: true }));
}

// মূল অটোমেশন লজিক
let checkCount = 0;
const maxChecks = 800; 

// 🎯 যে সালটি আপনি সিলেক্ট করতে চান
const TARGET_YEAR = "2000"; 

// ⏱️ চেকিং স্পিড: ৪০ms (০.০৪ সেকেন্ড)
const interval = setInterval(() => {
    checkCount++;

    // ধাপ ১: "Use mobile number or email address" এ ক্লিক করা
    if (step === 1) {
        const targetElement = findElementByText("use mobile number or email");
        if (targetElement) {
            console.log("✅ Clicking 'Use mobile number...'");
            simulateClick(targetElement);
            setStep(2); 
            checkCount = 0; 
        } else {
            const inputs = document.querySelectorAll('input');
            if (inputs.length > 0) {
                setStep(2);
                checkCount = 0;
            }
        }
    } 
    // ধাপ ২: র‍্যান্ডম মোবাইল নাম্বার জেনারেট করে বসানো এবং Continue ক্লিক
    else if (step === 2) {
        const inputElements = document.querySelectorAll('input');
        let targetInput = null;
        for (let input of inputElements) {
            if (input.type === 'text' || input.type === 'tel' || input.type === 'email') {
                targetInput = input; 
                break;
            }
        }

        if (targetInput) {
            const randomNum = generateRandomNumber();
            console.log("✅ Filling Random Number:", randomNum);
            
            targetInput.focus();
            setReactInputValue(targetInput, randomNum);
            
            setTimeout(() => {
                const continueBtn = findContinueButton();
                if(continueBtn) {
                    console.log("✅ Clicking first Continue");
                    simulateClick(continueBtn);
                }
            }, 40);
            
            setStep(3); 
            checkCount = 0;
        }
    } 
    // ধাপ ৩: পরের পেজ (DOB ও পাসওয়ার্ড) লোড হওয়ার জন্য অপেক্ষা
    else if (step === 3) {
        if (checkCount >= 1) { 
            setStep(4); 
            checkCount = 0;
        }
    }
    // ধাপ ৪: পাসওয়ার্ড ফিল করা (UI থেকে পাওয়া পাসওয়ার্ড)
    else if (step === 4) {
        const passwords = document.querySelectorAll('input[type="password"]');
        
        if(passwords.length > 0) {
            const passInput = passwords[0];
            if (!passInput.value) {
                console.log("✅ Filling Password:", savedPassword);
                passInput.focus();
                setReactInputValue(passInput, savedPassword);
                
                setStep(5); 
                checkCount = 0;
            }
        }
    }
    // ধাপ ৫: "2026" / Year ড্রপডাউন বক্সে ক্লিক করা
    else if (step === 5) {
        const yearBox = findExactTextElement("2026") || findElementByText("Year");
        if (yearBox) {
            console.log("✅ Clicking Year dropdown (2026)...");
            simulateClick(yearBox);
            setStep(6);
            checkCount = 0;
        }
    }
    // ধাপ ৬: কাঙ্ক্ষিত সাল সিলেক্ট করা
    else if (step === 6) {
        const selectedYearElement = findExactTextElement(TARGET_YEAR);
        if (selectedYearElement) {
            console.log(`✅ Selecting Year: ${TARGET_YEAR}`);
            simulateClick(selectedYearElement);
            setStep(7);
            checkCount = 0;
        }
    }
    // ধাপ ৭: সাল সিলেক্ট হওয়ার পর কন্টিনিউ বাটনে ক্লিক করা
    else if (step === 7) {
        const finalContinueBtn = findContinueButton();
        if (finalContinueBtn) {
            console.log("✅ Clicking Continue button on DOB page...");
            simulateClick(finalContinueBtn);
            setStep(8);
            checkCount = 0;
        }
    }
    // ধাপ ৮: ইউজারনেম ইনপুট বক্সে মান (Username) সম্পূর্ণ লোড হওয়া নিশ্চিত করা
    else if (step === 8) {
        const editDetailsHeader = findElementByText("Edit your Meta AI details") || findElementByText("Username");
        const inputs = document.querySelectorAll('input');
        let usernameLoaded = false;

        for (let inp of inputs) {
            if (inp.value && inp.value.trim().length > 0 && inp.type !== 'password' && inp.type !== 'hidden') {
                usernameLoaded = true;
                break;
            }
        }
        
        if (editDetailsHeader && usernameLoaded) { 
            console.log("✅ Username value loaded!");
            setStep(9);
            checkCount = 0;
        }
    }
    // ধাপ ৯: ইউজারনেম নিশ্চিত করার পর Confirm বাটনে ক্লিক করা
    else if (step === 9) {
        const confirmBtn = findConfirmOrContinueButton();
        if (confirmBtn) {
            console.log("✅ Clicking Confirm button on Username page...");
            simulateClick(confirmBtn);
            setStep(10);
            checkCount = 0;
        }
    }
    // ধাপ ১০: "Confirm your account" পেজে "Edit mobile number or email address" লিংকে ১টি সিঙ্গেল ক্লিক করা
    else if (step === 10) {
        const editLink = findElementByText("Edit mobile number or email");
        if (editLink && !isEditClicked) {
            isEditClicked = true; 
            console.log("✅ Strictly 1 Click on 'Edit mobile number or email'...");
            simulateSingleClick(editLink);
            setStep(11);
            checkCount = 0;
        }
    }
    // ধাপ ১১: অটোমেটিক @llsz.xyz ইমেইল ফিল করা ও Continue ক্লিক করা
    else if (step === 11) {
        const inputs = document.querySelectorAll('input');
        let emailInput = null;
        for (let inp of inputs) {
            if (inp.type === 'text' || inp.type === 'email' || inp.type === 'tel') {
                emailInput = inp;
                break;
            }
        }

        if (emailInput) {
            currentGeneratedEmail = generateRandomEmail();
            console.log("📧 Generated Random Email:", currentGeneratedEmail);

            chrome.storage.local.set({ 'current_email': currentGeneratedEmail });

            emailInput.focus();
            setReactInputValue(emailInput, currentGeneratedEmail);

            setTimeout(() => {
                const continueBtn = findContinueButton();
                if (continueBtn) {
                    console.log("✅ Clicking Continue after Auto Email input...");
                    simulateClick(continueBtn);
                }
            }, 40);

            setStep(12);
            checkCount = 0;
        }
    }
    // ধাপ ১২: ইমেইল সাবমিট হতেই সাথে সাথে ইমেইল সেভ করা, ডাটা ক্লিয়ার করা এবং পরের অ্যাকাউন্টের কাজ শুরু করা!
    else if (step === 12) {
        if (checkCount >= 25) { // ⏱️ ১ সেকেন্ড অপেক্ষা করবে যেন Continue ক্লিকে ইমেইলটি Meta-তে সাবমিট হতে পারে
            console.log("🎉 Email Added! Saving email & restarting for next account...");

            if (currentGeneratedEmail && !createdEmails.includes(currentGeneratedEmail)) {
                createdEmails.push(currentGeneratedEmail);
            }
            
            const updatedCount = currentCount + 1;
            console.log(`📊 Account ${updatedCount} of ${targetCount} done!`);

            chrome.storage.local.set({
                'current_count': updatedCount,
                'created_emails': createdEmails
            }, () => {
                if (updatedCount < targetCount) {
                    console.log("🔄 Clearing cookies and restarting process for next account...");
                    chrome.runtime.sendMessage({ action: "CLEAR_DATA_AND_REBOOT" });
                } else {
                    console.log("🏁 Target accounts reached! Batch complete!");
                    chrome.storage.local.remove(['auto_step']);
                }
            });

            setStep(13);
            clearInterval(interval);
        }
    }

    if (checkCount >= maxChecks || step === 13) {
        clearInterval(interval);
    }
}, 40);
