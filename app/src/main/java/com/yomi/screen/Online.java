package com.yomi.screen;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** Google Translate's public web endpoint. Any failure returns null and the on-device model takes over. */
final class Online {
    static JSONArray translate(JSONArray texts) {
        try {
            StringBuilder q = new StringBuilder();
            for (int i = 0; i < texts.length(); i++) q.append(i > 0 ? "\n" : "").append(texts.getString(i));
            String[] lines = call(q.toString()).split("\n", -1);
            JSONArray out = new JSONArray();
            int at = 0;
            for (int i = 0; i < texts.length(); i++) {
                int n = texts.getString(i).split("\n", -1).length;
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < n; k++) sb.append(k > 0 ? "\n" : "").append(lines[at++].trim());
                out.put(sb.toString());
            }
            return at == lines.length ? out : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String call(String q) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=ja&tl=en&dt=t").openConnection();
        boolean done = false;
        try {
            c.setConnectTimeout(2500);
            c.setReadTimeout(4500);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8");
            c.getOutputStream().write(("q=" + URLEncoder.encode(q, "UTF-8")).getBytes("UTF-8"));
            if (c.getResponseCode() != 200) throw new Exception("http");
            // Read to the end without disconnecting, so the next request reuses this connection.
            String body = text(c.getInputStream());
            done = true;
            return parse(body);
        } finally {
            if (!done) c.disconnect();
        }
    }

    private static String text(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        in.close();
        return b.toString("UTF-8");
    }

    /** Opens the connection ahead of time, so the first live sentence doesn't wait for it. Sends no text. */
    static void warm() {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("https://translate.googleapis.com/generate_204").openConnection();
                c.setConnectTimeout(2500);
                c.setReadTimeout(2500);
                InputStream in = c.getResponseCode() < 400 ? c.getInputStream() : c.getErrorStream();
                if (in != null) text(in);
            } catch (Exception ignored) { }
        }).start();
    }

    /** [[["English","Japanese",...],...],...] */
    static String parse(String body) throws Exception {
        JSONArray segs = new JSONArray(body).getJSONArray(0);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segs.length(); i++) if (!segs.getJSONArray(i).isNull(0)) sb.append(segs.getJSONArray(i).getString(0));
        return sb.toString();
    }
}
