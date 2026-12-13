package com.premium.musetool;

import org.json.JSONObject;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Locale;
import java.util.Random;

public class MetaCreator {
    
    public static class MetaResult {
        public boolean success;
        public String uid;
        public String error;
    }

    private static String randHex(int n) {
        String hex = "0123456789abcdef";
        StringBuilder sb = new StringBuilder();
        Random r = new Random();
        for (int i = 0; i < n; i++) sb.append(hex.charAt(r.nextInt(16)));
        return sb.toString();
    }

    private static String newUuid() {
        return UUID.randomUUID().toString();
    }

    public static MetaResult createMeta(String email, String password, String region_code) {
        MetaResult res = new MetaResult();
        res.success = false;
        try {
            HttpUtil http = new HttpUtil();

            Map<String, String> h = new LinkedHashMap<>();
            h.put("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1");
            h.put("Accept-Encoding", "gzip, deflate");
            h.put("Content-Type", "application/x-www-form-urlencoded");
            h.put("sec-ch-ua-full-version-list", "\"Not_A Brand\";v=\"8.0.0.0\", \"Chromium\";v=\"153.0.8010.39\"");
            h.put("sec-ch-ua-platform", "\"iOS\"");
            h.put("sec-ch-ua", "\"Not_A Brand\";v=\"8\", \"Chromium\";v=\"153\"");
            h.put("sec-ch-ua-model", "\"itel S665L\"");
            h.put("sec-ch-ua-mobile", "?1");
            h.put("x-asbd-id", "359341");
            h.put("x-fb-lsd", "AdQQSft0Lj16s3kt5YP7gVojTpU");
            h.put("sec-ch-prefers-color-scheme", "light");
            h.put("sec-ch-ua-platform-version", "\"12.0.0\"");
            h.put("origin", "https://auth.meta.com");
            h.put("x-requested-with", "mark.via.gp");
            h.put("sec-fetch-site", "same-origin");
            h.put("sec-fetch-mode", "cors");
            h.put("sec-fetch-dest", "empty");
            h.put("referer", "https://auth.meta.com/");
            h.put("accept-language", "en-US,en;q=0.9,my-MM;q=0.8,my;q=0.7,fr-FR;q=0.6,fr;q=0.5");
            h.put("priority", "u=1, i");

            Map<String, String> data = new LinkedHashMap<>();
            data.put("consent_version", "");
            data.put("contact_point", email);
            data.put("contact_point_type", "EMAIL_ADDRESS");
            data.put("csi", "xQj9j44BMbk0h0n9-aT3tMLY");
            data.put("date_of_birth", "2004-10-12");
            data.put("device_id", "device_id_fetch_ig_did");
            data.put("fb_encrypted_access_token", "");
            data.put("fb_oidc_access_token", "");
            data.put("first_name", "Smart");
            data.put("github_prefill", "");
            data.put("google_id_token", "");
            data.put("has_youth_consent", "false");
            data.put("ig_encrypted_access_token", "");
            data.put("ig_encrypted_auth_header", "");
            data.put("ig_oidc_access_token", "");
            data.put("last_name", "Earnlinks ng Z");
            data.put("opt_into_marketing", "true");
            data.put("password", password);
            data.put("passwordless_registration", "false");
            data.put("redirect_uri", "");
            data.put("reg_integrity", "Q8W2BT9mckEJMXpZ6nMJyD_i2hMYyeDc_qiOMjsvaHUNyL0zpyEBrYyufwby9U5MCT3BDjRwqknEfoQY2IqiA8iXOFfgMUHPA5RGmj1QFHAQ1vOzznYwtKwzEKBGHkfERgXkEKWsB85mQPcOSWGep6XY9P79cIcPYxM2DXezzOyDzJV_-ga-Rb5sqKcZixMhJjzOt501MJUSyiTP9Gc74MkvMJsNcKMmLA4G0BgthFswSG6gPQGmhHmHnggg-v6Ivg8RT5EFxReU0nsC6i9VbilUJjCkcvZUrf6-uM3i2KktEAH0SMkmgdWT3w21o9K5gw0aTr-Pw9oNpHeCGPpxLEY0zcd0338W9kcFiaIMpQQ9i9KcW4BsV6TWoRXXBqYuK6AgD3H4BqH1ieJhtg|kregenc");
            data.put("should_save_credentials", "true");
            data.put("third_party_age_verification_id", "");
            data.put("waterfall_id", newUuid());
            data.put("caa_event_flow", "ntf");
            data.put("entry_point", "login_home");
            data.put("event_client_time", String.format(Locale.US, "%.3f", System.currentTimeMillis() / 1000.0));
            data.put("is_kadabra_zero", "false");
            data.put("regulation_jurisdiction", "[\"" + region_code + "\"]");
            data.put("qpl_join_id", "f" + randHex(16));
            data.put("__user", "0");
            data.put("__a", "1");
            data.put("__req", "1r");
            data.put("__hs", "20738.HYP:frl_comet_auth_pkg.2.1...0");
            data.put("dpr", "2");
            data.put("__ccg", "EXCELLENT");
            data.put("__rev", "1050031415");
            data.put("__s", "iofdj3:gh7l2x:5ddfgi");
            data.put("__hsi", "7695736164154778546");
            data.put("__dyn", "7xe6E5q5U5ObwKBAg5S1Dxu13w8CewSwMwNw9G2S0lW4o0B-q1ew2io2awpUO0n24o5-0Bo7O2l0Fwqo31w9O0H8-U2zxe2GewbS361qw8Xwn82Lw6OyES1Tw8W0Lo6-1FwCwe-1Iwqo5u1qwUw8S1Tw8q0JU0Vy3mew");
            data.put("__csr", "gittQAvGiuXtGXq9WveNkCylOk9gyaULjCG8Gi4biyEWi9x2eybghBCw1my04SE09QnsoQEGN03Ly7g01pFU0H60POG4U5GiE7u02my0b3w0wsB9g7XwGBoS3si0nS097w1a604Io-14w");
            data.put("__hsdp", "gd4AJh4v7xG2Na8G880ty9xa0bVBw0ELG01wpw1XG");
            data.put("__hblp", "09Gi7ob8Cewe65U21wn8Cmcw2X8OGw49waC08cw9G05RE0hqw0zSw0C-wd23u07KE7OexK3K0fIw1iK0aryE1rU");
            data.put("__sjsp", "gd4AJh5Tf7xG");
            data.put("__comet_req", "33");
            data.put("lsd", "AdQQSft0Lj16s3kt5YP7gVojTpU");
            data.put("jazoest", "22314");
            data.put("__spin_r", "1050031415");
            data.put("__spin_b", "trunk");
            data.put("__spin_t", String.valueOf(System.currentTimeMillis() / 1000));
            data.put("__jssesw", "1");

            String body = HttpUtil.encodeForm(data);
            HttpUtil.Response r = http.post("https://auth.meta.com/login/device-based/register-save-credentials/", h, body);

            String resp = r.body;
            if (resp == null) resp = "";
            if (resp.trim().startsWith("for (;;);")) resp = resp.substring(9);

            if (resp.trim().isEmpty()) {
                res.error = "Empty Response (FB Blocked)";
                return res;
            }

            JSONObject j = new JSONObject(resp);
            JSONObject payload = j.optJSONObject("payload");
            if (payload != null) {
                String uid = payload.optString("uid", "");
                if (uid.length() > 0 && !uid.equals("0")) {
                    res.success = true;
                    res.uid = uid;
                    return res;
                }
            }
            
            if (j.has("errorDescription")) res.error = j.optString("errorDescription");
            else if (j.has("error")) res.error = j.optString("error");
            else res.error = "Unknown JSON Error";
            
        } catch (Exception e) {
            res.error = "Exception: " + e.getMessage();
        }
        return res;
    }

    private static Map<String, String> getMuseHeaders(String csrf, String cookie) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1");
        h.put("Accept-Encoding", "gzip, deflate");
        h.put("Content-Type", "application/json");
        h.put("x-hatch-waterfall-id", newUuid());
        h.put("x-hatch-csrf-token", csrf);
        h.put("sec-ch-ua-platform", "\"iOS\"");
        h.put("sec-ch-ua", "\"Not_A Brand\";v=\"8\", \"Chromium\";v=\"153\"");
        h.put("x-hatch-caa-reg-entry-point", "login_home");
        h.put("sec-ch-ua-mobile", "?1");
        h.put("sec-ch-prefers-color-scheme", "light");
        h.put("origin", "https://muse.ai");
        h.put("x-requested-with", "mark.via.gp");
        h.put("sec-fetch-site", "same-origin");
        h.put("sec-fetch-mode", "cors");
        h.put("sec-fetch-dest", "empty");
        h.put("referer", "https://muse.ai/");
        h.put("accept-language", "en-US,en;q=0.9,my-MM;q=0.8,my;q=0.7,fr-FR;q=0.6,fr;q=0.5");
        h.put("priority", "u=1, i");
        
        if (cookie != null && cookie.length() > 0) {
            h.put("Cookie", cookie);
        }
        return h;
    }

    public static String museSendOtp(String email, String region, String cookie, String csrf, String[] outSessionCookie) {
        try {
            HttpUtil http = new HttpUtil();
            Map<String, String> h = getMuseHeaders(csrf, cookie);

            String json = "{\"contact_point\":\"" + email + "\",\"region\":\"" + region + "\"}";
            HttpUtil.Response r = http.post("https://muse.ai/api/auth/native/send-otp", h, json);
            
            Map<String, String> newCk = HttpUtil.collectCookies(r.headers);
            outSessionCookie[0] = HttpUtil.mergeCookies(cookie, newCk);

            if (r.code >= 200 && r.code < 300) {
                return "OK";
            }
            
            String errBody = r.body;
            if (errBody != null && errBody.length() > 100) errBody = errBody.substring(0, 100);
            return "HTTP " + r.code + " | " + errBody;
            
        } catch (Exception e) { return e.getMessage(); }
    }

    // FIX: Added email parameter to send contact_point in confirm payload
    public static String museConfirmOtp(String otp, String email, String cookie, String csrf) {
        try {
            HttpUtil http = new HttpUtil();
            Map<String, String> h = getMuseHeaders(csrf, cookie);

            String json = "{\"otp_code\":\"" + otp + "\",\"contact_point\":\"" + email + "\"}";
            HttpUtil.Response r = http.post("https://muse.ai/api/auth/native/confirm-otp", h, json);

            if (r.code >= 200 && r.code < 300) {
                return "OK";
            }
            
            String errBody = r.body;
            if (errBody != null && errBody.length() > 100) errBody = errBody.substring(0, 100);
            return "HTTP " + r.code + " | " + errBody;
            
        } catch (Exception e) { return e.getMessage(); }
    }
}