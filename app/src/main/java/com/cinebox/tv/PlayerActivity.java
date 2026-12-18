package com.cinebox.tv;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.ui.StyledPlayerView;
import com.google.android.exoplayer2.upstream.DefaultDataSource;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;
import com.google.android.exoplayer2.util.MimeTypes;

public class PlayerActivity extends AppCompatActivity {

    private ExoPlayer player;
    private DefaultTrackSelector trackSelector;
    private StyledPlayerView playerView;
    private ProgressBar loadingBar;
    private LinearLayout topBar;
    private Button qualityBtn;

    private String videoUrl = "";
    private String videoTitle = "";
    private int selectedQualityIdx = 0;

    private static final String[] QUALITY_LABELS = {
            "Auto (Speed အလိုက်)",
            "360p (WiFi နှေးရင်)",
            "480p (ပုံမှန်)",
            "540p (HD အနိမ့်)",
            "720p (HD)"
    };

    private static final String[] QUALITY_SHORT = {
            "Auto", "360p", "480p", "540p", "720p"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        videoUrl = getIntent().getStringExtra("video_url");
        videoTitle = getIntent().getStringExtra("title");
        if (videoUrl == null) videoUrl = "";
        if (videoTitle == null) videoTitle = "Cine Box Player";

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // ExoPlayer View
        playerView = new StyledPlayerView(this);
        playerView.setBackgroundColor(Color.BLACK);
        playerView.setKeepScreenOn(true);
        playerView.setControllerShowTimeoutMs(4000);
        root.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Buffering Indicator
        loadingBar = new ProgressBar(this);
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.gravity = Gravity.CENTER;
        root.addView(loadingBar, pbLp);

        // Top Overlay Bar (Back + Title + Quality Selector)
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.parseColor("#AA000000"));
        topBar.setPadding(dp(12), dp(10), dp(12), dp(10));

        Button backBtn = new Button(this);
        backBtn.setText("←");
        backBtn.setTextColor(Color.WHITE);
        backBtn.setTextSize(18f);
        backBtn.setBackground(createChipBg("#33FFFFFF"));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(42), dp(36));
        backLp.rightMargin = dp(10);
        backBtn.setOnClickListener(v -> finish());
        topBar.addView(backBtn, backLp);

        TextView titleView = new TextView(this);
        titleView.setText(videoTitle);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(15f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.rightMargin = dp(10);
        topBar.addView(titleView, titleLp);

        qualityBtn = new Button(this);
        qualityBtn.setText("⚙ Auto");
        qualityBtn.setTextColor(Color.WHITE);
        qualityBtn.setTextSize(12f);
        qualityBtn.setAllCaps(false);
        qualityBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        qualityBtn.setBackground(createChipBg("#CC1E293B"));
        qualityBtn.setOnClickListener(v -> showQualityDialog());
        topBar.addView(qualityBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(topBar, topLp);

        playerView.setControllerVisibilityListener(
                (StyledPlayerView.ControllerVisibilityListener) visibility -> topBar.setVisibility(visibility));

        setContentView(root);
        initPlayer();
    }

    private void initPlayer() {
        if (videoUrl.trim().isEmpty()) {
            Toast.makeText(this, "ဗီဒီယိုလင့်ခ် မရှိပါ", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        trackSelector = new DefaultTrackSelector(this);

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000)
                .setUserAgent("Mozilla/5.0 (Android TV; CineBox)");

        DefaultDataSource.Factory dataSourceFactory = new DefaultDataSource.Factory(this, httpFactory);
        DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(dataSourceFactory);

        player = new ExoPlayer.Builder(this)
                .setTrackSelector(trackSelector)
                .setMediaSourceFactory(mediaSourceFactory)
                .build();

        playerView.setPlayer(player);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    loadingBar.setVisibility(View.VISIBLE);
                } else {
                    loadingBar.setVisibility(View.GONE);
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                loadingBar.setVisibility(View.GONE);
                Toast.makeText(PlayerActivity.this,
                        "ဖွင့်မရပါ (VLC သို့မဟုတ် အခြား Server စမ်းကြည့်ပါ)",
                        Toast.LENGTH_LONG).show();
            }
        });

        MediaItem.Builder mediaBuilder = new MediaItem.Builder().setUri(videoUrl.trim());
        if (videoUrl.toLowerCase().contains(".m3u8")) {
            mediaBuilder.setMimeType(MimeTypes.APPLICATION_M3U8);
        }

        player.setMediaItem(mediaBuilder.build());
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private void showQualityDialog() {
        new AlertDialog.Builder(this)
                .setTitle("ရုပ်ထွက် ချိန်ညှိရန် (HLS / Live TV)")
                .setSingleChoiceItems(QUALITY_LABELS, selectedQualityIdx, (dialog, which) -> {
                    selectedQualityIdx = which;
                    applyQualityPreset(which);
                    dialog.dismiss();
                })
                .setNegativeButton("ပိတ်မည်", null)
                .show();
    }

    private void applyQualityPreset(int idx) {
        if (trackSelector == null) return;
        DefaultTrackSelector.Parameters.Builder builder = trackSelector.buildUponParameters();

        switch (idx) {
            case 1: // 360p
                builder.setMaxVideoSize(640, 360).setMaxVideoBitrate(850_000);
                break;
            case 2: // 480p
                builder.setMaxVideoSize(854, 480).setMaxVideoBitrate(1_400_000);
                break;
            case 3: // 540p
                builder.setMaxVideoSize(960, 540).setMaxVideoBitrate(2_000_000);
                break;
            case 4: // 720p
                builder.setMaxVideoSize(1280, 720).setMaxVideoBitrate(3_500_000);
                break;
            default: // Auto (Adaptive Bitrate based on Internet speed)
                builder.clearVideoSizeConstraints().setMaxVideoBitrate(Integer.MAX_VALUE);
                break;
        }
        trackSelector.setParameters(builder.build());
        qualityBtn.setText("⚙ " + QUALITY_SHORT[idx]);
        Toast.makeText(this, "ရုပ်ထွက်: " + QUALITY_LABELS[idx], Toast.LENGTH_SHORT).show();
    }

    private GradientDrawable createChipBg(String hexColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(hexColor));
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), Color.parseColor("#55FFFFFF"));
        return bg;
    }

    private void hideSystemUi() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (player != null) {
            player.pause();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) {
            player.release();
            player = null;
        }
    }
}
