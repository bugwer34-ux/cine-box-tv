package com.cinebox.tv;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.ui.PlayerView;
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;
import com.google.android.exoplayer2.util.MimeTypes;

public class PlayerActivity extends AppCompatActivity {

    private FrameLayout playerContainer;
    private SimpleExoPlayer exoPlayer;
    private DefaultTrackSelector trackSelector;
    private PlayerView exoPlayerView;
    private VideoView nativeVideoView;

    private ProgressBar loadingBar;
    private LinearLayout topBar;
    private Button qualityBtn;

    private String videoUrl = "";
    private String videoTitle = "";
    private int selectedQualityIdx = 0;
    private boolean usingFallbackVideoView = false;

    private static final String[] QUALITY_LABELS = {
            "Auto (Speed အလိုက်)",
            "360p (WiFi နှေးရင်)",
            "480p (ပုံမှန်)",
            "540p (HD အနိမ့်)",
            "720p (HD)",
            "Safe Player (Box အဟောင်းအတွက် VideoView)"
    };

    private static final String[] QUALITY_SHORT = {
            "Auto", "360p", "480p", "540p", "720p", "Safe"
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

        // Container that holds either ExoPlayer or Fallback VideoView
        playerContainer = new FrameLayout(this);
        playerContainer.setBackgroundColor(Color.BLACK);
        root.addView(playerContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Buffering Indicator
        loadingBar = new ProgressBar(this);
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.gravity = Gravity.CENTER;
        root.addView(loadingBar, pbLp);

        // Top Overlay Bar (Back + Title + Quality / Safe Switch)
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

        setContentView(root);

        if (videoUrl.trim().isEmpty()) {
            Toast.makeText(this, "ဗီဒီယိုလင့်ခ် မရှိပါ", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        initSafeExoPlayer();
    }

    private void initSafeExoPlayer() {
        releaseAllPlayers();
        usingFallbackVideoView = false;
        loadingBar.setVisibility(View.VISIBLE);

        try {
            // Enable software decoder fallback for old TV Box chipsets
            DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this)
                    .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
                    .setEnableDecoderFallback(true);

            // Low-RAM buffer limits to prevent OOM crashes on 1GB/2GB boxes
            DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                    .setBufferDurationsMs(8000, 18000, 1500, 3000)
                    .setTargetBufferBytes(8 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build();

            trackSelector = new DefaultTrackSelector(this);

            DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(15000)
                    .setReadTimeoutMs(15000)
                    .setUserAgent("Mozilla/5.0 (Android TV; CineBox)");

            DefaultDataSourceFactory dataSourceFactory = new DefaultDataSourceFactory(this, httpFactory);
            DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(dataSourceFactory);

            exoPlayer = new SimpleExoPlayer.Builder(this, renderersFactory)
                    .setTrackSelector(trackSelector)
                    .setLoadControl(loadControl)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .build();

            exoPlayerView = new PlayerView(this);
            exoPlayerView.setBackgroundColor(Color.BLACK);
            exoPlayerView.setKeepScreenOn(true);
            exoPlayerView.setControllerShowTimeoutMs(4000);
            exoPlayerView.setControllerVisibilityListener(visibility -> topBar.setVisibility(visibility));
            exoPlayerView.setPlayer(exoPlayer);

            playerContainer.removeAllViews();
            playerContainer.addView(exoPlayerView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            exoPlayer.addListener(new Player.Listener() {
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
                    if (!usingFallbackVideoView) {
                        switchToFallbackVideoView("Safe Player သို့ အလိုအလျောက် ပြောင်းဖွင့်နေသည်...");
                    }
                }
            });

            MediaItem.Builder mediaBuilder = new MediaItem.Builder().setUri(videoUrl.trim());
            if (videoUrl.toLowerCase().contains(".m3u8")) {
                mediaBuilder.setMimeType(MimeTypes.APPLICATION_M3U8);
            }

            applyQualityPreset(selectedQualityIdx, false);
            exoPlayer.setMediaItem(mediaBuilder.build());
            exoPlayer.prepare();
            exoPlayer.setPlayWhenReady(true);
        } catch (Throwable t) {
            // Catch ANY crash (OutOfMemoryError, NoClassDefFoundError, Codec error) on old boxes
            switchToFallbackVideoView("Box အဟောင်းအတွက် Safe Player ဖြင့် ဖွင့်နေသည်...");
        }
    }

    private void switchToFallbackVideoView(String notice) {
        releaseAllPlayers();
        usingFallbackVideoView = true;
        selectedQualityIdx = 5;
        qualityBtn.setText("⚙ Safe");
        loadingBar.setVisibility(View.VISIBLE);
        topBar.setVisibility(View.VISIBLE);

        if (notice != null && !notice.isEmpty()) {
            Toast.makeText(this, notice, Toast.LENGTH_SHORT).show();
        }

        try {
            nativeVideoView = new VideoView(this);
            FrameLayout.LayoutParams vvLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            vvLp.gravity = Gravity.CENTER;

            playerContainer.removeAllViews();
            playerContainer.addView(nativeVideoView, vvLp);

            MediaController controller = new MediaController(this);
            controller.setAnchorView(nativeVideoView);
            nativeVideoView.setMediaController(controller);

            nativeVideoView.setOnPreparedListener(mp -> {
                loadingBar.setVisibility(View.GONE);
                nativeVideoView.start();
            });

            nativeVideoView.setOnErrorListener((mp, what, extra) -> {
                loadingBar.setVisibility(View.GONE);
                Toast.makeText(PlayerActivity.this,
                        "ဖွင့်မရပါ (VLC Player သို့မဟုတ် အခြား Server စမ်းကြည့်ပါ)",
                        Toast.LENGTH_LONG).show();
                return true;
            });

            playerContainer.setOnClickListener(v -> {
                topBar.setVisibility(topBar.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            });

            nativeVideoView.setVideoURI(Uri.parse(videoUrl.trim()));
            nativeVideoView.requestFocus();
        } catch (Throwable e) {
            loadingBar.setVisibility(View.GONE);
            Toast.makeText(this, "Player ဖွင့်မရပါ: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showQualityDialog() {
        new AlertDialog.Builder(this)
                .setTitle("ရုပ်ထွက် နှင့် Player ရွေးချယ်ရန်")
                .setSingleChoiceItems(QUALITY_LABELS, selectedQualityIdx, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == 5) {
                        if (!usingFallbackVideoView) {
                            switchToFallbackVideoView("Safe Player (VideoView) ပြောင်းပြီးပါပြီ");
                        }
                    } else {
                        selectedQualityIdx = which;
                        if (usingFallbackVideoView) {
                            initSafeExoPlayer();
                        } else {
                            applyQualityPreset(which, true);
                        }
                    }
                })
                .setNegativeButton("ပိတ်မည်", null)
                .show();
    }

    private void applyQualityPreset(int idx, boolean showToast) {
        if (trackSelector == null || idx < 0 || idx > 4) return;
        DefaultTrackSelector.ParametersBuilder builder = trackSelector.buildUponParameters();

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
            default: // Auto
                builder.clearVideoSizeConstraints().setMaxVideoBitrate(Integer.MAX_VALUE);
                break;
        }
        trackSelector.setParameters(builder.build());
        qualityBtn.setText("⚙ " + QUALITY_SHORT[idx]);
        if (showToast) {
            Toast.makeText(this, "ရုပ်ထွက်: " + QUALITY_LABELS[idx], Toast.LENGTH_SHORT).show();
        }
    }

    private void releaseAllPlayers() {
        try {
            if (exoPlayer != null) {
                exoPlayer.release();
                exoPlayer = null;
            }
        } catch (Throwable ignored) {
        }
        exoPlayerView = null;
        trackSelector = null;

        try {
            if (nativeVideoView != null) {
                nativeVideoView.stopPlayback();
                nativeVideoView = null;
            }
        } catch (Throwable ignored) {
        }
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
        try {
            if (exoPlayer != null) exoPlayer.pause();
            if (nativeVideoView != null && nativeVideoView.isPlaying()) nativeVideoView.pause();
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        releaseAllPlayers();
    }
}
