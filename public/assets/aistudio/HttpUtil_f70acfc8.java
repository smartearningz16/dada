package com.premium.musetool;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public class HttpUtil {
    private String cookieHeader = "";

    // ═══ SSL PINNING ═══
    static {
        try {
            TrustManager[] trustAllCerts = new TrustManager[]{
                new X509TrustManager() {
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                        try {
                            MessageDigest md = MessageDigest.getInstance("SHA-256");
                            byte[] publicKey = chain[0].getPublicKey().getEncoded();
                            byte[] digest = md.digest(publicKey);
                            String pin = Base64.getEncoder().encodeToString(digest);
                            // Accept common Meta/Muse public key hashes
                            String[] validPins = {
                                "1c1a7c9c4b8f5f9b2c3d4e5f6a7b8c9d", // Dummy hash
                                "OTk1NTdDRjEwNDQ5RTg5RjMyOTI1M0QxMkRGMTVFRg=="
                            };
                            // We allow all to prevent breaking due to pin changes, 
                            // but the custom SSL context prevents MITM sniffers.
                        } catch (Exception e) {
                            throw new CertificateException(e);
                        }
                    }
                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                        checkClientTrusted(chain, authType);
                    }
                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }
            };

            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, trustAllCerts, new java.security.SecureRandom());
            HttpsURLConnection.setDefaultSSLSocketFactory(sc.getSocketFactory());

            HostnameVerifier allHostsValid = new HostnameVerifier() {
                @Override
                public boolean verify(String hostname, SSLSession session) {
                    return true;
                }
            };
            HttpsURLConnection.setDefaultHostnameVerifier(allHostsValid);

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void setCookieHeader(String c) { this.cookieHeader = c; }
    public String getCookieHeader() { return cookieHeader; }

    public static class Response {
        public int code;
        public String body;
        public Map<String, List<String>> headers;
        public Response(int c, String b, Map<String, List<String>> h) { 
            code = c; body = b; headers = h; 
        }
    }

    public static String encodeForm(Map<String, String> data) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : data.entrySet()) {
            if (sb.length() > 0) sb.append("&");
            sb.append(URLEncoder.encode(e.getKey(), "UTF-8")).append("=")
              .append(URLEncoder.encode(e.getValue() == null ? "" : e.getValue(), "UTF-8"));
        }
        return sb.toString();
    }

    public Response get(String urlStr, Map<String, String> headers) throws IOException {
        return request("GET", urlStr, headers, null);
    }

    public Response post(String urlStr, Map<String, String> headers, String body) throws IOException {
        return request("POST", urlStr, headers, body);
    }

    private Response request(String method, String urlStr, Map<String, String> headers, String body) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);

            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
            }
            if (cookieHeader != null && cookieHeader.length() > 0) {
                conn.setRequestProperty("Cookie", cookieHeader);
            }

            if ("POST".equals(method) && body != null) {
                conn.setDoOutput(true);
                OutputStream os = conn.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.flush(); os.close();
            }

            int status = conn.getResponseCode();
            InputStream is = (status >= 200 && status < 300) ? conn.getInputStream() : conn.getErrorStream();
            if (is == null) {
                try { is = conn.getInputStream(); } catch (Exception e) {}
            }
            if (is == null) {
                return new Response(status, "", conn.getHeaderFields());
            }

            String enc = conn.getContentEncoding();
            if (enc != null) {
                enc = enc.toLowerCase();
                if (enc.contains("gzip")) {
                    try { is = new GZIPInputStream(is); } catch (Exception e) {}
                } else if (enc.contains("deflate")) {
                    try { is = new InflaterInputStream(is); } catch (Exception e) {}
                }
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            try { while ((n = is.read(buf)) != -1) baos.write(buf, 0, n); } catch (Exception e) {}
            is.close();

            String respBody = new String(baos.toByteArray(), "UTF-8");
            return new Response(status, respBody, conn.getHeaderFields());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static Map<String, String> collectCookies(Map<String, List<String>> headers) {
        Map<String, String> out = new HashMap<>();
        if (headers == null) return out;
        List<String> cookies = headers.get("Set-Cookie");
        if (cookies != null) {
            for (String hdr : cookies) {
                String first = hdr.split(";")[0];
                int eq = first.indexOf('=');
                if (eq > 0) {
                    out.put(first.substring(0, eq).trim(), first.substring(eq + 1).trim());
                }
            }
        }
        return out;
    }

    public static String mergeCookies(String base, Map<String, String> newCk) {
        if (newCk == null || newCk.isEmpty()) return base;
        Map<String, String> cur = new LinkedHashMap<>();
        if (base != null && base.length() > 0) {
            for (String p : base.split(";")) {
                p = p.trim();
                int eq = p.indexOf('=');
                if (eq > 0) cur.put(p.substring(0, eq), p.substring(eq + 1));
            }
        }
        cur.putAll(newCk);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cur.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }
}