package app.oursblanc.driveplayer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Google Drive API v3: folder listing and search (read-only). */
public final class Drive {
    public static final String ROOT = "root";
    public static final String SHARED = "shared";
    private static final String FOLDER = "application/vnd.google-apps.folder";
    private static final String API = "https://www.googleapis.com/drive/v3/files";

    private Drive() {}

    public static final class Item {
        public String id, name, mime;
        public long size;
        public boolean isFolder() { return FOLDER.equals(mime); }
        public boolean isAudio() { return !isFolder() && Drive.isAudio(name, mime); }
    }

    /** Media formats Android 2.3's MediaPlayer can decode. */
    static boolean isAudio(String name, String mime) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".aac") || n.endsWith(".ogg")
                || n.endsWith(".wav") || n.endsWith(".mid") || n.endsWith(".midi") || n.endsWith(".amr")
                || n.endsWith(".3gp") || n.endsWith(".mp4")) return true;
        return mime != null && mime.startsWith("audio/") && !n.endsWith(".flac") && !n.endsWith(".aif") && !n.endsWith(".aiff");
    }

    public static List<Item> listFolder(String folderId) throws IOException {
        String q;
        if (SHARED.equals(folderId)) q = "sharedWithMe = true and trashed = false";
        else q = "'" + folderId + "' in parents and trashed = false";
        return query(q, "folder,name_natural");
    }

    public static List<Item> search(String text) throws IOException {
        String t = text.replace("\\", "\\\\").replace("'", "\\'");
        return query("name contains '" + t + "' and trashed = false and (mimeType = '" + FOLDER
                + "' or mimeType contains 'audio/')", "folder,name_natural");
    }

    private static List<Item> query(String q, String order) throws IOException {
        List<Item> out = new ArrayList<Item>();
        String pageToken = null;
        int pages = 0;
        do {
            StringBuilder url = new StringBuilder(API);
            url.append("?q=").append(Auth.enc(q))
                    .append("&orderBy=").append(Auth.enc(order))
                    .append("&pageSize=500&includeItemsFromAllDrives=true&supportsAllDrives=true")
                    .append("&fields=").append(Auth.enc("nextPageToken,files(id,name,mimeType,size)"));
            if (pageToken != null) url.append("&pageToken=").append(Auth.enc(pageToken));
            JSONObject j = getJson(url.toString());
            try {
                JSONArray files = j.getJSONArray("files");
                for (int i = 0; i < files.length(); i++) {
                    JSONObject f = files.getJSONObject(i);
                    Item it = new Item();
                    it.id = f.getString("id");
                    it.name = f.optString("name", "?");
                    it.mime = f.optString("mimeType", "");
                    it.size = f.optLong("size", 0);
                    if (it.isFolder() || it.isAudio()) out.add(it);
                }
                pageToken = j.has("nextPageToken") ? j.getString("nextPageToken") : null;
            } catch (JSONException e) {
                throw new IOException("Unexpected Drive response");
            }
        } while (pageToken != null && ++pages < 10);
        Collections.sort(out, new Comparator<Item>() {
            public int compare(Item a, Item b) {
                if (a.isFolder() != b.isFolder()) return a.isFolder() ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    public static String mediaUrl(String fileId) {
        return API + "/" + fileId + "?alt=media&supportsAllDrives=true";
    }

    private static JSONObject getJson(final String url) throws IOException {
        for (int attempt = 0; attempt < 2; attempt++) {
            final String token = Auth.token();
            HttpURLConnection c = Net.execute(new Net.Request() {
                public HttpURLConnection run(boolean extended) throws IOException {
                    HttpURLConnection h = Net.open(url, extended);
                    h.setRequestProperty("Authorization", "Bearer " + token);
                    return h;
                }
            });
            int code = c.getResponseCode();
            String body = Net.body(c);
            if (code == 401 && attempt == 0) { Auth.invalidate(); continue; }
            if (code >= 400) throw new IOException("Drive error " + code);
            try { return new JSONObject(body); } catch (JSONException e) { throw new IOException("Bad JSON from Drive"); }
        }
        throw new IOException("Drive authorization failed");
    }
}
