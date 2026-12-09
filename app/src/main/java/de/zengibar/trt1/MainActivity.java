package de.zengibar.trt1;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.ui.PlayerView;

import java.util.HashMap;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {

    // TRT 1 resmi canlı yayın adresleri (ilk açılmazsa sıradakini dener)
    private static final String[] STREAMS = {
            "https://tv-trt1.medya.trt.com.tr/master.m3u8"
    };

    // Güncelleme: GitHub'daki son sürüm
    private static final String UPDATE_URL =
            "https://api.github.com/repos/zengibar/trt1/releases/latest";

    private PlayerView playerView;
    private ExoPlayer player;
    private TextView status;
    private int streamIndex = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long downloadId = -1;
    private BroadcastReceiver downloadReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setKeepScreenOn(true);
        root.addView(playerView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(22);
        status.setGravity(Gravity.CENTER);
        status.setPadding(40, 40, 40, 40);
        root.addView(status, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);
        // Telefonda ekrana dokununca yeniden bağlan
        View.OnClickListener retry = v -> { if (player == null || !player.isPlaying()) play(); };
        root.setOnClickListener(retry);
        playerView.setOnClickListener(retry);

        handler.postDelayed(this::checkUpdate, 8000);
    }

    private void play() {
        showStatus("TRT 1 açılıyor…");
        releasePlayer();

        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", "https://www.trtizle.com/");
        headers.put("Origin", "https://www.trtizle.com");
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000);

        player = new ExoPlayer.Builder(this).build();
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) status.setVisibility(View.GONE);
                else if (state == Player.STATE_BUFFERING) showStatus("Yükleniyor…");
                else if (state == Player.STATE_ENDED) handler.postDelayed(MainActivity.this::play, 1000);
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                streamIndex = (streamIndex + 1) % STREAMS.length;
                showStatus("Bağlantı kurulamadı.\nTekrar deneniyor…\n\n(" + error.getErrorCodeName() + ")");
                handler.postDelayed(MainActivity.this::play, 4000);
            }
        });
        HlsMediaSource source = new HlsMediaSource.Factory(http)
                .createMediaSource(MediaItem.fromUri(Uri.parse(STREAMS[streamIndex])));
        player.setMediaSource(source);
        player.setPlayWhenReady(true);
        player.prepare();
    }

    private void releasePlayer() {
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private void showStatus(String text) {
        status.setText(text);
        status.setVisibility(View.VISIBLE);
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // Kumandada OK / Oynat tuşu: yayını yeniden bağla
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY) {
            if (player == null || !player.isPlaying()) play();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        play();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        if (downloadReceiver != null) {
            try { unregisterReceiver(downloadReceiver); } catch (Exception ignored) { }
        }
    }

    // ---------- Otomatik güncelleme ----------

    private void checkUpdate() {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(UPDATE_URL).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                if (c.getResponseCode() != 200) return;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                }
                JSONObject json = new JSONObject(sb.toString());
                String tag = json.optString("tag_name", "").replaceAll("[^0-9]", "");
                if (tag.isEmpty()) return;
                int latest = Integer.parseInt(tag);
                int current = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
                if (latest <= current) return;
                JSONArray assets = json.optJSONArray("assets");
                if (assets == null) return;
                String apkUrl = null;
                for (int i = 0; i < assets.length(); i++) {
                    String u = assets.getJSONObject(i).optString("browser_download_url");
                    if (u.endsWith(".apk")) { apkUrl = u; break; }
                }
                if (apkUrl == null) return;
                final String url = apkUrl;
                handler.post(() -> askUpdate(url));
            } catch (Exception ignored) {
                // internet yoksa veya hata olursa sessizce geç
            }
        }).start();
    }

    private void askUpdate(String url) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("Yeni sürüm var")
                .setMessage("TRT 1 uygulamasının yeni sürümü hazır. Şimdi güncellensin mi?")
                .setPositiveButton("Güncelle", (d, w) -> downloadUpdate(url))
                .setNegativeButton("Sonra", null)
                .show();
    }

    private void downloadUpdate(String url) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "Lütfen bu uygulamaya \"bilinmeyen uygulama yükleme\" izni verin, sonra tekrar açın.", Toast.LENGTH_LONG).show();
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
        req.setTitle("TRT 1 güncelleme");
        req.setMimeType("application/vnd.android.package-archive");
        req.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, "trt1-update-" + System.currentTimeMillis() + ".apk");
        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        downloadId = dm.enqueue(req);
        Toast.makeText(this, "Güncelleme indiriliyor…", Toast.LENGTH_SHORT).show();

        downloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (id != downloadId) return;
                Uri apk = dm.getUriForDownloadedFile(id);
                if (apk == null) {
                    Toast.makeText(ctx, "İndirme başarısız.", Toast.LENGTH_LONG).show();
                    return;
                }
                Intent install = new Intent(Intent.ACTION_VIEW);
                install.setDataAndType(apk, "application/vnd.android.package-archive");
                install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(install);
            }
        };
        IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(downloadReceiver, f, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(downloadReceiver, f);
        }
    }
}
