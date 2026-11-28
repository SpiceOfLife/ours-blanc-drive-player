package app.oursblanc.driveplayer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URLEncoder;

/**
 * Google OAuth credentials handed over by tools/link_drive.py (client id/secret + refresh token).
 * Access tokens are refreshed on the phone; the password never touches the phone.
 */
public final class Auth {
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";

    private static SharedPreferences sp;
    private static String accessToken;
    private static long expiresAt;

    private Auth() {}

    public static void init(Context c) {
        sp = c.getSharedPreferences("auth", Context.MODE_PRIVATE);
    }

    public static boolean isLinked() {
        return sp.getString("refresh", "").length() > 0;
    }

    public static String account() { return sp.getString("account", ""); }

    public static void save(String clientId, String clientSecret, String refreshToken, String account) {
        sp.edit().putString("client_id", clientId).putString("client_secret", clientSecret)
                .putString("refresh", refreshToken).putString("account", account == null ? "" : account).commit();
        synchronized (Auth.class) { accessToken = null; expiresAt = 0; }
    }

    public static void unlink() {
        sp.edit().clear().commit();
        synchronized (Auth.class) { accessToken = null; expiresAt = 0; }
    }

    /** A valid access token, refreshing when needed. Blocking — never call on the UI thread. */
    public static synchronized String token() throws IOException {
        if (accessToken != null && System.currentTimeMillis() < expiresAt - 60000) return accessToken;
        if (!isLinked()) throw new IOException("Not linked to Google Drive");
        final String form = "grant_type=refresh_token"
                + "&client_id=" + enc(sp.getString("client_id", ""))
                + "&client_secret=" + enc(sp.getString("client_secret", ""))
                + "&refresh_token=" + enc(sp.getString("refresh", ""));
        HttpURLConnection c = Net.execute(new Net.Request() {
            public HttpURLConnection run(boolean extended) throws IOException {
                HttpURLConnection h = Net.open(TOKEN_URL, extended);
                Net.writeForm(h, form);
                return h;
            }
        });
        String body = Net.body(c);
        try {
            JSONObject j = new JSONObject(body);
            if (!j.has("access_token")) {
                String err = j.optString("error", "unknown");
                if ("invalid_grant".equals(err)) throw new IOException("Google sign-in expired. Run link_drive.py again.");
                throw new IOException("Token refresh failed: " + err);
            }
            accessToken = j.getString("access_token");
            expiresAt = System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000L;
            return accessToken;
        } catch (JSONException e) {
            throw new IOException("Token refresh failed (HTTP " + c.getResponseCode() + ")");
        }
    }

    /** Call after a 401 so the next {@link #token()} refreshes. */
    public static synchronized void invalidate() { accessToken = null; expiresAt = 0; }

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { return s; }
    }
}
