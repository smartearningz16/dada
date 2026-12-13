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

_pip_install([
    ("httpx", "httpx"),
    ("h2", "h2"),
])

# ═══════════════════════════════════════════════════════
#   IMPORTS
# ═══════════════════════════════════════════════════════

import re, json, time, random, string, threading, socket, shutil, traceback
import httpx
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

# ═══════════════════════════════════════════════════════
#   🌐 LINKS
# ═══════════════════════════════════════════════════════

META_HOME             = "https://auth.meta.com"
META_FORGOT_PAGE      = "https://auth.meta.com/forgot_password/"
META_HANDLE_FORGOT    = "https://auth.meta.com/api/reset-password/handle-forgot-password/"
META_SEND_NONCE       = "https://auth.meta.com/api/reset-password/send-nonce/"
META_VALIDATE_NONCE   = "https://auth.meta.com/api/reset-password/validate-nonce/"
META_UPDATE_PASSWORD  = "https://auth.meta.com/api/reset-password/update-password/"

SERVER_HOST = "0.0.0.0"
PORTS       = [5000, 5001, 5002, 8000, 8001, 8080, 8081, 8888, 9000, 9090]

# ═══════════════════════════════════════════════════════
#   CONFIG
# ═══════════════════════════════════════════════════════

FIXED_PASSWORD_DISPLAY = "arafat@@##"

UA = ("Mozilla/5.0 (Linux; Android 12; itel S665L Build/SP1A.210812.016) "
      "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/153.0.8010.39 Mobile Safari/537.36")

# ═══════════════════════════════════════════════════════
#   HELPERS
# ═══════════════════════════════════════════════════════

def rand_hex(n): return "".join(random.choices("0123456789abcdef", k=n))
def rand_str(n): return "".join(random.choices(string.ascii_letters + string.digits, k=n))

def new_uuid():
    def h(n): return "".join(random.choices("0123456789abcdef", k=n))
    return f"{h(8)}-{h(4)}-{h(4)}-{h(4)}-{h(12)}"

def new_waterfall(): return new_uuid()
def new_qpl():       return f"f{rand_hex(15)}"

def safe_text(r):
    try:
        c = r.content
        if isinstance(c, bytes): return c.decode("utf-8", errors="ignore")
    except Exception: pass
    try: return r.text
    except Exception: return ""

def safe_json(s):
    if not s: return None
    s = s.strip()
    if s.startswith("for (;;);"):
        s = s[len("for (;;);"):]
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

def extract_lsd(html):
    for pat in [
        r'"LSD",\[\],\{"token":"([^"]+)"\}',
        r'name="lsd"\s+value="([^"]+)"',
        r'"lsd"\s*:\s*"([^"]+)"',
    ]:
        m = re.search(pat, html)
        if m: return m.group(1)
    return None

def extract_jazoest(lsd):
    return f"2{sum(ord(c) for c in lsd)}"

def extract_rev(html):
    for pat in [
        r'"__spin_r":(\d+)',
        r'"server_revision":(\d+)',
    ]:
        m = re.search(pat, html)
        if m: return m.group(1)
    return "1049721894"

def extract_hsi(html):
    for pat in [
        r'"hsi":"(\d+)"',
        r'"__hsi":"(\d+)"',
    ]:
        m = re.search(pat, html)
        if m: return m.group(1)
    return str(random.randint(7_000_000_000_000_000_000, 7_999_999_999_999_999_999))

def log_msg(msg, level="info"):
    ts = time.strftime("%H:%M:%S")
    print(f"[{level.upper()}][{ts}] {msg}", flush=True)

# ═══════════════════════════════════════════════════════
#   META SESSION
# ═══════════════════════════════════════════════════════

class MetaSession:
    def __init__(self):
        self.cookie_str = ""
        self.lsd = ""
        self.rev = "1049721894"
        self.hsi = ""
        self.jazoest = ""
        self.waterfall = new_waterfall()

    def init(self):
        headers = {
            "User-Agent": UA,
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Encoding": "gzip, deflate",
            "sec-ch-ua-platform": '"Android"',
            "sec-ch-ua": '"Android WebView";v="153", "Not_A Brand";v="8", "Chromium";v="153"',
            "sec-ch-ua-mobile": "?1",
            "sec-ch-prefers-color-scheme": "light",
            "upgrade-insecure-requests": "1",
            "sec-fetch-site": "same-origin",
            "sec-fetch-mode": "navigate",
            "sec-fetch-dest": "document",
            "accept-language": "en-US,en;q=0.9",
        }
        with httpx.Client(http1=True, timeout=30.0, verify=False,
                          follow_redirects=True, headers=headers) as c:
            r = c.get(META_FORGOT_PAGE)
            body = safe_text(r)
            log_msg(f"[meta] forgot page → {r.status_code}, len={len(body)}")

            new_ck = collect_cookies(r)
            if new_ck: self.cookie_str = merge_cookies(self.cookie_str, new_ck)

            lsd = extract_lsd(body)
            if lsd:
                self.lsd = lsd
                self.jazoest = extract_jazoest(lsd)
            else:
                self.lsd = rand_str(28)
                self.jazoest = extract_jazoest(self.lsd)

            self.rev = extract_rev(body)
            self.hsi = extract_hsi(body)

            log_msg(f"[meta] lsd={self.lsd[:16]}... rev={self.rev}")
            log_msg(f"[meta] cookies: {len(new_ck)} items")

    def base_form(self, req_tag="1"):
        return {
            "qpl_join_id": new_qpl(),
            "caa_event_flow": "account_recovery",
            "csi": "",
            "event_client_time": f"{time.time():.3f}",
            "waterfall_id": self.waterfall,
            "__user": "0",
            "__a": "1",
            "__req": req_tag,
            "__hs": "20734.HYP:comet_plat_default_pkg.2.1...0",
            "dpr": "2",
            "__ccg": "EXCELLENT",
            "__rev": self.rev,
            "__s": f"{rand_hex(6)}:mlpqfp:ut5t6a",
            "__hsi": self.hsi,
            "__dyn": "7xe6E5q5U5ObwKBAg5S1Dxu13w8CewSwMwNw9G2S0lW4o0B-q1ew2io2awpUO0n24o5-0Bo7O2l0Fwqo31w9O0H8-U2zxe2GewbS361qw8Xwn82Lw6OyES1Tw8W0Lo6-1FwCwe-1Iwqo5u1qwUw8S1Tw4-w3C8doW",
            "__csr": "hYbi8z5hlhYlaTlXuJqJv9ikBbuZuKDQaHLPLRZd4EGPlp-BRAWbpdHVSfXC_h8OaJeOkXF5gB997_QpVKFkhypp9Al2AalyqVEoajXDhFEKjxei4VA7EJ1q2a5EB1PBhGwm8jxqcAG4EvG5Eeo4iE4-0zo2Qxe5E2mwIwmU2Zws8564Utzo1q8gwxwiU3owa60C86y363eu0um0pm1gw6hwc-0b4w0Fwxu014Yw0jf80P60a7w2E801-oGo1AWGE0YK0iG0hC0ajw18OU0atU_g041a0b3G05XobC0bHg",
            "__hsdp": "gbWf44su2iKdUhwUx22-0N81zU0Z208Mg2Pw91N0022cw7kw0rbE0c9818U0X-05-E0ryw1Jm0jq03oe4o1qQ1MUW",
            "__hblp": "01F208yw2eo0zi02Fi1-w0AHw29UbE0v9w7kw2yE0vXCws80pqwfa062E0Jq02Sq0Lo1Eo0PGq0fGw7AwkE0_m0O808Qo1dE1ro0msw1EG0mJ1O",
            "__sjsp": "gbWf44iNE9aUTx619wLwci0o-0fgw2c40IU2gsg",
            "__comet_req": "1",
            "lsd": self.lsd,
            "jazoest": self.jazoest,
            "__spin_r": self.rev,
            "__spin_b": "trunk",
            "__spin_t": str(int(time.time())),
            "__jssesw": "1",
        }

    def post(self, url, extra_data):
        req_tag = extra_data.pop("__req", "1")
        data = self.base_form(req_tag)
        data.update(extra_data)

        headers = {
            "User-Agent": UA,
            "Accept-Encoding": "gzip, deflate",
            "Content-Type": "application/x-www-form-urlencoded",
            "sec-ch-ua-platform": '"Android"',
            "sec-ch-ua": '"Android WebView";v="153", "Not_A Brand";v="8", "Chromium";v="153"',
            "sec-ch-ua-mobile": "?1",
            "x-asbd-id": "359341",
            "x-fb-lsd": self.lsd,
            "sec-ch-prefers-color-scheme": "light",
            "origin": META_HOME,
            "x-requested-with": "mark.via.gp",
            "sec-fetch-site": "same-origin",
            "sec-fetch-mode": "cors",
            "sec-fetch-dest": "empty",
            "referer": META_FORGOT_PAGE,
            "accept-language": "en-US,en;q=0.9",
            "priority": "u=1, i",
            "Cookie": self.cookie_str,
        }

        with httpx.Client(http1=True, timeout=30.0, verify=False,
                          follow_redirects=True, headers=headers) as c:
            r = c.post(url, data=data)
            body = safe_text(r)
            new_ck = collect_cookies(r)
            if new_ck: self.cookie_str = merge_cookies(self.cookie_str, new_ck)
            return r.status_code, body

# ═══════════════════════════════════════════════════════
#   JOB STATE
# ═══════════════════════════════════════════════════════

JOB_STATE = {
    "running": False, "status": "idle",
    "stage": "idle", "message": "Ready",
    "email": "",
    "encrypted_cp": "",
    "account_id": "",
    "encrypted_account_id": "",
    "uid_display": "",
    "otp": "",
    "password_display": FIXED_PASSWORD_DISPLAY,
    "done": False,
    "log": [],
    "started_at": 0,
}
JOB_LOCK = threading.Lock()
JOB_SESSION = None

def job_log(msg, level="info"):
    ts = time.strftime("%H:%M:%S")
    with JOB_LOCK:
        JOB_STATE["log"].append({"t": ts, "msg": msg, "level": level})
        if len(JOB_STATE["log"]) > 300:
            JOB_STATE["log"] = JOB_STATE["log"][-300:]
    log_msg(msg, level)

def job_upd(**kw):
    with JOB_LOCK:
        for k, v in kw.items():
            JOB_STATE[k] = v

# ═══════════════════════════════════════════════════════
#   STEP 1 — handle-forgot-password
# ═══════════════════════════════════════════════════════

def step1_handle_forgot(email):
    global JOB_SESSION
    job_log(f"▶ Step 1: Search email → {email}", "info")

    JOB_SESSION = MetaSession()
    JOB_SESSION.init()

    status, body = JOB_SESSION.post(META_HANDLE_FORGOT, {
        "contact_point": email,
        "__req": "8",
    })

    job_log(f"[step1] HTTP {status}")

    parsed = safe_json(body)
    if not parsed:
        return {"ok": False, "message": f"Invalid JSON (HTTP {status})"}

    payload = parsed.get("payload") or {}
    initiate = payload.get("initiate_view_data") or {}
    all_cps = initiate.get("all_cps") or []

    if not all_cps:
        err = parsed.get("error") or payload.get("error") or "Account not found"
        return {"ok": False, "message": str(err)[:200]}

    cp = all_cps[0]
    encrypted_cp = cp.get("encrypted_cp", "")
    display_cp = cp.get("display_cp", email)

    if not encrypted_cp:
        return {"ok": False, "message": "No encrypted_cp"}

    job_log(f"[step1] ✅ Account found: {display_cp}", "ok")
    job_upd(encrypted_cp=encrypted_cp, email=display_cp, stage="step1_done",
            message="Account found ✅")
    return {"ok": True, "encrypted_cp": encrypted_cp, "display_cp": display_cp}

# ═══════════════════════════════════════════════════════
#   STEP 2 — send-nonce
# ═══════════════════════════════════════════════════════

def step2_send_nonce():
    if not JOB_SESSION:
        return {"ok": False, "message": "No session"}
    enc_cp = JOB_STATE.get("encrypted_cp", "")
    if not enc_cp:
        return {"ok": False, "message": "No encrypted_cp"}

    job_log("▶ Step 2: Sending OTP to email...", "info")

    status, body = JOB_SESSION.post(META_SEND_NONCE, {
        "contact_point": enc_cp,
        "is_contact_point_encrypted": "true",
        "__req": "h",
    })

    job_log(f"[step2] HTTP {status}")

    if status == 200:
        job_upd(stage="step2_done", message="OTP sent ✅")
        return {"ok": True}

    return {"ok": False, "message": body[:200]}

# ═══════════════════════════════════════════════════════
#   STEP 3 — validate-nonce
# ═══════════════════════════════════════════════════════

def step3_validate_nonce(otp):
    if not JOB_SESSION:
        return {"ok": False, "message": "No session"}
    enc_cp = JOB_STATE.get("encrypted_cp", "")
    if not enc_cp:
        return {"ok": False, "message": "No encrypted_cp"}

    otp = re.sub(r"\D", "", str(otp))
    if len(otp) < 4:
        return {"ok": False, "message": "Invalid OTP"}

    job_log(f"▶ Step 3: Confirming OTP {otp}...", "info")

    status, body = JOB_SESSION.post(META_VALIDATE_NONCE, {
        "contact_point": enc_cp,
        "is_contact_point_encrypted": "true",
        "nonce": otp,
        "__req": "p",
    })

    job_log(f"[step3] HTTP {status}")

    parsed = safe_json(body)
    if not parsed:
        return {"ok": False, "message": f"Invalid JSON (HTTP {status})"}

    payload = parsed.get("payload") or {}
    account_id = payload.get("account_id", "")
    selector_data = payload.get("account_selector_data") or []
    encrypted_account_id = ""
    if selector_data and isinstance(selector_data, list):
        encrypted_account_id = selector_data[0].get("encrypted_account_id", "")

    if not account_id or not encrypted_account_id:
        err = parsed.get("error") or payload.get("error") or "OTP incorrect"
        return {"ok": False, "message": str(err)[:200]}

    job_log(f"[step3] ✅ UID: {account_id}", "ok")
    job_upd(account_id=account_id,
            encrypted_account_id=encrypted_account_id,
            uid_display=account_id,
            otp=otp,
            stage="step3_done",
            message="OTP verified ✅")
    return {"ok": True, "account_id": account_id,
            "encrypted_account_id": encrypted_account_id}

# ═══════════════════════════════════════════════════════
#   STEP 4 — update-password
# ═══════════════════════════════════════════════════════

def step4_update_password(new_pwd=None):
    if not JOB_SESSION:
        return {"ok": False, "message": "No session"}
    enc_cp = JOB_STATE.get("encrypted_cp", "")
    enc_acc = JOB_STATE.get("encrypted_account_id", "")
    otp = JOB_STATE.get("otp", "")
    pwd = new_pwd or JOB_STATE.get("password_display", FIXED_PASSWORD_DISPLAY)
    if not enc_cp or not enc_acc or not otp:
        return {"ok": False, "message": "Missing required fields"}

    job_log(f"▶ Step 4: Changing password → {pwd}", "info")

    ts = int(time.time())
    encoded_password = f"#PWD_BROWSER:0:{ts}:{pwd}"

    status, body = JOB_SESSION.post(META_UPDATE_PASSWORD, {
        "contact_point": enc_cp,
        "csi": "",
        "encrypted_account_id": enc_acc,
        "is_contact_point_encrypted": "true",
        "is_parental_consent_flow": "false",
        "native_sso_etoken": "",
        "new_password": encoded_password,
        "nonce": otp,
        "stay_logged_in": "true",
        "__req": "w",
    })

    job_log(f"[step4] HTTP {status}")
    job_log(f"[step4] response: {body[:300]}")

    parsed = safe_json(body)
    if not parsed:
        return {"ok": False, "message": f"Invalid JSON (HTTP {status})"}

    if parsed.get("error"):
        return {"ok": False, "message": str(parsed.get("error"))[:200]}
    payload = parsed.get("payload") or {}
    if payload.get("error"):
        return {"ok": False, "message": str(payload.get("error"))[:200]}

    if status == 200:
        job_upd(stage="success", message="✅ Password changed!",
                done=True)
        return {"ok": True}

    return {"ok": False, "message": body[:200]}

# ═══════════════════════════════════════════════════════
#   HTML UI
# ═══════════════════════════════════════════════════════

PAGE_HTML = r"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1"/>
<title>Meta Password Reset</title>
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
input{width:100%;background:rgba(0,0,0,.4);
      border:1px solid rgba(255,255,255,.08);color:#e7eaf0;
      padding:11px 13px;border-radius:10px;font-size:13px;
      outline:none;font-family:inherit;margin-bottom:10px}
input:focus{border-color:#3b82f6}
.btn{width:100%;background:linear-gradient(135deg,#3b82f6,#2563eb);
     color:#fff;border:none;padding:13px;border-radius:10px;font-size:14px;
     font-weight:700;cursor:pointer;font-family:inherit;
     box-shadow:0 4px 14px rgba(59,130,246,.3);margin-bottom:8px;transition:.2s}
.btn:disabled{background:#2a2f3d;color:#5a6272;cursor:not-allowed;box-shadow:none}
.btn.green{background:linear-gradient(135deg,#059669,#047857);
           box-shadow:0 4px 14px rgba(5,150,105,.3)}
.btn.purple{background:linear-gradient(135deg,#a855f7,#7e22ce);
            box-shadow:0 4px 14px rgba(168,85,247,.3)}
.card{background:linear-gradient(135deg,rgba(96,165,250,.12),rgba(168,85,247,.08));
      border:1px solid rgba(96,165,250,.35);border-radius:14px;
      padding:14px;margin-bottom:12px}
.card h3{font-size:13px;font-weight:800;color:#93c5fd;margin-bottom:10px;
         display:flex;align-items:center;gap:8px}
.row{display:flex;justify-content:space-between;align-items:center;
     padding:8px 0;font-size:12px;
     border-bottom:1px solid rgba(255,255,255,.05);gap:8px}
.row:last-child{border-bottom:none}
.row .k{color:#8b93a5;font-size:11px;flex-shrink:0}
.row .v{font-family:ui-monospace,monospace;color:#4ade80;font-weight:700;
        text-align:right;word-break:break-all;flex:1;margin-left:8px}
.row .v.hl{color:#fbbf24;font-size:14px}
.copybtn{background:rgba(59,130,246,.15);color:#93c5fd;
         border:1px solid rgba(59,130,246,.35);
         padding:3px 9px;border-radius:5px;font-size:9px;font-weight:800;
         cursor:pointer;flex-shrink:0;font-family:inherit}
.status{padding:10px 12px;border-radius:9px;font-size:12px;
        margin-top:10px;display:none;font-family:monospace;line-height:1.5}
.status.show{display:block}
.status.ok{background:rgba(5,150,105,.15);color:#4ade80;border:1px solid rgba(5,150,105,.4)}
.status.err{background:rgba(220,38,38,.15);color:#f87171;border:1px solid rgba(220,38,38,.4)}
.status.info{background:rgba(59,130,246,.15);color:#93c5fd;border:1px solid rgba(59,130,246,.4)}
.status.warn{background:rgba(245,158,11,.15);color:#fbbf24;border:1px solid rgba(245,158,11,.4)}
.spinner{display:inline-block;width:12px;height:12px;
         border:2px solid rgba(255,255,255,.2);border-top-color:#fff;
         border-radius:50%;animation:spin .8s linear infinite;
         vertical-align:-2px;margin-right:6px}
@keyframes spin{to{transform:rotate(360deg)}}
.log-box{background:rgba(0,0,0,.5);border:1px solid rgba(255,255,255,.08);
         border-radius:10px;padding:10px;max-height:280px;overflow-y:auto;
         font-family:ui-monospace,monospace;font-size:11px;line-height:1.5}
.log-line{margin-bottom:2px;word-break:break-word}
.log-line.info{color:#93c5fd}
.log-line.ok{color:#4ade80}
.log-line.err{color:#f87171}
.log-line.warn{color:#fbbf24}
.log-line .ts{color:#5a6272;margin-right:6px}
.badge{display:inline-block;padding:2px 8px;border-radius:6px;
       font-size:10px;font-weight:800;margin-left:6px}
.badge.idle{background:rgba(107,114,128,.3);color:#9ca3af}
.badge.running{background:rgba(59,130,246,.3);color:#60a5fa;animation:blink 1.5s infinite}
.badge.waiting{background:rgba(245,158,11,.3);color:#fbbf24}
.badge.finished{background:rgba(5,150,105,.3);color:#4ade80}
.badge.failed{background:rgba(220,38,38,.3);color:#f87171}
@keyframes blink{0%,100%{opacity:1}50%{opacity:.5}}
.footer{text-align:center;margin-top:22px;padding:14px 0;color:#5a6272;font-size:11px}
.footer .credit{display:inline-block;padding:8px 20px;
  background:linear-gradient(135deg,rgba(96,165,250,.15),rgba(167,139,250,.15));
  border:1px solid rgba(96,165,250,.3);border-radius:20px;
  font-weight:800;letter-spacing:1px}
.footer .credit .by{background:linear-gradient(135deg,#60a5fa,#a78bfa);
  -webkit-background-clip:text;-webkit-text-fill-color:transparent;font-weight:900}
.pulse{width:8px;height:8px;border-radius:50%;background:#4ade80;
       box-shadow:0 0 8px rgba(74,222,128,.8);
       animation:pulseDot2 1.5s infinite}
@keyframes pulseDot2{0%,100%{opacity:1}50%{opacity:.3}}
</style>
</head>
<body>
<div class="main">
  <div class="title">✦ Meta Password Reset ✦</div>
  <div class="sub">Powered By Arafat 😎😎</div>

  <div class="panel">
    <label>📧 Email Address</label>
    <input id="email" type="email" placeholder="example@domain.com"
           autocomplete="off" spellcheck="false"/>

    <button id="sendOtpBtn" class="btn purple">📨 Search & Send OTP</button>

    <label style="margin-top:10px">🔒 New Password</label>
    <input id="newPwd" type="text" placeholder="Enter new password" value="arafat@@##"
           autocomplete="off"/>

    <label style="margin-top:10px">🔑 Enter OTP (from email)</label>
    <input id="otp" type="text" placeholder="6-digit code"
           autocomplete="off" maxlength="10"/>

    <button id="submitBtn" class="btn green" disabled>🔓 Reset Password</button>
  </div>

  <div class="card">
    <h3><span class="pulse"></span> 📋 Account Info <span id="badge" class="badge idle">IDLE</span></h3>

    <div class="row">
      <span class="k">📧 Email</span>
      <span class="v" id="infoEmail">—</span>
    </div>
    <div class="row">
      <span class="k">🆔 Account UID</span>
      <span class="v hl" id="infoUid">—</span>
      <button class="copybtn" onclick="copyVal('infoUid')">COPY</button>
    </div>
    <div class="row">
      <span class="k">🔒 Password</span>
      <span class="v hl" id="infoPwd">arafat@@##</span>
      <button class="copybtn" onclick="copyVal('infoPwd')">COPY</button>
    </div>
    <div class="row">
      <span class="k">🔑 OTP</span>
      <span class="v" id="infoOtp">—</span>
    </div>
    <div class="row">
      <span class="k">📊 Status</span>
      <span class="v" id="infoStage">Ready</span>
    </div>

    <div id="statusBox" class="status"></div>
  </div>

  <div class="panel">
    <label>📜 Live Log</label>
    <div class="log-box" id="logBox"><div class="log-line info">Ready.</div></div>
  </div>

  <div class="footer">
    <div class="credit">Powered By <span class="by">Arafat 😎😎</span></div>
  </div>
</div>

<script>
const $ = (id) => document.getElementById(id);
let pollTimer = null;

function esc(s) {
  return String(s||"").replace(/[&<>"']/g,
    c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#039;"}[c]));
}
function copyVal(id) {
  const el = $(id);
  const t = el.textContent;
  if (!t || t === "—") return;
  const done = () => { el.style.color = "#60a5fa"; setTimeout(() => el.style.color = "", 500); };
  if (navigator.clipboard?.writeText) navigator.clipboard.writeText(t).then(done).catch(() => fbCopy(t, done));
  else fbCopy(t, done);
}
function fbCopy(text, cb) {
  const ta = document.createElement("textarea");
  ta.value = text; ta.style.position="fixed"; ta.style.opacity="0";
  document.body.appendChild(ta); ta.select();
  try { document.execCommand("copy"); cb && cb(); } catch (e) {}
  document.body.removeChild(ta);
}
function setStatus(msg, type) {
  const el = $("statusBox");
  el.className = "status show " + (type || "info");
  el.textContent = msg;
}
function updateUI(d) {
  $("infoEmail").textContent = d.email || "—";
  $("infoUid").textContent = d.uid_display || d.account_id || "—";
  $("infoPwd").textContent = d.password_display || "arafat@@##";
  $("infoOtp").textContent = d.otp || "—";
  $("infoStage").textContent = d.message || d.stage || "Ready";

  const badge = $("badge");
  const st = d.status || "idle";
  badge.className = "badge " + st;
  badge.textContent = st.toUpperCase();

  const logs = d.log || [];
  if (logs.length) {
    $("logBox").innerHTML = logs.map(l =>
      `<div class="log-line ${l.level}"><span class="ts">${l.t}</span>${esc(l.msg)}</div>`
    ).join("");
    $("logBox").scrollTop = $("logBox").scrollHeight;
  }

  // ✅ Button enable/disable logic
  const running = d.running === true;

  if (d.done) {
    if (d.stage === "success") {
      setStatus("🎉 Success! UID: " + (d.uid_display || d.account_id) +
                "  |  Password: " + (d.password_display || "arafat@@##"), "ok");
    } else {
      setStatus("❌ Failed: " + (d.message || "unknown"), "err");
    }
    $("sendOtpBtn").disabled = false;
    $("sendOtpBtn").textContent = "📨 Search & Send OTP";
    $("submitBtn").disabled = false;
    $("submitBtn").textContent = "🔓 Reset Password";
    if (pollTimer) { clearInterval(pollTimer); pollTimer = null; }
  } else if (running) {
    $("sendOtpBtn").disabled = true;
    $("submitBtn").disabled = true;
  } else {
    // ✅ OTP sent, not running → enable Reset
    if (d.encrypted_cp) {
      $("sendOtpBtn").disabled = false;
      $("sendOtpBtn").textContent = "📨 Resend OTP";
      $("submitBtn").disabled = false;
      $("submitBtn").textContent = "🔓 Reset Password";
    } else {
      $("sendOtpBtn").disabled = false;
      $("sendOtpBtn").textContent = "📨 Search & Send OTP";
      $("submitBtn").disabled = true;
    }
  }
}

async function poll() {
  try {
    const res = await fetch("/api/status");
    const d = await res.json();
    updateUI(d);
  } catch (e) {}
}

$("sendOtpBtn").onclick = async () => {
  const email = $("email").value.trim();
  if (!email || !email.includes("@")) {
    setStatus("❌ Enter valid email", "err");
    return;
  }
  setStatus("⏳ Searching account...", "info");
  $("sendOtpBtn").disabled = true;
  $("sendOtpBtn").innerHTML = '<span class="spinner"></span>Searching...';
  $("submitBtn").disabled = true;

  if (pollTimer) clearInterval(pollTimer);
  pollTimer = setInterval(poll, 1500);

  try {
    const res = await fetch("/api/send-otp", {
      method: "POST",
      headers: {"Content-Type": "application/json"},
      body: JSON.stringify({email: email})
    });
    const d = await res.json();
    if (d.error) {
      setStatus("❌ " + d.error, "err");
      $("sendOtpBtn").disabled = false;
      $("sendOtpBtn").textContent = "📨 Search & Send OTP";
      if (pollTimer) { clearInterval(pollTimer); pollTimer = null; }
      return;
    }
    setStatus("✅ OTP sent! Check your email.", "ok");
    $("sendOtpBtn").innerHTML = "✅ OTP Sent";
    $("otp").focus();
  } catch (e) {
    setStatus("❌ " + e.message, "err");
    $("sendOtpBtn").disabled = false;
    $("sendOtpBtn").textContent = "📨 Search & Send OTP";
    if (pollTimer) { clearInterval(pollTimer); pollTimer = null; }
  }
};

$("submitBtn").onclick = async () => {
  const otp = $("otp").value.trim();
  const newPwd = $("newPwd").value.trim() || "arafat@@##";
  if (!otp || otp.length < 4) {
    setStatus("❌ Enter valid OTP", "err");
    return;
  }
  setStatus("⏳ Confirming OTP & resetting...", "info");
  $("submitBtn").disabled = true;
  $("submitBtn").innerHTML = '<span class="spinner"></span>Processing...';

  if (pollTimer) clearInterval(pollTimer);
  pollTimer = setInterval(poll, 1200);

  try {
    const res = await fetch("/api/reset", {
      method: "POST",
      headers: {"Content-Type": "application/json"},
      body: JSON.stringify({otp: otp, password: newPwd})
    });
    const d = await res.json();
    if (d.error) {
      setStatus("❌ " + d.error, "err");
      $("submitBtn").disabled = false;
      $("submitBtn").textContent = "🔓 Reset Password";
      if (pollTimer) { clearInterval(pollTimer); pollTimer = null; }
      return;
    }
    poll();
  } catch (e) {
    setStatus("❌ " + e.message, "err");
    $("submitBtn").disabled = false;
    $("submitBtn").textContent = "🔓 Reset Password";
    if (pollTimer) { clearInterval(pollTimer); pollTimer = null; }
  }
};

poll();
setInterval(() => { if (!pollTimer) poll(); }, 3000);
</script>
</body>
</html>
"""

# ═══════════════════════════════════════════════════════
#   HTTP HANDLER  ✅ FIXED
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
            p = urlparse(self.path)
            path = p.path
            if path in ("/", "/index.html"):
                self._send(200, PAGE_HTML); return
            if path == "/ping":
                self._json({"ok": True}); return
            if path == "/api/status":
                with JOB_LOCK:
                    snap = dict(JOB_STATE)
                snap["log"] = snap["log"][-100:]
                self._json(snap); return
            self._send(404, "Not Found")
        except Exception: pass

    def do_POST(self):
        try:
            path = urlparse(self.path).path
            length = int(self.headers.get("Content-Length", 0))
            raw = self.rfile.read(length) if length else b"{}"
            try: body = json.loads(raw.decode("utf-8") or "{}")
            except Exception: body = {}

            # ═══ SEND OTP ═══
            if path == "/api/send-otp":
                email = (body.get("email") or "").strip()
                if not email or "@" not in email:
                    self._json({"error": "Invalid email"}); return

                def do_step12():
                    try:
                        job_upd(running=True, status="running",
                                started_at=time.time(),
                                stage="step1", message="Searching...",
                                done=False, email=email, otp="",
                                log=[], account_id="",
                                encrypted_account_id="", uid_display="",
                                encrypted_cp="")

                        r1 = step1_handle_forgot(email)
                        if not r1.get("ok"):
                            job_upd(stage="failed",
                                    message=r1.get("message","search failed"),
                                    done=True, running=False, status="failed")
                            return

                        r2 = step2_send_nonce()
                        if not r2.get("ok"):
                            job_upd(stage="failed",
                                    message=r2.get("message","send-otp failed"),
                                    done=True, running=False, status="failed")
                            return

                        # ✅ OTP sent — set running=False so Reset button works
                        job_upd(stage="waiting_otp",
                                message="OTP sent ✅ — enter OTP",
                                running=False, status="waiting",
                                done=False)
                        log_msg("[step1+2] ✅ OTP sent, running=False", "ok")
                    except Exception as e:
                        print(traceback.format_exc(), flush=True)
                        job_upd(stage="failed", message=f"CRASH: {str(e)[:150]}",
                                done=True, running=False, status="failed")

                threading.Thread(target=do_step12, daemon=True).start()
                self._json({"ok": True}); return

            # ═══ RESET PASSWORD ═══
            if path == "/api/reset":
                with JOB_LOCK:
                    enc_cp = JOB_STATE.get("encrypted_cp", "")
                    is_running = JOB_STATE.get("running", False)

                if is_running:
                    self._json({"error": "Another operation is running. Wait."}); return
                if not enc_cp:
                    self._json({"error": "Please send OTP first"}); return

                otp = re.sub(r"\D", "", str(body.get("otp") or ""))
                new_pwd = str(body.get("password") or "arafat@@##").strip()
                if len(otp) < 4:
                    self._json({"error": "Invalid OTP"}); return

                def do_step34():
                    try:
                        job_upd(running=True, status="running",
                                stage="step3", otp=otp, password_display=new_pwd,
                                message="Confirming OTP...")

                        r3 = step3_validate_nonce(otp)
                        if not r3.get("ok"):
                            job_upd(stage="failed",
                                    message=r3.get("message","otp wrong"),
                                    done=True, running=False, status="failed")
                            return

                        r4 = step4_update_password(new_pwd)
                        if not r4.get("ok"):
                            job_upd(stage="failed",
                                    message=r4.get("message","pwd change failed"),
                                    done=True, running=False, status="failed")
                            return

                        job_upd(stage="success",
                                message="🎉 Password changed!",
                                done=True, running=False, status="finished")

                        try:
                            with open("meta_resets.txt","a",encoding="utf-8") as f:
                                f.write(
                                    f"Email: {JOB_STATE['email']}\n"
                                    f"UID: {JOB_STATE['account_id']}\n"
                                    f"Password: {new_pwd}\n"
                                    f"OTP: {otp}\n" + "-"*55 + "\n")
                        except Exception: pass

                    except Exception as e:
                        print(traceback.format_exc(), flush=True)
                        job_upd(stage="failed", message=f"CRASH: {str(e)[:150]}",
                                done=True, running=False, status="failed")

                threading.Thread(target=do_step34, daemon=True).start()
                self._json({"ok": True}); return

            self._send(404, "Not Found")
        except Exception as e:
            print(f"[POST ERR] {e}", flush=True)
            try: self._json({"error": str(e)[:200]})
            except Exception: pass

# ═══════════════════════════════════════════════════════
#   BANNER
# ═══════════════════════════════════════════════════════

PALETTES = {
    "blue":   [27, 33, 39, 45, 51, 87],
    "purple": [54, 91, 93, 129, 135, 171],
    "green":  [22, 28, 34, 40, 46, 82],
    "red":    [88, 124, 160, 196, 202, 208],
    "gold":   [130, 136, 172, 178, 220, 226],
    "pink":   [89, 125, 162, 198, 205, 213],
    "teal":   [23, 30, 36, 43, 79, 122],
    "sunset": [53, 125, 161, 197, 208, 220],
}

FALLBACK = r"""
 __  __ _  _ ___  ___ 
|  \/  | || / __|/ _ \
| |\/| | || \__ \  __/
|_|  |_|\_,_|___/\___|
"""

def get_art(text="meta", font="slant"):
    try:
        import pyfiglet
        return pyfiglet.figlet_format(text, font=font)
    except ImportError:
        return FALLBACK

def print_banner():
    os.system("")
    width = shutil.get_terminal_size().columns
    name = random.choice(list(PALETTES))
    colors = PALETTES[name]

    lines = [l for l in get_art("meta").split("\n") if l.strip()]
    block_w = max(len(l) for l in lines) if lines else 10
    pad = max((width - block_w) // 2, 0)

    print("\n")
    for i, l in enumerate(lines):
        c = colors[min(i, len(colors) - 1)]
        print(" " * pad + f"\033[1;38;5;{c}m{l}\033[0m")

    accent = colors[3]
    title = "Password Reset V1.0"
    line = "─" * (len(title) + 8)
    print()
    print(f"\033[38;5;{accent}m{line.center(width)}\033[0m")
    print(f"\033[1;38;5;{colors[-1]}m{title.center(width)}\033[0m")
    print(f"\033[38;5;{accent}m{line.center(width)}\033[0m\n")

# ═══════════════════════════════════════════════════════
#   SERVER
# ═══════════════════════════════════════════════════════

def try_port(port):
    try: return ThreadingHTTPServer((SERVER_HOST, port), Handler)
    except OSError: return None

def local_ip():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]; s.close(); return ip
    except Exception: return "127.0.0.1"

def main():
    server = None; chosen = None
    for p in PORTS:
        s = try_port(p)
        if s: server = s; chosen = p; break
    if not server:
        print("❌ No free port"); return
    ip = local_ip()

    print_banner()
    print("=" * 62)
    print(f"  ✅  Open:  http://localhost:{chosen}")
    print(f"  ✅  LAN:   http://{ip}:{chosen}")
    print("=" * 62)
    print(f"  🔒  Password Mode: Dynamic (Custom UI Input)")
    print("=" * 62)
    print()

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n[!] Stopped")
        try: server.shutdown()
        except Exception: pass

if __name__ == "__main__":
    main()
