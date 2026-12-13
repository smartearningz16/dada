package com.premium.musetool;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TempMail {

    public static final String MAIL_BASE = "https://api.internal.temp-mail.io/api/v3";
    private static final String X_CORS = "iaWg3pchvFx48fY";

    private static final Set<String> BLOCKED_OTP_CODES = new HashSet<>(Arrays.asList(
        "141823","141822","141824","141821","141825","141818","141819","141820","141826","141827",
        "000000","111111","222222","123456","999999","123123","00000","0000"
    ));

    public static class MailAccount {
        public String email = "";
        public String token = "";
    }

    // ─────────────────────────────────────────────────────────────
    //  HEADERS
    // ─────────────────────────────────────────────────────────────

    private static Map<String, String> headers() {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36");
        h.put("Accept", "application/json");
        h.put("Content-Type", "application/json");
        h.put("Application-Name", "web");
        h.put("Application-Version", "4.0.0");
        h.put("X-CORS-Header", X_CORS);
        h.put("X-Requested-With", "mark.via.gp");
        h.put("Origin", "https://temp-mail.io");
        h.put("Referer", "https://temp-mail.io/");
        h.put("Sec-Fetch-Site", "same-site");
        h.put("Sec-Fetch-Mode", "cors");
        h.put("Sec-Fetch-Dest", "empty");
        h.put("Accept-Language", "en-US,en;q=0.9");
        return h;
    }

    // ─────────────────────────────────────────────────────────────
    //  CREATE ACCOUNT
    // ─────────────────────────────────────────────────────────────

    public static MailAccount create() {
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                MailAccount acc = tryCreateOnce();
                if (acc != null) {
                    Logger.success("Mail created: " + acc.email);
                    return acc;
                }
            } catch (Exception e) {
                Logger.fail("Mail Attempt " + attempt + " Exception: " + e.getMessage());
            }
            try { Thread.sleep(1200L * attempt); } catch (Exception ignored) {}
        }
        Logger.fail("temp-mail.io: All create attempts failed");
        return null;
    }

    private static MailAccount tryCreateOnce() throws Exception {
        HttpUtil http = new HttpUtil();
        Map<String, String> h = headers();

        // {"min_name_length":10,"max_name_length":10}
        JSONObject bodyObj = new JSONObject();
        bodyObj.put("min_name_length", 10);
        bodyObj.put("max_name_length", 10);

        HttpUtil.Response r = http.post(MAIL_BASE + "/email/new", h, bodyObj.toString());

        if (r.code != 200 && r.code != 201) {
            String err = r.body;
            if (err != null && err.length() > 200) err = err.substring(0, 200);
            Logger.fail("Create HTTP " + r.code + " | " + err);
            return null;
        }
        if (r.body == null) {
            Logger.fail("Create: empty body");
            return null;
        }

        JSONObject j = new JSONObject(r.body);
        String email = j.optString("email", "").trim();
        String token = j.optString("token", "").trim();

        if (email.isEmpty() || token.isEmpty()) {
            Logger.fail("Create: missing email/token");
            return null;
        }

        MailAccount acc = new MailAccount();
        acc.email = email;
        acc.token = token;
        return acc;
    }

    // ─────────────────────────────────────────────────────────────
    //  WAIT FOR OTP
    // ─────────────────────────────────────────────────────────────

    public static String waitForOtp(MailAccount acc, int timeoutSec, String[] senders) {
        long deadline = System.currentTimeMillis() + timeoutSec * 1000L;
        Set<String> seenIds = new HashSet<>();

        while (System.currentTimeMillis() < deadline) {
            try {
                HttpUtil http = new HttpUtil();
                Map<String, String> h = headers();

                String url = MAIL_BASE + "/email/" + acc.email + "/messages";
                HttpUtil.Response r = http.get(url, h);

                if (r.code == 404) {
                    // messages not ready yet, keep polling
                } else if (r.code == 200 && r.body != null) {
                    JSONArray msgs = new JSONArray(r.body);
                    if (msgs.length() > 0) {
                        // newest first (API returns newest at index 0)
                        for (int i = 0; i < msgs.length(); i++) {
                            JSONObject msg = msgs.getJSONObject(i);
                            String id = msg.optString("id", "");
                            if (id.isEmpty() || seenIds.contains(id)) continue;
                            seenIds.add(id);

                            String subject = msg.optString("subject", "").toLowerCase();
                            String fromRaw = msg.optString("from", "").toLowerCase();

                            // Extract plain address inside <...>
                            String fromAddr = fromRaw;
                            int lt = fromRaw.indexOf('<');
                            int gt = fromRaw.indexOf('>');
                            if (lt >= 0 && gt > lt) fromAddr = fromRaw.substring(lt + 1, gt);

                            boolean senderMatch = false;
                            for (String s : senders) {
                                if (fromAddr.contains(s) || fromRaw.contains(s) || subject.contains(s)) {
                                    senderMatch = true; break;
                                }
                            }
                            if (!senderMatch) continue;

                            Logger.info("OTP mail: " + fromAddr + " | " + subject);

                            String bodyText = msg.optString("body_text", "");
                            String bodyHtml = msg.optString("body_html", "");

                            // 1) Try subject (fast)
                            String code = extractOtp(subject);
                            if (code != null) return code;

                            // 2) Try body_text
                            code = extractOtp(bodyText);
                            if (code != null) return code;

                            // 3) Try body_html (strip tags first)
                            String htmlPlain = bodyHtml.replaceAll("<[^>]+>", " ");
                            code = extractOtp(htmlPlain);
                            if (code != null) return code;
                        }
                    }
                }
            } catch (Exception e) {
                // ignore transient errors, keep polling
            }
            try { Thread.sleep(3000); } catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * Extract OTP from text. Accepts 5 or 6 digit codes.
     * Prefers 6-digit, falls back to 5-digit (Facebook uses 5).
     */
    private static String extractOtp(String text) {
        if (text == null || text.isEmpty()) return null;

        // 6-digit first
        Matcher m6 = Pattern.compile("\\b(\\d{6})\\b").matcher(text);
        while (m6.find()) {
            String code = m6.group(1);
            if (!BLOCKED_OTP_CODES.contains(code)) return code;
        }
        // Then 5-digit
        Matcher m5 = Pattern.compile("\\b(\\d{5})\\b").matcher(text);
        while (m5.find()) {
            String code = m5.group(1);
            if (!BLOCKED_OTP_CODES.contains(code)) return code;
        }
        return null;
    }
}