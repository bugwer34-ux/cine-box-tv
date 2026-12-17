package com.cinebox.tv;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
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
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity {

    private static final String CSV_URL =
            "https://docs.google.com/spreadsheets/d/1H42JpKqm4I79wfHBA7QLGhoOarS8MVmk1-7mdFJO3J0/export?format=csv&gid=0";

    private static final String AUTH_API_URL =
            "https://script.google.com/macros/s/AKfycbwkqopX4DArZyqRHOZUnkTQpL_1jRox6FWJbWywWPF-scNfkjI3xdP22TTaLpmPI9TX6A/exec";

    // Default Live TV Playlists (Myanmar + International Categories)
    private static final String[][] DEFAULT_LIVE_PLAYLISTS = new String[][]{
            {"Myanmar TV", "https://iptv-org.github.io/iptv/countries/mm.m3u", "0"},
            {"Movies Live", "https://iptv-org.github.io/iptv/categories/movies.m3u", "45"},
            {"Sports", "https://iptv-org.github.io/iptv/categories/sports.m3u", "45"},
            {"Documentary", "https://iptv-org.github.io/iptv/categories/documentary.m3u", "45"}
    };

    private static final String[] POPULAR_MOVIE_KEYWORDS = {
            "movie", "cinema", "film", "action", "hollywood", "pluto", "plex", "rakuten",
            "hbo", "cinemax", "paramount", "sony", "star", "mgm", "amc", "thriller", "sci-fi", "horror", "asian"
    };
    private static final String[] POPULAR_SPORT_KEYWORDS = {
            "football", "soccer", "fifa", "sport", "ufc", "boxing", "wwe", "fight",
            "bein", "espn", "eurosport", "fox", "red bull", "motogp", "racing", "tennis", "golf", "nba", "premier"
    };
    private static final String[] POPULAR_DOC_KEYWORDS = {
            "national geographic", "nat geo", "discovery", "history", "nature", "wild",
            "animal", "documentary", "science", "earth", "bbc", "smithsonian", "curiosity", "travel", "crime"
    };

    private static final int SECTION_MOVIES = 0;
    private static final int SECTION_LIVE = 1;

    private static final String PREFS_NAME = "cinebox_auth_prefs";
    private static final Pattern NUMBER_PATTERN = Pattern.compile("(\\d+)");
    private static final Pattern TVG_LOGO_PATTERN = Pattern.compile("tvg-logo=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern GROUP_TITLE_PATTERN = Pattern.compile("group-title=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);

    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private LruCache<String, Bitmap> imageCache;

    // Separated Lists
    private final List<CatalogGroup> movieGroups = new ArrayList<>();
    private final List<CatalogGroup> liveGroups = new ArrayList<>();
    private final List<CatalogGroup> filteredGroups = new ArrayList<>();

    private int activeSection = SECTION_MOVIES;
    private String selectedMovieCategory = "All";
    private String selectedLiveCategory = "All";
    private String searchQuery = "";
    private boolean isLoadingMovies = false;
    private boolean isLoadingLive = false;

    // Auth state
    private String currentEmail = "";
    private boolean isPremium = false;
    private String expireDate = "";
    private String deviceId = "";

    // Catalog UI
    private Button moviesTabBtn;
    private Button liveTabBtn;
    private LinearLayout categoryBar;
    private GridView gridView;
    private ProgressBar progressBar;
    private TextView statusText;
    private TextView accountBadge;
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
        boolean isLive = false;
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

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        deviceId = getOrCreateDeviceId(prefs);
        currentEmail = prefs.getString("email", "");
        isPremium = prefs.getBoolean("is_premium", false);
        expireDate = prefs.getString("expire_date", "");

        if (currentEmail.isEmpty()) {
            showAuthScreen();
        } else {
            setupCatalogUi();
            verifySessionAndLoadCatalog();
        }
    }

    private String getOrCreateDeviceId(SharedPreferences prefs) {
        String saved = prefs.getString("device_id", "");
        if (!saved.isEmpty()) return saved;

        String androidId = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
        String id = (androidId != null && !androidId.trim().isEmpty())
                ? ("dev_" + androidId.trim())
                : ("dev_" + UUID.randomUUID().toString().substring(0, 12));
        prefs.edit().putString("device_id", id).apply();
        return id;
    }

    // ==================== LOGIN / SIGN UP UI ====================

    private void showAuthScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.parseColor("#0F1117"));

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.CENTER);
        outer.setPadding(dp(24), dp(24), dp(24), dp(24));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(24), dp(22), dp(24));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#181D29"));
        cardBg.setCornerRadius(dp(14));
        cardBg.setStroke(dp(1), Color.parseColor("#2B3347"));
        card.setBackground(cardBg);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                Math.min(dp(380), getResources().getDisplayMetrics().widthPixels - dp(40)),
                ViewGroup.LayoutParams.WRAP_CONTENT
        );

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER);
        brandRow.setPadding(0, 0, 0, dp(16));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_launcher);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        iconLp.rightMargin = dp(10);
        brandRow.addView(icon, iconLp);

        TextView brandText = new TextView(this);
        brandText.setText("CINE BOX");
        brandText.setTextColor(Color.parseColor("#E50914"));
        brandText.setTextSize(24f);
        brandText.setTypeface(Typeface.DEFAULT_BOLD);
        brandRow.addView(brandText);
        card.addView(brandRow);

        TextView subtitle = new TextView(this);
        subtitle.setText("Email ဖြင့် Login ဝင်ပါ သို့မဟုတ် အကောင့်အသစ် ဖွင့်ပါ");
        subtitle.setTextColor(Color.parseColor("#9AA4B2"));
        subtitle.setTextSize(13f);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, 0, 0, dp(18));
        card.addView(subtitle);

        EditText emailInput = new EditText(this);
        emailInput.setHint("Email လိပ်စာ (ဥပမာ- user@gmail.com)");
        emailInput.setHintTextColor(Color.parseColor("#7D8799"));
        emailInput.setTextColor(Color.WHITE);
        emailInput.setTextSize(14f);
        emailInput.setSingleLine(true);
        emailInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        emailInput.setBackground(createInputBg());
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inLp.bottomMargin = dp(12);
        card.addView(emailInput, inLp);

        EditText passInput = new EditText(this);
        passInput.setHint("Password (အနည်းဆုံး ၄ လုံး)");
        passInput.setHintTextColor(Color.parseColor("#7D8799"));
        passInput.setTextColor(Color.WHITE);
        passInput.setTextSize(14f);
        passInput.setSingleLine(true);
        passInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        passInput.setBackground(createInputBg());
        LinearLayout.LayoutParams passLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        passLp.bottomMargin = dp(16);
        card.addView(passInput, passLp);

        TextView authMsg = new TextView(this);
        authMsg.setTextColor(Color.parseColor("#FF6B6B"));
        authMsg.setTextSize(13f);
        authMsg.setGravity(Gravity.CENTER);
        authMsg.setVisibility(View.GONE);
        authMsg.setPadding(0, 0, 0, dp(12));
        card.addView(authMsg);

        ProgressBar authProgress = new ProgressBar(this);
        authProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        apLp.gravity = Gravity.CENTER_HORIZONTAL;
        apLp.bottomMargin = dp(12);
        card.addView(authProgress, apLp);

        Button loginBtn = new Button(this);
        loginBtn.setText("Login ဝင်မည်");
        loginBtn.setTextColor(Color.WHITE);
        loginBtn.setTextSize(15f);
        loginBtn.setAllCaps(false);
        loginBtn.setTypeface(Typeface.DEFAULT_BOLD);
        loginBtn.setBackground(createButtonSelector(true));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        btnLp.bottomMargin = dp(10);
        card.addView(loginBtn, btnLp);

        Button registerBtn = new Button(this);
        registerBtn.setText("အကောင့်အသစ် ဖွင့်မည် (Sign Up)");
        registerBtn.setTextColor(Color.WHITE);
        registerBtn.setTextSize(14f);
        registerBtn.setAllCaps(false);
        registerBtn.setBackground(createButtonSelector(false));
        LinearLayout.LayoutParams regLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        card.addView(registerBtn, regLp);

        loginBtn.setOnClickListener(v -> performAuth("login", emailInput, passInput, authMsg, authProgress, loginBtn, registerBtn));
        registerBtn.setOnClickListener(v -> performAuth("register", emailInput, passInput, authMsg, authProgress, loginBtn, registerBtn));

        outer.addView(card, cardLp);
        scroll.addView(outer);
        setContentView(scroll);
    }

    private void performAuth(String action, EditText emailInput, EditText passInput,
                             TextView authMsg, ProgressBar authProgress,
                             Button loginBtn, Button registerBtn) {
        String email = emailInput.getText().toString().trim().toLowerCase();
        String pass = passInput.getText().toString().trim();

        if (email.isEmpty() || !email.contains("@")) {
            authMsg.setText("Email လိပ်စာ မှန်ကန်စွာ ထည့်ပါ");
            authMsg.setVisibility(View.VISIBLE);
            return;
        }
        if (pass.length() < 4) {
            authMsg.setText("Password အနည်းဆုံး ၄ လုံး ထည့်ပါ");
            authMsg.setVisibility(View.VISIBLE);
            return;
        }

        authMsg.setVisibility(View.GONE);
        authProgress.setVisibility(View.VISIBLE);
        loginBtn.setEnabled(false);
        registerBtn.setEnabled(false);

        executor.execute(() -> {
            try {
                String url = AUTH_API_URL
                        + "?action=" + URLEncoder.encode(action, "UTF-8")
                        + "&email=" + URLEncoder.encode(email, "UTF-8")
                        + "&password=" + URLEncoder.encode(pass, "UTF-8")
                        + "&device_id=" + URLEncoder.encode(deviceId, "UTF-8");

                String jsonStr = new String(downloadBytes(url), "UTF-8");
                JSONObject obj = new JSONObject(jsonStr);
                boolean ok = obj.optBoolean("ok", false);
                String msg = obj.optString("message", "");

                if (ok) {
                    boolean prem = obj.optBoolean("is_premium", false);
                    String exp = obj.optString("expire_date", "");
                    saveSession(email, prem, exp);

                    mainHandler.post(() -> {
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                        setupCatalogUi();
                        loadCatalog();
                    });
                } else {
                    mainHandler.post(() -> {
                        authProgress.setVisibility(View.GONE);
                        loginBtn.setEnabled(true);
                        registerBtn.setEnabled(true);
                        authMsg.setText(msg.isEmpty() ? "မအောင်မြင်ပါ" : msg);
                        authMsg.setVisibility(View.VISIBLE);
                    });
                }
            } catch (Exception e) {
                mainHandler.post(() -> {
                    authProgress.setVisibility(View.GONE);
                    loginBtn.setEnabled(true);
                    registerBtn.setEnabled(true);
                    authMsg.setText("ချိတ်ဆက်မရပါ: " + e.getMessage());
                    authMsg.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void verifySessionAndLoadCatalog() {
        updateAccountBadge();
        loadCatalog();

        executor.execute(() -> {
            try {
                String url = AUTH_API_URL
                        + "?action=check"
                        + "&email=" + URLEncoder.encode(currentEmail, "UTF-8")
                        + "&device_id=" + URLEncoder.encode(deviceId, "UTF-8");

                String jsonStr = new String(downloadBytes(url), "UTF-8");
                JSONObject obj = new JSONObject(jsonStr);
                boolean ok = obj.optBoolean("ok", false);

                if (ok) {
                    boolean prem = obj.optBoolean("is_premium", false);
                    String exp = obj.optString("expire_date", "");
                    saveSession(currentEmail, prem, exp);
                    mainHandler.post(this::updateAccountBadge);
                } else {
                    String msg = obj.optString("message", "Session ကုန်ဆုံးသွားပါပြီ");
                    clearSession();
                    mainHandler.post(() -> {
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                        showAuthScreen();
                    });
                }
            } catch (Exception ignored) {
            }
        });
    }

    private void performLogout() {
        final String emailToLogout = currentEmail;
        Toast.makeText(this, "Logout ထွက်နေပါသည်...", Toast.LENGTH_SHORT).show();

        executor.execute(() -> {
            try {
                String url = AUTH_API_URL
                        + "?action=logout"
                        + "&email=" + URLEncoder.encode(emailToLogout, "UTF-8")
                        + "&device_id=" + URLEncoder.encode(deviceId, "UTF-8");
                downloadBytes(url);
            } catch (Exception ignored) {
            }
            clearSession();
            mainHandler.post(() -> {
                Toast.makeText(this, "Logout ထွက်ပြီးပါပြီ", Toast.LENGTH_SHORT).show();
                showAuthScreen();
            });
        });
    }

    private void saveSession(String email, boolean prem, String exp) {
        currentEmail = email;
        isPremium = prem;
        expireDate = exp == null ? "" : exp;
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                .putString("email", currentEmail)
                .putBoolean("is_premium", isPremium)
                .putString("expire_date", expireDate)
                .apply();
    }

    private void clearSession() {
        currentEmail = "";
        isPremium = false;
        expireDate = "";
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                .remove("email")
                .remove("is_premium")
                .remove("expire_date")
                .apply();
    }

    // ==================== CATALOG UI ====================

    private void setupCatalogUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0F1117"));
        root.setPadding(dp(16), dp(14), dp(16), dp(10));

        // Top Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp(10));

        ImageView logoImg = new ImageView(this);
        logoImg.setImageResource(R.drawable.ic_launcher);
        LinearLayout.LayoutParams logoImgLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        logoImgLp.rightMargin = dp(8);
        header.addView(logoImg, logoImgLp);

        TextView logo = new TextView(this);
        logo.setText("CINE BOX");
        logo.setTextColor(Color.parseColor("#E50914"));
        logo.setTextSize(20f);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(logo, logoLp);

        accountBadge = new TextView(this);
        accountBadge.setTextSize(12f);
        accountBadge.setTypeface(Typeface.DEFAULT_BOLD);
        accountBadge.setPadding(dp(10), dp(6), dp(10), dp(6));
        accountBadge.setFocusable(true);
        accountBadge.setClickable(true);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.rightMargin = dp(8);
        accountBadge.setOnClickListener(v -> showAccountDialog());
        header.addView(accountBadge, badgeLp);
        updateAccountBadge();

        Button refreshBtn = new Button(this);
        refreshBtn.setText("Refresh");
        refreshBtn.setTextColor(Color.WHITE);
        refreshBtn.setTextSize(12f);
        refreshBtn.setAllCaps(false);
        refreshBtn.setPadding(dp(12), dp(4), dp(12), dp(4));
        refreshBtn.setBackground(createButtonSelector(false));
        refreshBtn.setOnClickListener(v -> verifySessionAndLoadCatalog());
        header.addView(refreshBtn);

        root.addView(header);

        // Main Section Switcher: Movies & Series | Live TV (Free)
        LinearLayout sectionBar = new LinearLayout(this);
        sectionBar.setOrientation(LinearLayout.HORIZONTAL);
        sectionBar.setPadding(0, 0, 0, dp(10));

        moviesTabBtn = new Button(this);
        moviesTabBtn.setText("Movies & Series");
        moviesTabBtn.setTextColor(Color.WHITE);
        moviesTabBtn.setTextSize(14f);
        moviesTabBtn.setTypeface(Typeface.DEFAULT_BOLD);
        moviesTabBtn.setAllCaps(false);
        LinearLayout.LayoutParams mTabLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        mTabLp.rightMargin = dp(8);
        moviesTabBtn.setOnClickListener(v -> switchSection(SECTION_MOVIES));
        sectionBar.addView(moviesTabBtn, mTabLp);

        liveTabBtn = new Button(this);
        liveTabBtn.setText("Live TV (Free)");
        liveTabBtn.setTextColor(Color.WHITE);
        liveTabBtn.setTextSize(14f);
        liveTabBtn.setTypeface(Typeface.DEFAULT_BOLD);
        liveTabBtn.setAllCaps(false);
        LinearLayout.LayoutParams lTabLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        liveTabBtn.setOnClickListener(v -> switchSection(SECTION_LIVE));
        sectionBar.addView(liveTabBtn, lTabLp);

        root.addView(sectionBar);

        // Search Bar
        searchInput = new EditText(this);
        searchInput.setHint("ဇာတ်ကား သို့မဟုတ် Series ရှာရန်...");
        searchInput.setHintTextColor(Color.parseColor("#8A94A6"));
        searchInput.setTextColor(Color.WHITE);
        searchInput.setTextSize(14f);
        searchInput.setSingleLine(true);
        searchInput.setPadding(dp(14), dp(10), dp(14), dp(10));
        searchInput.setBackground(createInputBg());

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

        // Grid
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
        updateSectionTabsUi();
    }

    private void switchSection(int newSection) {
        if (activeSection == newSection) return;
        activeSection = newSection;
        updateSectionTabsUi();
        buildCategoryBar();
        applyFilters();
    }

    private void updateSectionTabsUi() {
        if (moviesTabBtn == null || liveTabBtn == null) return;
        moviesTabBtn.setBackground(createTabSelector(activeSection == SECTION_MOVIES));
        liveTabBtn.setBackground(createTabSelector(activeSection == SECTION_LIVE));
        if (searchInput != null) {
            searchInput.setHint(activeSection == SECTION_LIVE
                    ? "Live TV လိုင်းနာမည် ရှာရန်..."
                    : "ဇာတ်ကား သို့မဟုတ် Series ရှာရန်...");
        }
    }

    private void updateAccountBadge() {
        if (accountBadge == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        if (isPremium) {
            accountBadge.setText("★ PREMIUM");
            accountBadge.setTextColor(Color.BLACK);
            bg.setColor(Color.parseColor("#F5C518"));
        } else {
            accountBadge.setText("FREE");
            accountBadge.setTextColor(Color.WHITE);
            bg.setColor(Color.parseColor("#394256"));
        }
        accountBadge.setBackground(bg);
    }

    private void showAccountDialog() {
        String statusStr = isPremium
                ? ("Premium Account (သက်တမ်းကုန်ရက်: " + expireDate + ")")
                : "Free (ရိုးရိုး) Account — Live TV အခမဲ့ ကြည့်ရှုနိုင်သည်";

        new AlertDialog.Builder(this)
                .setIcon(R.drawable.ic_launcher)
                .setTitle("အကောင့် အချက်အလက်")
                .setMessage("Email: " + currentEmail + "\nအဆင့်အတန်း: " + statusStr)
                .setPositiveButton("Logout ထွက်မည်", (d, w) -> performLogout())
                .setNegativeButton("ပိတ်မည်", null)
                .show();
    }

    // ==================== DATA LOADING ====================

    private void loadCatalog() {
        isLoadingMovies = true;
        isLoadingLive = true;
        updateLoadingUi();

        executor.execute(() -> {
            final List<CatalogGroup> parsedMovies = new ArrayList<>();
            final List<CatalogGroup> sheetLiveItems = new ArrayList<>();
            final List<String[]> customM3uSources = new ArrayList<>();
            String movieError = null;

            try {
                byte[] bytes = downloadBytes(CSV_URL);
                String csvText = new String(bytes, "UTF-8");
                List<List<String>> rows = parseCsv(csvText);

                List<MediaItem> vodItems = new ArrayList<>();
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

                    if (isM3uPlaylistRow(item)) {
                        String catName = item.category.isEmpty() ? "Myanmar TV" : item.category;
                        customM3uSources.add(new String[]{catName, item.videoUrl.trim(), "0"});
                    } else if (isSingleLiveRow(item)) {
                        CatalogGroup lg = new CatalogGroup();
                        lg.displayTitle = item.title;
                        lg.category = item.category.isEmpty() ? "Myanmar TV" : item.category;
                        lg.poster = item.poster;
                        lg.description = item.description.isEmpty() ? "Live TV" : item.description;
                        lg.isLive = true;
                        lg.episodes.add(item);
                        sheetLiveItems.add(lg);
                    } else {
                        vodItems.add(item);
                    }
                }

                Map<String, CatalogGroup> groupMap = new LinkedHashMap<>();
                int movieIdx = 0;
                for (MediaItem item : vodItems) {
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

                parsedMovies.addAll(groupMap.values());
                for (CatalogGroup g : parsedMovies) {
                    if (g.episodes.size() > 1) {
                        Collections.sort(g.episodes, (a, b) -> {
                            int numA = extractEpisodeNumber(a);
                            int numB = extractEpisodeNumber(b);
                            if (numA != numB) return Integer.compare(numA, numB);
                            return a.episode.compareToIgnoreCase(b.episode);
                        });
                    }
                }
            } catch (Exception e) {
                movieError = e.getMessage();
            }

            final String finalMovieError = movieError;
            mainHandler.post(() -> {
                movieGroups.clear();
                movieGroups.addAll(parsedMovies);
                liveGroups.clear();
                liveGroups.addAll(sheetLiveItems);
                isLoadingMovies = false;
                buildCategoryBar();
                applyFilters();
                if (finalMovieError != null && activeSection == SECTION_MOVIES) {
                    statusText.setVisibility(View.VISIBLE);
                    statusText.setText("ချိတ်ဆက်မရပါ: " + finalMovieError);
                } else if (activeSection == SECTION_MOVIES) {
                    gridView.requestFocus();
                }
            });

            // Load M3U Live TV Playlists in background (Custom Sheet M3Us + Default Categories)
            List<String[]> allM3u = new ArrayList<>();
            allM3u.addAll(customM3uSources);
            for (String[] def : DEFAULT_LIVE_PLAYLISTS) {
                allM3u.add(def);
            }

            final List<CatalogGroup> fetchedLive = new ArrayList<>(sheetLiveItems);
            for (String[] src : allM3u) {
                try {
                    String catName = src[0];
                    String url = src[1];
                    int maxItems = Integer.parseInt(src[2]);
                    List<CatalogGroup> channels = loadM3uPlaylist(url, catName, maxItems);
                    fetchedLive.addAll(channels);
                } catch (Exception ignored) {
                }
            }

            mainHandler.post(() -> {
                liveGroups.clear();
                liveGroups.addAll(fetchedLive);
                isLoadingLive = false;
                if (activeSection == SECTION_LIVE) {
                    buildCategoryBar();
                    applyFilters();
                } else {
                    updateLoadingUi();
                }
            });
        });
    }

    private boolean isM3uPlaylistRow(MediaItem item) {
        if (item.videoUrl == null || item.videoUrl.trim().isEmpty()) return false;
        if ("m3u".equalsIgnoreCase(item.series.trim())) return true;

        String lower = item.videoUrl.trim().toLowerCase();
        int qIdx = lower.indexOf('?');
        String pathOnly = qIdx >= 0 ? lower.substring(0, qIdx) : lower;
        return pathOnly.endsWith(".m3u") || lower.contains("type=m3u");
    }

    private boolean isSingleLiveRow(MediaItem item) {
        if ("live".equalsIgnoreCase(item.series.trim())) return true;
        String cat = item.category.trim().toLowerCase();
        if (cat.equals("live tv") || cat.equals("myanmar tv") || cat.equals("live")) return true;
        String url = item.videoUrl.trim().toLowerCase();
        return url.contains(".m3u8");
    }

    private List<CatalogGroup> loadM3uPlaylist(String m3uUrl, String categoryName, int maxItems) throws Exception {
        List<CatalogGroup> priorityList = new ArrayList<>();
        List<CatalogGroup> normalList = new ArrayList<>();
        Set<String> seenUrls = new LinkedHashSet<>();

        String content = new String(downloadBytes(m3uUrl), "UTF-8");
        String[] lines = content.split("\\r?\\n");

        String pendingTitle = "";
        String pendingLogo = "";
        String pendingGroup = "";
        boolean isMyanmar = "Myanmar TV".equalsIgnoreCase(categoryName);

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;

            if (line.startsWith("#EXTINF")) {
                pendingTitle = extractExtInfTitle(line);
                pendingLogo = extractAttr(line, TVG_LOGO_PATTERN);
                pendingGroup = extractAttr(line, GROUP_TITLE_PATTERN);
            } else if (line.startsWith("#")) {
                // Skip metadata lines
            } else if (line.startsWith("http://") || line.startsWith("https://")) {
                String lowerTitle = pendingTitle.toLowerCase();
                // International list တွေမှာ Geo-blocked / Not 24/7 လိုင်းတွေကို ဖယ်ထုတ်မည်
                if (!isMyanmar && (lowerTitle.contains("geo-blocked") || lowerTitle.contains("not 24/7"))) {
                    pendingTitle = "";
                    pendingLogo = "";
                    pendingGroup = "";
                    continue;
                }
                if (seenUrls.contains(line)) {
                    pendingTitle = "";
                    pendingLogo = "";
                    pendingGroup = "";
                    continue;
                }
                seenUrls.add(line);

                String chName = pendingTitle.isEmpty() ? ("Channel " + (seenUrls.size())) : pendingTitle;

                MediaItem item = new MediaItem();
                item.title = chName;
                item.category = categoryName;
                item.poster = pendingLogo;
                item.videoUrl = line;
                item.description = pendingGroup.isEmpty() ? categoryName : (categoryName + " • " + pendingGroup);

                CatalogGroup g = new CatalogGroup();
                g.displayTitle = chName;
                g.category = categoryName;
                g.poster = pendingLogo;
                g.description = item.description;
                g.isLive = true;
                g.episodes.add(item);

                if (maxItems > 0 && isPopularChannel(chName, categoryName)) {
                    priorityList.add(g);
                } else {
                    normalList.add(g);
                }

                pendingTitle = "";
                pendingLogo = "";
                pendingGroup = "";
            }
        }

        List<CatalogGroup> result = new ArrayList<>();
        result.addAll(priorityList);
        result.addAll(normalList);
        if (maxItems > 0 && result.size() > maxItems) {
            return new ArrayList<>(result.subList(0, maxItems));
        }
        return result;
    }

    private boolean isPopularChannel(String title, String categoryName) {
        String lower = title.toLowerCase();
        String[] keywords;
        if ("Sports".equalsIgnoreCase(categoryName)) {
            keywords = POPULAR_SPORT_KEYWORDS;
        } else if ("Documentary".equalsIgnoreCase(categoryName)) {
            keywords = POPULAR_DOC_KEYWORDS;
        } else {
            keywords = POPULAR_MOVIE_KEYWORDS;
        }
        for (String kw : keywords) {
            if (lower.contains(kw)) return true;
        }
        return false;
    }

    private String extractExtInfTitle(String line) {
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ',' && !inQuotes) {
                return line.substring(i + 1).trim();
            }
        }
        int lastComma = line.lastIndexOf(',');
        return lastComma >= 0 ? line.substring(lastComma + 1).trim() : "";
    }

    private String extractAttr(String line, Pattern pattern) {
        Matcher m = pattern.matcher(line);
        return m.find() ? m.group(1).trim() : "";
    }

    // ==================== FILTER & NAVIGATION ====================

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

    private List<CatalogGroup> getActiveSourceList() {
        return activeSection == SECTION_LIVE ? liveGroups : movieGroups;
    }

    private String getActiveSelectedCategory() {
        return activeSection == SECTION_LIVE ? selectedLiveCategory : selectedMovieCategory;
    }

    private void setActiveSelectedCategory(String cat) {
        if (activeSection == SECTION_LIVE) {
            selectedLiveCategory = cat;
        } else {
            selectedMovieCategory = cat;
        }
    }

    private void buildCategoryBar() {
        if (categoryBar == null) return;
        categoryBar.removeAllViews();

        List<CatalogGroup> source = getActiveSourceList();
        Set<String> categories = new LinkedHashSet<>();
        categories.add("All");
        for (CatalogGroup g : source) {
            if (!g.category.isEmpty()) categories.add(g.category);
        }

        if (!categories.contains(getActiveSelectedCategory())) {
            setActiveSelectedCategory("All");
        }
        String currentCat = getActiveSelectedCategory();

        for (final String cat : categories) {
            Button btn = new Button(this);
            btn.setText(cat);
            btn.setTextSize(13f);
            btn.setAllCaps(false);
            btn.setTextColor(Color.WHITE);
            btn.setPadding(dp(14), dp(6), dp(14), dp(6));
            btn.setBackground(createButtonSelector(cat.equals(currentCat)));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            btn.setLayoutParams(lp);

            btn.setOnClickListener(v -> {
                setActiveSelectedCategory(cat);
                buildCategoryBar();
                applyFilters();
            });
            categoryBar.addView(btn);
        }
    }

    private void applyFilters() {
        filteredGroups.clear();
        List<CatalogGroup> source = getActiveSourceList();
        String currentCat = getActiveSelectedCategory();

        for (CatalogGroup g : source) {
            boolean matchesCategory = "All".equals(currentCat)
                    || currentCat.equalsIgnoreCase(g.category);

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

            if (matchesCategory && matchesSearch) filteredGroups.add(g);
        }
        adapter.notifyDataSetChanged();
        updateLoadingUi();
    }

    private void updateLoadingUi() {
        if (progressBar == null || statusText == null) return;
        boolean loadingNow = (activeSection == SECTION_LIVE) ? isLoadingLive : isLoadingMovies;

        if (loadingNow && filteredGroups.isEmpty()) {
            progressBar.setVisibility(View.VISIBLE);
            statusText.setVisibility(View.VISIBLE);
            statusText.setText(activeSection == SECTION_LIVE
                    ? "Live TV လိုင်းများ ရယူနေပါသည်..."
                    : "ဇာတ်ကားစာရင်း ရယူနေပါသည်...");
        } else {
            progressBar.setVisibility(View.GONE);
            if (filteredGroups.isEmpty()) {
                statusText.setVisibility(View.VISIBLE);
                statusText.setText(searchQuery.isEmpty()
                        ? (activeSection == SECTION_LIVE ? "Live TV လိုင်း မတွေ့ပါ" : "ဇာတ်ကားစာရင်း မတွေ့ပါ")
                        : "ရှာဖွေထားသော ရလဒ် မတွေ့ပါ");
            } else {
                statusText.setVisibility(View.GONE);
            }
        }
    }

    // ==================== MULTI-LINK & PLAYBACK ====================

    private void onGroupClicked(CatalogGroup group) {
        // Live TV channels are FREE for ALL accounts (Free + Premium)
        if (group.isLive && !group.episodes.isEmpty()) {
            MediaItem ch = group.episodes.get(0);
            chooseServerAndPlay(ch.videoUrl, ch.title);
            return;
        }

        // Movies & Series require Premium
        if (!isPremium) {
            String desc = !group.description.isEmpty() ? (group.description + "\n\n") : "";
            String info = desc + "★ ဇာတ်ကားနှင့် Series များကို Premium Account ဖြစ်မှသာ ကြည့်ရှုနိုင်ပါမည်။\n"
                    + "(Live TV လိုင်းများကို Free Account ဖြင့် အခမဲ့ ကြည့်ရှုနိုင်ပါသည်။)";
            new AlertDialog.Builder(this)
                    .setIcon(R.drawable.ic_launcher)
                    .setTitle(group.displayTitle)
                    .setMessage(info)
                    .setNegativeButton("ပိတ်မည်", null)
                    .show();
            return;
        }

        // Premium: Series or Movie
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
                        chooseServerAndPlay(chosen.videoUrl, chosen.title + " (" + chosen.episode + ")");
                    })
                    .setNegativeButton("ပိတ်မည်", null)
                    .show();
        } else if (!group.episodes.isEmpty()) {
            MediaItem movie = group.episodes.get(0);
            if (!movie.description.isEmpty()) {
                new AlertDialog.Builder(this)
                        .setTitle(movie.title)
                        .setMessage(movie.description)
                        .setPositiveButton("ကြည့်မည်", (d, w) -> chooseServerAndPlay(movie.videoUrl, movie.title))
                        .setNegativeButton("ပိတ်မည်", null)
                        .show();
            } else {
                chooseServerAndPlay(movie.videoUrl, movie.title);
            }
        }
    }

    // Google Sheet video_url ထဲမှာ | သို့မဟုတ် Line break ခံထည့်ထားသော Link 2-3 ခုကို ခွဲထုတ်ပေးခြင်း
    private List<String[]> parseVideoLinks(String rawUrl) {
        List<String[]> links = new ArrayList<>();
        if (rawUrl == null || rawUrl.trim().isEmpty()) return links;

        String[] parts = rawUrl.split("[|\\r\\n]+");
        int idx = 1;
        for (String p : parts) {
            String s = p.trim();
            if (s.isEmpty()) continue;

            String label = "Server " + idx;
            String url = s;

            int httpPos = s.toLowerCase().indexOf("http");
            int sepPos = s.indexOf("::");
            if (sepPos > 0 && httpPos > sepPos) {
                label = s.substring(0, sepPos).trim();
                url = s.substring(sepPos + 2).trim();
            }
            if (!url.isEmpty()) {
                links.add(new String[]{label, url});
                idx++;
            }
        }
        return links;
    }

    private void chooseServerAndPlay(String rawUrl, String title) {
        List<String[]> links = parseVideoLinks(rawUrl);
        if (links.isEmpty()) {
            Toast.makeText(this, "ဗီဒီယိုလင့်ခ် မရှိပါ", Toast.LENGTH_SHORT).show();
            return;
        }
        if (links.size() == 1) {
            choosePlayerAndPlay(links.get(0)[1], title);
            return;
        }

        String[] labels = new String[links.size()];
        for (int i = 0; i < links.size(); i++) {
            labels[i] = links.get(i)[0];
        }
        new AlertDialog.Builder(this)
                .setIcon(R.drawable.ic_launcher)
                .setTitle("Server ရွေးချယ်ပါ")
                .setItems(labels, (dialog, which) -> {
                    String[] chosen = links.get(which);
                    choosePlayerAndPlay(chosen[1], title);
                })
                .setNegativeButton("မလုပ်တော့ပါ", null)
                .show();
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

    // ==================== ADAPTER & HELPERS ====================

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
            if (g.isLive) {
                meta = "● LIVE FREE" + (meta.isEmpty() ? "" : " • " + meta);
                metaView.setTextColor(Color.parseColor("#4ADE80"));
                posterView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                posterView.setPadding(dp(16), dp(16), dp(16), dp(16));
            } else {
                if (g.isSeries) {
                    meta = g.episodes.size() + " Episodes" + (meta.isEmpty() ? "" : " • " + meta);
                }
                metaView.setTextColor(Color.parseColor("#9AA4B2"));
                posterView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                posterView.setPadding(0, 0, 0, 0);
            }
            metaView.setText(meta);

            posterView.setTag(g.poster);
            if (!g.poster.isEmpty()) {
                Bitmap cached = imageCache.get(g.poster);
                if (cached != null) {
                    posterView.setImageBitmap(cached);
                } else {
                    if (g.isLive) {
                        posterView.setImageResource(R.drawable.ic_launcher);
                    } else {
                        posterView.setImageBitmap(null);
                    }
                    loadPosterAsync(g.poster, posterView);
                }
            } else if (g.isLive) {
                posterView.setImageResource(R.drawable.ic_launcher);
            } else {
                posterView.setImageBitmap(null);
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
                        if (url.equals(target.getTag())) target.setImageBitmap(bmp);
                    });
                }
            } catch (Exception ignored) {
            }
        });
    }

    private byte[] downloadBytes(String urlStr) throws Exception {
        String currentUrl = urlStr;
        for (int i = 0; i < 6; i++) {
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
                    while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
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
                    // skip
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

    private GradientDrawable createInputBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1C2230"));
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), Color.parseColor("#323B4F"));
        return bg;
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

    private StateListDrawable createTabSelector(boolean active) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#E50914"));
        focused.setCornerRadius(dp(10));
        focused.setStroke(dp(2), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor(active ? "#E50914" : "#1F2636"));
        normal.setCornerRadius(dp(10));
        if (!active) {
            normal.setStroke(dp(1), Color.parseColor("#323B4F"));
        }

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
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
