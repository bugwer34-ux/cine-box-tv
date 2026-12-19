package com.cinebox.tv;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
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
import android.widget.FrameLayout;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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

    private static final String[][] DEFAULT_LIVE_PLAYLISTS = new String[][]{
            {"Myanmar TV", "https://iptv-org.github.io/iptv/countries/mm.m3u", "0"},
            {"Movies Live", "https://iptv-org.github.io/iptv/categories/movies.m3u", "45"},
            {"Sports", "https://iptv-org.github.io/iptv/categories/sports.m3u", "60"},
            {"Documentary", "https://iptv-org.github.io/iptv/categories/documentary.m3u", "45"}
    };

    private static final String[] POPULAR_MOVIE_KEYWORDS = {
            "movie", "cinema", "film", "action", "hollywood", "pluto", "plex", "rakuten",
            "hbo", "cinemax", "paramount", "sony", "star", "mgm", "amc", "thriller", "sci-fi", "horror", "asian"
    };
    private static final String[] POPULAR_SPORT_KEYWORDS = {
            "bein", "football", "soccer", "fifa", "sport", "ufc", "boxing", "wwe", "fight",
            "espn", "eurosport", "fox", "sky", "dazn", "red bull", "motogp", "racing", "tennis", "nba", "premier"
    };
    private static final String[] POPULAR_DOC_KEYWORDS = {
            "national geographic", "nat geo", "discovery", "history", "nature", "wild",
            "animal", "documentary", "science", "earth", "bbc", "smithsonian", "curiosity", "travel", "crime"
    };

    private static final int SECTION_HOME = 0;
    private static final int SECTION_MOVIES = 1;
    private static final int SECTION_SERIES = 2;
    private static final int SECTION_LIVE = 3;
    private static final int SECTION_RECENT = 4;

    private static final String PREFS_NAME = "cinebox_auth_prefs";
    private static final String PREF_RECENT_KEYS = "recent_watch_keys";
    private static final Pattern NUMBER_PATTERN = Pattern.compile("(\\d+)");
    private static final Pattern TVG_LOGO_PATTERN = Pattern.compile("tvg-logo=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern GROUP_TITLE_PATTERN = Pattern.compile("group-title=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern RESOLUTION_PATTERN = Pattern.compile("\\(?\\b(240|360|480|540|576|720|1080)p\\b\\)?", Pattern.CASE_INSENSITIVE);

    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private LruCache<String, Bitmap> imageCache;

    // Separated Data Lists
    private final List<CatalogGroup> movieGroups = new ArrayList<>();
    private final List<CatalogGroup> seriesGroups = new ArrayList<>();
    private final List<CatalogGroup> liveGroups = new ArrayList<>();
    private final List<CatalogGroup> filteredGroups = new ArrayList<>();
    private final List<String> recentKeys = new ArrayList<>();

    private int activeSection = SECTION_HOME;
    private String selectedCategory = "All";
    private String searchQuery = "";
    private boolean isLoadingVod = false;
    private boolean isLoadingLive = false;
    private boolean menuOpen = false;
    private boolean liveSubMenuExpanded = false;
    private boolean searchBarOpen = false;

    // Auth state
    private String currentEmail = "";
    private boolean isPremium = false;
    private String expireDate = "";
    private String deviceId = "";

    // Prime-style UI references
    private Button menuPillBtn;
    private ProfileIconView profileIconBtn;
    private LinearLayout searchBarContainer;
    private EditText searchInput;

    private FrameLayout menuOverlayBackdrop;
    private LinearLayout menuListContainer;

    private ScrollView homeScrollView;
    private LinearLayout homeRowsContainer;

    private LinearLayout gridSectionContainer;
    private TextView sectionHeaderTitle;
    private Button clearRecentBtn;
    private HorizontalScrollView categoryScroll;
    private LinearLayout categoryBar;
    private GridView gridView;
    private CatalogAdapter adapter;

    private ProgressBar progressBar;
    private TextView statusText;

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
        String uniqueKey = "";
        String displayTitle = "";
        String category = "";
        String poster = "";
        String description = "";
        boolean isSeries = false;
        boolean isLive = false;
        List<MediaItem> episodes = new ArrayList<>();
    }

    static class LiveChannelBuilder {
        String baseName;
        String category;
        String poster = "";
        String description = "";
        boolean isPopular = false;
        boolean hasLowRes = false;
        List<String[]> variants = new ArrayList<>();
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
        loadRecentKeys(prefs);

        if (currentEmail.isEmpty()) {
            showAuthScreen();
        } else {
            setupPrimeUi();
            verifySessionAndLoadCatalog();
        }
    }

    @Override
    public void onBackPressed() {
        if (menuOpen) {
            setMenuOpen(false);
            return;
        }
        if (searchBarOpen) {
            toggleSearchBar(false);
            return;
        }
        if (activeSection != SECTION_HOME) {
            navigateToSection(SECTION_HOME, "All");
            return;
        }
        new AlertDialog.Builder(this)
                .setIcon(R.drawable.ic_launcher)
                .setTitle("Cine Box မှ ထွက်မည်လား?")
                .setMessage("App ကို ပိတ်ပြီး အပြင်ထွက်ရန် သေချာပါသလား?")
                .setPositiveButton("Exit", (dialog, which) -> finish())
                .setNegativeButton("Cancel", null)
                .show();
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

    // ==================== RECENT WATCH HISTORY ====================

    private void loadRecentKeys(SharedPreferences prefs) {
        recentKeys.clear();
        String raw = prefs.getString(PREF_RECENT_KEYS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String k = arr.optString(i, "");
                if (!k.isEmpty()) recentKeys.add(k);
            }
        } catch (Exception ignored) {
        }
    }

    private void saveToRecent(CatalogGroup group) {
        if (group == null || group.isLive || group.uniqueKey.isEmpty()) return;
        recentKeys.remove(group.uniqueKey);
        recentKeys.add(0, group.uniqueKey);
        while (recentKeys.size() > 30) {
            recentKeys.remove(recentKeys.size() - 1);
        }
        persistRecentKeys();
        if (activeSection == SECTION_HOME) {
            renderHomeRows();
        } else if (activeSection == SECTION_RECENT) {
            refreshCurrentView();
        }
    }

    private void clearRecentHistory() {
        recentKeys.clear();
        persistRecentKeys();
        Toast.makeText(this, "Recent စာရင်း ရှင်းလင်းပြီးပါပြီ", Toast.LENGTH_SHORT).show();
        refreshCurrentView();
    }

    private void persistRecentKeys() {
        JSONArray arr = new JSONArray();
        for (String k : recentKeys) arr.put(k);
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                .putString(PREF_RECENT_KEYS, arr.toString())
                .apply();
    }

    private List<CatalogGroup> getResolvedRecentGroups() {
        List<CatalogGroup> list = new ArrayList<>();
        Map<String, CatalogGroup> lookup = new LinkedHashMap<>();
        for (CatalogGroup g : movieGroups) lookup.put(g.uniqueKey, g);
        for (CatalogGroup g : seriesGroups) lookup.put(g.uniqueKey, g);
        for (String key : recentKeys) {
            CatalogGroup match = lookup.get(key);
            if (match != null) list.add(match);
        }
        return list;
    }

    // ==================== LOGIN / SIGN UP UI ====================

    private void showAuthScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.parseColor("#0A0D14"));

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.CENTER);
        outer.setPadding(dp(24), dp(24), dp(24), dp(24));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(24), dp(22), dp(24));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#161C27"));
        cardBg.setCornerRadius(dp(14));
        cardBg.setStroke(dp(1), Color.parseColor("#2A3345"));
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
        brandText.setTextColor(Color.WHITE);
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
        loginBtn.setBackground(createBlueActionSelector());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        btnLp.bottomMargin = dp(10);
        card.addView(loginBtn, btnLp);

        Button registerBtn = new Button(this);
        registerBtn.setText("အကောင့်အသစ် ဖွင့်မည် (Sign Up)");
        registerBtn.setTextColor(Color.WHITE);
        registerBtn.setTextSize(14f);
        registerBtn.setAllCaps(false);
        registerBtn.setBackground(createChipSelector(false));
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
                        setupPrimeUi();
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
        updateProfileAvatarAppearance();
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
                    mainHandler.post(this::updateProfileAvatarAppearance);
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
        expireDate = exp == null ? "" : exp.trim();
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

    // ==================== PREMIUM COUNTDOWN & PROFILE POPUP ====================

    private Integer calculateRemainingDays(String rawDate) {
        if (rawDate == null || rawDate.trim().isEmpty()) return null;
        String clean = rawDate.trim();
        int tIdx = clean.indexOf('T');
        if (tIdx > 0) clean = clean.substring(0, tIdx).trim();
        int spIdx = clean.indexOf(' ');
        if (spIdx > 0 && clean.length() > 10) clean = clean.substring(0, spIdx).trim();

        String[] patterns = {
                "yyyy-MM-dd", "yyyy/MM/dd", "dd-MM-yyyy", "dd/MM/yyyy", "MM/dd/yyyy", "M/d/yyyy"
        };

        Date parsed = null;
        for (String p : patterns) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(p, Locale.US);
                sdf.setLenient(false);
                parsed = sdf.parse(clean);
                if (parsed != null) break;
            } catch (Exception ignored) {
            }
        }
        if (parsed == null) return null;

        Calendar expCal = Calendar.getInstance();
        expCal.setTime(parsed);
        expCal.set(Calendar.HOUR_OF_DAY, 0);
        expCal.set(Calendar.MINUTE, 0);
        expCal.set(Calendar.SECOND, 0);
        expCal.set(Calendar.MILLISECOND, 0);

        Calendar todayCal = Calendar.getInstance();
        todayCal.set(Calendar.HOUR_OF_DAY, 0);
        todayCal.set(Calendar.MINUTE, 0);
        todayCal.set(Calendar.SECOND, 0);
        todayCal.set(Calendar.MILLISECOND, 0);

        long diffMs = expCal.getTimeInMillis() - todayCal.getTimeInMillis();
        return (int) Math.round(diffMs / (24.0 * 60.0 * 60.0 * 1000.0));
    }

    private void updateProfileAvatarAppearance() {
        if (profileIconBtn != null) {
            profileIconBtn.setPremiumRing(isPremium);
        }
    }

    private void showProfilePopup() {
        setMenuOpen(false);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.parseColor("#161D29"));
        panel.setPadding(dp(20), dp(18), dp(20), dp(18));

        TextView title = new TextView(this);
        title.setText("Account Profile");
        title.setTextColor(Color.WHITE);
        title.setTextSize(17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        panel.addView(title);

        TextView emailTv = new TextView(this);
        emailTv.setText(currentEmail);
        emailTv.setTextColor(Color.parseColor("#B0BAC9"));
        emailTv.setTextSize(13f);
        emailTv.setPadding(0, dp(4), 0, dp(14));
        panel.addView(emailTv);

        // Premium / Free Status Card
        LinearLayout badgeBox = new LinearLayout(this);
        badgeBox.setOrientation(LinearLayout.VERTICAL);
        badgeBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(10));
        if (isPremium) {
            badgeBg.setColor(Color.parseColor("#2A2310"));
            badgeBg.setStroke(dp(1), Color.parseColor("#F5C518"));
        } else {
            badgeBg.setColor(Color.parseColor("#1E2636"));
            badgeBg.setStroke(dp(1), Color.parseColor("#3B475E"));
        }
        badgeBox.setBackground(badgeBg);

        TextView planTitle = new TextView(this);
        planTitle.setTextSize(15f);
        planTitle.setTypeface(Typeface.DEFAULT_BOLD);
        if (isPremium) {
            Integer daysLeft = calculateRemainingDays(expireDate);
            if (daysLeft != null) {
                if (daysLeft > 0) {
                    planTitle.setText("★ PREMIUM • " + daysLeft + " ရက် ကျန်ရှိ");
                } else if (daysLeft == 0) {
                    planTitle.setText("★ PREMIUM • ယနေ့ နောက်ဆုံးရက်");
                } else {
                    planTitle.setText("★ PREMIUM (သက်တမ်းကုန်ဆုံးပြီး)");
                }
            } else {
                planTitle.setText("★ PREMIUM ACCOUNT");
            }
            planTitle.setTextColor(Color.parseColor("#F5C518"));
        } else {
            planTitle.setText("FREE ACCOUNT");
            planTitle.setTextColor(Color.WHITE);
        }
        badgeBox.addView(planTitle);

        TextView planSub = new TextView(this);
        planSub.setTextSize(12f);
        planSub.setTextColor(Color.parseColor("#B8C1D1"));
        planSub.setPadding(0, dp(4), 0, 0);
        if (isPremium) {
            planSub.setText(expireDate.isEmpty()
                    ? "Movies, Series နှင့် Live TV အားလုံး ကြည့်ရှုနိုင်သည်"
                    : ("သက်တမ်းကုန်ရက်: " + expireDate));
        } else {
            planSub.setText("Live TV လိုင်းများ အခမဲ့ ကြည့်ရှုနိုင်သည် (Movies/Series အတွက် Premium လိုအပ်)");
        }
        badgeBox.addView(planSub);

        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        boxLp.bottomMargin = dp(16);
        panel.addView(badgeBox, boxLp);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(panel)
                .create();

        Button refreshBtn = new Button(this);
        refreshBtn.setText("↻  စာရင်းနှင့် အကောင့် Refresh လုပ်မည်");
        refreshBtn.setTextColor(Color.WHITE);
        refreshBtn.setTextSize(14f);
        refreshBtn.setAllCaps(false);
        refreshBtn.setBackground(createBlueActionSelector());
        LinearLayout.LayoutParams refLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        refLp.bottomMargin = dp(10);
        refreshBtn.setOnClickListener(v -> {
            dialog.dismiss();
            verifySessionAndLoadCatalog();
            Toast.makeText(this, "Refresh လုပ်နေပါသည်...", Toast.LENGTH_SHORT).show();
        });
        panel.addView(refreshBtn, refLp);

        Button logoutBtn = new Button(this);
        logoutBtn.setText("Logout ထွက်မည်");
        logoutBtn.setTextColor(Color.WHITE);
        logoutBtn.setTextSize(14f);
        logoutBtn.setAllCaps(false);
        logoutBtn.setBackground(createDangerSelector());
        LinearLayout.LayoutParams outLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        outLp.bottomMargin = dp(8);
        logoutBtn.setOnClickListener(v -> {
            dialog.dismiss();
            performLogout();
        });
        panel.addView(logoutBtn, outLp);

        Button closeBtn = new Button(this);
        closeBtn.setText("ပိတ်မည်");
        closeBtn.setTextColor(Color.parseColor("#B0BAC9"));
        closeBtn.setTextSize(13f);
        closeBtn.setAllCaps(false);
        closeBtn.setBackground(createChipSelector(false));
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        panel.addView(closeBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));

        dialog.show();
    }

    // ==================== PRIME VIDEO STYLE UI ====================

    private void setupPrimeUi() {
        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(Color.parseColor("#0A0D14"));

        LinearLayout mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);

        // --- TOP HEADER BAR (Prime Video layout: [Menu v]  CINE BOX   [Search] [Profile]) ---
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Color.parseColor("#0F131D"));
        header.setPadding(dp(12), dp(10), dp(12), dp(10));

        // Left: Menu v Pill Button
        menuPillBtn = new Button(this);
        menuPillBtn.setText("Menu ⌄");
        menuPillBtn.setTextColor(Color.parseColor("#0F131D"));
        menuPillBtn.setTextSize(14f);
        menuPillBtn.setTypeface(Typeface.DEFAULT_BOLD);
        menuPillBtn.setAllCaps(false);
        menuPillBtn.setPadding(dp(14), dp(4), dp(14), dp(4));
        menuPillBtn.setBackground(createMenuPillSelector(false));
        LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        menuLp.rightMargin = dp(12);
        menuPillBtn.setOnClickListener(v -> setMenuOpen(!menuOpen));
        header.addView(menuPillBtn, menuLp);

        // Brand Logo (Clickable -> Home)
        LinearLayout brandBtn = new LinearLayout(this);
        brandBtn.setOrientation(LinearLayout.HORIZONTAL);
        brandBtn.setGravity(Gravity.CENTER_VERTICAL);
        brandBtn.setFocusable(true);
        brandBtn.setClickable(true);
        brandBtn.setOnClickListener(v -> {
            setMenuOpen(false);
            navigateToSection(SECTION_HOME, "All");
        });

        ImageView logoImg = new ImageView(this);
        logoImg.setImageResource(R.drawable.ic_launcher);
        LinearLayout.LayoutParams logoImgLp = new LinearLayout.LayoutParams(dp(26), dp(26));
        logoImgLp.rightMargin = dp(6);
        brandBtn.addView(logoImg, logoImgLp);

        TextView logo = new TextView(this);
        logo.setText("cine box");
        logo.setTextColor(Color.WHITE);
        logo.setTextSize(19f);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        brandBtn.addView(logo);

        LinearLayout.LayoutParams brandLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(brandBtn, brandLp);

        // Search Magnifier Icon Button
        SearchIconView searchIconBtn = new SearchIconView(this);
        searchIconBtn.setFocusable(true);
        searchIconBtn.setClickable(true);
        searchIconBtn.setBackground(createIconFocusSelector());
        LinearLayout.LayoutParams sIconLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        sIconLp.rightMargin = dp(8);
        searchIconBtn.setOnClickListener(v -> {
            setMenuOpen(false);
            toggleSearchBar(!searchBarOpen);
        });
        header.addView(searchIconBtn, sIconLp);

        // Far-Right: Circular Profile Person Icon Button
        profileIconBtn = new ProfileIconView(this);
        profileIconBtn.setFocusable(true);
        profileIconBtn.setClickable(true);
        profileIconBtn.setPremiumRing(isPremium);
        LinearLayout.LayoutParams pIconLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        profileIconBtn.setOnClickListener(v -> showProfilePopup());
        header.addView(profileIconBtn, pIconLp);

        mainCol.addView(header);

        // Collapsible Search Bar (opens when clicking Search icon)
        searchBarContainer = new LinearLayout(this);
        searchBarContainer.setOrientation(LinearLayout.HORIZONTAL);
        searchBarContainer.setGravity(Gravity.CENTER_VERTICAL);
        searchBarContainer.setBackgroundColor(Color.parseColor("#131926"));
        searchBarContainer.setPadding(dp(12), dp(8), dp(12), dp(8));
        searchBarContainer.setVisibility(View.GONE);

        searchInput = new EditText(this);
        searchInput.setHint("ဇာတ်ကား၊ Series သို့မဟုတ် TV လိုင်း ရှာရန်...");
        searchInput.setHintTextColor(Color.parseColor("#8A94A6"));
        searchInput.setTextColor(Color.WHITE);
        searchInput.setTextSize(14f);
        searchInput.setSingleLine(true);
        searchInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        searchInput.setBackground(createInputBg());
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        siLp.rightMargin = dp(8);
        searchBarContainer.addView(searchInput, siLp);

        Button closeSearchBtn = new Button(this);
        closeSearchBtn.setText("✕");
        closeSearchBtn.setTextColor(Color.WHITE);
        closeSearchBtn.setTextSize(14f);
        closeSearchBtn.setBackground(createChipSelector(false));
        closeSearchBtn.setOnClickListener(v -> toggleSearchBar(false));
        searchBarContainer.addView(closeSearchBtn, new LinearLayout.LayoutParams(dp(38), dp(36)));

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase();
                refreshCurrentView();
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });
        mainCol.addView(searchBarContainer);

        // Content Frame (switches between Prime Home Rows and Grid View)
        FrameLayout contentArea = new FrameLayout(this);

        // 1) Home Horizontal Rows View
        homeScrollView = new ScrollView(this);
        homeScrollView.setVerticalScrollBarEnabled(false);
        homeRowsContainer = new LinearLayout(this);
        homeRowsContainer.setOrientation(LinearLayout.VERTICAL);
        homeRowsContainer.setPadding(0, dp(8), 0, dp(24));
        homeScrollView.addView(homeRowsContainer);
        contentArea.addView(homeScrollView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2) Grid Section View (Movies / Series / Live TV / Recent / Search Results)
        gridSectionContainer = new LinearLayout(this);
        gridSectionContainer.setOrientation(LinearLayout.VERTICAL);
        gridSectionContainer.setPadding(dp(12), dp(10), dp(12), dp(8));
        gridSectionContainer.setVisibility(View.GONE);

        LinearLayout secTitleRow = new LinearLayout(this);
        secTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        secTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        secTitleRow.setPadding(0, 0, 0, dp(8));

        sectionHeaderTitle = new TextView(this);
        sectionHeaderTitle.setTextColor(Color.WHITE);
        sectionHeaderTitle.setTextSize(18f);
        sectionHeaderTitle.setTypeface(Typeface.DEFAULT_BOLD);
        secTitleRow.addView(sectionHeaderTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearRecentBtn = new Button(this);
        clearRecentBtn.setText("Clear");
        clearRecentBtn.setTextColor(Color.WHITE);
        clearRecentBtn.setTextSize(12f);
        clearRecentBtn.setAllCaps(false);
        clearRecentBtn.setPadding(dp(12), dp(2), dp(12), dp(2));
        clearRecentBtn.setBackground(createChipSelector(false));
        clearRecentBtn.setVisibility(View.GONE);
        clearRecentBtn.setOnClickListener(v -> clearRecentHistory());
        secTitleRow.addView(clearRecentBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));

        gridSectionContainer.addView(secTitleRow);

        categoryScroll = new HorizontalScrollView(this);
        categoryScroll.setHorizontalScrollBarEnabled(false);
        categoryBar = new LinearLayout(this);
        categoryBar.setOrientation(LinearLayout.HORIZONTAL);
        categoryBar.setPadding(0, 0, 0, dp(10));
        categoryScroll.addView(categoryBar);
        gridSectionContainer.addView(categoryScroll);

        gridView = new GridView(this);
        gridView.setNumColumns(GridView.AUTO_FIT);
        gridView.setColumnWidth(dp(140));
        gridView.setHorizontalSpacing(dp(10));
        gridView.setVerticalSpacing(dp(12));
        gridView.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        gridView.setSelector(createCardFocusDrawable());
        gridView.setDrawSelectorOnTop(true);
        gridView.setClipToPadding(false);
        gridView.setPadding(dp(2), dp(2), dp(2), dp(16));

        adapter = new CatalogAdapter();
        gridView.setAdapter(adapter);
        gridView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < filteredGroups.size()) {
                onGroupClicked(filteredGroups.get(position));
            }
        });
        gridSectionContainer.addView(gridView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        contentArea.addView(gridSectionContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Loading + Empty State Overlay
        LinearLayout statusOverlay = new LinearLayout(this);
        statusOverlay.setOrientation(LinearLayout.VERTICAL);
        statusOverlay.setGravity(Gravity.CENTER);
        progressBar = new ProgressBar(this);
        statusOverlay.addView(progressBar);

        statusText = new TextView(this);
        statusText.setTextColor(Color.parseColor("#B0B8C4"));
        statusText.setTextSize(14f);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(dp(16), dp(10), dp(16), dp(10));
        statusText.setText("ဇာတ်ကားနှင့် TV လိုင်းများ ရယူနေပါသည်...");
        statusOverlay.addView(statusText);

        contentArea.addView(statusOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mainCol.addView(contentArea, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        rootFrame.addView(mainCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // --- FLOATING DROPDOWN MENU OVERLAY (Prime Video style) ---
        menuOverlayBackdrop = new FrameLayout(this);
        menuOverlayBackdrop.setBackgroundColor(Color.parseColor("#99000000"));
        menuOverlayBackdrop.setVisibility(View.GONE);
        menuOverlayBackdrop.setOnClickListener(v -> setMenuOpen(false));

        ScrollView menuScroll = new ScrollView(this);
        menuScroll.setVerticalScrollBarEnabled(false);
        GradientDrawable menuCardBg = new GradientDrawable();
        menuCardBg.setColor(Color.parseColor("#181E2B"));
        menuCardBg.setCornerRadius(dp(14));
        menuCardBg.setStroke(dp(1), Color.parseColor("#2E384D"));
        menuScroll.setBackground(menuCardBg);

        menuListContainer = new LinearLayout(this);
        menuListContainer.setOrientation(LinearLayout.VERTICAL);
        menuListContainer.setPadding(dp(10), dp(12), dp(10), dp(14));
        menuScroll.addView(menuListContainer);

        FrameLayout.LayoutParams dropLp = new FrameLayout.LayoutParams(
                dp(230), ViewGroup.LayoutParams.WRAP_CONTENT);
        dropLp.gravity = Gravity.TOP | Gravity.START;
        dropLp.leftMargin = dp(10);
        dropLp.topMargin = dp(58);
        menuOverlayBackdrop.addView(menuScroll, dropLp);

        rootFrame.addView(menuOverlayBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(rootFrame);
        rebuildDropdownMenu();
    }

    private void toggleSearchBar(boolean open) {
        searchBarOpen = open;
        if (searchBarContainer != null) {
            searchBarContainer.setVisibility(open ? View.VISIBLE : View.GONE);
        }
        if (open) {
            searchInput.requestFocus();
        } else {
            searchInput.setText("");
            searchQuery = "";
            refreshCurrentView();
        }
    }

    private void setMenuOpen(boolean open) {
        menuOpen = open;
        if (menuOverlayBackdrop != null) {
            menuOverlayBackdrop.setVisibility(open ? View.VISIBLE : View.GONE);
        }
        if (menuPillBtn != null) {
            menuPillBtn.setText(open ? "Menu ⌃" : "Menu ⌄");
            menuPillBtn.setBackground(createMenuPillSelector(open));
        }
        if (open) {
            rebuildDropdownMenu();
        }
    }

    private void rebuildDropdownMenu() {
        if (menuListContainer == null) return;
        menuListContainer.removeAllViews();

        addMenuItem("Home", activeSection == SECTION_HOME, v -> {
            setMenuOpen(false);
            navigateToSection(SECTION_HOME, "All");
        });

        addMenuItem("Movies", activeSection == SECTION_MOVIES, v -> {
            setMenuOpen(false);
            navigateToSection(SECTION_MOVIES, "All");
        });

        addMenuItem("Series", activeSection == SECTION_SERIES, v -> {
            setMenuOpen(false);
            navigateToSection(SECTION_SERIES, "All");
        });

        // Expandable Live TV item (with arrow v / ^)
        String liveLabel = liveSubMenuExpanded ? "Live TV (Free) ⌃" : "Live TV (Free) ⌄";
        addMenuItem(liveLabel, activeSection == SECTION_LIVE, v -> {
            liveSubMenuExpanded = !liveSubMenuExpanded;
            rebuildDropdownMenu();
        });

        if (liveSubMenuExpanded) {
            Set<String> liveCats = new LinkedHashSet<>();
            liveCats.add("All");
            for (CatalogGroup g : liveGroups) {
                if (!g.category.isEmpty()) liveCats.add(g.category);
            }
            if (liveCats.size() == 1) {
                liveCats.add("Myanmar TV");
                liveCats.add("Movies Live");
                liveCats.add("Sports");
                liveCats.add("Documentary");
            }
            for (final String cat : liveCats) {
                boolean subActive = (activeSection == SECTION_LIVE) && cat.equals(selectedCategory);
                addSubMenuItem(cat.equals("All") ? "All Live TV" : cat, subActive, v -> {
                    setMenuOpen(false);
                    navigateToSection(SECTION_LIVE, cat);
                });
            }
        }

        int recentCount = getResolvedRecentGroups().size();
        String recentTitle = recentCount > 0 ? ("Recent (" + recentCount + ")") : "Recent";
        addMenuItem(recentTitle, activeSection == SECTION_RECENT, v -> {
            setMenuOpen(false);
            navigateToSection(SECTION_RECENT, "All");
        });
    }

    private void addMenuItem(String label, boolean active, View.OnClickListener listener) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(15f);
        btn.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        btn.setAllCaps(false);
        btn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        btn.setPadding(dp(14), dp(8), dp(14), dp(8));
        btn.setBackground(createMenuItemSelector(active));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        lp.bottomMargin = dp(4);
        btn.setOnClickListener(listener);
        menuListContainer.addView(btn, lp);
    }

    private void addSubMenuItem(String label, boolean active, View.OnClickListener listener) {
        Button btn = new Button(this);
        btn.setText("•  " + label);
        btn.setTextColor(active ? Color.WHITE : Color.parseColor("#B8C4D6"));
        btn.setTextSize(13.5f);
        btn.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        btn.setAllCaps(false);
        btn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        btn.setPadding(dp(26), dp(6), dp(12), dp(6));
        btn.setBackground(createMenuItemSelector(active));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        lp.bottomMargin = dp(3);
        btn.setOnClickListener(listener);
        menuListContainer.addView(btn, lp);
    }

    private void navigateToSection(int section, String category) {
        activeSection = section;
        selectedCategory = (category == null || category.isEmpty()) ? "All" : category;
        refreshCurrentView();
    }

    // ==================== DATA LOADING ====================

    private void loadCatalog() {
        isLoadingVod = true;
        isLoadingLive = true;
        refreshCurrentView();

        executor.execute(() -> {
            final List<CatalogGroup> parsedMovies = new ArrayList<>();
            final List<CatalogGroup> parsedSeries = new ArrayList<>();
            final List<CatalogGroup> sheetLiveItems = new ArrayList<>();
            final List<String[]> customM3uSources = new ArrayList<>();
            String loadError = null;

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
                        lg.uniqueKey = "LIVE::" + item.title.toLowerCase(Locale.US);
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

                Map<String, CatalogGroup> seriesMap = new LinkedHashMap<>();
                for (MediaItem item : vodItems) {
                    boolean hasSeries = !item.series.isEmpty();
                    if (hasSeries) {
                        String key = "SERIES::" + item.series.toLowerCase(Locale.US);
                        CatalogGroup g = seriesMap.get(key);
                        if (g == null) {
                            g = new CatalogGroup();
                            g.uniqueKey = key;
                            g.displayTitle = item.series;
                            g.category = item.category;
                            g.poster = item.poster;
                            g.description = item.description;
                            g.isSeries = true;
                            seriesMap.put(key, g);
                        } else {
                            if (g.poster.isEmpty() && !item.poster.isEmpty()) g.poster = item.poster;
                            if (g.category.isEmpty() && !item.category.isEmpty()) g.category = item.category;
                            if (g.description.isEmpty() && !item.description.isEmpty()) g.description = item.description;
                        }
                        g.episodes.add(item);
                    } else {
                        CatalogGroup m = new CatalogGroup();
                        m.uniqueKey = "MOVIE::" + item.title.toLowerCase(Locale.US);
                        m.displayTitle = item.title;
                        m.category = item.category;
                        m.poster = item.poster;
                        m.description = item.description;
                        m.isSeries = false;
                        m.episodes.add(item);
                        parsedMovies.add(m);
                    }
                }

                parsedSeries.addAll(seriesMap.values());
                for (CatalogGroup g : parsedSeries) {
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
                loadError = e.getMessage();
            }

            final String finalErr = loadError;
            mainHandler.post(() -> {
                movieGroups.clear();
                movieGroups.addAll(parsedMovies);
                seriesGroups.clear();
                seriesGroups.addAll(parsedSeries);
                liveGroups.clear();
                liveGroups.addAll(sheetLiveItems);
                isLoadingVod = false;
                refreshCurrentView();
                if (finalErr != null && movieGroups.isEmpty() && seriesGroups.isEmpty()) {
                    statusText.setVisibility(View.VISIBLE);
                    statusText.setText("ချိတ်ဆက်မရပါ: " + finalErr);
                }
            });

            // Background Live TV M3U fetch
            List<String[]> allM3u = new ArrayList<>();
            allM3u.addAll(customM3uSources);
            for (String[] def : DEFAULT_LIVE_PLAYLISTS) allM3u.add(def);

            final List<CatalogGroup> fetchedLive = new ArrayList<>(sheetLiveItems);
            for (String[] src : allM3u) {
                try {
                    String catName = src[0];
                    String url = src[1];
                    int maxItems = Integer.parseInt(src[2]);
                    fetchedLive.addAll(loadM3uPlaylist(url, catName, maxItems));
                } catch (Exception ignored) {
                }
            }

            mainHandler.post(() -> {
                liveGroups.clear();
                liveGroups.addAll(fetchedLive);
                isLoadingLive = false;
                if (menuOpen) rebuildDropdownMenu();
                refreshCurrentView();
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
        if (cat.equals("live tv") || cat.equals("myanmar tv") || cat.equals("live")
                || cat.equals("sports") || cat.equals("movies live") || cat.equals("documentary")) {
            return true;
        }
        return item.videoUrl.trim().toLowerCase().contains(".m3u8");
    }

    private List<CatalogGroup> loadM3uPlaylist(String m3uUrl, String categoryName, int maxItems) throws Exception {
        Map<String, LiveChannelBuilder> channelMap = new LinkedHashMap<>();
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
                // Skip
            } else if (line.startsWith("http://") || line.startsWith("https://")) {
                String lowerTitle = pendingTitle.toLowerCase();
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

                String rawName = pendingTitle.isEmpty() ? ("Channel " + seenUrls.size()) : pendingTitle;
                int resNum = extractResolutionNumber(rawName);
                String baseName = stripResolutionTag(rawName);
                if (baseName.isEmpty()) baseName = rawName;
                String key = baseName.toLowerCase(Locale.US);

                LiveChannelBuilder cb = channelMap.get(key);
                if (cb == null) {
                    cb = new LiveChannelBuilder();
                    cb.baseName = baseName;
                    cb.category = categoryName;
                    cb.poster = pendingLogo;
                    cb.description = pendingGroup.isEmpty() ? categoryName : (categoryName + " • " + pendingGroup);
                    cb.isPopular = isPopularChannel(baseName, categoryName);
                    channelMap.put(key, cb);
                } else if (cb.poster.isEmpty() && !pendingLogo.isEmpty()) {
                    cb.poster = pendingLogo;
                }

                if (resNum > 0 && resNum <= 576) cb.hasLowRes = true;

                String serverLabel = resNum > 0
                        ? (resNum + "p" + (resNum <= 540 ? " (WiFi နှေးရင်)" : ""))
                        : ("Server " + (cb.variants.size() + 1));
                cb.variants.add(new String[]{serverLabel, line, String.valueOf(resNum > 0 ? resNum : 9999)});

                pendingTitle = "";
                pendingLogo = "";
                pendingGroup = "";
            }
        }

        List<CatalogGroup> priorityLowRes = new ArrayList<>();
        List<CatalogGroup> priorityOther = new ArrayList<>();
        List<CatalogGroup> normalList = new ArrayList<>();

        for (LiveChannelBuilder cb : channelMap.values()) {
            Collections.sort(cb.variants, (a, b) -> Integer.compare(Integer.parseInt(a[2]), Integer.parseInt(b[2])));

            StringBuilder combinedUrl = new StringBuilder();
            for (int i = 0; i < cb.variants.size(); i++) {
                if (i > 0) combinedUrl.append(" | ");
                if (cb.variants.size() > 1) combinedUrl.append(cb.variants.get(i)[0]).append("::");
                combinedUrl.append(cb.variants.get(i)[1]);
            }

            MediaItem item = new MediaItem();
            item.title = cb.baseName;
            item.category = cb.category;
            item.poster = cb.poster;
            item.videoUrl = combinedUrl.toString();
            item.description = cb.description;

            CatalogGroup g = new CatalogGroup();
            g.uniqueKey = "LIVE::" + cb.baseName.toLowerCase(Locale.US);
            g.displayTitle = cb.baseName + (cb.hasLowRes && cb.variants.size() == 1 ? " (SD)" : "");
            g.category = cb.category;
            g.poster = cb.poster;
            g.description = cb.description;
            g.isLive = true;
            g.episodes.add(item);

            if (cb.isPopular && cb.hasLowRes) priorityLowRes.add(g);
            else if (cb.isPopular || cb.hasLowRes) priorityOther.add(g);
            else normalList.add(g);
        }

        List<CatalogGroup> result = new ArrayList<>();
        result.addAll(priorityLowRes);
        result.addAll(priorityOther);
        result.addAll(normalList);
        if (maxItems > 0 && result.size() > maxItems) {
            return new ArrayList<>(result.subList(0, maxItems));
        }
        return result;
    }

    // ==================== RENDERING HOME ROWS & GRID VIEWS ====================

    private void refreshCurrentView() {
        if (homeScrollView == null || gridSectionContainer == null) return;

        // If user is typing a search query, show unified search results in GridView
        if (!searchQuery.isEmpty()) {
            homeScrollView.setVisibility(View.GONE);
            gridSectionContainer.setVisibility(View.VISIBLE);
            sectionHeaderTitle.setText("Search: \"" + searchQuery + "\"");
            clearRecentBtn.setVisibility(View.GONE);
            categoryScroll.setVisibility(View.GONE);

            filteredGroups.clear();
            List<CatalogGroup> allCombined = new ArrayList<>();
            allCombined.addAll(movieGroups);
            allCombined.addAll(seriesGroups);
            allCombined.addAll(liveGroups);
            for (CatalogGroup g : allCombined) {
                if (matchesSearchQuery(g)) filteredGroups.add(g);
            }
            adapter.notifyDataSetChanged();
            updateStatusOverlay(false, filteredGroups.isEmpty(), "ရှာဖွေထားသော ရလဒ် မတွေ့ပါ");
            return;
        }

        if (activeSection == SECTION_HOME) {
            homeScrollView.setVisibility(View.VISIBLE);
            gridSectionContainer.setVisibility(View.GONE);
            renderHomeRows();
            boolean hasAny = !movieGroups.isEmpty() || !seriesGroups.isEmpty() || !liveGroups.isEmpty();
            updateStatusOverlay(isLoadingVod && !hasAny, !isLoadingVod && !hasAny, "ဇာတ်ကားစာရင်း မတွေ့ပါ");
            return;
        }

        // Grid Views: Movies / Series / Live TV / Recent
        homeScrollView.setVisibility(View.GONE);
        gridSectionContainer.setVisibility(View.VISIBLE);

        List<CatalogGroup> source;
        boolean showCatBar = true;
        boolean loadingNow = false;
        String emptyMsg = "စာရင်း မတွေ့ပါ";

        if (activeSection == SECTION_MOVIES) {
            source = movieGroups;
            sectionHeaderTitle.setText("Movies");
            clearRecentBtn.setVisibility(View.GONE);
            loadingNow = isLoadingVod;
            emptyMsg = "ရုပ်ရှင်ဇာတ်ကား မတွေ့ပါ";
        } else if (activeSection == SECTION_SERIES) {
            source = seriesGroups;
            sectionHeaderTitle.setText("Series");
            clearRecentBtn.setVisibility(View.GONE);
            loadingNow = isLoadingVod;
            emptyMsg = "ဇာတ်လမ်းတွဲ (Series) မတွေ့ပါ";
        } else if (activeSection == SECTION_LIVE) {
            source = liveGroups;
            sectionHeaderTitle.setText("Live TV (Free)");
            clearRecentBtn.setVisibility(View.GONE);
            loadingNow = isLoadingLive;
            emptyMsg = "Live TV လိုင်း မတွေ့ပါ";
        } else {
            source = getResolvedRecentGroups();
            sectionHeaderTitle.setText("Recent (ကြည့်ပြီးသားများ)");
            clearRecentBtn.setVisibility(source.isEmpty() ? View.GONE : View.VISIBLE);
            showCatBar = false;
            emptyMsg = "ကြည့်ရှုထားသော ဇာတ်ကား မရှိသေးပါ";
        }

        if (showCatBar) {
            categoryScroll.setVisibility(View.VISIBLE);
            buildCategoryPills(source);
        } else {
            categoryScroll.setVisibility(View.GONE);
        }

        filteredGroups.clear();
        for (CatalogGroup g : source) {
            if (!showCatBar || "All".equals(selectedCategory) || selectedCategory.equalsIgnoreCase(g.category)) {
                filteredGroups.add(g);
            }
        }
        adapter.notifyDataSetChanged();
        updateStatusOverlay(loadingNow && filteredGroups.isEmpty(), !loadingNow && filteredGroups.isEmpty(), emptyMsg);
    }

    private void renderHomeRows() {
        homeRowsContainer.removeAllViews();

        // 1. Recent Watch History Row
        List<CatalogGroup> recentList = getResolvedRecentGroups();
        if (!recentList.isEmpty()) {
            addHorizontalCarouselRow("Recent (ဆက်ကြည့်ရန်)", recentList, v -> navigateToSection(SECTION_RECENT, "All"));
        }

        // 2. Movies Row
        if (!movieGroups.isEmpty()) {
            addHorizontalCarouselRow("Top Movies", movieGroups, v -> navigateToSection(SECTION_MOVIES, "All"));
        }

        // 3. Series Row
        if (!seriesGroups.isEmpty()) {
            addHorizontalCarouselRow("Popular Series", seriesGroups, v -> navigateToSection(SECTION_SERIES, "All"));
        }

        // 4. Category Rows from Movies & Series (Prime Video style)
        Map<String, List<CatalogGroup>> catMap = new LinkedHashMap<>();
        List<CatalogGroup> vodAll = new ArrayList<>();
        vodAll.addAll(movieGroups);
        vodAll.addAll(seriesGroups);
        for (CatalogGroup g : vodAll) {
            if (g.category.isEmpty()) continue;
            List<CatalogGroup> list = catMap.get(g.category);
            if (list == null) {
                list = new ArrayList<>();
                catMap.put(g.category, list);
            }
            list.add(g);
        }
        int catRowCount = 0;
        for (Map.Entry<String, List<CatalogGroup>> entry : catMap.entrySet()) {
            if (catRowCount >= 5) break;
            final String catName = entry.getKey();
            final List<CatalogGroup> catItems = entry.getValue();
            boolean mostlySeries = !catItems.isEmpty() && catItems.get(0).isSeries;
            addHorizontalCarouselRow(catName, catItems, v ->
                    navigateToSection(mostlySeries ? SECTION_SERIES : SECTION_MOVIES, catName));
            catRowCount++;
        }

        // 5. Live TV Row
        if (!liveGroups.isEmpty()) {
            addHorizontalCarouselRow("Live TV (Free)", liveGroups, v -> navigateToSection(SECTION_LIVE, "All"));
        }
    }

    private void addHorizontalCarouselRow(String rowTitle, List<CatalogGroup> items, View.OnClickListener seeMoreListener) {
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(dp(14), dp(12), dp(14), dp(8));

        TextView titleTv = new TextView(this);
        titleTv.setText(rowTitle);
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(17f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        headerRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView seeMoreTv = new TextView(this);
        seeMoreTv.setText("See more ›");
        seeMoreTv.setTextColor(Color.parseColor("#CBD5E1"));
        seeMoreTv.setTextSize(13.5f);
        seeMoreTv.setTypeface(Typeface.DEFAULT_BOLD);
        seeMoreTv.setPadding(dp(8), dp(4), dp(4), dp(4));
        seeMoreTv.setFocusable(true);
        seeMoreTv.setClickable(true);
        seeMoreTv.setOnClickListener(seeMoreListener);
        headerRow.addView(seeMoreTv);

        homeRowsContainer.addView(headerRow);

        HorizontalScrollView hScroll = new HorizontalScrollView(this);
        hScroll.setHorizontalScrollBarEnabled(false);

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(dp(12), dp(2), dp(12), dp(6));

        int maxShow = Math.min(items.size(), 15);
        for (int i = 0; i < maxShow; i++) {
            final CatalogGroup g = items.get(i);
            View card = buildPosterCardView(g, dp(132), dp(180));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    dp(132), ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.rightMargin = dp(10);
            card.setFocusable(true);
            card.setClickable(true);
            card.setOnClickListener(v -> onGroupClicked(g));
            strip.addView(card, cardLp);
        }

        hScroll.addView(strip);
        homeRowsContainer.addView(hScroll);
    }

    private View buildPosterCardView(CatalogGroup g, int cardWidthPx, int imgHeightPx) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(createPosterCardBgSelector());
        card.setPadding(dp(6), dp(6), dp(6), dp(8));

        ImageView posterView = new ImageView(this);
        posterView.setBackgroundColor(Color.parseColor("#1D2432"));
        LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, imgHeightPx);
        card.addView(posterView, imgLp);

        TextView titleView = new TextView(this);
        titleView.setText(g.displayTitle);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(13f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setPadding(dp(2), dp(7), dp(2), dp(2));
        card.addView(titleView);

        TextView metaView = new TextView(this);
        metaView.setTextSize(10.5f);
        metaView.setMaxLines(1);
        metaView.setEllipsize(TextUtils.TruncateAt.END);
        metaView.setPadding(dp(2), 0, dp(2), 0);

        bindPosterAndMeta(g, posterView, metaView);
        card.addView(metaView);
        return card;
    }

    private void bindPosterAndMeta(CatalogGroup g, ImageView posterView, TextView metaView) {
        String meta = g.category;
        if (g.isLive) {
            meta = "● LIVE FREE" + (meta.isEmpty() ? "" : " • " + meta);
            metaView.setTextColor(Color.parseColor("#4ADE80"));
            posterView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            posterView.setPadding(dp(14), dp(14), dp(14), dp(14));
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
                if (g.isLive) posterView.setImageResource(R.drawable.ic_launcher);
                else posterView.setImageBitmap(null);
                loadPosterAsync(g.poster, posterView);
            }
        } else if (g.isLive) {
            posterView.setImageResource(R.drawable.ic_launcher);
        } else {
            posterView.setImageBitmap(null);
        }
    }

    private void buildCategoryPills(List<CatalogGroup> source) {
        categoryBar.removeAllViews();
        Set<String> categories = new LinkedHashSet<>();
        categories.add("All");
        for (CatalogGroup g : source) {
            if (!g.category.isEmpty()) categories.add(g.category);
        }
        if (!categories.contains(selectedCategory)) selectedCategory = "All";

        for (final String cat : categories) {
            Button btn = new Button(this);
            btn.setText(cat);
            btn.setTextSize(12.5f);
            btn.setAllCaps(false);
            btn.setTextColor(cat.equals(selectedCategory) ? Color.parseColor("#0F131D") : Color.WHITE);
            btn.setTypeface(cat.equals(selectedCategory) ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            btn.setPadding(dp(14), dp(4), dp(14), dp(4));
            btn.setBackground(createChipSelector(cat.equals(selectedCategory)));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
            lp.rightMargin = dp(8);
            btn.setLayoutParams(lp);
            btn.setOnClickListener(v -> {
                selectedCategory = cat;
                refreshCurrentView();
            });
            categoryBar.addView(btn);
        }
    }

    private void updateStatusOverlay(boolean showSpinner, boolean showEmptyText, String msg) {
        progressBar.setVisibility(showSpinner ? View.VISIBLE : View.GONE);
        if (showSpinner) {
            statusText.setVisibility(View.VISIBLE);
            statusText.setText(activeSection == SECTION_LIVE
                    ? "Live TV လိုင်းများ ရယူနေပါသည်..."
                    : "ဇာတ်ကားစာရင်း ရယူနေပါသည်...");
        } else if (showEmptyText) {
            statusText.setVisibility(View.VISIBLE);
            statusText.setText(msg);
        } else {
            statusText.setVisibility(View.GONE);
        }
    }

    private boolean matchesSearchQuery(CatalogGroup g) {
        if (g.displayTitle.toLowerCase().contains(searchQuery)
                || g.category.toLowerCase().contains(searchQuery)
                || g.description.toLowerCase().contains(searchQuery)) {
            return true;
        }
        for (MediaItem ep : g.episodes) {
            if (ep.title.toLowerCase().contains(searchQuery)
                    || ep.episode.toLowerCase().contains(searchQuery)) {
                return true;
            }
        }
        return false;
    }

    // ==================== PLAYBACK & MULTI-LINK ====================

    private void onGroupClicked(CatalogGroup group) {
        if (group.isLive && !group.episodes.isEmpty()) {
            MediaItem ch = group.episodes.get(0);
            chooseServerAndPlay(null, ch.videoUrl, ch.title);
            return;
        }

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
                        chooseServerAndPlay(group, chosen.videoUrl, chosen.title + " (" + chosen.episode + ")");
                    })
                    .setNegativeButton("ပိတ်မည်", null)
                    .show();
        } else if (!group.episodes.isEmpty()) {
            MediaItem movie = group.episodes.get(0);
            if (!movie.description.isEmpty()) {
                new AlertDialog.Builder(this)
                        .setTitle(movie.title)
                        .setMessage(movie.description)
                        .setPositiveButton("ကြည့်မည်", (d, w) -> chooseServerAndPlay(group, movie.videoUrl, movie.title))
                        .setNegativeButton("ပိတ်မည်", null)
                        .show();
            } else {
                chooseServerAndPlay(group, movie.videoUrl, movie.title);
            }
        }
    }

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

    private void chooseServerAndPlay(final CatalogGroup recentGroup, String rawUrl, String title) {
        List<String[]> links = parseVideoLinks(rawUrl);
        if (links.isEmpty()) {
            Toast.makeText(this, "ဗီဒီယိုလင့်ခ် မရှိပါ", Toast.LENGTH_SHORT).show();
            return;
        }
        if (links.size() == 1) {
            choosePlayerAndPlay(recentGroup, links.get(0)[1], title);
            return;
        }

        String[] labels = new String[links.size()];
        for (int i = 0; i < links.size(); i++) labels[i] = links.get(i)[0];

        new AlertDialog.Builder(this)
                .setIcon(R.drawable.ic_launcher)
                .setTitle("Server / ရုပ်ထွက် ရွေးချယ်ပါ")
                .setItems(labels, (dialog, which) -> choosePlayerAndPlay(recentGroup, links.get(which)[1], title))
                .setNegativeButton("မလုပ်တော့ပါ", null)
                .show();
    }

    private void choosePlayerAndPlay(final CatalogGroup recentGroup, String url, String title) {
        if (url == null || url.trim().isEmpty()) {
            Toast.makeText(this, "ဗီဒီယိုလင့်ခ် မရှိပါ", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] players = new String[]{
                "Cine Box Player (Safe Auto Quality)",
                "VLC Player (External)"
        };
        new AlertDialog.Builder(this)
                .setIcon(R.drawable.ic_launcher)
                .setTitle("Video Player ရွေးချယ်ပါ")
                .setItems(players, (dialog, which) -> {
                    if (recentGroup != null) saveToRecent(recentGroup);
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

    // ==================== GRID ADAPTER ====================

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
                bg.setColor(Color.parseColor("#161D29"));
                bg.setCornerRadius(dp(10));
                card.setBackground(bg);
                card.setPadding(dp(7), dp(7), dp(7), dp(9));

                posterView = new ImageView(MainActivity.this);
                posterView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                posterView.setBackgroundColor(Color.parseColor("#1F2838"));
                card.addView(posterView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(175)));

                titleView = new TextView(MainActivity.this);
                titleView.setTextColor(Color.WHITE);
                titleView.setTextSize(13f);
                titleView.setTypeface(Typeface.DEFAULT_BOLD);
                titleView.setMaxLines(2);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                titleView.setPadding(dp(2), dp(7), dp(2), dp(2));
                card.addView(titleView);

                metaView = new TextView(MainActivity.this);
                metaView.setTextSize(10.5f);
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
            bindPosterAndMeta(g, posterView, metaView);
            return card;
        }
    }

    // ==================== CUSTOM CRISP ICONS (Works cleanly on Android 4.4–15) ====================

    private static class SearchIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SearchIconView(Context context) {
            super(context);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float stroke = Math.max(3f, w * 0.065f);
            paint.setStrokeWidth(stroke);
            float cx = w * 0.44f;
            float cy = h * 0.44f;
            float r = w * 0.21f;
            canvas.drawCircle(cx, cy, r, paint);
            float startX = cx + r * 0.72f;
            float startY = cy + r * 0.72f;
            canvas.drawLine(startX, startY, w * 0.78f, h * 0.78f, paint);
        }
    }

    private static class ProfileIconView extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF shoulderRect = new RectF();
        private boolean premiumRing = false;

        ProfileIconView(Context context) {
            super(context);
            bgPaint.setColor(Color.parseColor("#3B4E68"));
            bgPaint.setStyle(Paint.Style.FILL);

            fgPaint.setColor(Color.parseColor("#D6E2F0"));
            fgPaint.setStyle(Paint.Style.FILL);

            ringPaint.setStyle(Paint.Style.STROKE);
        }

        void setPremiumRing(boolean prem) {
            this.premiumRing = prem;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            float radius = Math.min(w, h) / 2f - 3f;

            canvas.drawCircle(cx, cy, radius, bgPaint);
            // Head
            canvas.drawCircle(cx, cy - radius * 0.18f, radius * 0.28f, fgPaint);
            // Shoulders
            shoulderRect.set(cx - radius * 0.54f, cy + radius * 0.18f, cx + radius * 0.54f, cy + radius * 0.95f);
            canvas.drawArc(shoulderRect, 180f, 180f, true, fgPaint);

            // Outer ring (Gold if Premium, White if Focused)
            ringPaint.setStrokeWidth(isFocused() ? 4f : 2.5f);
            ringPaint.setColor(isFocused()
                    ? Color.WHITE
                    : (premiumRing ? Color.parseColor("#F5C518") : Color.parseColor("#5C7290")));
            canvas.drawCircle(cx, cy, radius, ringPaint);
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }

    // ==================== NETWORK & PARSING HELPERS ====================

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

    private int extractEpisodeNumber(MediaItem item) {
        String source = !item.episode.isEmpty() ? item.episode : item.title;
        Matcher m = NUMBER_PATTERN.matcher(source);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
        }
        return Integer.MAX_VALUE;
    }

    private int extractResolutionNumber(String title) {
        Matcher m = RESOLUTION_PATTERN.matcher(title);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
        }
        return 0;
    }

    private String stripResolutionTag(String title) {
        return RESOLUTION_PATTERN.matcher(title).replaceAll("").replaceAll("\\s{2,}", " ").trim();
    }

    private boolean isPopularChannel(String title, String categoryName) {
        String lower = title.toLowerCase();
        String[] keywords = "Sports".equalsIgnoreCase(categoryName)
                ? POPULAR_SPORT_KEYWORDS
                : ("Documentary".equalsIgnoreCase(categoryName) ? POPULAR_DOC_KEYWORDS : POPULAR_MOVIE_KEYWORDS);
        for (String kw : keywords) {
            if (lower.contains(kw)) return true;
        }
        return false;
    }

    private String extractExtInfTitle(String line) {
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            else if (c == ',' && !inQuotes) return line.substring(i + 1).trim();
        }
        int lastComma = line.lastIndexOf(',');
        return lastComma >= 0 ? line.substring(lastComma + 1).trim() : "";
    }

    private String extractAttr(String line, Pattern pattern) {
        Matcher m = pattern.matcher(line);
        return m.find() ? m.group(1).trim() : "";
    }

    private String getCol(List<String> row, int idx) {
        return idx < row.size() ? row.get(idx).trim() : "";
    }

    // ==================== DRAWABLE SELECTORS ====================

    private GradientDrawable createInputBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1C2333"));
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), Color.parseColor("#354259"));
        return bg;
    }

    private StateListDrawable createMenuPillSelector(boolean open) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.WHITE);
        focused.setCornerRadius(dp(10));
        focused.setStroke(dp(2), Color.parseColor("#3B82F6"));

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(open ? Color.WHITE : Color.parseColor("#E6ECF5"));
        normal.setCornerRadius(dp(10));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private StateListDrawable createMenuItemSelector(boolean active) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#39465E"));
        focused.setCornerRadius(dp(10));
        focused.setStroke(dp(1), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(active ? Color.parseColor("#33415C") : Color.TRANSPARENT);
        normal.setCornerRadius(dp(10));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private StateListDrawable createChipSelector(boolean active) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.WHITE);
        focused.setCornerRadius(dp(16));
        focused.setStroke(dp(2), Color.parseColor("#3B82F6"));

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(active ? Color.WHITE : Color.parseColor("#1E2636"));
        normal.setCornerRadius(dp(16));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private StateListDrawable createBlueActionSelector() {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#2563EB"));
        focused.setCornerRadius(dp(10));
        focused.setStroke(dp(2), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor("#1A73E8"));
        normal.setCornerRadius(dp(10));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private StateListDrawable createDangerSelector() {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#DC2626"));
        focused.setCornerRadius(dp(10));
        focused.setStroke(dp(2), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor("#B91C1C"));
        normal.setCornerRadius(dp(10));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private StateListDrawable createIconFocusSelector() {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#2A3447"));
        focused.setCornerRadius(dp(20));
        focused.setStroke(dp(1), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.TRANSPARENT);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private StateListDrawable createPosterCardBgSelector() {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#222B3D"));
        focused.setCornerRadius(dp(10));
        focused.setStroke(dp(2), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor("#161D29"));
        normal.setCornerRadius(dp(10));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private StateListDrawable createCardFocusDrawable() {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.TRANSPARENT);
        focused.setCornerRadius(dp(10));
        focused.setStroke(dp(3), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.TRANSPARENT);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_selected}, focused);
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
