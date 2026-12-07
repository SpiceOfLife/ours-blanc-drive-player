package app.oursblanc.driveplayer;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import app.oursblanc.driveplayer.ui.ClickWheel;
import app.oursblanc.driveplayer.ui.IPodScreen;
import app.oursblanc.driveplayer.ui.Theme;

/** iPod classic: menu screen on top, click wheel below. */
public class IPodActivity extends Activity implements ClickWheel.Listener, IPodScreen.Listener,
        PlayerService.Listener, LibrarySync.Listener {

    // ------------------------------------------------------------------ page model

    /** What a page shows, so it can be rebuilt after downloads / library updates. */
    static final class Spec {
        final String type, arg, title;
        final boolean dl;
        Item target; // for option pages
        Spec(String type, String arg, String title, boolean dl) { this.type = type; this.arg = arg; this.title = title; this.dl = dl; }
    }

    static final int K_MENU = 0, K_ARTIST = 1, K_ALBUM = 2, K_GENRE = 3, K_FOLDER = 4, K_SONG = 5, K_ACTION = 6, K_SONG_ID = 7;

    static final class Item {
        final int kind;
        final String key, label;
        final boolean dl;
        Item(int kind, String key, String label, boolean dl) { this.kind = kind; this.key = key; this.label = label; this.dl = dl; }
    }

    static final class Page extends IPodScreen.Page {
        Spec spec;
        List<LibraryDb.Song> songs;
    }

    private final ArrayList<Page> stack = new ArrayList<Page>();
    private final Handler handler = new Handler();
    private IPodScreen screen;
    private ClickWheel wheel;
    private LibraryDb db;
    private AudioManager audio;
    private final IPodScreen.NowPlaying np = new IPodScreen.NowPlaying();

    // wheel acceleration / now-playing modes
    private long lastStepAt;
    private int streak;
    private long modeUntil;
    private int pendingSeekMs = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Theme.init(this);
        Feedback.init(this);
        db = LibraryDb.get(this);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B0B0C);
        screen = new IPodScreen(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.47f);
        sp.setMargins(Theme.dp(10), Theme.dp(10), Theme.dp(10), Theme.dp(4));
        root.addView(screen, sp);
        wheel = new ClickWheel(this);
        wheel.setListener(this);
        root.addView(wheel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.53f));
        setContentView(root);

        push(build(new Spec("root", null, "Music", false)));
        if (getIntent().getBooleanExtra("nowPlaying", false)) openNowPlaying();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("nowPlaying", false)) openNowPlaying();
    }

    // ------------------------------------------------------------------ building pages

    private Page build(Spec s) {
        Page p = new Page();
        p.spec = s;
        p.title = s.title;
        String t = s.type;
        if (t.equals("root")) buildRoot(p);
        else if (t.equals("playlists")) {
            menu(p, "Recently Added", "recentAdded");
            menu(p, "Recently Played", "recentPlayed");
            menu(p, "Most Played", "mostPlayed");
            menu(p, "On-The-Go", "otg");
        } else if (t.equals("artists")) groupRows(p, db.artists(s.dl), K_ARTIST, s.dl, true, false);
        else if (t.equals("albums")) groupRows(p, db.albums(null, s.dl), K_ALBUM, s.dl, true, true);
        else if (t.equals("genres")) groupRows(p, db.genres(s.dl), K_GENRE, s.dl, true, false);
        else if (t.equals("genre")) groupRows(p, db.genreArtists(s.arg), K_ARTIST, false, true, false);
        else if (t.equals("artist")) {
            List<LibraryDb.Group> albums = db.albums(s.arg, s.dl);
            Item all = new Item(K_MENU, "artistSongs", "All Songs", s.dl);
            addRow(p, "All Songs", null, true, all);
            for (LibraryDb.Group g : albums) {
                IPodScreen.Row r = addRow(p, g.name, g.count + (g.count == 1 ? " song" : " songs"), true,
                        new Item(K_ALBUM, g.key, g.name, s.dl));
                r.artKey = g.key;
            }
            p.tall = true;
        } else if (t.equals("album")) {
            songRows(p, db.songs("album_key = ?" + (s.dl ? " AND dl_state = 2" : ""), new String[]{s.arg}, LibraryDb.ALBUM_ORDER), false, true);
        } else if (t.equals("artistSongs")) {
            songRows(p, db.songs("artist = ? COLLATE NOCASE" + (s.dl ? " AND dl_state = 2" : ""), new String[]{s.arg},
                    "album_key, " + LibraryDb.ALBUM_ORDER), false, false);
        } else if (t.equals("songs")) {
            songRows(p, db.songs(s.dl ? "dl_state = 2" : null, null, LibraryDb.TITLE_ORDER), true, false);
        } else if (t.equals("folders") || t.equals("folder")) {
            String parent = s.arg != null ? s.arg : (Prefs.libraryRoot().length() > 0 ? Prefs.libraryRoot() : "root");
            for (LibraryDb.Group g : db.subfolders(parent)) addRow(p, g.name, null, true, new Item(K_FOLDER, g.key, g.name, false));
            List<LibraryDb.Song> here = db.songs("folder_id = ?", new String[]{parent}, "name COLLATE NOCASE");
            int folderRows = p.rows.size();
            songRows(p, here, false, false);
            p.selected = 0;
            p.empty = folderRows == 0 && here.isEmpty() ? "Empty folder" : p.empty;
        } else if (t.equals("downloaded")) buildDownloaded(p);
        else if (t.equals("recentAdded")) songRows(p, db.songs(null, null, "added DESC LIMIT 100"), true, false);
        else if (t.equals("recentPlayed")) songRows(p, db.songs("last_played > 0", null, "last_played DESC LIMIT 100"), true, false);
        else if (t.equals("mostPlayed")) songRows(p, db.songs("plays > 0", null, "plays DESC LIMIT 50"), true, false);
        else if (t.equals("otg")) {
            songRows(p, db.otg(), true, false);
            if (!p.songs.isEmpty()) addRow(p, "Clear Playlist", null, false, new Item(K_ACTION, "otgClear", "", false));
            p.empty = "Hold the centre button on a song to add it";
        } else if (t.equals("options")) buildOptions(p, s.target);
        else if (t.equals("confirmAll")) {
            int n = db.count(false) - db.count(true);
            p.title = "Download " + n + " songs?";
            addRow(p, "Download All", null, false, new Item(K_ACTION, "downloadAll", "", false));
            addRow(p, "Cancel", null, false, new Item(K_ACTION, "back", "", false));
        }
        markOffline(p);
        return p;
    }

    private void buildRoot(Page p) {
        if (!Auth.isLinked()) {
            addRow(p, "Link Google Drive", null, true, new Item(K_ACTION, "link", "", false));
            addRow(p, "Settings", null, true, new Item(K_ACTION, "settings", "", false));
            return;
        }
        menu(p, "Playlists", "playlists");
        menu(p, "Artists", "artists");
        menu(p, "Albums", "albums");
        menu(p, "Songs", "songs");
        menu(p, "Genres", "genres");
        menu(p, "Folders", "folders");
        menu(p, "Downloaded", "downloaded");
        addRow(p, "Shuffle Songs", null, false, new Item(K_ACTION, "shuffleAll", "", false));
        if (PlayerService.current() != null) addRow(p, "Now Playing", null, true, new Item(K_ACTION, "nowPlaying", "", false));
        addRow(p, "Settings", null, true, new Item(K_ACTION, "settings", "", false));
        if (LibrarySync.isRunning()) {
            addRow(p, LibrarySync.progress(), null, false, new Item(K_ACTION, "none", "", false)).dim = true;
        } else if (db.count(false) == 0) {
            addRow(p, "Update Library", "empty", false, new Item(K_ACTION, "sync", "", false));
        } else if (TagScanner.isRunning() && TagScanner.progress().length() > 0) {
            addRow(p, TagScanner.progress(), null, false, new Item(K_ACTION, "none", "", false)).dim = true;
        } else if (ArtScanner.isRunning() && ArtScanner.progress().length() > 0) {
            addRow(p, ArtScanner.progress(), null, false, new Item(K_ACTION, "none", "", false)).dim = true;
        }
    }

    private void buildDownloaded(Page p) {
        int n = db.count(true);
        addRow(p, "Artists", null, true, new Item(K_MENU, "artists", "Artists", true));
        addRow(p, "Albums", null, true, new Item(K_MENU, "albums", "Albums", true));
        addRow(p, "Songs", n + "", true, new Item(K_MENU, "songs", "Songs", true));
        addRow(p, "Shuffle Downloaded", null, false, new Item(K_ACTION, "shuffleDl", "", false));
        int queued = db.queuedDownloads();
        if (DownloadService.isRunning() || queued > 0) {
            String st = DownloadService.isRunning() ? DownloadService.progress() : queued + " waiting — " + DownloadService.progress();
            addRow(p, st.length() > 0 ? st : queued + " waiting", null, false, new Item(K_ACTION, "queueMenu", "", false)).dim = true;
        } else if (DownloadService.progress().length() > 0) {
            addRow(p, DownloadService.progress(), null, false, new Item(K_ACTION, "none", "", false)).dim = true;
        }
        addRow(p, "Download All Music", null, true, new Item(K_ACTION, "confirmAll", "", false));
        addRow(p, "On SD card", String.format(Locale.US, "%.0f MB", db.downloadedBytes() / 1048576.0), false,
                new Item(K_ACTION, "none", "", false));
    }

    private void buildOptions(Page p, Item target) {
        p.title = target.label;
        List<LibraryDb.Song> songs = songsFor(target);
        boolean anyDl = false, allDl = !songs.isEmpty(), anyQueued = false;
        for (LibraryDb.Song s : songs) {
            if (s.dlState == LibraryDb.DL_DONE) anyDl = true; else allDl = false;
            if (s.dlState == LibraryDb.DL_QUEUED) anyQueued = true;
        }
        PlayerService.Track cur = PlayerService.current();
        if (cur != null && target.kind == K_SONG_ID && cur.id.equals(target.key)) {
            if (PlayerService.loopA() >= 0) addRow(p, "Clear A-B Repeat", null, false, new Item(K_ACTION, "optClearAB", "", false));
            if (PlayerService.speed() != 1f) addRow(p, "Reset Speed", Math.round(PlayerService.speed() * 100) + "%", false,
                    new Item(K_ACTION, "optResetSpeed", "", false));
        }
        addRow(p, "Play", null, false, new Item(K_ACTION, "optPlay", "", false));
        if (songs.size() > 1) addRow(p, "Shuffle", null, false, new Item(K_ACTION, "optShuffle", "", false));
        addRow(p, "Add to On-The-Go", null, false, new Item(K_ACTION, "optOtg", "", false));
        if (!allDl) addRow(p, anyQueued ? "Downloading…" : "Download" + (songs.size() > 1 ? " (" + songs.size() + ")" : ""),
                null, false, new Item(K_ACTION, "optDownload", "", false));
        if (anyDl) addRow(p, "Remove Download", null, false, new Item(K_ACTION, "optRemove", "", false));
        addRow(p, "Cancel", null, false, new Item(K_ACTION, "back", "", false));
    }

    private void menu(Page p, String label, String spec) {
        addRow(p, label, null, true, new Item(K_MENU, spec, label, false));
    }

    private IPodScreen.Row addRow(Page p, String text, String detail, boolean chevron, Item item) {
        IPodScreen.Row r = new IPodScreen.Row();
        r.text = text;
        r.detail = detail;
        r.chevron = chevron;
        r.payload = item;
        p.rows.add(r);
        return r;
    }

    private void groupRows(Page p, List<LibraryDb.Group> groups, int kind, boolean dl, boolean letters, boolean tall) {
        for (LibraryDb.Group g : groups) {
            IPodScreen.Row r = addRow(p, g.name, tall ? (g.detail != null ? g.detail : "") : null, true, new Item(kind, g.key, g.name, dl));
            r.letter = letterOf(g.name);
            if (tall) r.artKey = g.key;
        }
        p.tall = tall;
    }

    private void songRows(Page p, List<LibraryDb.Song> songs, boolean showArtist, boolean numbered) {
        p.songs = songs;
        for (int i = 0; i < songs.size(); i++) {
            LibraryDb.Song s = songs.get(i);
            String label = numbered && s.track > 0 ? s.track + ". " + s.title : s.title;
            IPodScreen.Row r = addRow(p, label, showArtist ? s.artist : null, false, new Item(K_SONG, String.valueOf(i), s.title, false));
            r.downloaded = s.dlState == LibraryDb.DL_DONE;
            r.queued = s.dlState == LibraryDb.DL_QUEUED;
            r.letter = letterOf(s.title);
        }
        p.empty = "No songs";
    }

    /** Offline: grey out songs that aren't on the phone. */
    private void markOffline(Page p) {
        if (p.songs == null || Net.online()) return;
        for (IPodScreen.Row r : p.rows) {
            Item it = (Item) r.payload;
            if (it.kind != K_SONG) continue;
            LibraryDb.Song s = p.songs.get(Integer.parseInt(it.key));
            r.dim = !r.downloaded && !AudioCache.has(s.id);
        }
    }

    private static String letterOf(String s) {
        if (s == null || s.length() == 0) return "#";
        String t = s.toLowerCase(Locale.US).startsWith("the ") && s.length() > 4 ? s.substring(4) : s;
        char ch = Character.toUpperCase(t.charAt(0));
        return Character.isLetter(ch) ? String.valueOf(ch) : "#";
    }

    private List<LibraryDb.Song> songsFor(Item it) {
        String dl = it.dl ? " AND dl_state = 2" : "";
        switch (it.kind) {
            case K_ARTIST: return db.songs("artist = ? COLLATE NOCASE" + dl, new String[]{it.key}, "album_key, " + LibraryDb.ALBUM_ORDER);
            case K_ALBUM: return db.songs("album_key = ?" + dl, new String[]{it.key}, LibraryDb.ALBUM_ORDER);
            case K_GENRE: return db.songs("genre = ? COLLATE NOCASE", new String[]{it.key}, "artist COLLATE NOCASE, album_key, " + LibraryDb.ALBUM_ORDER);
            case K_FOLDER: return db.songs("folder_id = ?", new String[]{it.key}, "name COLLATE NOCASE");
            case K_SONG_ID: {
                List<LibraryDb.Song> one = new ArrayList<LibraryDb.Song>();
                LibraryDb.Song s = db.song(it.key);
                if (s != null) one.add(s);
                return one;
            }
            default: return new ArrayList<LibraryDb.Song>();
        }
    }

    // ------------------------------------------------------------------ navigation

    private Page top() { return stack.get(stack.size() - 1); }

    private void push(Page p) {
        stack.add(p);
        screen.show(p);
    }

    private void pop() {
        if (stack.size() <= 1) return;
        stack.remove(stack.size() - 1);
        Page p = top();
        if (!p.nowPlaying) rebuild(p);
        screen.show(top());
    }

    /** Rebuild a page in place (after downloads, sync…) keeping the selection. */
    private void rebuild(Page old) {
        if (old.nowPlaying) return;
        Page fresh = build(old.spec);
        fresh.selected = Math.min(old.selected, Math.max(0, fresh.rows.size() - 1));
        fresh.top = old.top;
        stack.set(stack.indexOf(old), fresh);
        if (top() == fresh) screen.show(fresh);
    }

    private void openNowPlaying() {
        if (PlayerService.current() == null) return;
        if (top().nowPlaying) return;
        Page p = new Page();
        p.nowPlaying = true;
        p.title = "Now Playing";
        p.spec = new Spec("nowPlaying", null, "Now Playing", false);
        updateNowPlaying();
        push(p);
    }

    private void activate(IPodScreen.Row row) {
        Item it = (Item) row.payload;
        Page cur = top();
        switch (it.kind) {
            case K_MENU: {
                if (it.key.equals("artistSongs")) {
                    push(build(new Spec("artistSongs", cur.spec.arg, cur.spec.title, it.dl)));
                } else {
                    push(build(new Spec(it.key, null, it.label, it.dl)));
                }
                break;
            }
            case K_ARTIST: push(build(new Spec("artist", it.key, it.label, it.dl))); break;
            case K_ALBUM: push(build(new Spec("album", it.key, it.label, it.dl))); break;
            case K_GENRE: push(build(new Spec("genre", it.key, it.label, false))); break;
            case K_FOLDER: push(build(new Spec("folder", it.key, it.label, false))); break;
            case K_SONG: playFrom(cur.songs, Integer.parseInt(it.key), cur.title, false); break;
            case K_ACTION: action(it.key, cur); break;
            default: break;
        }
    }

    private void action(String a, Page cur) {
        if (a.equals("link")) startActivity(new Intent(this, LinkActivity.class));
        else if (a.equals("settings")) startActivity(new Intent(this, SettingsActivity.class));
        else if (a.equals("sync")) LibrarySync.start(this);
        else if (a.equals("nowPlaying")) openNowPlaying();
        else if (a.equals("shuffleAll")) shuffle(db.songs(null, null, "id"), "Shuffle Songs");
        else if (a.equals("shuffleDl")) shuffle(db.songs("dl_state = 2", null, "id"), "Downloaded");
        else if (a.equals("otgClear")) { db.otgClear(); rebuild(cur); }
        else if (a.equals("confirmAll")) push(build(new Spec("confirmAll", null, "Download All", false)));
        else if (a.equals("downloadAll")) {
            Downloads.queue(this, db.songs("dl_state = 0", null, "id"));
            pop();
            rebuild(top());
        } else if (a.equals("queueMenu")) {
            Page p = new Page();
            p.spec = new Spec("queue", null, "Downloads", false);
            p.title = "Downloads";
            addRow(p, "Cancel Waiting Downloads", null, false, new Item(K_ACTION, "cancelQueue", "", false));
            addRow(p, "Back", null, false, new Item(K_ACTION, "back", "", false));
            push(p);
        } else if (a.equals("cancelQueue")) {
            startService(new Intent(this, DownloadService.class).setAction(DownloadService.ACTION_CANCEL));
            db.cancelQueuedDownloads();
            pop();
            rebuild(top());
        } else if (a.equals("back")) pop();
        else if (a.startsWith("opt")) {
            Item target = cur.spec.target;
            List<LibraryDb.Song> songs = songsFor(target);
            pop();
            if (a.equals("optPlay")) playFrom(songs, 0, target.label, false);
            else if (a.equals("optShuffle")) shuffle(songs, target.label);
            else if (a.equals("optOtg")) { db.otgAdd(songs); toastRow("Added to On-The-Go"); }
            else if (a.equals("optDownload")) { Downloads.queue(this, songs); toastRow("Downloading " + songs.size() + (songs.size() == 1 ? " song" : " songs")); }
            else if (a.equals("optRemove")) { Downloads.remove(songs); toastRow("Removed from SD card"); }
            else if (a.equals("optClearAB")) PlayerService.clearLoop();
            else if (a.equals("optResetSpeed")) PlayerService.setSpeed(1f);
            rebuild(top());
        }
    }

    private void toastRow(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }

    private void options(IPodScreen.Row row) {
        Item it = (Item) row.payload;
        if (it.kind == K_MENU || it.kind == K_ACTION) return;
        Item target = it;
        if (it.kind == K_SONG) { // freeze the song as its own target
            LibraryDb.Song s = top().songs.get(Integer.parseInt(it.key));
            target = new Item(K_SONG_ID, s.id, s.title, false);
        }
        Spec spec = new Spec("options", null, it.label, false);
        spec.target = target;
        Feedback.press();
        push(build(spec));
    }

    private void playFrom(List<LibraryDb.Song> songs, int index, String from, boolean shuffled) {
        if (songs == null || songs.isEmpty()) return;
        List<PlayerService.Track> tracks = new ArrayList<PlayerService.Track>();
        for (LibraryDb.Song s : songs) tracks.add(s.toTrack());
        PlayerService.playQueue(this, tracks, Math.max(0, index), from);
        openNowPlaying();
    }

    private void shuffle(List<LibraryDb.Song> songs, String from) {
        if (songs.isEmpty()) return;
        if (!Net.online()) {
            List<LibraryDb.Song> local = new ArrayList<LibraryDb.Song>();
            for (LibraryDb.Song s : songs) if (Downloads.playableOffline(s)) local.add(s);
            songs = local;
            if (songs.isEmpty()) { toastRow("Nothing downloaded yet"); return; }
        }
        songs = new ArrayList<LibraryDb.Song>(songs);
        Collections.shuffle(songs);
        playFrom(songs, 0, from, false);
    }

    // ------------------------------------------------------------------ click wheel

    @Override
    public void onWheel(int steps) {
        Page p = top();
        Feedback.tick();
        if (p.nowPlaying) {
            if (np.mode == 3) { // speed
                PlayerService.setSpeed(PlayerService.speed() + steps * 0.05f);
                np.speed = PlayerService.speed();
                modeUntil = SystemClock.uptimeMillis() + 8000;
            } else if (np.mode == 4) { // A-B fine-tune
                PlayerService.nudgeLoop(steps);
                modeUntil = SystemClock.uptimeMillis() + 30000;
            } else if (np.mode == 2) { // scrub
                int base = pendingSeekMs >= 0 ? pendingSeekMs : PlayerService.positionMs();
                pendingSeekMs = Math.max(0, Math.min(PlayerService.durationMs(), base + steps * 2000));
                np.positionMs = pendingSeekMs;
                handler.removeCallbacks(applySeek);
                handler.postDelayed(applySeek, 300);
                modeUntil = SystemClock.uptimeMillis() + 4000;
            } else { // volume
                int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                int v = Math.max(0, Math.min(max, audio.getStreamVolume(AudioManager.STREAM_MUSIC) + steps));
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
                np.mode = 1;
                np.volume = v / (float) max;
                modeUntil = SystemClock.uptimeMillis() + 1800;
            }
            screen.setNowPlaying(np);
            screen.invalidate();
            return;
        }
        if (p.rows.isEmpty()) return;
        long now = SystemClock.uptimeMillis();
        streak = now - lastStepAt < 70 ? streak + 1 : 0;
        lastStepAt = now;
        int mult = 1;
        if (p.rows.size() > 60) mult = streak > 24 ? 8 : streak > 12 ? 4 : streak > 5 ? 2 : 1;
        int before = p.selected;
        p.selected = Math.max(0, Math.min(p.rows.size() - 1, p.selected + steps * mult));
        screen.ensureVisible();
        screen.invalidate();
        if (mult > 1 && p.selected != before && p.rows.get(p.selected).letter != null) {
            screen.flashLetter(p.rows.get(p.selected).letter);
        }
    }

    private final Runnable applySeek = new Runnable() {
        public void run() {
            if (pendingSeekMs >= 0) PlayerService.seekTo(pendingSeekMs);
            pendingSeekMs = -1;
        }
    };

    @Override
    public void onMenu() {
        Feedback.press();
        if (top().nowPlaying && np.mode != 0) { np.mode = 0; screen.invalidate(); return; }
        pop();
    }

    @Override
    public void onMenuHold() {
        Feedback.press();
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        rebuild(top());
        screen.show(top());
    }

    @Override
    public void onSelect() {
        Feedback.press();
        Page p = top();
        if (p.nowPlaying) {
            np.mode = np.mode == 2 ? 3 : np.mode == 3 ? 4 : np.mode == 4 ? 0 : 2;
            modeUntil = SystemClock.uptimeMillis() + (np.mode == 4 ? 30000 : np.mode == 3 ? 8000 : 4000);
            screen.invalidate();
            return;
        }
        if (p.rows.isEmpty()) return;
        activate(p.rows.get(p.selected));
    }

    @Override
    public void onSelectHold() {
        Page p = top();
        if (p.nowPlaying) {
            PlayerService.Track t = PlayerService.current();
            LibraryDb.Song s = t == null ? null : db.song(t.id);
            if (s == null) return;
            Spec spec = new Spec("options", null, s.title, false);
            spec.target = new Item(K_SONG_ID, s.id, s.title, false);
            Feedback.press();
            push(build(spec));
            return;
        }
        if (!p.rows.isEmpty()) options(p.rows.get(p.selected));
    }

    @Override
    public void onPlayPause() {
        Feedback.press();
        if (PlayerService.current() != null) { PlayerService.command(this, PlayerService.ACTION_TOGGLE); return; }
        Page p = top();
        if (!p.rows.isEmpty()) {
            Item it = (Item) p.rows.get(p.selected).payload;
            if (it.kind == K_SONG) activate(p.rows.get(p.selected));
        }
    }

    @Override
    public void onPlayHold() {
        Feedback.press();
        PlayerService.command(this, PlayerService.ACTION_STOP);
    }

    @Override
    public void onNext() {
        Feedback.press();
        if (abMode()) { PlayerService.setB(); modeUntil = SystemClock.uptimeMillis() + 30000; return; }
        if (PlayerService.current() != null) PlayerService.command(this, PlayerService.ACTION_NEXT);
    }

    private boolean abMode() { return top().nowPlaying && np.mode == 4 && PlayerService.current() != null; }

    @Override
    public void onPrev() {
        Feedback.press();
        if (abMode()) { PlayerService.setA(); modeUntil = SystemClock.uptimeMillis() + 30000; return; }
        if (PlayerService.current() != null) PlayerService.command(this, PlayerService.ACTION_PREV);
    }

    @Override
    public void onSeekHold(int direction) {
        if (PlayerService.current() == null || abMode()) return;
        Feedback.tick();
        PlayerService.seekTo(Math.max(0, PlayerService.positionMs() + direction * 5000));
    }

    @Override
    public void onRowTapped(int index) {
        Feedback.press();
        activate(top().rows.get(index));
    }

    // ------------------------------------------------------------------ live updates

    private void updateNowPlaying() {
        PlayerService.Track t = PlayerService.current();
        if (t == null) { np.title = ""; np.playing = false; screen.setNowPlaying(np); return; }
        np.title = t.title();
        np.artist = t.artist != null ? t.artist : PlayerService.folder();
        np.album = t.album != null ? t.album : "";
        np.artKey = t.albumKey;
        np.playing = PlayerService.isPlaying();
        np.durationMs = PlayerService.durationMs();
        if (pendingSeekMs < 0) np.positionMs = PlayerService.positionMs();
        np.counter = PlayerService.queueIndex() + " of " + PlayerService.queueSize();
        np.speed = PlayerService.speed();
        np.loopA = PlayerService.loopA();
        np.loopB = PlayerService.loopB();
        np.status = PlayerService.isPreparing() ? "Loading…" : PlayerService.status();
        if (np.mode != 0 && SystemClock.uptimeMillis() > modeUntil) np.mode = 0;
        screen.setNowPlaying(np);
    }

    private long lastRebuild, lastClock;
    private boolean wasBusy;

    private final Runnable tick = new Runnable() {
        public void run() {
            updateNowPlaying();
            Page p = top();
            if (p.nowPlaying) {
                if (PlayerService.current() == null) pop();
                screen.invalidate();
            } else {
                boolean libraryBusy = LibrarySync.isRunning() || TagScanner.isRunning() || ArtScanner.isRunning();
                long since = SystemClock.uptimeMillis() - lastRebuild;
                // Only pages whose content is a status line refresh themselves, and not too often
                boolean justFinished = wasBusy && !libraryBusy;
                wasBusy = libraryBusy;
                if ((p.spec.type.equals("root") && ((libraryBusy && since > 2000) || justFinished))
                        || (p.spec.type.equals("downloaded") && since > 3000)) {
                    lastRebuild = SystemClock.uptimeMillis();
                    rebuild(p);
                }
            }
            if (SystemClock.uptimeMillis() - lastClock > 20000) {
                lastClock = SystemClock.uptimeMillis();
                screen.refreshBattery();
                screen.invalidate();
            }
            // new artwork appears as it is found
            if (!p.nowPlaying && (p.tall || p.spec.type.equals("root")) && (ArtScanner.isRunning() || TagScanner.isRunning())) {
                screen.invalidate();
            } else if (p.nowPlaying && np.artKey != null && ArtScanner.isRunning()) {
                screen.invalidate();
            }
            handler.postDelayed(this, 500);
        }
    };

    @Override
    public void onPlayerChanged() {
        updateNowPlaying();
        Page p = top();
        if (!p.nowPlaying && p.spec.type.equals("root")) rebuild(p); // "Now Playing" row comes and goes
        screen.invalidate();
    }

    @Override
    public void onSyncProgress(final String text, final boolean done) {
        handler.post(new Runnable() {
            public void run() {
                if (done) rebuild(top().nowPlaying ? stack.get(0) : top());
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        PlayerService.addListener(this);
        screen.refreshBattery();
        rebuild(stack.get(0));
        if (!top().nowPlaying) rebuild(top());
        handler.post(tick);
        maybeSync();
    }

    private void maybeSync() {
        if (!Auth.isLinked() || LibrarySync.isRunning()) return;
        boolean empty = db.count(false) == 0;
        boolean hasCursor = Prefs.changesToken().length() > 0;
        // only ask Drive what changed (one small request), at most every 5 minutes
        boolean due = System.currentTimeMillis() - Prefs.lastCheck() > 5L * 60 * 1000;
        if (!empty && !hasCursor && Net.online()) LibrarySync.adoptCursor(); // library from an older version
        if ((empty || (hasCursor && due)) && Net.online()) LibrarySync.start(this);
        else if (Net.onWifi() && db.untaggedCount() > 0) TagScanner.start();
        else if (db.artPending() > 0) ArtScanner.start();
    }

    @Override
    protected void onPause() {
        PlayerService.removeListener(this);
        handler.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (stack.size() > 1) { onMenu(); return true; }
            moveTaskToBack(true); // keep playing
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) { startActivity(new Intent(this, SettingsActivity.class)); return true; }
        return super.onKeyDown(keyCode, e);
    }
}
