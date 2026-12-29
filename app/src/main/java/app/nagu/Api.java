package app.nagu;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Talks to the Nagu server, the same one the web app uses, with the login the web app handed over. */
final class Api {
    private Api() { }

    static final String BASE = "https://nagu.aneeza.workers.dev";
    static final String HOST = "nagu.aneeza.workers.dev";

    /** The server says the login is no longer valid. */
    static final class AuthError extends IOException {
        AuthError() { super("Please log in again."); }
    }

    /** The server answered, but the item or request was refused (not a network problem). */
    static final class Refused extends IOException {
        final int status;
        Refused(int status, String msg) { super(msg); this.status = status; }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("nagu_sync", Context.MODE_PRIVATE);
    }

    static String token(Context c) { return prefs(c).getString("token", ""); }

    static void setToken(Context c, String t) { prefs(c).edit().putString("token", t == null ? "" : t).apply(); }

    static JSONObject get(Context c, String path, int timeoutMs) throws IOException { return call(c, "GET", path, null, timeoutMs); }

    static JSONObject post(Context c, String path, JSONObject body, int timeoutMs) throws IOException { return call(c, "POST", path, body, timeoutMs); }

    private static JSONObject call(Context c, String method, String path, JSONObject body, int timeoutMs) throws IOException {
        String tok = token(c);
        if (tok.isEmpty()) throw new AuthError();
        HttpURLConnection h = (HttpURLConnection) new URL(BASE + path).openConnection();
        try {
            h.setRequestMethod(method);
            h.setConnectTimeout(timeoutMs);
            h.setReadTimeout(timeoutMs);
            h.setRequestProperty("authorization", "Bearer " + tok);
            h.setRequestProperty("content-type", "application/json");
            if (body != null) {
                h.setDoOutput(true);
                try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            int code = h.getResponseCode();
            InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            String text = "";
            if (in != null) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) buf.write(b, 0, n);
                in.close();
                text = buf.toString("UTF-8");
            }
            if (code == 401) throw new AuthError();
            JSONObject d;
            try { d = new JSONObject(text.isEmpty() ? "{}" : text); } catch (JSONException e) { throw new IOException("Bad answer from the server"); }
            if (code >= 400) throw new Refused(code, d.optString("error", "Error " + code));
            return d;
        } finally {
            h.disconnect();
        }
    }
}
