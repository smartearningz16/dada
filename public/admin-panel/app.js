(function () {
  "use strict";

  const firebaseConfig = {
    apiKey: "AIzaSyA6_Vc_5934hrt2RPVTX6pMd2Qiw3m-_W8",
    authDomain: "smart-earning-z-8e057.firebaseapp.com",
    databaseURL: "https://smart-earning-z-8e057-default-rtdb.firebaseio.com",
    projectId: "smart-earning-z-8e057",
    storageBucket: "smart-earning-z-8e057.firebasestorage.app",
    messagingSenderId: "1052571082793",
    appId: "1:1052571082793:web:0daf5d53aba53ce9bd7c38",
    measurementId: "G-BLW3EEHHRD"
  };

  const REST_ROOT =
    "https://firestore.googleapis.com/v1/projects/" +
    firebaseConfig.projectId +
    "/databases/(default)/documents";
  const DOC_NAME_PREFIX =
    "projects/" + firebaseConfig.projectId + "/databases/(default)/documents/";

  const LIFETIME_EXPIRES_MS = 4102444800000;
  const SWITCH_IDS = [
    "appEnabled", "allWorksEnabled",
    "workHorizonMeta10Enabled",
    "workFacebookEnabled", "workFbOldEnabled", "workFbNewEnabled", "workAiChatEnabled",
    "workMetaEnabled", "workInstagramEnabled", "workMetaAiEnabled", "workMetaCreatorEnabled",
    "workMetaAiPaidEnabled", "workNumberMetaV165Enabled", "workMetaCreate7Enabled",
    "workIgCreate8Enabled", "workMetaCreateX68Enabled"
  ];

  const SERVER_TIMESTAMP_TOKEN = { __type: "serverTimestamp" };
  function makeTimestampMs(ms) {
    return {
      __type: "ts",
      ms: Number(ms) || 0,
      toMillis: function () { return this.ms; },
      toDate: function () { return new Date(this.ms); }
    };
  }

  let db = null;
  let sdkConnected = false;
  let restConnected = false;
  let unsubs = [];
  let restPollTimer = null;

  let allUsers = [];
  let metaApprovals = [];
  let horizonApprovals = [];
  let horizonModalExistingRec = null;
  let horizonConfigDirty = false;
  let lastServerHorizonConfigJson = "";
  let horizonConfigDirty = false;
  let lastServerHorizonConfigJson = "";

  function showToast(msg, isError) {
    const el = document.getElementById("toast");
    if (!el) return;
    el.textContent = msg;
    el.className = "toast show" + (isError ? " error" : "");
    clearTimeout(window.__toastTimer);
    window.__toastTimer = setTimeout(function () {
      el.classList.remove("show");
    }, 3400);
  }

  function setStatus(mode, text) {
    const el = document.getElementById("connStatus");
    if (!el) return;
    el.textContent = text;
    if (mode === "ok") el.className = "badge";
    else if (mode === "warn") el.className = "badge warn";
    else el.className = "badge err";
  }

  function normalizeEmail(raw) {
    return String(raw || "").trim().toLowerCase();
  }

  function isValidEmail(email) {
    return /^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}$/.test(email) && email.length <= 254;
  }

  function escapeHtml(str) {
    return String(str == null ? "" : str).replace(/[&<>"']/g, function (s) {
      return ({
        "&": "&amp;",
        "<": "&lt;",
        ">": "&gt;",
        '"': "&quot;",
        "'": "&#39;"
      })[s];
    });
  }

  function getTodayBdKey(nowMs) {
    const ms = nowMs == null ? Date.now() : nowMs;
    const bd = new Date(ms + 6 * 3600 * 1000);
    const y = bd.getUTCFullYear();
    const m = String(bd.getUTCMonth() + 1).padStart(2, "0");
    const d = String(bd.getUTCDate()).padStart(2, "0");
    return y + "-" + m + "-" + d;
  }

  function formatRemainingMs(expiresMs) {
    const rem = expiresMs - Date.now();
    if (rem <= 0) return "⌛ Expired";
    const minsTotal = Math.max(1, Math.floor(rem / 60000));
    const days = Math.floor(minsTotal / 1440);
    const hrs = Math.floor((minsTotal % 1440) / 60);
    const mins = minsTotal % 60;
    if (days > 0) return "⏳ " + days + "d " + hrs + "h";
    if (hrs > 0) return "⏳ " + hrs + "h " + mins + "m";
    return "⏳ " + mins + "m";
  }

  function toMillisSafe(ts) {
    if (!ts) return 0;
    if (typeof ts.toMillis === "function") return ts.toMillis();
    if (typeof ts.ms === "number") return ts.ms;
    if (typeof ts.seconds === "number") return ts.seconds * 1000;
    return 0;
  }

  function computeHorizonStatus(rec) {
    const nowMs = Date.now();
    const todayBd = getTodayBdKey(nowMs);
    const isActive = Boolean(rec.active);
    const isLife = Boolean(rec.isLifetime);
    const expMs = toMillisSafe(rec.expiresAt);
    const expired = !isLife && expMs <= nowMs;
    const accLimit = Number(rec.accountLimit || 0);
    const accUsed = Number(rec.accountsUsed || 0);
    const dLimit = Number(rec.dailyLimit || 0);
    const dUsed = (rec.dailyDateKey === todayBd) ? Number(rec.dailyUsed || 0) : 0;
    const totalFull = accLimit > 0 && accUsed >= accLimit;
    const dailyFull = dLimit > 0 && dUsed >= dLimit;

    let statusLabel = "🟢 ACTIVE";
    let statusClass = "";
    if (!isActive) {
      statusLabel = "⏸️ PAUSED";
      statusClass = "err";
    } else if (expired) {
      statusLabel = "⌛ EXPIRED";
      statusClass = "err";
    } else if (totalFull) {
      statusLabel = "🔒 LIMIT FULL";
      statusClass = "err";
    } else if (dailyFull) {
      statusLabel = "🌙 DAILY FULL";
      statusClass = "warn";
    }

    const timeLabel = !isActive ? "Paused" : isLife ? "♾️ Lifetime" : formatRemainingMs(expMs);
    const totalLabel = accLimit > 0 ? (accUsed + "/" + accLimit) : (accUsed + "/∞");
    const dailyLabel = dLimit > 0 ? (dUsed + "/" + dLimit) : "∞";

    return {
      isActive: isActive,
      isLife: isLife,
      expired: expired,
      expMs: expMs,
      accLimit: accLimit,
      accUsed: accUsed,
      dLimit: dLimit,
      dUsed: dUsed,
      totalFull: totalFull,
      dailyFull: dailyFull,
      statusLabel: statusLabel,
      statusClass: statusClass,
      timeLabel: timeLabel,
      totalLabel: totalLabel,
      dailyLabel: dailyLabel,
      validNow: isActive && !expired && !totalFull && !dailyFull
    };
  }

  function askConfirm(title, message, okLabel) {
    return new Promise(function (resolve) {
      const modal = document.getElementById("confirmModal");
      const titleEl = document.getElementById("confirmModalTitle");
      const bodyEl = document.getElementById("confirmModalBody");
      const okBtn = document.getElementById("confirmModalOk");
      const cancelBtn = document.getElementById("confirmModalCancel");
      if (!modal || !okBtn || !cancelBtn) {
        resolve(true);
        return;
      }
      titleEl.textContent = title;
      bodyEl.textContent = message;
      okBtn.textContent = okLabel || "হ্যাঁ, করুন";
      modal.classList.add("open");
      modal.setAttribute("aria-hidden", "false");

      const cleanup = function (result) {
        modal.classList.remove("open");
        modal.setAttribute("aria-hidden", "true");
        okBtn.onclick = null;
        cancelBtn.onclick = null;
        modal.onclick = null;
        resolve(result);
      };
      okBtn.onclick = function () { cleanup(true); };
      cancelBtn.onclick = function () { cleanup(false); };
      modal.onclick = function (ev) {
        if (ev.target === modal) cleanup(false);
      };
    });
  }

  // ==========================================================
  // FIRESTORE REST API v1 CONVERTERS & ENGINE (FALLBACK + FAST PROBE)
  // ==========================================================
  function fromRestValue(val) {
    if (!val || typeof val !== "object") return null;
    if ("stringValue" in val) return String(val.stringValue);
    if ("booleanValue" in val) return Boolean(val.booleanValue);
    if ("integerValue" in val) return Number(val.integerValue);
    if ("doubleValue" in val) return Number(val.doubleValue);
    if ("timestampValue" in val) {
      const ms = Date.parse(val.timestampValue);
      return makeTimestampMs(isNaN(ms) ? 0 : ms);
    }
    if ("nullValue" in val) return null;
    if ("arrayValue" in val) {
      const arr = val.arrayValue.values || [];
      return arr.map(fromRestValue);
    }
    if ("mapValue" in val) {
      return fromRestFields(val.mapValue.fields || {});
    }
    return null;
  }

  function fromRestFields(fields) {
    const out = {};
    if (!fields) return out;
    Object.keys(fields).forEach(function (k) {
      out[k] = fromRestValue(fields[k]);
    });
    return out;
  }

  function parseRestDoc(docJson) {
    if (!docJson || !docJson.name) return null;
    const parts = String(docJson.name).split("/");
    const id = decodeURIComponent(parts[parts.length - 1] || "");
    const data = fromRestFields(docJson.fields || {});
    data.id = id;
    return data;
  }

  function toRestValue(v) {
    if (v === null || v === undefined) return { nullValue: null };
    if (typeof v === "boolean") return { booleanValue: v };
    if (typeof v === "number") {
      if (Number.isInteger(v)) return { integerValue: String(v) };
      return { doubleValue: v };
    }
    if (typeof v === "string") return { stringValue: v };
    if (v && v.__type === "ts") {
      return { timestampValue: new Date(v.ms).toISOString() };
    }
    if (Array.isArray(v)) {
      return { arrayValue: { values: v.map(toRestValue) } };
    }
    if (typeof v === "object") {
      const fields = {};
      Object.keys(v).forEach(function (k) {
        fields[k] = toRestValue(v[k]);
      });
      return { mapValue: { fields: fields } };
    }
    return { stringValue: String(v) };
  }

  function toSdkPayload(data) {
    const out = {};
    Object.keys(data).forEach(function (k) {
      const v = data[k];
      if (v && v.__type === "serverTimestamp") {
        out[k] = window.firebase.firestore.FieldValue.serverTimestamp();
      } else if (v && v.__type === "ts") {
        out[k] = window.firebase.firestore.Timestamp.fromMillis(v.ms);
      } else {
        out[k] = v;
      }
    });
    return out;
  }

  function withTimeout(promise, ms) {
    return Promise.race([
      promise,
      new Promise(function (_, reject) {
        setTimeout(function () { reject(new Error("Request timeout")); }, ms);
      })
    ]);
  }

  async function restFetchJson(url, opts) {
    const sep = url.indexOf("?") >= 0 ? "&" : "?";
    const fullUrl = url + sep + "key=" + encodeURIComponent(firebaseConfig.apiKey);
    const res = await fetch(fullUrl, opts || { method: "GET", cache: "no-store" });
    if (res.status === 404) {
      return { notFound: true, status: 404 };
    }
    const text = await res.text();
    let json = null;
    try { json = text ? JSON.parse(text) : {}; } catch (_) {}
    if (!res.ok) {
      const msg = (json && json.error && json.error.message) ? json.error.message : ("HTTP " + res.status);
      throw new Error(msg);
    }
    return json || {};
  }

  async function restGetDoc(col, docId) {
    const url = REST_ROOT + "/" + encodeURIComponent(col) + "/" + encodeURIComponent(docId);
    const res = await restFetchJson(url);
    if (res && res.notFound) return null;
    return parseRestDoc(res);
  }

  async function restListCollection(col) {
    const docs = [];
    let pageToken = "";
    for (let page = 0; page < 10; page++) {
      let url = REST_ROOT + "/" + encodeURIComponent(col) + "?pageSize=300";
      if (pageToken) url += "&pageToken=" + encodeURIComponent(pageToken);
      const res = await restFetchJson(url);
      if (res && Array.isArray(res.documents)) {
        res.documents.forEach(function (d) {
          const parsed = parseRestDoc(d);
          if (parsed) docs.push(parsed);
        });
      }
      if (!res || !res.nextPageToken) break;
      pageToken = res.nextPageToken;
    }
    return docs;
  }

  async function restCommitWrite(col, docId, data, isUpdate) {
    const fields = {};
    const fieldPaths = [];
    const transforms = [];
    Object.keys(data).forEach(function (k) {
      const v = data[k];
      if (v && v.__type === "serverTimestamp") {
        transforms.push({ fieldPath: k, setToServerValue: "REQUEST_TIME" });
      } else {
        fields[k] = toRestValue(v);
        fieldPaths.push(k);
      }
    });

    const docName = DOC_NAME_PREFIX + col + "/" + docId;
    const writeObj = {
      update: {
        name: docName,
        fields: fields
      }
    };
    if (isUpdate) {
      writeObj.updateMask = { fieldPaths: fieldPaths };
      writeObj.currentDocument = { exists: true };
    }
    if (transforms.length > 0) {
      writeObj.updateTransforms = transforms;
    }

    await restFetchJson(REST_ROOT + ":commit", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ writes: [writeObj] })
    });
  }

  async function restDeleteDoc(col, docId) {
    const url = REST_ROOT + "/" + encodeURIComponent(col) + "/" + encodeURIComponent(docId);
    await restFetchJson(url, { method: "DELETE" });
  }

  async function fsSetDoc(col, docId, data) {
    if (db && sdkConnected) {
      try {
        await withTimeout(db.collection(col).doc(docId).set(toSdkPayload(data)), 7000);
        return;
      } catch (e) {
        if (String(e && e.code || "").indexOf("permission-denied") >= 0) throw e;
      }
    }
    await restCommitWrite(col, docId, data, false);
    setTimeout(pollAllViaRest, 350);
  }

  async function fsUpdateDoc(col, docId, data) {
    if (db && sdkConnected) {
      try {
        await withTimeout(db.collection(col).doc(docId).update(toSdkPayload(data)), 7000);
        return;
      } catch (e) {
        if (String(e && e.code || "").indexOf("permission-denied") >= 0) throw e;
      }
    }
    await restCommitWrite(col, docId, data, true);
    setTimeout(pollAllViaRest, 350);
  }

  async function fsDeleteDoc(col, docId) {
    if (db && sdkConnected) {
      try {
        await withTimeout(db.collection(col).doc(docId).delete(), 7000);
        return;
      } catch (e) {
        if (String(e && e.code || "").indexOf("permission-denied") >= 0) throw e;
      }
    }
    await restDeleteDoc(col, docId);
    setTimeout(pollAllViaRest, 350);
  }

  // ==========================================================
  // UI BINDERS
  // ==========================================================
  function applyControlData(d) {
    if (!d) return;
    SWITCH_IDS.forEach(function (id) {
      const el = document.getElementById(id);
      if (el) el.checked = d[id] !== false;
    });
    if (d.appOffTitle !== undefined) document.getElementById("appOffTitle").value = d.appOffTitle;
    if (d.appOffMessage !== undefined) document.getElementById("appOffMessage").value = d.appOffMessage;
    if (d.workOffMessage !== undefined) document.getElementById("workOffMessage").value = d.workOffMessage;
    if (d.minAppVersion !== undefined) document.getElementById("minAppVersion").value = d.minAppVersion;
    if (d.updateMessage !== undefined) document.getElementById("updateMessage").value = d.updateMessage;
    if (d.updateUrl !== undefined) document.getElementById("updateUrl").value = d.updateUrl;
    const proxyToggle = document.getElementById("horizonProxyEnabled");
    if (proxyToggle) {
      proxyToggle.checked = Boolean(d.horizonProxyEnabled);
      proxyToggle.onchange = function () { window.updateHorizonProxyBadge(); };
    }
    document.getElementById("horizonProxyHost").value = d.horizonProxyHost || "";
    document.getElementById("horizonProxyPort").value = (Number(d.horizonProxyPort) > 0) ? String(d.horizonProxyPort) : "";
    document.getElementById("horizonProxyUser").value = d.horizonProxyUser || "";
    document.getElementById("horizonProxyPass").value = d.horizonProxyPass || "";
    window.updateHorizonProxyBadge();
  }

  function applyNoticeData(n) {
    const box = document.getElementById("activeNoticePreview");
    if (!box) return;
    if (!n || !n.active) {
      box.style.display = "none";
      return;
    }
    box.style.display = "block";
    box.innerHTML =
      "<strong>Active Notice:</strong> " + escapeHtml(n.title || "") +
      "<br><span>" + escapeHtml(n.body || "") + "</span>" +
      (n.link ? '<br><a href="' + escapeHtml(n.link) + '" target="_blank" style="color:#60a5fa;">' + escapeHtml(n.link) + "</a>" : "");
  }

  function applyMetaApprovalsList(items) {
    metaApprovals = items.slice().sort(function (a, b) {
      return toMillisSafe(b.approvedAt) - toMillisSafe(a.approvedAt);
    });
    const pill = document.getElementById("metaPillCount");
    if (pill) pill.textContent = String(metaApprovals.length);
    window.renderApprovals("meta");
    window.renderUsers();
  }

  function applyHorizonApprovalsList(items) {
    horizonApprovals = items.slice().sort(function (a, b) {
      return toMillisSafe(b.approvedAt) - toMillisSafe(a.approvedAt);
    });
    const tabCnt = document.getElementById("horizonTabCount");
    const pillCnt = document.getElementById("horizonPillCount");
    if (tabCnt) tabCnt.textContent = String(horizonApprovals.length);
    if (pillCnt) pillCnt.textContent = String(horizonApprovals.length);
    window.renderApprovals("horizon");
    window.renderUsers();
  }

  function applyUsersList(items) {
    allUsers = items.slice().sort(function (a, b) {
      return toMillisSafe(b.lastSeenAt) - toMillisSafe(a.lastSeenAt);
    });
    const cnt = document.getElementById("userCountBadge");
    const ban = document.getElementById("bannedCountBadge");
    if (cnt) cnt.textContent = String(allUsers.length);
    if (ban) ban.textContent = allUsers.filter(function (u) { return u.banned === true; }).length + " Banned";
    window.renderUsers();
  }

  // ==========================================================
  // WINDOW HANDLERS
  // ==========================================================
  window.switchTab = function (name, btn) {
    document.querySelectorAll(".section").forEach(function (s) { s.classList.remove("active"); });
    document.querySelectorAll(".tab-btn").forEach(function (b) { b.classList.remove("active"); });
    document.getElementById("tab-" + name).classList.add("active");
    btn.classList.add("active");
  };

  window.switchApprovalPane = function (kind) {
    const isHorizon = kind === "horizon";
    document.getElementById("pane-horizon").classList.toggle("active", isHorizon);
    document.getElementById("pane-meta").classList.toggle("active", !isHorizon);
    const pillH = document.getElementById("pillHorizon");
    const pillM = document.getElementById("pillMeta");
    pillH.className = "sub-pill" + (isHorizon ? " active-violet" : "");
    pillM.className = "sub-pill" + (!isHorizon ? " active-green" : "");
  };

  window.setAllSwitches = function (enabled) {
    SWITCH_IDS.forEach(function (id) {
      if (!enabled && id === "appEnabled") return;
      document.getElementById(id).checked = enabled;
    });
    showToast(enabled ? "সব সুইচ ON করা হয়েছে — Save বাটনে ক্লিক করুন" : "সব কাজের সুইচ OFF করা হয়েছে — Save বাটনে ক্লিক করুন");
  };

  window.updateHorizonProxyBadge = function () {
    const badge = document.getElementById("horizonProxyBadge");
    if (!badge) return;
    const enabled = Boolean(document.getElementById("horizonProxyEnabled") && document.getElementById("horizonProxyEnabled").checked);
    const host = String(document.getElementById("horizonProxyHost") && document.getElementById("horizonProxyHost").value || "").trim();
    const port = parseInt(String(document.getElementById("horizonProxyPort") && document.getElementById("horizonProxyPort").value || "0"), 10) || 0;
    if (enabled && host.length > 0 && port >= 1 && port <= 65535) {
      badge.textContent = "🟢 Proxy Active";
      badge.className = "badge";
    } else {
      badge.textContent = "🔴 Server Down (No Proxy)";
      badge.className = "badge err";
    }
  };

  window.onHorizonProxyFieldInput = function () {
    const toggle = document.getElementById("horizonProxyEnabled");
    const host = String(document.getElementById("horizonProxyHost") && document.getElementById("horizonProxyHost").value || "").trim();
    const port = parseInt(String(document.getElementById("horizonProxyPort") && document.getElementById("horizonProxyPort").value || "0"), 10) || 0;
    if (toggle && host.length > 0 && port >= 1 && port <= 65535) {
      toggle.checked = true;
    } else if (toggle && host.length === 0 && port === 0) {
      toggle.checked = false;
    }
    window.updateHorizonProxyBadge();
  };

  window.clearHorizonProxy = function () {
    document.getElementById("horizonProxyEnabled").checked = false;
    document.getElementById("horizonProxyHost").value = "";
    document.getElementById("horizonProxyPort").value = "";
    document.getElementById("horizonProxyUser").value = "";
    document.getElementById("horizonProxyPass").value = "";
    window.updateHorizonProxyBadge();
    showToast("🧹 Proxy ক্লিয়ার হয়েছে — Save বাটনে ক্লিক করুন!");
  };

  window.openHorizonModal = function (presetEmail, presetName) {
    const email = normalizeEmail(presetEmail || "");
    const existing = email ? horizonApprovals.find(function (x) { return (x.email || x.id) === email; }) : null;
    horizonModalExistingRec = existing || null;

    const modal = document.getElementById("horizonModal");
    const heading = document.getElementById("hzModalHeading");
    const emailEl = document.getElementById("hzEmail");
    const nameEl = document.getElementById("hzName");
    const valEl = document.getElementById("hzDurationVal");
    const unitEl = document.getElementById("hzDurationUnit");
    const accLimitEl = document.getElementById("hzAccountLimit");
    const dailyLimitEl = document.getElementById("hzDailyLimit");
    const resetWrap = document.getElementById("hzResetCountersWrap");
    const resetCheck = document.getElementById("hzResetCounters");

    emailEl.value = email;
    nameEl.value = presetName || (existing && existing.userName) || (email ? email.split("@")[0] : "");

    if (existing) {
      heading.textContent = "✏️ Edit / Renew • META AI ULTRA PRO MAX";
      valEl.value = existing.isLifetime ? "0" : String(existing.durationValue || 2);
      unitEl.value = existing.isLifetime ? "LIFETIME" : (existing.durationUnit || "DAY");
      accLimitEl.value = String(existing.accountLimit || 0);
      dailyLimitEl.value = String(existing.dailyLimit || 0);
      resetWrap.style.display = "flex";
      const st = computeHorizonStatus(existing);
      resetCheck.checked = st.expired || st.totalFull;
    } else {
      heading.textContent = "🚀 Approve • META AI ULTRA PRO MAX";
      valEl.value = "2";
      unitEl.value = "DAY";
      accLimitEl.value = "0";
      dailyLimitEl.value = "10";
      resetWrap.style.display = "none";
      resetCheck.checked = true;
    }

    window.onHorizonUnitChange();
    modal.classList.add("open");
    modal.setAttribute("aria-hidden", "false");
  };

  window.closeHorizonModal = function () {
    const modal = document.getElementById("horizonModal");
    modal.classList.remove("open");
    modal.setAttribute("aria-hidden", "true");
  };

  window.applyHorizonPreset = function (durVal, durUnit, accLimit, dailyLimit) {
    document.getElementById("hzDurationVal").value = String(durVal);
    document.getElementById("hzDurationUnit").value = durUnit;
    document.getElementById("hzAccountLimit").value = String(accLimit);
    document.getElementById("hzDailyLimit").value = String(dailyLimit);
    window.onHorizonUnitChange();
  };

  window.onHorizonUnitChange = function () {
    const unit = document.getElementById("hzDurationUnit").value;
    const valEl = document.getElementById("hzDurationVal");
    if (unit === "LIFETIME") {
      valEl.value = "0";
      valEl.disabled = true;
    } else {
      valEl.disabled = false;
      if ((parseInt(valEl.value || "0", 10) || 0) <= 0) {
        valEl.value = unit === "DAY" ? "2" : unit === "HOUR" ? "1" : "30";
      }
    }
    window.updateHorizonModalPreview();
  };

  window.updateHorizonModalPreview = function () {
    const box = document.getElementById("hzPreviewBox");
    const unit = document.getElementById("hzDurationUnit").value;
    const durVal = Math.max(0, parseInt(document.getElementById("hzDurationVal").value || "0", 10) || 0);
    const accLimit = Math.max(0, parseInt(document.getElementById("hzAccountLimit").value || "0", 10) || 0);
    const dailyLimit = Math.max(0, parseInt(document.getElementById("hzDailyLimit").value || "0", 10) || 0);

    const durText = unit === "LIFETIME"
      ? "♾️ Lifetime (মেয়াদ শেষ হবে না)"
      : unit === "DAY"
        ? (durVal + " দিন")
        : unit === "HOUR"
          ? (durVal + " ঘণ্টা")
          : (durVal + " মিনিট");
    const totalText = accLimit > 0 ? ("মোট " + accLimit + " টি একাউন্ট") : "মোট Unlimited";
    const dailyText = dailyLimit > 0 ? ("প্রতিদিন " + dailyLimit + " টি (রাত ১২টায় আনলক)") : "ডেইলি ক্যাপ নেই";

    let exampleNote = "";
    if (dailyLimit > 0 && unit === "DAY" && durVal > 0 && accLimit === 0) {
      exampleNote = "<br>👉 " + durVal + " দিনে সর্বোচ্চ মোট " + (dailyLimit * durVal) + " টি একাউন্ট করতে পারবে।";
    }

    box.innerHTML = "📌 মেয়াদ: <b>" + escapeHtml(durText) + "</b> | লিমিট: <b>" + escapeHtml(totalText) + "</b> | ডেইলি: <b>" + escapeHtml(dailyText) + "</b>" + exampleNote;
  };

  window.saveHorizonModalApproval = async function () {
    const email = normalizeEmail(document.getElementById("hzEmail").value);
    const rawName = document.getElementById("hzName").value.trim();
    if (!isValidEmail(email)) {
      showToast("সঠিক Gmail ঠিকানা লিখুন!", true);
      return;
    }
    const userName = rawName.slice(0, 80) || email.split("@")[0];
    const durationUnit = document.getElementById("hzDurationUnit").value;
    const isLifetime = durationUnit === "LIFETIME";
    const durationValue = isLifetime ? 0 : Math.max(0, parseInt(document.getElementById("hzDurationVal").value || "0", 10) || 0);
    const accountLimit = Math.max(0, parseInt(document.getElementById("hzAccountLimit").value || "0", 10) || 0);
    const dailyLimit = Math.max(0, parseInt(document.getElementById("hzDailyLimit").value || "0", 10) || 0);

    if (!isLifetime && durationValue <= 0) {
      showToast("সঠিক মেয়াদ (Duration) সংখ্যা দিন অথবা Lifetime সিলেক্ট করুন!", true);
      return;
    }

    const nowMs = Date.now();
    let expiresAtMs = LIFETIME_EXPIRES_MS;
    if (!isLifetime) {
      const mult = durationUnit === "DAY" ? 86400000 : durationUnit === "HOUR" ? 3600000 : 60000;
      expiresAtMs = nowMs + durationValue * mult;
    }

    const shouldReset = !horizonModalExistingRec || document.getElementById("hzResetCounters").checked;
    const todayBd = getTodayBdKey(nowMs);
    const accountsUsed = shouldReset ? 0 : Number((horizonModalExistingRec && horizonModalExistingRec.accountsUsed) || 0);
    const dailyUsed = shouldReset
      ? 0
      : (((horizonModalExistingRec && horizonModalExistingRec.dailyDateKey) === todayBd)
          ? Number(horizonModalExistingRec.dailyUsed || 0)
          : 0);
    const dailyDateKey = shouldReset ? "" : ((horizonModalExistingRec && horizonModalExistingRec.dailyDateKey) || "");

    const btn = document.getElementById("btnSaveHorizonModal");
    btn.disabled = true;
    try {
      await fsSetDoc("horizon_suite_approvals", email, {
        email: email,
        userName: userName,
        durationValue: durationValue,
        durationUnit: durationUnit,
        isLifetime: isLifetime,
        accountLimit: accountLimit,
        accountsUsed: accountsUsed,
        dailyLimit: dailyLimit,
        dailyUsed: dailyUsed,
        dailyDateKey: dailyDateKey,
        approvedAt: SERVER_TIMESTAMP_TOKEN,
        expiresAt: makeTimestampMs(expiresAtMs),
        active: true
      });
      window.closeHorizonModal();
      showToast("✅ " + email + " কে ULTRA PRO MAX-এর জন্য Approve / Update করা হয়েছে!");
    } catch (e) {
      showToast("❌ Approve Failed: " + e.message, true);
    } finally {
      btn.disabled = false;
    }
  };

  window.resetHorizonDailyUsed = async function (encodedDocId) {
    const docId = decodeURIComponent(encodedDocId || "");
    if (!docId) return;
    try {
      await fsUpdateDoc("horizon_suite_approvals", docId, {
        dailyUsed: 0,
        dailyDateKey: getTodayBdKey()
      });
      showToast("🔄 " + docId + "-এর আজকের ডেইলি কাউন্ট রিসেট (0) হয়েছে!");
    } catch (e) {
      showToast("❌ Reset Failed: " + e.message, true);
    }
  };

  window.approveMetaEmail = async function (presetEmail, presetName) {
    const emailInput = document.getElementById("metaApproveEmail");
    const nameInput = document.getElementById("metaApproveName");
    const btn = document.getElementById("btnApproveMeta");

    const email = normalizeEmail(presetEmail !== undefined ? presetEmail : emailInput.value);
    const userName = String(presetName !== undefined ? presetName : (nameInput.value || "")).trim().slice(0, 80) || email.split("@")[0];

    if (!isValidEmail(email)) {
      showToast("সঠিক Gmail ঠিকানা লিখুন!", true);
      return;
    }

    if (btn) btn.disabled = true;
    try {
      await fsSetDoc("meta_paid_approvals", email, {
        email: email,
        userName: userName,
        durationValue: 0,
        durationUnit: "LIFETIME",
        isLifetime: true,
        accountLimit: 0,
        accountsUsed: 0,
        approvedAt: SERVER_TIMESTAMP_TOKEN,
        expiresAt: makeTimestampMs(LIFETIME_EXPIRES_MS),
        active: true
      });
      if (presetEmail === undefined) {
        emailInput.value = "";
        nameInput.value = "";
      }
      showToast("✅ " + email + " কে 2. META & IG-এর জন্য Approve করা হয়েছে!");
    } catch (e) {
      showToast("❌ Approve Failed: " + e.message, true);
    } finally {
      if (btn) btn.disabled = false;
    }
  };

  window.toggleApprovalActive = async function (colName, encodedDocId, nextActive) {
    const docId = decodeURIComponent(encodedDocId || "");
    if (!docId) return;
    try {
      await fsUpdateDoc(colName, docId, { active: nextActive });
      showToast(nextActive ? ("▶️ " + docId + " চালু করা হয়েছে") : ("⏸️ " + docId + " বন্ধ (Paused) করা হয়েছে"));
    } catch (e) {
      showToast("❌ " + e.message, true);
    }
  };

  window.deleteApproval = async function (colName, encodedDocId) {
    const docId = decodeURIComponent(encodedDocId || "");
    if (!docId) return;
    const ok = await askConfirm("🗑️ Approval Delete", docId + "-এর Approval ডিলিট করবেন?", "হ্যাঁ, Delete করুন");
    if (!ok) return;
    try {
      await fsDeleteDoc(colName, docId);
      showToast("🗑️ " + docId + " ডিলিট হয়েছে");
    } catch (e) {
      showToast("❌ Delete Failed: " + e.message, true);
    }
  };

  window.deleteAllExpiredApprovals = async function (kind) {
    const isHorizon = kind !== "meta";
    const colName = isHorizon ? "horizon_suite_approvals" : "meta_paid_approvals";
    const items = isHorizon ? horizonApprovals : metaApprovals;
    const targets = items.filter(function (rec) {
      if (isHorizon) return computeHorizonStatus(rec).expired;
      const isLife = Boolean(rec.isLifetime);
      const expMs = toMillisSafe(rec.expiresAt);
      return !isLife && expMs > 0 && expMs <= Date.now();
    });

    if (!targets.length) {
      showToast("কোনো Expired Approval পাওয়া যায়নি!");
      return;
    }

    const ok = await askConfirm(
      "🗑️ Delete All Expired",
      "মোট " + targets.length + "টি Expired Approval এক ক্লিকে ডিলিট করবেন?",
      "হ্যাঁ, সব Expired Delete করুন"
    );
    if (!ok) return;

    const btn = document.getElementById("btnDeleteExpiredHorizon");
    if (btn) btn.disabled = true;
    let okCount = 0;
    let failCount = 0;
    try {
      const chunkSize = 10;
      for (let i = 0; i < targets.length; i += chunkSize) {
        const chunk = targets.slice(i, i + chunkSize);
        const results = await Promise.allSettled(chunk.map(function (rec) {
          return fsDeleteDoc(colName, rec.id);
        }));
        results.forEach(function (r) {
          if (r.status === "fulfilled") okCount++;
          else failCount++;
        });
      }
      if (!sdkConnected) {
        await pollAllViaRest();
      }
      if (failCount === 0) {
        showToast("🗑️ মোট " + okCount + "টি Expired Approval এক ক্লিকে ডিলিট হয়েছে!");
      } else {
        showToast("⚠️ " + okCount + "টি ডিলিট হয়েছে, " + failCount + "টি ব্যর্থ হয়েছে!", true);
      }
    } catch (e) {
      showToast("❌ Bulk Delete Failed: " + e.message, true);
    } finally {
      if (btn) btn.disabled = false;
    }
  };

  window.setAllApprovalsActive = async function (kind, nextActive) {
    const isHorizon = kind !== "meta";
    const colName = isHorizon ? "horizon_suite_approvals" : "meta_paid_approvals";
    const items = isHorizon ? horizonApprovals : metaApprovals;
    const targets = items.filter(function (rec) {
      return Boolean(rec.active) !== Boolean(nextActive);
    });

    if (!targets.length) {
      showToast(nextActive ? "সব Approval আগেই চালু (Active) আছে!" : "সব Approval আগেই বন্ধ (Paused) আছে!");
      return;
    }

    const ok = await askConfirm(
      nextActive ? "▶️ Activate All Approvals" : "⏸️ Pause All Approvals",
      nextActive
        ? ("মোট " + targets.length + "টি Paused Approval এক ক্লিকে চালু (Activate) করবেন?")
        : ("মোট " + targets.length + "টি Active Approval এক ক্লিকে Pause (বন্ধ) করবেন?"),
      nextActive ? "হ্যাঁ, সব চালু করুন" : "হ্যাঁ, সব Pause করুন"
    );
    if (!ok) return;

    const btnId = isHorizon
      ? (nextActive ? "btnActivateAllHorizon" : "btnPauseAllHorizon")
      : (nextActive ? "btnActivateAllMeta" : "btnPauseAllMeta");
    const btn = document.getElementById(btnId);
    if (btn) btn.disabled = true;
    let okCount = 0;
    let failCount = 0;
    try {
      const chunkSize = 10;
      for (let i = 0; i < targets.length; i += chunkSize) {
        const chunk = targets.slice(i, i + chunkSize);
        const results = await Promise.allSettled(chunk.map(function (rec) {
          return fsUpdateDoc(colName, rec.id, { active: Boolean(nextActive) });
        }));
        results.forEach(function (r) {
          if (r.status === "fulfilled") okCount++;
          else failCount++;
        });
      }
      if (!sdkConnected) {
        await pollAllViaRest();
      }
      if (failCount === 0) {
        showToast(
          nextActive
            ? ("▶️ মোট " + okCount + "টি Approval এক ক্লিকে চালু হয়েছে!")
            : ("⏸️ মোট " + okCount + "টি Approval এক ক্লিকে Paused করা হয়েছে!")
        );
      } else {
        showToast("⚠️ " + okCount + "টি আপডেট হয়েছে, " + failCount + "টি ব্যর্থ হয়েছে!", true);
      }
    } catch (e) {
      showToast("❌ Bulk Update Failed: " + e.message, true);
    } finally {
      if (btn) btn.disabled = false;
    }
  };

  window.renderApprovals = function (kind) {
    const isHorizon = kind === "horizon";
    const colName = isHorizon ? "horizon_suite_approvals" : "meta_paid_approvals";
    const items = isHorizon ? horizonApprovals : metaApprovals;
    const badgeEl = document.getElementById(isHorizon ? "horizonApprovalBadge" : "metaApprovalBadge");
    const searchEl = document.getElementById(isHorizon ? "horizonApprovalSearch" : "metaApprovalSearch");
    const listEl = document.getElementById(isHorizon ? "horizonApprovalsList" : "metaApprovalsList");
    if (!listEl) return;

    const activeCount = isHorizon
      ? items.filter(function (i) { return computeHorizonStatus(i).validNow; }).length
      : items.filter(function (i) { return i.active; }).length;
    if (badgeEl) badgeEl.textContent = activeCount + " Active / " + items.length;
    if (isHorizon) {
      const expEl = document.getElementById("horizonExpiredCount");
      if (expEl) {
        expEl.textContent = String(items.filter(function (i) { return computeHorizonStatus(i).expired; }).length);
      }
    }

    const q = (searchEl && searchEl.value ? searchEl.value : "").trim().toLowerCase();
    const filtered = items.filter(function (i) {
      return !q ||
        (i.email || i.id || "").toLowerCase().indexOf(q) >= 0 ||
        (i.userName || "").toLowerCase().indexOf(q) >= 0;
    });

    if (!filtered.length) {
      listEl.innerHTML = '<div style="color:var(--muted);padding:12px 0;">কোনো Approved Email পাওয়া যায়নি।</div>';
      return;
    }

    listEl.innerHTML = filtered.map(function (rec) {
      const docId = rec.id;
      const encDocId = encodeURIComponent(docId);
      const email = rec.email || rec.id;
      const encEmail = encodeURIComponent(email);
      const encName = encodeURIComponent(rec.userName || "");
      const seenMs = toMillisSafe(rec.approvedAt);
      const seen = seenMs > 0 ? new Date(seenMs).toLocaleString() : "Live";

      if (isHorizon) {
        const st = computeHorizonStatus(rec);
        return (
          '<div class="user-item">' +
            '<div class="user-meta">' +
              '<div class="user-name">' +
                escapeHtml(rec.userName || "User") +
                ' <span class="badge ' + st.statusClass + '">' + st.statusLabel + '</span>' +
                ' <span class="badge violet">' + escapeHtml(st.timeLabel) + '</span>' +
              '</div>' +
              '<div class="user-mono">📧 ' + escapeHtml(email) + '</div>' +
              '<div class="quota-row">' +
                '<span class="badge blue">📊 Total: ' + escapeHtml(st.totalLabel) + '</span>' +
                '<span class="badge ' + (st.dailyFull ? "warn" : "") + '">📅 Today (BD): ' + escapeHtml(st.dailyLabel) + (st.dLimit > 0 ? " • 12AM Reset" : "") + '</span>' +
              '</div>' +
              '<div class="user-sub">🕒 Approved: ' + escapeHtml(seen) + '</div>' +
            '</div>' +
            '<div class="quick-btns">' +
              '<button class="btn-sm violet" onclick="openHorizonModal(decodeURIComponent(\'' + encEmail + '\'), decodeURIComponent(\'' + encName + '\'))">✏️ Edit / Renew</button>' +
              (st.dLimit > 0 && st.dUsed > 0 ? '<button class="btn-sm blue" onclick="resetHorizonDailyUsed(\'' + encDocId + '\')">🔄 Reset Today</button>' : '') +
              '<button class="btn-sm ' + (st.isActive ? "amber" : "green") + '" onclick="toggleApprovalActive(\'' + colName + '\', \'' + encDocId + '\', ' + (!st.isActive) + ')">' +
                (st.isActive ? "⏸️ Pause" : "▶️ Activate") +
              '</button>' +
              '<button class="btn-sm red" onclick="deleteApproval(\'' + colName + '\', \'' + encDocId + '\')">Delete</button>' +
            '</div>' +
          '</div>'
        );
      }

      const isActive = Boolean(rec.active);
      return (
        '<div class="user-item">' +
          '<div class="user-meta">' +
            '<div class="user-name">' +
              escapeHtml(rec.userName || "User") +
              ' <span class="badge ' + (isActive ? "" : "err") + '">' + (isActive ? "ACTIVE • LIFETIME" : "PAUSED") + '</span>' +
            '</div>' +
            '<div class="user-mono">📧 ' + escapeHtml(email) + '</div>' +
            '<div class="user-sub">🕒 Approved: ' + escapeHtml(seen) + '</div>' +
          '</div>' +
          '<div class="quick-btns">' +
            '<button class="btn-sm ' + (isActive ? "amber" : "green") + '" onclick="toggleApprovalActive(\'' + colName + '\', \'' + encDocId + '\', ' + (!isActive) + ')">' +
              (isActive ? "⏸️ Pause" : "▶️ Activate") +
            '</button>' +
            '<button class="btn-sm red" onclick="deleteApproval(\'' + colName + '\', \'' + encDocId + '\')">Delete</button>' +
          '</div>' +
        '</div>'
      );
    }).join("");
  };

  window.saveControlSettings = async function () {
    const btn = document.getElementById("btnSaveControl");
    const proxyBtn = document.getElementById("btnSaveProxyOnly");
    const updateUrl = document.getElementById("updateUrl").value.trim();
    if (updateUrl && !/^https?:\/\//i.test(updateUrl)) {
      showToast("Update URL অবশ্যই http:// বা https:// দিয়ে শুরু হতে হবে!", true);
      return;
    }
    const horizonProxyEnabled = Boolean(document.getElementById("horizonProxyEnabled") && document.getElementById("horizonProxyEnabled").checked);
    const horizonProxyHost = String(document.getElementById("horizonProxyHost") && document.getElementById("horizonProxyHost").value || "").trim().slice(0, 255);
    const rawPortStr = String(document.getElementById("horizonProxyPort") && document.getElementById("horizonProxyPort").value || "").trim();
    const horizonProxyPort = rawPortStr ? parseInt(rawPortStr, 10) : 0;
    const horizonProxyUser = String(document.getElementById("horizonProxyUser") && document.getElementById("horizonProxyUser").value || "").trim().slice(0, 128);
    const horizonProxyPass = String(document.getElementById("horizonProxyPass") && document.getElementById("horizonProxyPass").value || "").slice(0, 128);

    if (horizonProxyEnabled && (!horizonProxyHost || !Number.isInteger(horizonProxyPort) || horizonProxyPort < 1 || horizonProxyPort > 65535)) {
      showToast("সঠিক Proxy Host ও Port (1-65535) দিন অথবা Proxy OFF রাখুন!", true);
      return;
    }
    if (!Number.isInteger(horizonProxyPort) || horizonProxyPort < 0 || horizonProxyPort > 65535) {
      showToast("Proxy Port অবশ্যই 1 থেকে 65535-এর মধ্যে হতে হবে!", true);
      return;
    }

    const payload = {
      appEnabled: document.getElementById("appEnabled").checked,
      appOffTitle: (document.getElementById("appOffTitle").value.trim() || "APP TEMPORARILY OFF").slice(0, 120),
      appOffMessage: (document.getElementById("appOffMessage").value.trim() || "অ্যাডমিন সাময়িকভাবে অ্যাপটি বন্ধ রেখেছেন।").slice(0, 500),
      allWorksEnabled: document.getElementById("allWorksEnabled").checked,
      workHorizonMeta10Enabled: document.getElementById("workHorizonMeta10Enabled").checked,
      workFacebookEnabled: document.getElementById("workFacebookEnabled").checked,
      workFbOldEnabled: document.getElementById("workFbOldEnabled").checked,
      workFbNewEnabled: document.getElementById("workFbNewEnabled").checked,
      workAiChatEnabled: document.getElementById("workAiChatEnabled").checked,
      workMetaEnabled: document.getElementById("workMetaEnabled").checked,
      workInstagramEnabled: document.getElementById("workInstagramEnabled").checked,
      workMetaAiEnabled: document.getElementById("workMetaAiEnabled").checked,
      workMetaCreatorEnabled: document.getElementById("workMetaCreatorEnabled").checked,
      workMetaAiPaidEnabled: document.getElementById("workMetaAiPaidEnabled").checked,
      workNumberMetaV165Enabled: document.getElementById("workNumberMetaV165Enabled").checked,
      workMetaCreate7Enabled: document.getElementById("workMetaCreate7Enabled").checked,
      workIgCreate8Enabled: document.getElementById("workIgCreate8Enabled").checked,
      workMetaCreateX68Enabled: document.getElementById("workMetaCreateX68Enabled").checked,
      horizonProxyEnabled: horizonProxyEnabled,
      horizonProxyHost: horizonProxyHost,
      horizonProxyPort: horizonProxyPort,
      horizonProxyUser: horizonProxyUser,
      horizonProxyPass: horizonProxyPass,
      workOffMessage: (document.getElementById("workOffMessage").value.trim() || "এই কাজটি বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।").slice(0, 500),
      minAppVersion: (document.getElementById("minAppVersion").value.trim() || "1.0").slice(0, 32),
      updateMessage: (document.getElementById("updateMessage").value.trim() || "নতুন ভার্সন আপডেট করুন।").slice(0, 500),
      updateUrl: updateUrl.slice(0, 500),
      updatedAt: SERVER_TIMESTAMP_TOKEN
    };
    if (btn) btn.disabled = true;
    if (proxyBtn) proxyBtn.disabled = true;
    try {
      await fsSetDoc("app_config", "control", payload);
      window.updateHorizonProxyBadge();
      showToast("✅ সব সেটিংস ও Proxy সেভ হয়ে অ্যাপে লাইভ আপডেট হয়েছে!");
    } catch (e) {
      showToast("❌ Save Failed: " + e.message, true);
    } finally {
      if (btn) btn.disabled = false;
      if (proxyBtn) proxyBtn.disabled = false;
    }
  };

  window.sendNotice = async function () {
    const title = document.getElementById("noticeTitle").value.trim();
    const body = document.getElementById("noticeBody").value.trim();
    const link = document.getElementById("noticeLink").value.trim();
    if (!title || !body) {
      showToast("Title এবং Body দুটোই লিখুন!", true);
      return;
    }
    if (link && !/^https?:\/\//i.test(link)) {
      showToast("Link অবশ্যই http:// বা https:// দিয়ে শুরু হতে হবে!", true);
      return;
    }
    const btn = document.getElementById("btnSendNotice");
    btn.disabled = true;
    try {
      await fsSetDoc("app_config", "notice", {
        noticeId: "notice_" + Date.now(),
        title: title.slice(0, 150),
        body: body.slice(0, 1000),
        link: link.slice(0, 500),
        active: true,
        sentAt: SERVER_TIMESTAMP_TOKEN
      });
      showToast("📢 নোটিশ পাঠানো হয়েছে!");
    } catch (e) {
      showToast("❌ Notice Error: " + e.message, true);
    } finally {
      btn.disabled = false;
    }
  };

  window.clearNotice = async function () {
    try {
      await fsSetDoc("app_config", "notice", {
        noticeId: "",
        title: "",
        body: "",
        link: "",
        active: false,
        sentAt: SERVER_TIMESTAMP_TOKEN
      });
      showToast("🗑️ Active Notice বন্ধ করা হয়েছে!");
    } catch (e) {
      showToast("❌ Error: " + e.message, true);
    }
  };

  // ==========================================================
  // META REMOTE CONFIG (FIREBASE app_config/horizon_config)
  // ==========================================================
  const DEFAULT_HORIZON_CONFIG_TEMPLATE = {
    muse: {
      send_otp: "https://muse.ai/api/auth/native/send-otp",
      confirm_otp: "https://muse.ai/api/auth/native/confirm-otp",
      register: "https://muse.ai/api/auth/native/register-completion",
      origin: "https://muse.ai",
      referer: "https://muse.ai/",
      tos_fallback: "ntm_create_account:muse_ntm_v1_eu+docs_v2",
      x_caa_entry: "login_home",
      x_requested_with: "mark.via.gp",
      cookie_domain: ".muse.ai",
      csrf_cookie: "hatch_native_auth_csrf",
      ua: "Mozilla/5.0 (Linux; Android 16; Infinix X6886 Build/BP2A.250605.031.A3) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.8127.92 Mobile Safari/537.36",
      sec_ch_ua: "\"Chromium\";v=\"158\", \"Not.A/Brand\";v=\"24\", \"Android WebView\";v=\"158\"",
      sec_ch_platform: "\"Android\""
    },
    meta: {
      home: "https://auth.meta.com",
      forgot_page: "https://auth.meta.com/forgot_password/",
      handle_forgot: "https://auth.meta.com/api/reset-password/handle-forgot-password/",
      send_nonce: "https://auth.meta.com/api/reset-password/send-nonce/",
      validate_nonce: "https://auth.meta.com/api/reset-password/validate-nonce/",
      update_password: "https://auth.meta.com/api/reset-password/update-password/",
      ua: "Mozilla/5.0 (Linux; Android 12; itel S665L Build/SP1A.210812.016) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/153.0.8010.39 Mobile Safari/537.36",
      sec_ch_ua: "\"Android WebView\";v=\"153\", \"Not_A Brand\";v=\"8\", \"Chromium\";v=\"153\"",
      sec_ch_platform: "\"Android\"",
      x_asbd_id: "359341",
      x_requested_with: "mark.via.gp",
      copy_cookies: ["datr", "sb", "dpr", "wd"],
      cookie_domains: [".meta.com", ".auth.meta.com", ".facebook.com"],
      pwd_prefix: "#PWD_BROWSER"
    },
    mail: {
      api: "https://tempfastmail.com/api",
      origin: "https://tempfastmail.com",
      referer: "https://tempfastmail.com/",
      ua: "Mozilla/5.0 (Linux; Android 16; Infinix X6886 Build/BP2A.250605.031.A3) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.8127.92 Mobile Safari/537.36"
    },
    workers: {
      min: 1,
      max: 5,
      stagger_sec: 0.6,
      otp_timeout: 120,
      propagation_wait: 8
    },
    names: {
      first: ["Nhji", "Rahim", "Karim", "Sabbir", "Nusrat", "Tanvir", "Mehedi", "Arif", "Fahim", "Rafi", "Sakib", "Tasnim", "Sumaiya", "Jannat", "Naima", "Imran", "Rakib", "Shanto", "Mahin", "Rasel", "Hasib", "Sohana", "Tania", "Nadia", "Rumana", "Emon"],
      last: ["Arfg", "Khan", "Ahmed", "Hossain", "Islam", "Chowdhury", "Rahman", "Akter", "Siddique", "Mahmud", "Bhuiyan", "Sarker", "Talukder", "Mia", "Sheikh", "Haque"]
    }
  };

  function validateHorizonConfigObject(rawText) {
    const trimmed = String(rawText || "").replace(/^\uFEFF/, "").trim();
    if (!trimmed) {
      return { ok: false, error: "Config JSON খালি! নিচে JSON পেস্ট করুন অথবা Template লোড করুন।" };
    }
    if (trimmed.length < 20 || trimmed.length > 100000) {
      return { ok: false, error: "Config JSON দৈর্ঘ্য ২০ থেকে ১,০০,০০০ অক্ষরের মধ্যে হতে হবে।" };
    }
    let parsed;
    try {
      parsed = JSON.parse(trimmed);
    } catch (e) {
      return { ok: false, error: "JSON Syntax Error: " + e.message };
    }
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      return { ok: false, error: "Root JSON অবশ্যই একটি Object ({...}) হতে হবে।" };
    }

    const reqStr = function (obj, sec, key) {
      if (!obj || typeof obj[key] !== "string" || !obj[key].trim()) {
        return "Missing or empty " + sec + "." + key;
      }
      return null;
    };
    const reqArr = function (obj, sec, key) {
      if (!obj || !Array.isArray(obj[key]) || obj[key].filter(function (x) { return String(x || "").trim().length > 0; }).length === 0) {
        return "Missing or empty array " + sec + "." + key;
      }
      return null;
    };

    const museReq = ["send_otp", "confirm_otp", "register", "origin", "referer", "tos_fallback", "x_caa_entry", "x_requested_with", "cookie_domain", "csrf_cookie", "ua", "sec_ch_ua", "sec_ch_platform"];
    for (let i = 0; i < museReq.length; i++) {
      const err = reqStr(parsed.muse, "muse", museReq[i]);
      if (err) return { ok: false, error: err };
    }

    const metaReq = ["home", "forgot_page", "handle_forgot", "send_nonce", "validate_nonce", "update_password", "ua", "sec_ch_ua", "sec_ch_platform", "x_asbd_id", "x_requested_with", "pwd_prefix"];
    for (let i = 0; i < metaReq.length; i++) {
      const err = reqStr(parsed.meta, "meta", metaReq[i]);
      if (err) return { ok: false, error: err };
    }
    const errCc = reqArr(parsed.meta, "meta", "copy_cookies");
    if (errCc) return { ok: false, error: errCc };
    const errCd = reqArr(parsed.meta, "meta", "cookie_domains");
    if (errCd) return { ok: false, error: errCd };

    const mailReq = ["api", "origin", "referer", "ua"];
    for (let i = 0; i < mailReq.length; i++) {
      const err = reqStr(parsed.mail, "mail", mailReq[i]);
      if (err) return { ok: false, error: err };
    }

    const w = parsed.workers;
    if (!w || typeof w !== "object") return { ok: false, error: "Missing workers section" };
    if (!Number.isFinite(Number(w.min)) || Number(w.min) < 1) return { ok: false, error: "workers.min must be >= 1" };
    if (!Number.isFinite(Number(w.max)) || Number(w.max) < Number(w.min)) return { ok: false, error: "workers.max must be >= workers.min" };
    if (!Number.isFinite(Number(w.stagger_sec))) return { ok: false, error: "Missing workers.stagger_sec" };
    if (!Number.isFinite(Number(w.otp_timeout)) || Number(w.otp_timeout) < 5) return { ok: false, error: "workers.otp_timeout must be >= 5" };
    if (!Number.isFinite(Number(w.propagation_wait))) return { ok: false, error: "Missing workers.propagation_wait" };

    const errFn = reqArr(parsed.names, "names", "first");
    if (errFn) return { ok: false, error: errFn };
    const errLn = reqArr(parsed.names, "names", "last");
    if (errLn) return { ok: false, error: errLn };

    return { ok: true, parsed: parsed, pretty: JSON.stringify(parsed, null, 2) };
  }

  function updateHorizonConfigPreview(rawText) {
    const box = document.getElementById("horizonConfigPreviewBox");
    if (!box) return null;
    const res = validateHorizonConfigObject(rawText);
    if (!res.ok) {
      box.className = "preview-box err";
      box.innerHTML = "❌ " + escapeHtml(res.error);
      return res;
    }
    const p = res.parsed;
    box.className = "preview-box";
    box.innerHTML =
      "✅ Valid JSON (" + res.pretty.length + " chars)" +
      " • Workers: <b>" + escapeHtml(p.workers.min) + ".." + escapeHtml(p.workers.max) + "</b>" +
      " (OTP " + escapeHtml(p.workers.otp_timeout) + "s)" +
      "<br>🌐 Muse: <code>" + escapeHtml(p.muse.origin) + "</code>" +
      " • Meta: <code>" + escapeHtml(p.meta.home) + "</code>" +
      " • Mail: <code>" + escapeHtml(p.mail.api) + "</code>" +
      " • Names: <b>" + p.names.first.length + "</b>×<b>" + p.names.last.length + "</b>";
    return res;
  }

  function applyHorizonConfigData(doc, forceOverwrite) {
    const badge = document.getElementById("horizonConfigBadge");
    const updEl = document.getElementById("horizonConfigUpdated");
    const editor = document.getElementById("horizonConfigJsonEditor");
    if (!doc || !doc.configJson) {
      if (badge) {
        badge.textContent = "⚠️ Not Uploaded Yet";
        badge.className = "badge warn";
      }
      if (updEl) updEl.style.display = "none";
      if (editor && (!editor.value.trim() || forceOverwrite)) {
        const box = document.getElementById("horizonConfigPreviewBox");
        if (box) {
          box.className = "preview-box warn";
          box.innerHTML = "⚠️ Firebase-এ এখনো কোনো Config আপলোড করা হয়নি। <b>🧩 Load Default Template</b> অথবা <b>📂 Upload .json File</b> দিয়ে নিচে Config আপলোড করুন।";
        }
      }
      return;
    }

    lastServerHorizonConfigJson = String(doc.configJson);
    let formatted = lastServerHorizonConfigJson;
    try {
      formatted = JSON.stringify(JSON.parse(lastServerHorizonConfigJson), null, 2);
    } catch (_) {}

    if (badge) {
      badge.textContent = "🟢 Live in Firebase";
      badge.className = "badge";
    }
    const ms = toMillisSafe(doc.updatedAt);
    if (updEl) {
      updEl.style.display = "inline-flex";
      updEl.textContent = ms > 0 ? ("🕒 " + new Date(ms).toLocaleString()) : "🕒 Live";
    }

    if (editor && (forceOverwrite || !horizonConfigDirty || !editor.value.trim())) {
      editor.value = formatted;
      horizonConfigDirty = false;
      updateHorizonConfigPreview(formatted);
    }
  }

  window.onHorizonConfigEditorInput = function () {
    horizonConfigDirty = true;
    const editor = document.getElementById("horizonConfigJsonEditor");
    updateHorizonConfigPreview(editor ? editor.value : "");
  };

  window.handleHorizonConfigFileUpload = function (ev) {
    const file = ev && ev.target && ev.target.files && ev.target.files[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = function () {
      const text = String(reader.result || "").replace(/^\uFEFF/, "").trim();
      const editor = document.getElementById("horizonConfigJsonEditor");
      if (editor) {
        const check = validateHorizonConfigObject(text);
        editor.value = check.ok ? check.pretty : text;
        horizonConfigDirty = true;
        updateHorizonConfigPreview(editor.value);
        showToast(check.ok ? "📂 ফাইল লোড হয়েছে — Upload বাটনে চাপুন!" : ("⚠️ ফাইল লোড হয়েছে, তবে JSON ত্রুটি: " + check.error), !check.ok);
      }
    };
    reader.onerror = function () {
      showToast("❌ ফাইল পড়া যায়নি!", true);
    };
    reader.readAsText(file);
    ev.target.value = "";
  };

  window.pasteHorizonConfigClipboard = async function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    if (!editor) return;
    try {
      if (navigator.clipboard && navigator.clipboard.readText) {
        const txt = await navigator.clipboard.readText();
        if (txt && txt.trim()) {
          const check = validateHorizonConfigObject(txt);
          editor.value = check.ok ? check.pretty : txt.trim();
          horizonConfigDirty = true;
          updateHorizonConfigPreview(editor.value);
          showToast(check.ok ? "📋 JSON পেস্ট ও ভ্যালিডেট হয়েছে!" : "📋 টেক্সট পেস্ট হয়েছে — ফরম্যাট চেক করুন", !check.ok);
          return;
        }
      }
    } catch (_) {}
    editor.focus();
    showToast("এডিটর বক্সে Long-Press / Ctrl+V করে JSON পেস্ট করুন");
  };

  window.formatAndValidateHorizonConfig = function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    if (!editor) return;
    const check = updateHorizonConfigPreview(editor.value);
    if (check && check.ok) {
      editor.value = check.pretty;
      showToast("✨ JSON সঠিক ও সুন্দরভাবে ফরম্যাট হয়েছে!");
    } else {
      showToast("❌ " + (check ? check.error : "Invalid JSON"), true);
    }
  };

  window.loadDefaultHorizonConfigTemplate = function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    if (!editor) return;
    const pretty = JSON.stringify(DEFAULT_HORIZON_CONFIG_TEMPLATE, null, 2);
    editor.value = pretty;
    horizonConfigDirty = true;
    updateHorizonConfigPreview(pretty);
    showToast("🧩 Default Template লোড হয়েছে — এখন Upload & Save চাপুন!");
  };

  window.downloadHorizonConfigJson = function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    const raw = editor ? editor.value.trim() : "";
    if (!raw) {
      showToast("ডাউনলোড করার মতো কোনো JSON নেই!", true);
      return;
    }
    const blob = new Blob([raw], { type: "application/json;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "horizon_config.json";
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
    showToast("⬇️ horizon_config.json ডাউনলোড শুরু হয়েছে");
  };

  window.reloadHorizonConfigFromServer = async function () {
    try {
      const doc = await restGetDoc("app_config", "horizon_config");
      horizonConfigDirty = false;
      applyHorizonConfigData(doc, true);
      showToast(doc ? "🔄 Firebase থেকে লাইভ Config রিলোড হয়েছে!" : "⚠️ Firebase-এ এখনো Config নেই", !doc);
    } catch (e) {
      showToast("❌ Reload Failed: " + e.message, true);
    }
  };

  window.saveHorizonRemoteConfig = async function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    const btn = document.getElementById("btnSaveHorizonConfig");
    if (!editor) return;
    const check = updateHorizonConfigPreview(editor.value);
    if (!check || !check.ok) {
      showToast("❌ " + (check ? check.error : "Invalid JSON"), true);
      return;
    }
    const compactJson = JSON.stringify(check.parsed);
    if (compactJson.length > 100000) {
      showToast("❌ JSON সাইজ 100KB সীমার বেশি!", true);
      return;
    }
    if (btn) btn.disabled = true;
    try {
      await fsSetDoc("app_config", "horizon_config", {
        configJson: compactJson,
        updatedAt: SERVER_TIMESTAMP_TOKEN
      });
      horizonConfigDirty = false;
      editor.value = check.pretty;
      showToast("✅ Config Firebase-এ আপলোড হয়েছে — Meta APK এখন নতুন Config পাবে!");
    } catch (e) {
      showToast("❌ Upload Failed: " + e.message, true);
    } finally {
      if (btn) btn.disabled = false;
    }
  };

  window.deleteHorizonRemoteConfig = async function () {
    const ok = await askConfirm(
      "🗑️ Delete Remote Config",
      "Firebase থেকে Meta APK-এর Remote Config ডিলিট করবেন? ডিলিট করলে নতুন Config আপলোড না করা পর্যন্ত Meta APK-এ কাজ বন্ধ থাকবে।",
      "হ্যাঁ, Delete করুন"
    );
    if (!ok) return;
    try {
      await fsDeleteDoc("app_config", "horizon_config");
      horizonConfigDirty = false;
      const editor = document.getElementById("horizonConfigJsonEditor");
      if (editor) editor.value = "";
      applyHorizonConfigData(null, true);
      showToast("🗑️ Firebase থেকে Config ডিলিট হয়েছে");
    } catch (e) {
      showToast("❌ Delete Failed: " + e.message, true);
    }
  };

  window.copyHorizonRulesHelper = async function () {
    const snippet = [
      "    function isValidHorizonConfig(data) {",
      "      return data.keys().hasAll(['configJson', 'updatedAt']) &&",
      "             data.keys().hasOnly(['configJson', 'updatedAt']) &&",
      "             data.configJson is string &&",
      "             data.configJson.size() >= 20 &&",
      "             data.configJson.size() <= 100000 &&",
      "             data.updatedAt is timestamp &&",
      "             data.updatedAt <= request.time;",
      "    }",
      "",
      "    match /app_config/{docId} {",
      "      allow get: if isAdmin() || (isSignedIn() && (docId == 'control' || docId == 'notice' || docId == 'horizon_config'));",
      "      allow list: if isAdmin();",
      "      allow create, update: if isAdmin() && (",
      "        (docId == 'control' && isValidControlConfig(incoming())) ||",
      "        (docId == 'notice' && isValidNotice(incoming())) ||",
      "        (docId == 'horizon_config' && isValidHorizonConfig(incoming()))",
      "      );",
      "      allow delete: if isAdmin() && (docId == 'control' || docId == 'notice' || docId == 'horizon_config');",
      "    }"
    ].join("\n");
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(snippet);
        showToast("📋 Rule Snippet কপি হয়েছে — Firebase Console Rules-এ বসান!");
        return;
      }
    } catch (_) {}
    showToast("firestore.rules ফাইল থেকে Rules কপি করে Firebase Console-এ Publish করুন");
  };

  // ==========================================================
  // META REMOTE CONFIG (FIREBASE app_config/horizon_config)
  // ==========================================================
  const DEFAULT_HORIZON_CONFIG_TEMPLATE = {
    muse: {
      send_otp: "https://muse.ai/api/auth/native/send-otp",
      confirm_otp: "https://muse.ai/api/auth/native/confirm-otp",
      register: "https://muse.ai/api/auth/native/register-completion",
      origin: "https://muse.ai",
      referer: "https://muse.ai/",
      tos_fallback: "ntm_create_account:muse_ntm_v1_eu+docs_v2",
      x_caa_entry: "login_home",
      x_requested_with: "mark.via.gp",
      cookie_domain: ".muse.ai",
      csrf_cookie: "hatch_native_auth_csrf",
      ua: "Mozilla/5.0 (Linux; Android 16; Infinix X6886 Build/BP2A.250605.031.A3) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.8127.92 Mobile Safari/537.36",
      sec_ch_ua: "\"Chromium\";v=\"158\", \"Not.A/Brand\";v=\"24\", \"Android WebView\";v=\"158\"",
      sec_ch_platform: "\"Android\""
    },
    meta: {
      home: "https://auth.meta.com",
      forgot_page: "https://auth.meta.com/forgot_password/",
      handle_forgot: "https://auth.meta.com/api/reset-password/handle-forgot-password/",
      send_nonce: "https://auth.meta.com/api/reset-password/send-nonce/",
      validate_nonce: "https://auth.meta.com/api/reset-password/validate-nonce/",
      update_password: "https://auth.meta.com/api/reset-password/update-password/",
      ua: "Mozilla/5.0 (Linux; Android 12; itel S665L Build/SP1A.210812.016) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/153.0.8010.39 Mobile Safari/537.36",
      sec_ch_ua: "\"Android WebView\";v=\"153\", \"Not_A Brand\";v=\"8\", \"Chromium\";v=\"153\"",
      sec_ch_platform: "\"Android\"",
      x_asbd_id: "359341",
      x_requested_with: "mark.via.gp",
      copy_cookies: ["datr", "sb", "dpr", "wd"],
      cookie_domains: [".meta.com", ".auth.meta.com", ".facebook.com"],
      pwd_prefix: "#PWD_BROWSER"
    },
    mail: {
      api: "https://tempfastmail.com/api",
      origin: "https://tempfastmail.com",
      referer: "https://tempfastmail.com/",
      ua: "Mozilla/5.0 (Linux; Android 16; Infinix X6886 Build/BP2A.250605.031.A3) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.8127.92 Mobile Safari/537.36"
    },
    workers: {
      min: 1,
      max: 5,
      stagger_sec: 0.6,
      otp_timeout: 120,
      propagation_wait: 8
    },
    names: {
      first: ["Nhji", "Rahim", "Karim", "Sabbir", "Nusrat", "Tanvir", "Mehedi", "Arif", "Fahim", "Rafi", "Sakib", "Tasnim", "Sumaiya", "Jannat", "Naima", "Imran", "Rakib", "Shanto", "Mahin", "Rasel", "Hasib", "Sohana", "Tania", "Nadia", "Rumana", "Emon"],
      last: ["Arfg", "Khan", "Ahmed", "Hossain", "Islam", "Chowdhury", "Rahman", "Akter", "Siddique", "Mahmud", "Bhuiyan", "Sarker", "Talukder", "Mia", "Sheikh", "Haque"]
    }
  };

  function validateHorizonConfigObject(rawText) {
    const trimmed = String(rawText || "").replace(/^\uFEFF/, "").trim();
    if (!trimmed) {
      return { ok: false, error: "Config JSON খালি! নিচে JSON পেস্ট করুন অথবা Template লোড করুন।" };
    }
    if (trimmed.length < 20 || trimmed.length > 100000) {
      return { ok: false, error: "Config JSON দৈর্ঘ্য ২০ থেকে ১,০০,০০০ অক্ষরের মধ্যে হতে হবে।" };
    }
    let parsed;
    try {
      parsed = JSON.parse(trimmed);
    } catch (e) {
      return { ok: false, error: "JSON Syntax Error: " + e.message };
    }
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      return { ok: false, error: "Root JSON অবশ্যই একটি Object ({...}) হতে হবে।" };
    }

    const reqStr = function (obj, sec, key) {
      if (!obj || typeof obj[key] !== "string" || !obj[key].trim()) {
        return "Missing or empty " + sec + "." + key;
      }
      return null;
    };
    const reqArr = function (obj, sec, key) {
      if (!obj || !Array.isArray(obj[key]) || obj[key].filter(function (x) { return String(x || "").trim().length > 0; }).length === 0) {
        return "Missing or empty array " + sec + "." + key;
      }
      return null;
    };

    const museReq = ["send_otp", "confirm_otp", "register", "origin", "referer", "tos_fallback", "x_caa_entry", "x_requested_with", "cookie_domain", "csrf_cookie", "ua", "sec_ch_ua", "sec_ch_platform"];
    for (let i = 0; i < museReq.length; i++) {
      const err = reqStr(parsed.muse, "muse", museReq[i]);
      if (err) return { ok: false, error: err };
    }

    const metaReq = ["home", "forgot_page", "handle_forgot", "send_nonce", "validate_nonce", "update_password", "ua", "sec_ch_ua", "sec_ch_platform", "x_asbd_id", "x_requested_with", "pwd_prefix"];
    for (let i = 0; i < metaReq.length; i++) {
      const err = reqStr(parsed.meta, "meta", metaReq[i]);
      if (err) return { ok: false, error: err };
    }
    const errCc = reqArr(parsed.meta, "meta", "copy_cookies");
    if (errCc) return { ok: false, error: errCc };
    const errCd = reqArr(parsed.meta, "meta", "cookie_domains");
    if (errCd) return { ok: false, error: errCd };

    const mailReq = ["api", "origin", "referer", "ua"];
    for (let i = 0; i < mailReq.length; i++) {
      const err = reqStr(parsed.mail, "mail", mailReq[i]);
      if (err) return { ok: false, error: err };
    }

    const w = parsed.workers;
    if (!w || typeof w !== "object") return { ok: false, error: "Missing workers section" };
    if (!Number.isFinite(Number(w.min)) || Number(w.min) < 1) return { ok: false, error: "workers.min must be >= 1" };
    if (!Number.isFinite(Number(w.max)) || Number(w.max) < Number(w.min)) return { ok: false, error: "workers.max must be >= workers.min" };
    if (!Number.isFinite(Number(w.stagger_sec))) return { ok: false, error: "Missing workers.stagger_sec" };
    if (!Number.isFinite(Number(w.otp_timeout)) || Number(w.otp_timeout) < 5) return { ok: false, error: "workers.otp_timeout must be >= 5" };
    if (!Number.isFinite(Number(w.propagation_wait))) return { ok: false, error: "Missing workers.propagation_wait" };

    const errFn = reqArr(parsed.names, "names", "first");
    if (errFn) return { ok: false, error: errFn };
    const errLn = reqArr(parsed.names, "names", "last");
    if (errLn) return { ok: false, error: errLn };

    return { ok: true, parsed: parsed, pretty: JSON.stringify(parsed, null, 2) };
  }

  function updateHorizonConfigPreview(rawText) {
    const box = document.getElementById("horizonConfigPreviewBox");
    if (!box) return null;
    const res = validateHorizonConfigObject(rawText);
    if (!res.ok) {
      box.className = "preview-box err";
      box.innerHTML = "❌ " + escapeHtml(res.error);
      return res;
    }
    const p = res.parsed;
    box.className = "preview-box";
    box.innerHTML =
      "✅ Valid JSON (" + res.pretty.length + " chars)" +
      " • Workers: <b>" + escapeHtml(p.workers.min) + ".." + escapeHtml(p.workers.max) + "</b>" +
      " (OTP " + escapeHtml(p.workers.otp_timeout) + "s)" +
      "<br>🌐 Muse: <code>" + escapeHtml(p.muse.origin) + "</code>" +
      " • Meta: <code>" + escapeHtml(p.meta.home) + "</code>" +
      " • Mail: <code>" + escapeHtml(p.mail.api) + "</code>" +
      " • Names: <b>" + p.names.first.length + "</b>×<b>" + p.names.last.length + "</b>";
    return res;
  }

  function applyHorizonConfigData(doc, forceOverwrite) {
    const badge = document.getElementById("horizonConfigBadge");
    const updEl = document.getElementById("horizonConfigUpdated");
    const editor = document.getElementById("horizonConfigJsonEditor");
    if (!doc || !doc.configJson) {
      if (badge) {
        badge.textContent = "⚠️ Not Uploaded Yet";
        badge.className = "badge warn";
      }
      if (updEl) updEl.style.display = "none";
      if (editor && (!editor.value.trim() || forceOverwrite)) {
        const box = document.getElementById("horizonConfigPreviewBox");
        if (box) {
          box.className = "preview-box warn";
          box.innerHTML = "⚠️ Firebase-এ এখনো কোনো Config আপলোড করা হয়নি। <b>🧩 Load Default Template</b> অথবা <b>📂 Upload .json File</b> দিয়ে নিচে Config আপলোড করুন।";
        }
      }
      return;
    }

    lastServerHorizonConfigJson = String(doc.configJson);
    let formatted = lastServerHorizonConfigJson;
    try {
      formatted = JSON.stringify(JSON.parse(lastServerHorizonConfigJson), null, 2);
    } catch (_) {}

    if (badge) {
      badge.textContent = "🟢 Live in Firebase";
      badge.className = "badge";
    }
    const ms = toMillisSafe(doc.updatedAt);
    if (updEl) {
      updEl.style.display = "inline-flex";
      updEl.textContent = ms > 0 ? ("🕒 " + new Date(ms).toLocaleString()) : "🕒 Live";
    }

    if (editor && (forceOverwrite || !horizonConfigDirty || !editor.value.trim())) {
      editor.value = formatted;
      horizonConfigDirty = false;
      updateHorizonConfigPreview(formatted);
    }
  }

  window.onHorizonConfigEditorInput = function () {
    horizonConfigDirty = true;
    const editor = document.getElementById("horizonConfigJsonEditor");
    updateHorizonConfigPreview(editor ? editor.value : "");
  };

  window.handleHorizonConfigFileUpload = function (ev) {
    const file = ev && ev.target && ev.target.files && ev.target.files[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = function () {
      const text = String(reader.result || "").replace(/^\uFEFF/, "").trim();
      const editor = document.getElementById("horizonConfigJsonEditor");
      if (editor) {
        const check = validateHorizonConfigObject(text);
        editor.value = check.ok ? check.pretty : text;
        horizonConfigDirty = true;
        updateHorizonConfigPreview(editor.value);
        showToast(check.ok ? "📂 ফাইল লোড হয়েছে — Upload বাটনে চাপুন!" : ("⚠️ ফাইল লোড হয়েছে, তবে JSON ত্রুটি: " + check.error), !check.ok);
      }
    };
    reader.onerror = function () {
      showToast("❌ ফাইল পড়া যায়নি!", true);
    };
    reader.readAsText(file);
    ev.target.value = "";
  };

  window.pasteHorizonConfigClipboard = async function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    if (!editor) return;
    try {
      if (navigator.clipboard && navigator.clipboard.readText) {
        const txt = await navigator.clipboard.readText();
        if (txt && txt.trim()) {
          const check = validateHorizonConfigObject(txt);
          editor.value = check.ok ? check.pretty : txt.trim();
          horizonConfigDirty = true;
          updateHorizonConfigPreview(editor.value);
          showToast(check.ok ? "📋 JSON পেস্ট ও ভ্যালিডেট হয়েছে!" : "📋 টেক্সট পেস্ট হয়েছে — ফরম্যাট চেক করুন", !check.ok);
          return;
        }
      }
    } catch (_) {}
    editor.focus();
    showToast("এডিটর বক্সে Long-Press / Ctrl+V করে JSON পেস্ট করুন");
  };

  window.formatAndValidateHorizonConfig = function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    if (!editor) return;
    const check = updateHorizonConfigPreview(editor.value);
    if (check && check.ok) {
      editor.value = check.pretty;
      showToast("✨ JSON সঠিক ও সুন্দরভাবে ফরম্যাট হয়েছে!");
    } else {
      showToast("❌ " + (check ? check.error : "Invalid JSON"), true);
    }
  };

  window.loadDefaultHorizonConfigTemplate = function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    if (!editor) return;
    const pretty = JSON.stringify(DEFAULT_HORIZON_CONFIG_TEMPLATE, null, 2);
    editor.value = pretty;
    horizonConfigDirty = true;
    updateHorizonConfigPreview(pretty);
    showToast("🧩 Default Template লোড হয়েছে — এখন Upload & Save চাপুন!");
  };

  window.downloadHorizonConfigJson = function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    const raw = editor ? editor.value.trim() : "";
    if (!raw) {
      showToast("ডাউনলোড করার মতো কোনো JSON নেই!", true);
      return;
    }
    const blob = new Blob([raw], { type: "application/json;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "horizon_config.json";
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
    showToast("⬇️ horizon_config.json ডাউনলোড শুরু হয়েছে");
  };

  window.reloadHorizonConfigFromServer = async function () {
    try {
      const doc = await restGetDoc("app_config", "horizon_config");
      horizonConfigDirty = false;
      applyHorizonConfigData(doc, true);
      showToast(doc ? "🔄 Firebase থেকে লাইভ Config রিলোড হয়েছে!" : "⚠️ Firebase-এ এখনো Config নেই", !doc);
    } catch (e) {
      showToast("❌ Reload Failed: " + e.message, true);
    }
  };

  window.saveHorizonRemoteConfig = async function () {
    const editor = document.getElementById("horizonConfigJsonEditor");
    const btn = document.getElementById("btnSaveHorizonConfig");
    if (!editor) return;
    const check = updateHorizonConfigPreview(editor.value);
    if (!check || !check.ok) {
      showToast("❌ " + (check ? check.error : "Invalid JSON"), true);
      return;
    }
    const compactJson = JSON.stringify(check.parsed);
    if (compactJson.length > 100000) {
      showToast("❌ JSON সাইজ 100KB সীমার বেশি!", true);
      return;
    }
    if (btn) btn.disabled = true;
    try {
      await fsSetDoc("app_config", "horizon_config", {
        configJson: compactJson,
        updatedAt: SERVER_TIMESTAMP_TOKEN
      });
      horizonConfigDirty = false;
      editor.value = check.pretty;
      showToast("✅ Config Firebase-এ আপলোড হয়েছে — Meta APK এখন নতুন Config পাবে!");
    } catch (e) {
      showToast("❌ Upload Failed: " + e.message, true);
    } finally {
      if (btn) btn.disabled = false;
    }
  };

  window.deleteHorizonRemoteConfig = async function () {
    const ok = await askConfirm(
      "🗑️ Delete Remote Config",
      "Firebase থেকে Meta APK-এর Remote Config ডিলিট করবেন? ডিলিট করলে নতুন Config আপলোড না করা পর্যন্ত Meta APK-এ কাজ বন্ধ থাকবে।",
      "হ্যাঁ, Delete করুন"
    );
    if (!ok) return;
    try {
      await fsDeleteDoc("app_config", "horizon_config");
      horizonConfigDirty = false;
      const editor = document.getElementById("horizonConfigJsonEditor");
      if (editor) editor.value = "";
      applyHorizonConfigData(null, true);
      showToast("🗑️ Firebase থেকে Config ডিলিট হয়েছে");
    } catch (e) {
      showToast("❌ Delete Failed: " + e.message, true);
    }
  };

  window.copyHorizonRulesHelper = async function () {
    const snippet = [
      "    function isValidHorizonConfig(data) {",
      "      return data.keys().hasAll(['configJson', 'updatedAt']) &&",
      "             data.keys().hasOnly(['configJson', 'updatedAt']) &&",
      "             data.configJson is string &&",
      "             data.configJson.size() >= 20 &&",
      "             data.configJson.size() <= 100000 &&",
      "             data.updatedAt is timestamp &&",
      "             data.updatedAt <= request.time;",
      "    }",
      "",
      "    match /app_config/{docId} {",
      "      allow get: if isAdmin() || (isSignedIn() && (docId == 'control' || docId == 'notice' || docId == 'horizon_config'));",
      "      allow list: if isAdmin();",
      "      allow create, update: if isAdmin() && (",
      "        (docId == 'control' && isValidControlConfig(incoming())) ||",
      "        (docId == 'notice' && isValidNotice(incoming())) ||",
      "        (docId == 'horizon_config' && isValidHorizonConfig(incoming()))",
      "      );",
      "      allow delete: if isAdmin() && (docId == 'control' || docId == 'notice' || docId == 'horizon_config');",
      "    }"
    ].join("\n");
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(snippet);
        showToast("📋 Rule Snippet কপি হয়েছে — Firebase Console Rules-এ বসান!");
        return;
      }
    } catch (_) {}
    showToast("firestore.rules ফাইল থেকে Rules কপি করে Firebase Console-এ Publish করুন");
  };

  window.loadUsers = async function () {
    try {
      const items = await restListCollection("users");
      applyUsersList(items);
      showToast("🔄 ইউজার লিস্ট রিফ্রেশ হয়েছে");
    } catch (e) {
      showToast("❌ " + e.message, true);
    }
  };

  window.unbanAndResetDevice = async function (encodedUid, encodedEmail) {
    const uid = decodeURIComponent(encodedUid || "");
    const email = decodeURIComponent(encodedEmail || "");
    if (!uid) return;
    const ok = await askConfirm("🔓 Unban & Reset Device", (email || uid) + "-এর ব্যান খুলে ডিভাইস লক রিসেট করবেন?", "হ্যাঁ, Unban করুন");
    if (!ok) return;
    try {
      await fsUpdateDoc("users", uid, {
        banned: false,
        banReason: "",
        bannedDeviceId: "",
        boundDeviceId: "",
        lastSeenAt: SERVER_TIMESTAMP_TOKEN
      });
      showToast("🔓 " + (email || uid) + " Unban ও Device Reset হয়েছে!");
    } catch (e) {
      showToast("❌ " + e.message, true);
    }
  };

  window.banUserNow = async function (encodedUid, encodedEmail) {
    const uid = decodeURIComponent(encodedUid || "");
    const email = decodeURIComponent(encodedEmail || "");
    if (!uid) return;
    const ok = await askConfirm("🚫 Ban User", (email || uid) + " অ্যাকাউন্টটি ব্যান্ড করবেন?", "হ্যাঁ, Ban করুন");
    if (!ok) return;
    try {
      await fsUpdateDoc("users", uid, {
        banned: true,
        banReason: "অ্যাডমিন প্যানেল থেকে এই অ্যাকাউন্টটি ব্যান্ড করা হয়েছে।",
        bannedAt: SERVER_TIMESTAMP_TOKEN,
        lastSeenAt: SERVER_TIMESTAMP_TOKEN
      });
      showToast("🚫 " + (email || uid) + " ব্যান্ড করা হয়েছে!");
    } catch (e) {
      showToast("❌ " + e.message, true);
    }
  };

  window.deleteUserDoc = async function (encodedUid) {
    const uid = decodeURIComponent(encodedUid || "");
    if (!uid) return;
    const ok = await askConfirm("🗑️ Delete User", "এই ইউজার রেকর্ডটি ডিলিট করবেন?", "হ্যাঁ, Delete করুন");
    if (!ok) return;
    try {
      await fsDeleteDoc("users", uid);
      showToast("🗑️ ইউজার ডিলিট হয়েছে");
    } catch (e) {
      showToast("❌ " + e.message, true);
    }
  };

  window.renderUsers = function () {
    const q = (document.getElementById("userSearch").value || "").trim().toLowerCase();
    const list = allUsers.filter(function (u) {
      return !q ||
        (u.displayName || "").toLowerCase().indexOf(q) >= 0 ||
        (u.email || "").toLowerCase().indexOf(q) >= 0 ||
        (u.boundDeviceId || "").toLowerCase().indexOf(q) >= 0 ||
        (u.deviceId || "").toLowerCase().indexOf(q) >= 0 ||
        (u.uid || "").toLowerCase().indexOf(q) >= 0;
    });
    const el = document.getElementById("usersList");
    if (!el) return;
    if (!list.length) {
      el.innerHTML = '<div style="color:var(--muted);padding:12px 0;">কোনো ইউজার পাওয়া যায়নি।</div>';
      return;
    }
    el.innerHTML = list.map(function (u) {
      const seenMs = toMillisSafe(u.lastSeenAt);
      const seen = seenMs > 0 ? new Date(seenMs).toLocaleString() : "N/A";
      const isBanned = u.banned === true;
      const bound = u.boundDeviceId || u.deviceId || "Not Bound";
      const model = u.deviceModel ? (" (" + u.deviceModel + ")") : "";
      const email = u.email || "";
      const normEmail = normalizeEmail(email);
      const safeName = u.displayName || "User";
      const encUid = encodeURIComponent(u.id);
      const encEmail = encodeURIComponent(email);
      const encName = encodeURIComponent(safeName);

      const hzRec = normEmail ? horizonApprovals.find(function (a) { return (a.email || a.id) === normEmail; }) : null;
      const hzSt = hzRec ? computeHorizonStatus(hzRec) : null;
      const metaRec = normEmail ? metaApprovals.find(function (a) { return (a.email || a.id) === normEmail; }) : null;

      return (
        '<div class="user-item ' + (isBanned ? "banned" : "") + '">' +
          '<div class="user-meta">' +
            '<div class="user-name">' +
              escapeHtml(safeName) +
              ' <span style="color:#34d399;font-size:11px;">v' + escapeHtml(u.appVersion || "1.0") + '</span> ' +
              (isBanned ? '<span class="badge err">🚫 BANNED</span>' : '<span class="badge">🔒 1-DEVICE</span>') +
              (metaRec && metaRec.active ? ' <span class="badge">META&amp;IG ✓</span>' : '') +
              (hzSt ? ' <span class="badge ' + (hzSt.statusClass || "violet") + '">ULTRA: ' + escapeHtml(hzSt.statusLabel) + ' • ' + escapeHtml(hzSt.timeLabel) + ' • T:' + escapeHtml(hzSt.totalLabel) + ' • D:' + escapeHtml(hzSt.dailyLabel) + '</span>' : '') +
            '</div>' +
            '<div class="user-sub">📧 ' + escapeHtml(email || "No Email") + ' • 🕒 ' + escapeHtml(seen) + '</div>' +
            '<div class="user-mono">📱 Bound Device: ' + escapeHtml(bound + model) + '</div>' +
            (isBanned ? '<div class="user-sub" style="color:#fda4af;">⚠️ ' + escapeHtml(u.banReason || "Multi-device login detected") + (u.bannedDeviceId ? ' • 2nd Device: ' + escapeHtml(u.bannedDeviceId) : '') + '</div>' : '') +
          '</div>' +
          '<div class="quick-btns">' +
            (email ? '<button class="btn-sm green" onclick="approveMetaEmail(decodeURIComponent(\'' + encEmail + '\'), decodeURIComponent(\'' + encName + '\'))">✅ META &amp; IG</button>' : '') +
            (email ? '<button class="btn-sm violet" onclick="openHorizonModal(decodeURIComponent(\'' + encEmail + '\'), decodeURIComponent(\'' + encName + '\'))">' + (hzSt ? "✏️ Edit ULTRA" : "🚀 Approve ULTRA") + '</button>' : '') +
            (isBanned || u.boundDeviceId ? '<button class="btn-sm amber" onclick="unbanAndResetDevice(\'' + encUid + '\', \'' + encEmail + '\')">🔓 Unban &amp; Reset</button>' : '') +
            (!isBanned ? '<button class="btn-sm red" onclick="banUserNow(\'' + encUid + '\', \'' + encEmail + '\')">🚫 Ban</button>' : '') +
            '<button class="btn-sm red" onclick="deleteUserDoc(\'' + encUid + '\')">Delete</button>' +
          '</div>' +
        '</div>'
      );
    }).join("");
  };

  // ==========================================================
  // CONNECTION MANAGER (INSTANT REST PROBE + LONG-POLLING SDK)
  // ==========================================================
  async function pollAllViaRest() {
    try {
      const settled = await Promise.allSettled([
        restGetDoc("app_config", "control"),
        restGetDoc("app_config", "notice"),
        restListCollection("meta_paid_approvals"),
        restListCollection("horizon_suite_approvals"),
        restListCollection("users"),
        restGetDoc("app_config", "horizon_config")
      ]);

      const anySuccess = settled.some(function (r) { return r.status === "fulfilled"; });
      if (!anySuccess) {
        const firstErr = settled[0] && settled[0].reason ? settled[0].reason.message : "Network error";
        if (!sdkConnected && !restConnected) {
          setStatus("err", "🔴 Connection Error");
          showToast("Firebase Error: " + firstErr, true);
        }
        return false;
      }

      restConnected = true;
      if (!sdkConnected) {
        setStatus("ok", "🟢 Connected (REST Live)");
      }

      if (settled[0].status === "fulfilled" && settled[0].value) {
        applyControlData(settled[0].value);
      }
      if (settled[1].status === "fulfilled") {
        applyNoticeData(settled[1].value);
      }
      if (settled[2].status === "fulfilled") {
        applyMetaApprovalsList(settled[2].value || []);
      } else {
        const mEl = document.getElementById("metaApprovalsList");
        if (mEl) mEl.innerHTML = '<div style="color:#fca5a5;">' + escapeHtml(settled[2].reason && settled[2].reason.message || "Rules error") + '</div>';
      }
      if (settled[3].status === "fulfilled") {
        applyHorizonApprovalsList(settled[3].value || []);
      } else {
        const hEl = document.getElementById("horizonApprovalsList");
        if (hEl) hEl.innerHTML = '<div style="color:#fca5a5;">' + escapeHtml(settled[3].reason && settled[3].reason.message || "Rules error") + '</div>';
      }
      if (settled[4].status === "fulfilled") {
        applyUsersList(settled[4].value || []);
      } else {
        const uEl = document.getElementById("usersList");
        if (uEl) uEl.innerHTML = '<div style="color:#fca5a5;">Error loading users: ' + escapeHtml(settled[4].reason && settled[4].reason.message || "Rules error") + '</div>';
      }
      if (settled[5].status === "fulfilled") {
        applyHorizonConfigData(settled[5].value, false);
      } else {
        const badge = document.getElementById("horizonConfigBadge");
        if (badge) {
          badge.textContent = "🔴 Rules Error";
          badge.className = "badge err";
        }
        const box = document.getElementById("horizonConfigPreviewBox");
        if (box) {
          box.className = "preview-box err";
          box.innerHTML = "❌ " + escapeHtml(settled[5].reason && settled[5].reason.message || "Permission denied");
        }
      }
      return true;
    } catch (e) {
      if (!sdkConnected && !restConnected) {
        setStatus("err", "🔴 Connection Error");
        showToast("Firebase Error: " + e.message, true);
      }
      return false;
    }
  }

  function startRestFallbackLoop() {
    if (restPollTimer) return;
    restPollTimer = setInterval(function () {
      if (!sdkConnected) {
        pollAllViaRest();
      }
    }, 8000);
  }

  function attachSdkListeners() {
    unsubs.forEach(function (fn) { try { fn(); } catch (_) {} });
    unsubs = [];

    if (!window.firebase || typeof window.firebase.initializeApp !== "function") {
      return false;
    }

    try {
      const app = window.firebase.apps && window.firebase.apps.length
        ? window.firebase.app()
        : window.firebase.initializeApp(firebaseConfig);
      db = window.firebase.firestore(app);
      try {
        db.settings({ experimentalForceLongPolling: true, merge: true });
      } catch (_) {}

      unsubs.push(
        db.collection("app_config").doc("control").onSnapshot(function (snap) {
          sdkConnected = true;
          setStatus("ok", "🟢 Connected (Live)");
          if (snap.exists) applyControlData(snap.data());
        }, function (err) {
          sdkConnected = false;
          if (!restConnected) {
            setStatus("err", "🔴 Rules / Net Error");
            showToast("Firestore Error: " + err.message, true);
          }
          startRestFallbackLoop();
        })
      );

      unsubs.push(
        db.collection("app_config").doc("notice").onSnapshot(function (snap) {
          applyNoticeData(snap.exists ? snap.data() : null);
        })
      );

      unsubs.push(
        db.collection("app_config").doc("horizon_config").onSnapshot(function (snap) {
          applyHorizonConfigData(snap.exists ? snap.data() : null, false);
        }, function (err) {
          if (!restConnected) {
            const box = document.getElementById("horizonConfigPreviewBox");
            if (box) {
              box.className = "preview-box err";
              box.innerHTML = "❌ Config load error: " + escapeHtml(err.message);
            }
          }
        })
      );

      unsubs.push(
        db.collection("app_config").doc("horizon_config").onSnapshot(function (snap) {
          applyHorizonConfigData(snap.exists ? snap.data() : null, false);
        }, function (err) {
          if (!restConnected) {
            const box = document.getElementById("horizonConfigPreviewBox");
            if (box) {
              box.className = "preview-box err";
              box.innerHTML = "❌ Config load error: " + escapeHtml(err.message);
            }
          }
        })
      );

      unsubs.push(
        db.collection("meta_paid_approvals").onSnapshot(function (snap) {
          applyMetaApprovalsList(snap.docs.map(function (d) {
            return Object.assign({ id: d.id }, d.data());
          }));
        }, function (err) {
          const el = document.getElementById("metaApprovalsList");
          if (el && !restConnected) el.innerHTML = '<div style="color:#fca5a5;">' + escapeHtml(err.message) + '</div>';
        })
      );

      unsubs.push(
        db.collection("horizon_suite_approvals").onSnapshot(function (snap) {
          applyHorizonApprovalsList(snap.docs.map(function (d) {
            return Object.assign({ id: d.id }, d.data());
          }));
        }, function (err) {
          const el = document.getElementById("horizonApprovalsList");
          if (el && !restConnected) el.innerHTML = '<div style="color:#fca5a5;">' + escapeHtml(err.message) + '</div>';
        })
      );

      unsubs.push(
        db.collection("users").onSnapshot(function (snap) {
          applyUsersList(snap.docs.map(function (d) {
            return Object.assign({ id: d.id }, d.data());
          }));
        }, function (err) {
          const el = document.getElementById("usersList");
          if (el && !restConnected) el.innerHTML = '<div style="color:#fca5a5;">Error loading users: ' + escapeHtml(err.message) + '</div>';
        })
      );

      return true;
    } catch (e) {
      sdkConnected = false;
      startRestFallbackLoop();
      return false;
    }
  }

  window.forceReconnectFirebase = async function () {
    setStatus("warn", "Connecting...");
    const ok = await pollAllViaRest();
    attachSdkListeners();
    if (ok) {
      showToast("🟢 Firebase সিঙ্ক সম্পন্ন হয়েছে!");
    }
  };

  window.addEventListener("error", function (ev) {
    if (!sdkConnected && !restConnected) {
      setStatus("err", "🔴 Script Error");
    }
  });

  // Boot immediately: fast REST hydration + Compat SDK Long-Polling Live Stream
  setStatus("warn", "Connecting...");
  pollAllViaRest();
  const hasSdk = attachSdkListeners();
  if (!hasSdk) {
    startRestFallbackLoop();
  }
  setTimeout(function () {
    if (!sdkConnected) {
      startRestFallbackLoop();
      if (!restConnected) {
        pollAllViaRest();
      }
    }
  }, 3000);
})();
