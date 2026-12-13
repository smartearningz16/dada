from __future__ import annotations

# ═══════════════════════════════════════════════════════
#   AUTO-INSTALL
# ═══════════════════════════════════════════════════════

import sys, os, subprocess, importlib

def _pip_install(pkgs):
    names = pkgs if isinstance(pkgs, list) else [pkgs]
    todo = []
    for m, p in names:
        try: importlib.import_module(m)
        except ImportError: todo.append(p)
    for p in todo:
        for extra in ([], ["--break-system-packages"]):
            try:
                subprocess.check_call(
                    [sys.executable, "-m", "pip", "install", "--quiet"] + extra + [p],
                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                break
            except Exception:
                continue

_pip_install([("httpx", "httpx"), ("h2", "h2"), ("selenium", "selenium")])

# ═══════════════════════════════════════════════════════
#   IMPORTS & CONFIG
# ═══════════════════════════════════════════════════════

import re, json, time, random, string, threading, socket, shutil, traceback
import httpx
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

PREFIX = os.environ.get("PREFIX", "/data/data/com.termux/files/usr")

MUSE_HOME_URL          = "https://muse.ai"
MUSE_SEND_OTP_URL      = "https://muse.ai/api/auth/native/send-otp"
MUSE_CONFIRM_OTP_URL   = "https://muse.ai/api/auth/native/confirm-otp" 
MUSE_REGISTER_URL      = "https://muse.ai/api/auth/native/register-completion"

SERVER_HOST            = "0.0.0.0"
PORTS                  = [5000, 5001, 5002, 8000, 8001, 8080, 8081, 8888, 9000, 9090]

UA = ("Mozilla/5.0 (Linux; Android 12; itel S665L Build/SP1A.210812.016) "
      "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.8103.50 Mobile Safari/537.36")

# ═══════════════════════════════════════════════════════
#   HELPERS
# ═══════════════════════════════════════════════════════

def rand_str(n): return "".join(random.choices(string.ascii_letters + string.digits, k=n))

def new_uuid():
    def h(n): return "".join(random.choices("0123456789abcdef", k=n))
    return f"{h(8)}-{h(4)}-{h(4)}-{h(4)}-{h(12)}"

def safe_text(r):
    try:
        c = r.content
        if isinstance(c, bytes): return c.decode("utf-8", errors="ignore")
    except Exception: pass
    try: return r.text
    except Exception: return ""

def safe_json(s):
    try: return json.loads(s)
    except Exception: return None

def merge_cookies(base, new):
    if not new: return base
    parts = [p.strip() for p in base.split(";") if "=" in p]
    cur, order = {}, []
    for p in parts:
        k, v = p.split("=", 1)
        cur[k.strip()] = v.strip(); order.append(k.strip())
    for k, v in new.items():
        if k not in cur: order.append(k)
        cur[k] = v
    return "; ".join(f"{k}={cur[k]}" for k in order)

def collect_cookies(r):
    out = {}
    try:
        for k, v in dict(r.cookies).items(): out[k] = v
    except Exception: pass
    try:
        for hdr in r.headers.get_list("set-cookie"):
            first = hdr.split(";")[0]
            if "=" in first:
                k, v = first.split("=", 1)
                out[k.strip()] = v.strip()
    except Exception: pass
    return out

# ═══════════════════════════════════════════════════════
#   COOKIE STATE
# ═══════════════════════════════════════════════════════

_SESSION_LOCK = threading.Lock()
_SHARED_SESSION = {"csrf": "", "waterfall": "", "cookie_str": "", "ts": 0, "source": "none"}

def new_waterfall():
    return new_uuid()

def session_valid(sess):
    return bool(sess and sess.get("csrf") and sess.get("cookie_str"))

# ═══════════════════════════════════════════════════════
#   MUSE API
# ═══════════════════════════════════════════════════════

def _build_headers(sess, url="", extra=None):
    if not sess or not sess.get("csrf"):
        raise ValueError("CSRF token missing. Please save a valid cookie.")
        
    h = {
        "User-Agent": UA,
        "Accept-Encoding": "gzip, deflate, br, zstd",
        "Content-Type": "application/json",
        "x-hatch-waterfall-id": sess["waterfall"],
        "x-hatch-csrf-token": sess["csrf"],
        "sec-ch-ua-platform": '"Android"',
        "sec-ch-ua": '"Not-A.Brand";v="99", "Android WebView";v="157", "Chromium";v="157"',
        "x-hatch-caa-reg-entry-point": "login_home",
        "sec-ch-ua-mobile": "?1",
        "sec-ch-prefers-color-scheme": "light",
        "origin": MUSE_HOME_URL,
        "x-requested-with": "mark.via.gp",
        "sec-fetch-site": "same-origin",
        "sec-fetch-mode": "cors",
        "sec-fetch-dest": "empty",
        "referer": f"{MUSE_HOME_URL}/",
        "accept-language": "en-US,en;q=0.9",
        "priority": "u=1, i",
        "Cookie": sess["cookie_str"],
    }
    if extra:
        h.update(extra)
    return h

def muse_send_otp(client, sess, email, region="UK"):
    try:
        r = client.post(
            MUSE_SEND_OTP_URL,
            headers=_build_headers(sess, MUSE_SEND_OTP_URL),
            json={"contact_point": email, "region": region})
        body = safe_text(r)
        new_ck = collect_cookies(r)
        if new_ck: sess["cookie_str"] = merge_cookies(sess["cookie_str"], new_ck)
        if r.status_code >= 400:
            return {"ok": False, "message": f"HTTP {r.status_code}: {body[:150]}"}
        parsed = safe_json(body)
        if isinstance(parsed, dict):
            state = parsed.get("registration_state", "")
            if state == "otp_sent":
                return {"ok": True, "state": state, "body": body}
            err = parsed.get("error") or parsed.get("message") or parsed.get("detail")
            if err:
                return {"ok": False, "message": str(err)[:150]}
        return {"ok": True, "body": body}
    except Exception as e:
        return {"ok": False, "message": str(e)[:200]}

def muse_confirm_otp(client, sess, code, email=""):
    code = re.sub(r"\D", "", str(code))
    if len(code) < 4: return {"ok": False, "message": "Invalid code"}
    try:
        r = client.post(
            MUSE_CONFIRM_OTP_URL,
            headers=_build_headers(sess, MUSE_CONFIRM_OTP_URL),
            json={
                "otp_code": code,
                "remember_device": True,
                "supports_muse_link_transparency": True,
                "security_key_related_origins": True
            })
        body = safe_text(r)
        new_ck = collect_cookies(r)
        if new_ck: sess["cookie_str"] = merge_cookies(sess["cookie_str"], new_ck)
        if r.status_code < 400:
            return {"ok": True, "body": body}
        return {"ok": False, "message": f"HTTP {r.status_code}: {body[:150]}"}
    except Exception as e:
        return {"ok": False, "message": str(e)[:200]}

def muse_register_completion(client, sess, first_name, last_name, dob):
    try:
        r = client.post(
            MUSE_REGISTER_URL,
            headers=_build_headers(sess, MUSE_REGISTER_URL),
            json={
                "date_of_birth": dob,
                "first_name": first_name,
                "last_name": last_name,
                "tos_content_version": "ntm_create_account:default_v1_meta_account_v3+docs_v2",
                "remember_device": True
            })
        body = safe_text(r)
        new_ck = collect_cookies(r)
        if new_ck: sess["cookie_str"] = merge_cookies(sess["cookie_str"], new_ck)
        if r.status_code < 400:
            return {"ok": True, "body": body}
        return {"ok": False, "message": f"HTTP {r.status_code}: {body[:150]}"}
    except Exception as e:
        return {"ok": False, "message": str(e)[:200]}

# ═══════════════════════════════════════════════════════
#   FLOW STATE
# ═══════════════════════════════════════════════════════

FLOW_LOCK = threading.Lock()
FLOWS = {}              
CREATED_ACCOUNTS = []   

def new_flow(email, region):
    fid = rand_str(10)
    with FLOW_LOCK:
        FLOWS[fid] = {
            "id": fid, "email": email, "region": region,
            "sess": None, "sent": False, "success": False,
            "message": "Ready", "ts": time.time(), "otp": ""
        }
    return fid

def get_flow(fid):
    with FLOW_LOCK:
        return dict(FLOWS.get(fid, {}))

def update_flow(fid, **kw):
    with FLOW_LOCK:
        if fid in FLOWS:
            FLOWS[fid].update(kw)

def add_created_account(email, otp, region):
    with FLOW_LOCK:
        CREATED_ACCOUNTS.append({
            "email": email, "otp": otp, "region": region, "ts": time.time()
        })

# ═══════════════════════════════════════════════════════
#   HTML UI
# ═══════════════════════════════════════════════════════

PAGE_HTML = r"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1"/>
<title>Muse Creator</title>
<style>
*{box-sizing:border-box;margin:0;padding:0;-webkit-tap-highlight-color:transparent}
body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;
     background:radial-gradient(ellipse at top,#1a1f2e 0%,#0a0c11 60%);
     color:#e7eaf0;min-height:100vh;font-size:13px;padding:14px 12px 30px}
.main{max-width:760px;margin:0 auto}
.title{text-align:center;font-size:22px;font-weight:800;margin-bottom:6px;
       background:linear-gradient(135deg,#60a5fa,#a78bfa);
       -webkit-background-clip:text;-webkit-text-fill-color:transparent}
.sub{text-align:center;color:#8b93a5;font-size:11px;margin-bottom:16px;
     letter-spacing:1px;text-transform:uppercase}
.panel{background:linear-gradient(135deg,rgba(255,255,255,.04),rgba(255,255,255,.01));
       border:1px solid rgba(255,255,255,.07);border-radius:14px;
       padding:14px;margin-bottom:12px}
label{display:block;font-size:10px;color:#8b93a5;margin-bottom:6px;
      text-transform:uppercase;letter-spacing:1px;font-weight:600}
input,select,textarea{width:100%;background:rgba(0,0,0,.4);
      border:1px solid rgba(255,255,255,.08);color:#e7eaf0;
      padding:11px 13px;border-radius:10px;font-size:13px;
      outline:none;font-family:inherit;margin-bottom:10px}
textarea{min-height:80px;font-family:ui-monospace,monospace;font-size:11px;resize:vertical}
input:focus,select:focus,textarea:focus{border-color:#3b82f6}
.btn{width:100%;background:linear-gradient(135deg,#3b82f6,#2563eb);
     color:#fff;border:none;padding:13px;border-radius:10px;font-size:14px;
     font-weight:700;cursor:pointer;font-family:inherit;
     box-shadow:0 4px 14px rgba(59,130,246,.3);margin-bottom:8px;transition:.2s}
.btn:disabled{background:#2a2f3d;color:#5a6272;cursor:not-allowed;box-shadow:none}
.btn.green{background:linear-gradient(135deg,#059669,#047857);
           box-shadow:0 4px 14px rgba(5,150,105,.3)}
.btn.purple{background:linear-gradient(135deg,#a855f7,#7e22ce);
            box-shadow:0 4px 14px rgba(168,85,247,.3)}
.cookie-panel{background:linear-gradient(135deg,rgba(96,165,250,.12),rgba(168,85,247,.08));
              border:1px solid rgba(96,165,250,.4);border-radius:12px;
              padding:12px 14px;margin-bottom:12px}
.cookie-panel h4{font-size:12px;font-weight:800;color:#93c5fd;
                 margin-bottom:8px;display:flex;align-items:center;gap:6px}
.cookie-panel .stat2{display:flex;justify-content:space-between;
                     padding:4px 0;font-size:11px}
.cookie-panel .stat2 .k{color:#8b93a5}
.cookie-panel .stat2 .v{color:#4ade80;font-family:ui-monospace,monospace;font-weight:700}
.flow-card{background:rgba(255,255,255,.03);border:1px solid rgba(255,255,255,.08);
           border-radius:12px;padding:12px;margin-bottom:10px}
.flow-card.success{border-color:rgba(5,150,105,.5);
                   background:linear-gradient(135deg,rgba(5,150,105,.1),rgba(5,150,105,.02))}
.flow-head{display:flex;justify-content:space-between;align-items:center;margin-bottom:8px}
.flow-head .em{font-size:12px;font-weight:700;color:#c9d1e1;word-break:break-all}
.badge{display:inline-block;padding:2px 8px;border-radius:6px;
       font-size:10px;font-weight:800;white-space:nowrap;margin-left:6px}
.badge.sent{background:rgba(245,158,11,.2);color:#fbbf24;border:1px solid rgba(245,158,11,.4)}
.badge.success{background:rgba(5,150,105,.25);color:#4ade80;border:1px solid rgba(5,150,105,.5)}
.row{display:flex;gap:6px;margin-top:6px}
.row input{margin-bottom:0}
.row .btn{margin-bottom:0;flex:0 0 auto;padding:10px 12px;font-size:12px}
.footer{text-align:center;margin-top:22px;padding:14px 0;color:#5a6272;font-size:11px}
.footer .credit{display:inline-block;padding:8px 20px;
  background:linear-gradient(135deg,rgba(96,165,250,.15),rgba(167,139,250,.15));
  border:1px solid rgba(96,165,250,.3);border-radius:20px;
  font-weight:800;letter-spacing:1px}
.footer .credit .by{background:linear-gradient(135deg,#60a5fa,#a78bfa);
  -webkit-background-clip:text;-webkit-text-fill-color:transparent;font-weight:900}
.msg-box{background:rgba(0,0,0,.5);border:1px solid rgba(255,255,255,.08);
         border-radius:10px;padding:10px;font-family:ui-monospace,monospace;
         font-size:11px;line-height:1.5;max-height:200px;overflow-y:auto}
.msg-line{margin-bottom:3px;word-break:break-word}
.msg-line.ok{color:#4ade80}
.msg-line.err{color:#f87171}
.msg-line.info{color:#93c5fd}
.created-panel{background:linear-gradient(135deg,rgba(5,150,105,.15),rgba(5,150,105,.04));
               border:1px solid rgba(5,150,105,.4);border-radius:14px;
               padding:14px;margin-bottom:12px}
.created-panel h4{font-size:13px;font-weight:800;color:#4ade80;
                  margin-bottom:10px;display:flex;justify-content:space-between;align-items:center}
.created-count{background:rgba(5,150,105,.3);color:#4ade80;
               padding:2px 10px;border-radius:20px;font-size:11px;font-weight:800}
.acct-item{background:rgba(0,0,0,.35);border:1px solid rgba(5,150,105,.3);
           border-radius:10px;padding:10px 12px;margin-bottom:8px;position:relative}
.acct-item .idx{position:absolute;top:8px;right:10px;font-size:10px;color:#4ade80;font-weight:800}
.acct-row{display:flex;align-items:center;padding:3px 0;gap:8px}
.acct-row .lbl{color:#8b93a5;font-size:10px;flex-shrink:0;width:50px}
.acct-row .val{color:#e7eaf0;font-family:ui-monospace,monospace;
               font-size:11px;word-break:break-all;flex:1}
.acct-row .val.otp{color:#fbbf24;font-weight:800;font-size:13px;letter-spacing:1px}
.copybtn{background:rgba(59,130,246,.15);color:#93c5fd;
         border:1px solid rgba(59,130,246,.35);
         padding:3px 10px;border-radius:6px;font-size:9px;font-weight:800;
         cursor:pointer;flex-shrink:0;font-family:inherit}
.empty-green{text-align:center;color:#5a6272;padding:18px 10px;font-size:12px}
</style>
</head>
<body>
<div class="main">
  <div class="title">✦ Muse Creator ✦</div>
  <div class="sub">Powered By Arafat 😎😎</div>

  <!-- ═══════ COOKIE PANEL ═══════ -->
  <div class="cookie-panel">
    <h4>🍪 Cookie System</h4>
    <div class="stat2"><span class="k">Status</span><span class="v" id="ckStatus">⏳ Not Set</span></div>
    <div style="margin-top:10px">
      <textarea id="mCookie" placeholder="Paste Full Cookie String here..."></textarea>
      <button class="btn green" onclick="saveManualCookie()" style="font-size:12px;padding:9px">
        💾 Save Cookie
      </button>
    </div>
  </div>

  <!-- ═══════ CREATE FLOW ═══════ -->
  <div class="panel">
    <label>আপনার Email</label>
    <input id="emailInput" type="email" placeholder="you@example.com" autocomplete="off"/>
    <label>Region</label>
    <select id="regionInput">
      <option value="UK" selected>UK 🇬🇧</option>
      <option value="US">US 🇺🇸</option>
      <option value="BD">BD 🇧🇩</option>
    </select>
    <button id="sendBtn" class="btn green" onclick="sendOtpFlow()" style="font-size:13px">
      📨 Send OTP
    </button>
  </div>

  <!-- ═══════ ✅ CREATED ACCOUNTS ═══════ -->
  <div class="created-panel" id="createdPanel">
    <h4>
      <span>✅ Created Accounts</span>
      <span class="created-count" id="createdCount">0</span>
    </h4>
    <button class="btn green" onclick="copyAllCreated()" style="font-size:12px;padding:10px">
      📋 COPY ALL
    </button>
    <div id="createdList">
      <div class="empty-green">এখনো কোনো account তৈরি হয়নি</div>
    </div>
  </div>

  <!-- ═══════ ACTIVE FLOWS ═══════ -->
  <div class="panel">
    <label>📋 Active Emails</label>
    <div id="flowList"><div style="text-align:center;color:#5a6272;padding:20px;font-size:12px">No pending email</div></div>
  </div>

  <!-- ═══════ LOG ═══════ -->
  <div class="panel">
    <label>📜 Live Log</label>
    <div class="msg-box" id="logBox"><div class="msg-line info">Ready. কুকি সেভ করে Email দিন।</div></div>
  </div>

  <div class="footer">
    <div class="credit">Powered By <span class="by">Arafat 😎😎</span></div>
  </div>
</div>

<script>
const $ = (id) => document.getElementById(id);
let flows = [], created = [];

function esc(s){
  return String(s||"").replace(/[&<>"']/g,
    c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#039;"}[c]));
}
function log(msg, level="info"){
  const t = new Date().toLocaleTimeString();
  const div = document.createElement("div");
  div.className = "msg-line " + level;
  div.textContent = `[${t}] ${msg}`;
  $("logBox").appendChild(div);
  $("logBox").scrollTop = $("logBox").scrollHeight;
}
function fbCopy(text, cb){
  const ta = document.createElement("textarea");
  ta.value = text; ta.style.position="fixed"; ta.style.opacity="0";
  document.body.appendChild(ta); ta.select();
  try{ document.execCommand("copy"); cb && cb(); }catch(e){}
  document.body.removeChild(ta);
}
function copyOne(btn, text){
  const done = () => { btn.textContent="✓"; setTimeout(()=>btn.textContent="COPY",900); };
  if(navigator.clipboard?.writeText) navigator.clipboard.writeText(text).then(done).catch(()=>fbCopy(text,done));
  else fbCopy(text, done);
}
function copyAllCreated(){
  if(!created.length){ log("❌ No account to copy", "err"); return; }
  const lines = created.map(a => `${a.email}:${a.otp}`).join("\n");
  const done = () => log(`✅ Copied ${created.length} accounts (email:otp format)`, "ok");
  if(navigator.clipboard?.writeText) navigator.clipboard.writeText(lines).then(done).catch(()=>fbCopy(lines,done));
  else fbCopy(lines, done);
}

// ═══════ COOKIE ═══════
async function refreshCookie(){
  try{
    const r = await fetch("/api/cookie-status");
    const d = await r.json();
    if(d.ready){ $("ckStatus").textContent="✅ Active"; $("ckStatus").className="v"; }
    else { $("ckStatus").textContent="⏳ Not Set"; $("ckStatus").className="v"; }
  }catch(e){}
}
async function saveManualCookie(){
  const ck = $("mCookie").value.trim();
  if(!ck){ log("❌ Cookie string required", "err"); return; }
  try{
    const r = await fetch("/api/cookie-save-manual", {
      method:"POST", headers:{"Content-Type":"application/json"},
      body: JSON.stringify({cookie_str: ck})
    });
    const d = await r.json();
    if(d.ok){ log("💾 Cookie saved!", "ok"); refreshCookie(); $("mCookie").value=""; }
    else log("❌ Save failed: "+(d.error||""), "err");
  }catch(e){ log("Error: "+e.message, "err"); }
}

// ═══════ SEND OTP ═══════
async function sendOtpFlow(){
  const email = $("emailInput").value.trim();
  const region = $("regionInput").value;
  if(!email || !email.includes("@")){ log("❌ Valid email দিন", "err"); return; }
  $("sendBtn").disabled = true;
  $("sendBtn").innerHTML = "⏳ Sending...";
  log("📨 Sending OTP to "+email+" ("+region+")...", "info");
  try{
    const r = await fetch("/api/flow/send-otp", {
      method:"POST", headers:{"Content-Type":"application/json"},
      body: JSON.stringify({email, region})
    });
    const d = await r.json();
    if(d.ok){
      log("✅ OTP sent to "+email, "ok");
      $("emailInput").value = "";
      loadFlows();
    } else {
      log("❌ Send failed: "+(d.message||"unknown"), "err");
    }
  }catch(e){ log("Error: "+e.message, "err"); }
  $("sendBtn").disabled = false;
  $("sendBtn").innerHTML = "📨 Send OTP";
}

// ═══════ CONFIRM & CREATE ═══════
async function confirmOtpFlow(fid){
  const inp = $("otp_"+fid);
  if(!inp) return;
  const otp = inp.value.trim();
  if(!otp || otp.length < 4){ log("❌ Valid OTP দিন", "err"); return; }
  const btn = $("cbtn_"+fid);
  if(btn){ btn.disabled = true; btn.textContent = "⏳"; }
  log("🔐 Confirming OTP & Creating Account...", "info");
  try{
    const r = await fetch("/api/flow/confirm-otp", {
      method:"POST", headers:{"Content-Type":"application/json"},
      body: JSON.stringify({flow_id: fid, otp: otp})
    });
    const d = await r.json();
    if(d.ok){ 
      log("✅ Account created! "+d.email, "ok"); 
      loadCreated();
    } else { 
      log("❌ Failed: "+(d.message||"unknown"), "err"); 
      if(btn){ btn.disabled = false; btn.textContent = "✅ Confirm"; }
    }
    loadFlows();
  }catch(e){ 
    log("Error: "+e.message, "err"); 
    if(btn){ btn.disabled = false; btn.textContent = "✅ Confirm"; }
  }
}

// ═══════ LOAD FLOWS (Manual only, no interval) ═══════
async function loadFlows(){
  try{
    const r = await fetch("/api/flows");
    const d = await r.json();
    flows = d.flows || [];
    renderFlows();
  }catch(e){}
}
function renderFlows(){
  if(!flows.length){
    $("flowList").innerHTML = '<div style="text-align:center;color:#5a6272;padding:20px;font-size:12px">No pending email</div>';
    return;
  }
  $("flowList").innerHTML = flows.map(f => {
    if(f.success){
      return `<div class="flow-card success">
        <div class="flow-head">
          <span class="em">📧 ${esc(f.email)}</span>
          <span class="badge success">Success ✅</span>
        </div>
      </div>`;
    }
    return `<div class="flow-card sent">
      <div class="flow-head">
        <span class="em">📧 ${esc(f.email)}</span>
        <span class="badge sent">OTP Sent ⏳</span>
      </div>
      <div class="row">
        <input id="otp_${f.id}" type="text" inputmode="numeric" placeholder="Enter OTP" onkeydown="if(event.key==='Enter') confirmOtpFlow('${f.id}')"/>
        <button id="cbtn_${f.id}" class="btn green" onclick="confirmOtpFlow('${f.id}')">✅ Confirm</button>
      </div>
    </div>`;
  }).join("");
}

// ═══════ LOAD CREATED ACCOUNTS ═══════
async function loadCreated(){
  try{
    const r = await fetch("/api/created");
    const d = await r.json();
    created = d.accounts || [];
    renderCreated();
  }catch(e){}
}
function renderCreated(){
  $("createdCount").textContent = created.length;
  if(!created.length){
    $("createdList").innerHTML = '<div class="empty-green">এখনো কোনো account তৈরি হয়নি</div>';
    return;
  }
  $("createdList").innerHTML = created.slice().reverse().map((a, i) => {
    const idx = created.length - i;
    const combo = `${a.email}:${a.otp}`;
    return `<div class="acct-item">
      <div class="idx">#${idx}</div>
      <div class="acct-row">
        <span class="lbl">EMAIL</span>
        <span class="val">${esc(a.email)}</span>
        <button class="copybtn" onclick="copyOne(this, '${esc(a.email)}')">COPY</button>
      </div>
      <div class="acct-row">
        <span class="lbl">OTP</span>
        <span class="val otp">${esc(a.otp)}</span>
        <button class="copybtn" onclick="copyOne(this, '${esc(a.otp)}')">COPY</button>
      </div>
      <div class="acct-row">
        <span class="lbl">REGION</span>
        <span class="val">${esc(a.region)}</span>
        <button class="copybtn" onclick="copyOne(this, '${esc(combo)}')">COPY ALL</button>
      </div>
    </div>`;
  }).join("");
}

// ═══════ INIT ═══════
refreshCookie();
loadFlows();
loadCreated();
</script>
</body>
</html>
"""

# ═══════════════════════════════════════════════════════
#   HTTP HANDLER
# ═══════════════════════════════════════════════════════

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a, **k): pass

    def _send(self, code, body, ctype="text/html; charset=utf-8"):
        if isinstance(body, str): body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _json(self, o, c=200):
        self._send(c, json.dumps(o), "application/json")

    def do_GET(self):
        try:
            path = urlparse(self.path).path

            if path in ("/", "/index.html"):
                self._send(200, PAGE_HTML); return

            if path == "/api/cookie-status":
                with _SESSION_LOCK:
                    sess = dict(_SHARED_SESSION)
                self._json({"ready": session_valid(sess)}); return

            if path == "/api/flows":
                with FLOW_LOCK:
                    flows = list(FLOWS.values())
                safe = [{
                    "id": f["id"], "email": f["email"], "sent": f["sent"],
                    "success": f["success"], "otp": f.get("otp","")
                } for f in flows]
                self._json({"flows": safe}); return

            if path == "/api/created":
                with FLOW_LOCK:
                    accs = list(CREATED_ACCOUNTS)
                self._json({"accounts": accs}); return

            self._send(404, "Not Found")
        except Exception:
            pass

    def do_POST(self):
        try:
            path = urlparse(self.path).path
            length = int(self.headers.get("Content-Length", 0))
            raw = self.rfile.read(length) if length else b"{}"
            try: body = json.loads(raw.decode("utf-8") or "{}")
            except Exception: body = {}

            if path == "/api/cookie-save-manual":
                ck = (body.get("cookie_str") or "").strip()
                if not ck:
                    self._json({"ok": False, "error": "Cookie string required"}); return
                
                csrf_match = re.search(r'hatch_native_auth_csrf=([^;]+)', ck)
                if not csrf_match:
                    self._json({"ok": False, "error": "Could not find hatch_native_auth_csrf in cookie"}); return
                
                csrf_val = csrf_match.group(1)
                csrf_clean = csrf_val.split(".")[0]
                
                with _SESSION_LOCK:
                    _SHARED_SESSION.update({
                        "csrf": csrf_clean,
                        "waterfall": new_waterfall(),
                        "cookie_str": re.sub(r'%(?![0-9A-Fa-f]{2})', '%25', ck),
                        "ts": time.time(),
                        "source": "manual",
                    })
                self._json({"ok": True}); return

            if path == "/api/flow/send-otp":
                email = (body.get("email") or "").strip().lower()
                region = (body.get("region") or "UK").strip().upper()
                if region not in ("US","BD","UK"): region = "UK"
                if not email or "@" not in email:
                    self._json({"ok": False, "message": "Invalid email"}); return

                with _SESSION_LOCK:
                    sess = dict(_SHARED_SESSION)
                if not session_valid(sess):
                    self._json({"ok": False, "message": "No cookie. Paste cookie above first."})
                    return

                client = httpx.Client(http1=True, timeout=30.0, verify=False, follow_redirects=True)
                try:
                    r = muse_send_otp(client, sess, email, region)
                finally:
                    try: client.close()
                    except Exception: pass

                if not r.get("ok"):
                    self._json({"ok": False, "message": r.get("message","send-otp failed")})
                    return

                fid = new_flow(email, region)
                update_flow(fid, sess=sess, sent=True, message="OTP Sent")
                self._json({"ok": True, "flow_id": fid, "email": email})
                return

            if path == "/api/flow/confirm-otp":
                fid = (body.get("flow_id") or "").strip()
                otp = re.sub(r"\D", "", str(body.get("otp") or ""))
                f = get_flow(fid)
                if not f or not f.get("sess"):
                    self._json({"ok": False, "message": "Flow not found"}); return
                if len(otp) < 4:
                    self._json({"ok": False, "message": "Invalid OTP"}); return

                sess = f["sess"]
                client = httpx.Client(http1=True, timeout=30.0, verify=False, follow_redirects=True)
                try:
                    # Step 1: Confirm OTP
                    r1 = muse_confirm_otp(client, sess, otp, email=f["email"])
                    if not r1.get("ok"):
                        self._json({"ok": False, "message": r1.get("message","confirm failed")})
                        return
                    
                    # Step 2: Auto Register (Hardcoded Name/Dob from user)
                    r2 = muse_register_completion(client, sess, "Bhai", "Arafat", "2004-11-27")
                    if not r2.get("ok"):
                        self._json({"ok": False, "message": r2.get("message","register failed")})
                        return
                finally:
                    try: client.close()
                    except Exception: pass

                update_flow(fid, success=True, message="Created ✅", otp=otp)
                add_created_account(f["email"], otp, f["region"])
                self._json({"ok": True, "email": f["email"]})
                return

            self._send(404, "Not Found")
        except Exception as e:
            try: self._json({"ok": False, "message": f"Server error: {str(e)[:100]}"})
            except Exception: pass

# ═══════════════════════════════════════════════════════
#   SERVER
# ═══════════════════════════════════════════════════════

def main():
    server = None; chosen = None
    for p in PORTS:
        try:
            server = ThreadingHTTPServer((SERVER_HOST, p), Handler)
            chosen = p
            break
        except OSError:
            continue
            
    if not server:
        print("❌ No free port"); return

    print(f"\n  ✅ Open:  http://localhost:{chosen}\n")
    
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n[!] Stopped")

if __name__ == "__main__":
    main()