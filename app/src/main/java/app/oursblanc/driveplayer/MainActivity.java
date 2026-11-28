package app.oursblanc.driveplayer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.oursblanc.driveplayer.ui.IconButton;
import app.oursblanc.driveplayer.ui.ItemIcon;
import app.oursblanc.driveplayer.ui.Segmented;
import app.oursblanc.driveplayer.ui.Theme;
import app.oursblanc.driveplayer.ui.Ui;

/** Drive browser with a mini player at the bottom. */
public class MainActivity extends Activity implements PlayerService.Listener {
    private static final String[] ROOTS = {"My Drive", "Shared"};

    /** Folder navigation stack: {id, name}. */
    private final ArrayList<String[]> stack = new ArrayList<String[]>();
    private final Map<String, List<Drive.Item>> listingCache = new HashMap<String, List<Drive.Item>>();
    private final Handler handler = new Handler();

    private LinearLayout root;
    private FrameLayout navHolder;
    private Segmented rootSwitch;
    private ListView list;
    private ItemAdapter adapter;
    private ProgressBar spinner;
    private TextView message, miniTitle, miniStatus, offlineLine;
    private IconButton miniButton;
    private LinearLayout searchBar;
    private EditText searchField;
    private int loadGeneration;
    private String searchQuery;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.init(this);
        stack.add(new String[]{Drive.ROOT, ROOTS[0]});

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BACKGROUND);

        navHolder = new FrameLayout(this);
        root.addView(navHolder, new LinearLayout.LayoutParams(Ui.MATCH, Theme.dp(46)));

        searchBar = new LinearLayout(this);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(Theme.dp(12), Theme.dp(2), Theme.dp(12), Theme.dp(8));
        searchField = new EditText(this);
        searchField.setHint("Search Drive");
        searchField.setSingleLine(true);
        searchField.setTextColor(Theme.LABEL);
        searchField.setHintTextColor(Theme.LABEL3);
        searchField.setTextSize(16);
        searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchField.setPadding(Theme.dp(12), Theme.dp(8), Theme.dp(12), Theme.dp(8));
        Ui.setBg(searchField, Ui.rounded(Theme.ELEVATED, 10));
        searchField.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                runSearch(searchField.getText().toString().trim());
                return true;
            }
        });
        searchBar.addView(searchField, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView cancel = Ui.text(this, "Cancel", 16, Theme.BLUE, false);
        cancel.setPadding(Theme.dp(12), Theme.dp(8), 0, Theme.dp(8));
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closeSearch(); }
        });
        searchBar.addView(cancel);
        searchBar.setVisibility(View.GONE);
        root.addView(searchBar);

        rootSwitch = new Segmented(this, ROOTS, 0, new Segmented.OnSelect() {
            public void onSelect(int i) {
                stack.clear();
                stack.add(new String[]{i == 0 ? Drive.ROOT : Drive.SHARED, ROOTS[i]});
                load(false);
            }
        });
        root.addView(rootSwitch, Ui.margins(Ui.MATCH, Theme.dp(32), 16, 0, 16, 8));

        offlineLine = Ui.text(this, "", 12, Theme.GREEN, false);
        offlineLine.setPadding(Theme.dp(20), 0, Theme.dp(20), Theme.dp(6));
        offlineLine.setVisibility(View.GONE);
        root.addView(offlineLine);

        FrameLayout content = new FrameLayout(this);
        list = new ListView(this);
        list.setCacheColorHint(0);
        list.setDivider(new android.graphics.drawable.ColorDrawable(Theme.SEPARATOR));
        list.setDividerHeight(Math.max(1, Theme.dp(0.5f)));
        list.setSelector(new android.graphics.drawable.ColorDrawable(Theme.ELEVATED));
        adapter = new ItemAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) { open(adapter.items.get(pos)); }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                itemMenu(adapter.items.get(pos));
                return true;
            }
        });
        content.addView(list);
        spinner = new ProgressBar(this);
        content.addView(spinner, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
        message = Ui.text(this, "", 15, Theme.LABEL2, false);
        message.setGravity(Gravity.CENTER);
        message.setLineSpacing(0, 1.25f);
        message.setPadding(Theme.dp(32), 0, Theme.dp(32), 0);
        content.addView(message, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.CENTER));
        root.addView(content, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));

        root.addView(miniPlayer());
        setContentView(root);
        updateNav();
    }

    // ------------------------------------------------------------------ mini player

    private View miniPlayer() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Theme.dp(16), Theme.dp(8), Theme.dp(10), Theme.dp(8));
        Ui.setBg(bar, Ui.pressable(Theme.GROUPED, Theme.ELEVATED, 0));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        miniTitle = Ui.text(this, "Not playing", 15, Theme.LABEL, true);
        miniTitle.setSingleLine(true);
        miniTitle.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(miniTitle);
        miniStatus = Ui.text(this, "", 12, Theme.LABEL2, false);
        miniStatus.setSingleLine(true);
        miniStatus.setEllipsize(TextUtils.TruncateAt.END);
        miniStatus.setPadding(0, Theme.dp(3), 0, 0);
        texts.addView(miniStatus);
        bar.addView(texts, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        miniButton = new IconButton(this, IconButton.PLAY, Theme.ORANGE, Theme.LABEL, new View.OnClickListener() {
            public void onClick(View v) {
                if (PlayerService.current() != null) PlayerService.command(MainActivity.this, PlayerService.ACTION_TOGGLE);
            }
        });
        bar.addView(miniButton, new LinearLayout.LayoutParams(Theme.dp(50), Theme.dp(42)));
        IconButton next = new IconButton(this, IconButton.NEXT, Theme.ELEVATED, Theme.LABEL, new View.OnClickListener() {
            public void onClick(View v) {
                if (PlayerService.current() != null) PlayerService.command(MainActivity.this, PlayerService.ACTION_NEXT);
            }
        });
        bar.addView(next, Ui.margins(Theme.dp(50), Theme.dp(42), 8, 0, 0, 0));
        bar.setClickable(true);
        bar.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (PlayerService.current() != null) startActivity(new Intent(MainActivity.this, NowPlayingActivity.class));
            }
        });
        return bar;
    }

    @Override
    public void onPlayerChanged() {
        PlayerService.Track t = PlayerService.current();
        miniTitle.setText(t == null ? "Not playing" : t.title());
        String st = PlayerService.status();
        miniStatus.setText(t == null ? "Tap a song to play its folder" : (st.length() > 0 ? st : PlayerService.folder()));
        miniButton.setKind(PlayerService.isPlaying() ? IconButton.PAUSE : IconButton.PLAY);
        adapter.notifyDataSetChanged();
    }

    private final Runnable offlineTicker = new Runnable() {
        public void run() {
            String p = Offline.progress();
            offlineLine.setVisibility(p.length() > 0 ? View.VISIBLE : View.GONE);
            offlineLine.setText(p);
            if (Offline.isBusy()) {
                adapter.notifyDataSetChanged();
                handler.postDelayed(this, 1000);
            }
        }
    };

    // ------------------------------------------------------------------ navigation

    private void updateNav() {
        navHolder.removeAllViews();
        String title = searchQuery != null ? "“" + searchQuery + "”" : stack.get(stack.size() - 1)[1];
        String back = searchQuery != null ? "Back" : (stack.size() > 1 ? stack.get(stack.size() - 2)[1] : null);
        TextView search = Ui.text(this, "Search", 16, Theme.BLUE, false);
        search.setPadding(Theme.dp(8), Theme.dp(8), Theme.dp(8), Theme.dp(8));
        search.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openSearch(); }
        });
        navHolder.addView(Ui.navBar(this, title, back, new View.OnClickListener() {
            public void onClick(View v) { goBack(); }
        }, searchQuery == null && Auth.isLinked() ? search : null));
        rootSwitch.setVisibility(stack.size() == 1 && searchQuery == null ? View.VISIBLE : View.GONE);
    }

    private void open(Drive.Item it) {
        if (it.isFolder()) {
            searchQuery = null;
            searchBar.setVisibility(View.GONE);
            stack.add(new String[]{it.id, it.name});
            load(false);
        } else {
            List<PlayerService.Track> tracks = new ArrayList<PlayerService.Track>();
            int start = 0;
            for (Drive.Item x : adapter.items) {
                if (!x.isAudio()) continue;
                if (x == it) start = tracks.size();
                tracks.add(new PlayerService.Track(x.id, x.name));
            }
            String folder = searchQuery != null ? "Search" : stack.get(stack.size() - 1)[1];
            PlayerService.playQueue(this, tracks, start, folder);
            startActivity(new Intent(this, NowPlayingActivity.class));
        }
    }

    private void goBack() {
        if (searchQuery != null) { closeSearch(); return; }
        if (stack.size() > 1) {
            stack.remove(stack.size() - 1);
            load(false);
        }
    }

    @Override
    public void onBackPressed() {
        if (searchQuery != null || searchBar.getVisibility() == View.VISIBLE) { closeSearch(); return; }
        if (stack.size() > 1) { goBack(); return; }
        super.onBackPressed(); // playback continues in the background
    }

    private void openSearch() {
        searchBar.setVisibility(View.VISIBLE);
        searchField.requestFocus();
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        im.showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT);
    }

    private void closeSearch() {
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        im.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        searchBar.setVisibility(View.GONE);
        if (searchQuery != null) {
            searchQuery = null;
            load(false);
        }
    }

    private void runSearch(String q) {
        if (q.length() == 0) return;
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        im.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        searchQuery = q;
        load(true);
    }

    // ------------------------------------------------------------------ loading

    private void load(final boolean force) {
        updateNav();
        if (!Auth.isLinked()) {
            showMessage("Not linked to Google Drive yet.\n\nOn your Mac, run tools/link_drive.py with this phone connected by USB.\n(Menu › Link for details)");
            adapter.set(new ArrayList<Drive.Item>());
            return;
        }
        final String key = searchQuery != null ? "search:" + searchQuery : stack.get(stack.size() - 1)[0];
        List<Drive.Item> cached = listingCache.get(key);
        if (cached != null && !force) {
            showList(cached);
            return;
        }
        final int gen = ++loadGeneration;
        adapter.set(new ArrayList<Drive.Item>());
        message.setVisibility(View.GONE);
        spinner.setVisibility(View.VISIBLE);
        final String query = searchQuery;
        new Thread(new Runnable() {
            public void run() {
                List<Drive.Item> items = null;
                String error = null;
                try {
                    items = query != null ? Drive.search(query) : Drive.listFolder(key);
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
                final List<Drive.Item> fItems = items;
                final String fError = error;
                handler.post(new Runnable() {
                    public void run() {
                        if (gen != loadGeneration) return;
                        spinner.setVisibility(View.GONE);
                        if (fItems == null) {
                            showMessage("Couldn't load Drive.\n" + fError + "\n\nTap to retry.");
                            message.setOnClickListener(new View.OnClickListener() {
                                public void onClick(View v) { load(true); }
                            });
                            return;
                        }
                        listingCache.put(key, fItems);
                        showList(fItems);
                    }
                });
            }
        }).start();
    }

    private void showList(List<Drive.Item> items) {
        spinner.setVisibility(View.GONE);
        adapter.set(items);
        list.setSelection(0);
        if (items.isEmpty()) showMessage(searchQuery != null ? "No matching music or folders." : "No music or folders here.");
        else message.setVisibility(View.GONE);
    }

    private void showMessage(String s) {
        spinner.setVisibility(View.GONE);
        message.setText(s);
        message.setOnClickListener(null);
        message.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------ long-press actions

    private void itemMenu(final Drive.Item it) {
        if (it.isFolder()) {
            new AlertDialog.Builder(this)
                    .setTitle(it.name)
                    .setItems(new String[]{"Save folder for offline"}, new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int which) { saveFolder(it); }
                    }).show();
            return;
        }
        final boolean have = AudioCache.has(it.id);
        new AlertDialog.Builder(this)
                .setTitle(it.name)
                .setItems(new String[]{have ? "Remove offline copy" : "Save for offline"}, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (have) Offline.remove(it.id);
                        else {
                            List<PlayerService.Track> one = new ArrayList<PlayerService.Track>();
                            one.add(new PlayerService.Track(it.id, it.name));
                            Offline.save(one);
                            handler.post(offlineTicker);
                        }
                        adapter.notifyDataSetChanged();
                    }
                }).show();
    }

    private void saveFolder(final Drive.Item folder) {
        offlineLine.setVisibility(View.VISIBLE);
        offlineLine.setText("Listing " + folder.name + "…");
        new Thread(new Runnable() {
            public void run() {
                try {
                    List<PlayerService.Track> tracks = new ArrayList<PlayerService.Track>();
                    for (Drive.Item x : Drive.listFolder(folder.id)) {
                        if (x.isAudio()) tracks.add(new PlayerService.Track(x.id, x.name));
                    }
                    Offline.save(tracks);
                } catch (Exception e) {
                    // shown via the ticker text below
                }
                handler.post(offlineTicker);
            }
        }).start();
    }

    // ------------------------------------------------------------------ menu (hardware MENU key on 2.3)

    @Override
    public boolean onCreateOptionsMenu(Menu m) {
        m.add(0, 1, 0, "Search").setIcon(android.R.drawable.ic_menu_search);
        m.add(0, 2, 0, "Refresh").setIcon(android.R.drawable.ic_menu_rotate);
        m.add(0, 3, 0, "Now Playing").setIcon(android.R.drawable.ic_media_play);
        m.add(0, 4, 0, "Settings").setIcon(android.R.drawable.ic_menu_preferences);
        m.add(0, 5, 0, "Link").setIcon(android.R.drawable.ic_menu_info_details);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1: openSearch(); return true;
            case 2: load(true); return true;
            case 3: if (PlayerService.current() != null) startActivity(new Intent(this, NowPlayingActivity.class)); return true;
            case 4: startActivity(new Intent(this, SettingsActivity.class)); return true;
            case 5: startActivity(new Intent(this, LinkActivity.class)); return true;
            default: return super.onOptionsItemSelected(item);
        }
    }

    @Override
    public boolean onSearchRequested() {
        openSearch();
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        PlayerService.addListener(this);
        onPlayerChanged();
        handler.post(offlineTicker);
        if (adapter.items.isEmpty() || !Auth.isLinked()) load(false);
        else updateNav();
    }

    @Override
    protected void onPause() {
        PlayerService.removeListener(this);
        handler.removeCallbacks(offlineTicker);
        super.onPause();
    }

    // ------------------------------------------------------------------ list adapter

    private final class ItemAdapter extends BaseAdapter {
        final ArrayList<Drive.Item> items = new ArrayList<Drive.Item>();

        void set(List<Drive.Item> list) {
            items.clear();
            items.addAll(list);
            notifyDataSetChanged();
        }

        public int getCount() { return items.size(); }
        public Object getItem(int i) { return items.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int pos, View convert, ViewGroup parent) {
            Row row = convert instanceof Row ? (Row) convert : new Row();
            Drive.Item it = items.get(pos);
            PlayerService.Track cur = PlayerService.current();
            boolean playing = cur != null && cur.id.equals(it.id);
            row.icon.set(it.isFolder(), !it.isFolder() && AudioCache.has(it.id), playing);
            row.title.setText(it.isFolder() ? it.name : stripExt(it.name));
            row.title.setTextColor(playing ? Theme.GREEN : Theme.LABEL);
            if (it.isFolder()) {
                row.detail.setText("Folder");
            } else {
                row.detail.setText(ext(it.name) + (it.size > 0 ? String.format(Locale.US, " · %.1f MB", it.size / 1048576.0) : ""));
            }
            row.chevron.setVisibility(it.isFolder() ? View.VISIBLE : View.GONE);
            return row;
        }
    }

    private final class Row extends LinearLayout {
        final ItemIcon icon;
        final TextView title, detail, chevron;

        Row() {
            super(MainActivity.this);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Theme.dp(16), Theme.dp(9), Theme.dp(14), Theme.dp(9));
            icon = new ItemIcon(getContext());
            addView(icon);
            LinearLayout texts = new LinearLayout(getContext());
            texts.setOrientation(VERTICAL);
            texts.setPadding(Theme.dp(12), 0, Theme.dp(8), 0);
            title = Ui.text(getContext(), "", 16, Theme.LABEL, false);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            detail = Ui.text(getContext(), "", 12, Theme.LABEL2, false);
            detail.setPadding(0, Theme.dp(3), 0, 0);
            texts.addView(detail);
            addView(texts, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            chevron = Ui.text(getContext(), "›", 22, Theme.LABEL3, false);
            addView(chevron);
        }
    }

    static String stripExt(String n) {
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    static String ext(String n) {
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(dot + 1).toUpperCase(Locale.US) : "Audio";
    }
}
