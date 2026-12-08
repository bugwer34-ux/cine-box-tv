package com.cinebox.tv;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity {

    private static final String CSV_URL =
            "https://docs.google.com/spreadsheets/d/1H42JpKqm4I79wfHBA7QLGhoOarS8MVmk1-7mdFJO3J0/export?format=csv&gid=0";

    private static final Pattern NUMBER_PATTERN = Pattern.compile("(\\d+)");

    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private LruCache<String, Bitmap> imageCache;

    private final List<CatalogGroup> allGroups = new ArrayList<>();
    private final List<CatalogGroup> filteredGroups = new ArrayList<>();
    private String selectedCategory = "All";
    private String searchQuery = "";

    private LinearLayout categoryBar;
    private GridView gridView;
    private ProgressBar progressBar;
    private TextView statusText;
    private EditText searchInput;
    private CatalogAdapter adapter;

    static class MediaItem {
        String title = "";
        String category = "";
        String poster = "";
        String videoUrl = "";
        String description = "";
        String series = "";
        String episode = "";
    }

    static class CatalogGroup {
        String displayTitle = "";
        String category = "";
        String poster = "";
        String description = "";
        boolean isSeries = false;
        List<MediaItem> episodes = new ArrayList<>();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int maxMemKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        int cacheSize = Math.max(4096, maxMemKb / 8);
        imageCache = new LruCache<String, Bitmap>(cacheSize) {
            @Override
            protected int sizeOf(String key, Bitmap bitmap) {
                return bitmap.getByteCount() / 1024;
            }
        };

        setupUi();
        loadCatalog();
    }

    private void setupUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0F1117"));
        root.setPadding(dp(16), dp(14), dp(16), dp(10));

        // Top Header with Icon
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp(10));

        ImageView logoImg = new ImageView(this);
        logoImg.setImageResource(R.drawable.ic_launcher);
        LinearLayout.LayoutParams logoImgLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        logoImgLp.rightMargin = dp(10);
        header.addView(logoImg, logoImgLp);

        TextView logo = new TextView(this);
        logo.setText("CINE BOX");
        logo.setTextColor(Color.parseColor("#E50914"));
        logo.setTextSize(22f);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(logo, logoLp);

        Button refreshBtn = new Button(this);
        refreshBtn.setText("Refresh");
        refreshBtn.setTextColor(Color.WHITE);
        refreshBtn.setTextSize(13f);
        refreshBtn.setAllCaps(false);
        refreshBtn.setPadding(dp(14), dp(6), dp(14), dp(6));
        refreshBtn.setBackground(createButtonSelector(false));
        refreshBtn.setOnClickListener(v -> loadCatalog());
        header.addView(refreshBtn);

        root.addView(header);

        // Search Bar
        searchInput = new EditText(this);
        searchInput.setHint("ဇာတ်ကား သို့မဟုတ် Series ရှာရန်...");
        searchInput.setHintTextColor(Color.parseColor("#8A94A6"));
        searchInput.setTextColor(Color.WHITE);
        searchInput.setTextSize(14f);
        searchInput.setSingleLine(true);
        searchInput.setPadding(dp(14), dp(10), dp(14), dp(10));

        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(Color.parseColor("#1C2230"));
        searchBg.setCornerRadius(dp(10));
        searchBg.setStroke(dp(1), Color.parseColor("#323B4F"));
        searchInput.setBackground(searchBg);

        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.bottomMargin = dp(10);
        root.addView(searchInput, searchLp);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase();
                applyFilters();
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });

        // Category Filter Bar
        HorizontalScrollView catScroll = new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        categoryBar = new LinearLayout(this);
        categoryBar.setOrientation(LinearLayout.HORIZONTAL);
        categoryBar.setPadding(0, dp(2), 0, dp(10));
        catScroll.addView(categoryBar);
        root.addView(catScroll);

        // Loading & Status
        progressBar = new ProgressBar(this);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.gravity = Gravity.CENTER_HORIZONTAL;
        pbLp.topMargin = dp(20);
        root.addView(progressBar, pbLp);

        statusText = new TextView(this);
        statusText.setTextColor(Color.parseColor("#B0B8C4"));
        statusText.setTextSize(15f);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(dp(16), dp(12), dp(16), dp(12));
        statusText.setText("ဇာတ်ကားစာရင်း ရယူနေပါသည်...");
        root.addView(statusText);

        // Movie / Series Grid
        gridView = new GridView(this);
        gridView.setNumColumns(GridView.AUTO_FIT);
        gridView.setColumnWidth(dp(150));
        gridView.setHorizontalSpacing(dp(12));
        gridView.setVerticalSpacing(dp(14));
        gridView.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        gridView.setSelector(createCardFocusDrawable());
        gridView.setDrawSelectorOnTop(true);
        gridView.setPadding(dp(4), dp(4), dp(4), dp(16));
        gridView.setClipToPadding(false);

        adapter = new CatalogAdapter();
        gridView.setAdapter(adapter);
        gridView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < filteredGroups.size()) {
                onGroupClicked(filteredGroups.get(position));
            }
        });

        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(gridView, gridLp);

        setContentView(root);
    }

    private void loadCatalog() {
        progressBar.setVisibility(View.VISIBLE);
        statusText.setVisibility(View.VISIBLE);
        statusText.setText("ဇာတ်ကားစာရင်း ရယူနေပါသည်...");

        executor.execute(() -> {
            try {
                byte[] bytes = downloadBytes(CSV_URL);
                String csvText = new String(bytes, "UTF-8");
                List<List<String>> rows = parseCsv(csvText);

                List<MediaItem> items = new ArrayList<>();
                for (int i = 1; i < rows.size(); i++) {
                    List<String> r = rows.get(i);
                    String title = getCol(r, 0);
                    String videoUrl = getCol(r, 3);
                    if (title.isEmpty() && videoUrl.isEmpty()) continue;

                    MediaItem item = new MediaItem();
                    item.title = title;
                    item.category = getCol(r, 1);
                    item.poster = getCol(r, 2);
                    item.videoUrl = videoUrl;
                    item.description = getCol(r, 4);
                    item.series = getCol(r, 5);
                    item.episode = getCol(r, 6);
                    items.add(item);
                }

                Map<String, CatalogGroup> groupMap = new LinkedHashMap<>();
                int movieIdx = 0;
                for (MediaItem item : items) {
                    boolean hasSeries = !item.series.isEmpty();
                    String key = hasSeries ? ("SERIES::" + item.series.toLowerCase()) : ("MOVIE::" + (movieIdx++));
                    CatalogGroup g = groupMap.get(key);
                    if (g == null) {
                        g = new CatalogGroup();
                        g.displayTitle = hasSeries ? item.series : item.title;
                        g.category = item.category;
                        g.poster = item.poster;
                        g.description = item.description;
                        g.isSeries = hasSeries;
                        groupMap.put(key, g);
                    } else {
                        if (g.poster.isEmpty() && !item.poster.isEmpty()) g.poster = item.poster;
                        if (g.category.isEmpty() && !item.category.isEmpty()) g.category = item.category;
                        if (g.description.isEmpty() && !item.description.isEmpty()) g.description = item.description;
                    }
                    g.episodes.add(item);
                }

                // Sort episodes numerically (e.g., ep-1, ep-2, ..., ep-10)
                List<CatalogGroup> result = new ArrayList<>(groupMap.values());
                for (CatalogGroup g : result) {
                    if (g.episodes.size() > 1) {
                        Collections.sort(g.episodes, (a, b) -> {
                            int numA = extractEpisodeNumber(a);
                            int numB = extractEpisodeNumber(b);
                            if (numA != numB) {
                                return Integer.compare(numA, numB);
                            }
                            return a.episode.compareToIgnoreCase(b.episode);
                        });
                    }
                }

                mainHandler.post(() -> {
                    allGroups.clear();
                    allGroups.addAll(result);
                    progressBar.setVisibility(View.GONE);
                    if (allGroups.isEmpty()) {
                        statusText.setText("ဇာတ်ကားစာရင်း မတွေ့ပါ။");
                    } else {
                        statusText.setVisibility(View.GONE);
                        buildCategoryBar();
                        applyFilters();
                        gridView.requestFocus();
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    progressBar.setVisibility(View.GONE);
                    statusText.setVisibility(View.VISIBLE);
                    statusText.setText("ချိတ်ဆက်မရပါ: " + e.getMessage());
                });
            }
        });
    }

    private int extractEpisodeNumber(MediaItem item) {
        String source = !item.episode.isEmpty() ? item.episode : item.title;
        Matcher m = NUMBER_PATTERN.matcher(source);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return Integer.MAX_VALUE;
    }

    private void buildCategoryBar() {
        categoryBar.removeAllViews();
        Set<String> categories = new LinkedHashSet<>();
        categories.add("All");
        for (CatalogGroup g : allGroups) {
            if (!g.category.isEmpty()) {
                categories.add(g.category);
            }
        }

        for (final String cat : categories) {
            Button btn = new Button(this);
            btn.setText(cat);
            btn.setTextSize(13f);
            btn.setAllCaps(false);
            btn.setTextColor(Color.WHITE);
            btn.setPadding(dp(14), dp(6), dp(14), dp(6));
            btn.setBackground(createButtonSelector(cat.equals(selectedCategory)));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            btn.setLayoutParams(lp);

            btn.setOnClickListener(v -> {
                selectedCategory = cat;
                buildCategoryBar();
                applyFilters();
            });
            categoryBar.addView(btn);
        }
    }

    private void applyFilters() {
        filteredGroups.clear();
        for (CatalogGroup g : allGroups) {
            boolean matchesCategory = "All".equals(selectedCategory)
                    || selectedCategory.equalsIgnoreCase(g.category);

            boolean matchesSearch = searchQuery.isEmpty()
                    || g.displayTitle.toLowerCase().contains(searchQuery)
                    || g.category.toLowerCase().contains(searchQuery)
                    || g.description.toLowerCase().contains(searchQuery);

            if (!matchesSearch) {
                for (MediaItem ep : g.episodes) {
                    if (ep.title.toLowerCase().contains(searchQuery)
                            || ep.episode.toLowerCase().contains(searchQuery)) {
                        matchesSearch = true;
                        break;
                    }
                }
            }

            if (matchesCategory && matchesSearch) {
                filteredGroups.add(g);
            }
        }
        adapter.notifyDataSetChanged();

        if (filteredGroups.isEmpty() && !allGroups.isEmpty()) {
            statusText.setVisibility(View.VISIBLE);
            statusText.setText("ရှာဖွေထားသော ဇာတ်ကား မတွေ့ပါ");
        } else if (!allGroups.isEmpty()) {
            statusText.setVisibility(View.GONE);
        }
    }

    private void onGroupClicked(CatalogGroup group) {
        if (group.isSeries || group.episodes.size() > 1) {
            String[] labels = new String[group.episodes.size()];
            for (int i = 0; i < group.episodes.size(); i++) {
                MediaItem ep = group.episodes.get(i);
                String epLabel = !ep.episode.isEmpty() ? ep.episode : ("Episode " + (i + 1));
                labels[i] = epLabel + " — " + ep.title;
            }
            new AlertDialog.Builder(this)
                    .setTitle(group.displayTitle)
                    .setItems(labels, (dialog, which) -> {
                        MediaItem chosen = group.episodes.get(which);
                        choosePlayerAndPlay(chosen.videoUrl, chosen.title + " (" + chosen.episode + ")");
                    })
                    .setNegativeButton("ပိတ်မည်", null)
                    .show();
        } else if (!group.episodes.isEmpty()) {
            MediaItem movie = group.episodes.get(0);
            if (!movie.description.isEmpty()) {
                new AlertDialog.Builder(this)
                        .setTitle(movie.title)
                        .setMessage(movie.description)
                        .setPositiveButton("ကြည့်မည်", (d, w) -> choosePlayerAndPlay(movie.videoUrl, movie.title))
                        .setNegativeButton("ပိတ်မည်", null)
                        .show();
            } else {
                choosePlayerAndPlay(movie.videoUrl, movie.title);
            }
        }
    }

    private void choosePlayerAndPlay(String url, String title) {
        if (url == null || url.trim().isEmpty()) {
            Toast.makeText(this, "ဗီဒီယိုလင့်ခ် မရှိပါ", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] players = new String[]{
                "Cine Box Player (Built-in)",
                "VLC Player (External)"
        };
        new AlertDialog.Builder(this)
                .setIcon(R.drawable.ic_launcher)
                .setTitle("Video Player ရွေးချယ်ပါ")
                .setItems(players, (dialog, which) -> {
                    if (which == 0) {
                        Intent intent = new Intent(this, PlayerActivity.class);
                        intent.putExtra("video_url", url.trim());
                        intent.putExtra("title", title);
                        startActivity(intent);
                    } else {
                        playWithVlc(url.trim(), title);
                    }
                })
                .setNegativeButton("မလုပ်တော့ပါ", null)
                .show();
    }

    private void playWithVlc(String url, String title) {
        Uri videoUri = Uri.parse(url);
        try {
            Intent vlc = new Intent(Intent.ACTION_VIEW);
            vlc.setDataAndType(videoUri, "video/*");
            vlc.setPackage("org.videolan.vlc");
            vlc.putExtra("title", title);
            startActivity(vlc);
            return;
        } catch (ActivityNotFoundException ignored) {
        }

        try {
            Intent anyPlayer = new Intent(Intent.ACTION_VIEW);
            anyPlayer.setDataAndType(videoUri, "video/*");
            startActivity(Intent.createChooser(anyPlayer, "Video Player ရွေးပါ"));
        } catch (Exception e) {
            Toast.makeText(this, "VLC Player မရှိသေးပါ", Toast.LENGTH_LONG).show();
        }
    }

    private class CatalogAdapter extends BaseAdapter {
        @Override
        public int getCount() { return filteredGroups.size(); }
        @Override
        public Object getItem(int position) { return filteredGroups.get(position); }
        @Override
        public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout card;
            ImageView posterView;
            TextView titleView;
            TextView metaView;

            if (convertView == null) {
                card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#1A1F2C"));
                bg.setCornerRadius(dp(10));
                card.setBackground(bg);
                card.setPadding(dp(8), dp(8), dp(8), dp(10));

                posterView = new ImageView(MainActivity.this);
                posterView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                posterView.setBackgroundColor(Color.parseColor("#262D3D"));
                LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(190));
                card.addView(posterView, imgLp);

                titleView = new TextView(MainActivity.this);
                titleView.setTextColor(Color.WHITE);
                titleView.setTextSize(14f);
                titleView.setTypeface(Typeface.DEFAULT_BOLD);
                titleView.setMaxLines(2);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                titleView.setPadding(dp(2), dp(8), dp(2), dp(2));
                card.addView(titleView);

                metaView = new TextView(MainActivity.this);
                metaView.setTextColor(Color.parseColor("#9AA4B2"));
                metaView.setTextSize(11f);
                metaView.setMaxLines(1);
                metaView.setEllipsize(TextUtils.TruncateAt.END);
                metaView.setPadding(dp(2), 0, dp(2), 0);
                card.addView(metaView);

                card.setTag(new View[]{posterView, titleView, metaView});
            } else {
                card = (LinearLayout) convertView;
                View[] views = (View[]) card.getTag();
                posterView = (ImageView) views[0];
                titleView = (TextView) views[1];
                metaView = (TextView) views[2];
            }

            CatalogGroup g = filteredGroups.get(position);
            titleView.setText(g.displayTitle);

            String meta = g.category;
            if (g.isSeries) {
                meta = g.episodes.size() + " Episodes" + (meta.isEmpty() ? "" : " • " + meta);
            }
            metaView.setText(meta);

            posterView.setImageBitmap(null);
            posterView.setTag(g.poster);
            if (!g.poster.isEmpty()) {
                Bitmap cached = imageCache.get(g.poster);
                if (cached != null) {
                    posterView.setImageBitmap(cached);
                } else {
                    loadPosterAsync(g.poster, posterView);
                }
            }

            return card;
        }
    }

    private void loadPosterAsync(final String url, final ImageView target) {
        executor.execute(() -> {
            try {
                byte[] data = downloadBytes(url);
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, opts);

                int sample = 1;
                while (opts.outWidth / sample > 360 || opts.outHeight / sample > 540) {
                    sample *= 2;
                }
                opts.inJustDecodeBounds = false;
                opts.inSampleSize = sample;

                final Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                if (bmp != null) {
                    imageCache.put(url, bmp);
                    mainHandler.post(() -> {
                        if (url.equals(target.getTag())) {
                            target.setImageBitmap(bmp);
                        }
                    });
                }
            } catch (Exception ignored) {
            }
        });
    }

    private byte[] downloadBytes(String urlStr) throws Exception {
        String currentUrl = urlStr;
        for (int i = 0; i < 5; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(currentUrl).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android TV; CineBox)");
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null) throw new Exception("Redirect error");
                currentUrl = loc;
                continue;
            }
            if (code >= 200 && code < 300) {
                try (InputStream is = conn.getInputStream();
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                    return out.toByteArray();
                } finally {
                    conn.disconnect();
                }
            }
            conn.disconnect();
            throw new Exception("HTTP " + code);
        }
        throw new Exception("Too many redirects");
    }

    private List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cell.append(c);
                }
            } else {
                if (c == '"') {
                    inQuotes = true;
                } else if (c == ',') {
                    row.add(cell.toString().trim());
                    cell.setLength(0);
                } else if (c == '\r') {
                    // skip CR
                } else if (c == '\n') {
                    row.add(cell.toString().trim());
                    rows.add(row);
                    row = new ArrayList<>();
                    cell.setLength(0);
                } else {
                    cell.append(c);
                }
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString().trim());
            rows.add(row);
        }
        return rows;
    }

    private String getCol(List<String> row, int idx) {
        return idx < row.size() ? row.get(idx).trim() : "";
    }

    private StateListDrawable createCardFocusDrawable() {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.TRANSPARENT);
        focused.setCornerRadius(dp(10));
        focused.setStroke(dp(3), Color.parseColor("#E50914"));

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.TRANSPARENT);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_selected}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private StateListDrawable createButtonSelector(boolean active) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#E50914"));
        focused.setCornerRadius(dp(18));
        focused.setStroke(dp(2), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor(active ? "#E50914" : "#252B3B"));
        normal.setCornerRadius(dp(18));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }
}
