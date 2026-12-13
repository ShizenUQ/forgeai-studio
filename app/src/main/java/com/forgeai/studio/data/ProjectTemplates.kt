package com.forgeai.studio.data

object ProjectTemplates {

    fun generateFiles(
        template: ProjectTemplate,
        appName: String,
        packageId: String
    ): Map<String, String> {
        val pkgPath = packageId.replace('.', '/')
        return when (template) {
            ProjectTemplate.MATERIAL_APP -> materialAppFiles(appName, packageId, pkgPath)
            ProjectTemplate.CANVAS_2D_GAME -> canvas2dGameFiles(appName, packageId, pkgPath)
            ProjectTemplate.WEBGL_HTML5_SHELL -> webGlShellFiles(appName, packageId, pkgPath)
        }
    }

    private fun materialAppFiles(
        appName: String,
        packageId: String,
        pkgPath: String
    ): Map<String, String> = linkedMapOf(
        "app/src/main/AndroidManifest.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="$packageId">

                <application
                    android:allowBackup="true"
                    android:label="@string/app_name"
                    android:theme="@android:style/Theme.Material.NoActionBar">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
        """.trimIndent(),

        "app/src/main/res/values/strings.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">$appName</string>
                <string name="welcome_subtitle">Built natively on-device with ForgeAI Studio</string>
            </resources>
        """.trimIndent(),

        "app/src/main/res/values/colors.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <color name="surface_bg">#0D1117</color>
                <color name="surface_card">#161B22</color>
                <color name="accent_primary">#3B82F6</color>
                <color name="accent_emerald">#10B981</color>
                <color name="text_primary">#F0F6FC</color>
                <color name="text_muted">#8B949E</color>
            </resources>
        """.trimIndent(),

        "app/src/main/res/layout/activity_main.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
                android:id="@+id/rootContainer"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:orientation="vertical"
                android:padding="24dp"
                android:gravity="center_vertical"
                android:background="@color/surface_bg">

                <TextView
                    android:id="@+id/tvTitle"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:text="@string/app_name"
                    android:textColor="@color/text_primary"
                    android:textSize="28sp"
                    android:textStyle="bold" />

                <TextView
                    android:id="@+id/tvSubtitle"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="8dp"
                    android:text="@string/welcome_subtitle"
                    android:textColor="@color/text_muted"
                    android:textSize="15sp" />

                <TextView
                    android:id="@+id/tvCounter"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="28dp"
                    android:padding="20dp"
                    android:background="@color/surface_card"
                    android:text="Counter: 0"
                    android:textColor="@color/accent_emerald"
                    android:textSize="22sp"
                    android:textStyle="bold" />

                <Button
                    android:id="@+id/btnIncrement"
                    android:layout_width="match_parent"
                    android:layout_height="52dp"
                    android:layout_marginTop="16dp"
                    android:backgroundTint="@color/accent_primary"
                    android:text="Tap to Increment"
                    android:textColor="@color/text_primary" />

                <Button
                    android:id="@+id/btnReset"
                    android:layout_width="match_parent"
                    android:layout_height="48dp"
                    android:layout_marginTop="10dp"
                    android:backgroundTint="@color/surface_card"
                    android:text="Reset Counter"
                    android:textColor="@color/text_muted" />
            </LinearLayout>
        """.trimIndent(),

        "app/src/main/java/$pkgPath/MainActivity.java" to """
            package $packageId;

            import android.app.Activity;
            import android.content.SharedPreferences;
            import android.os.Bundle;
            import android.view.View;
            import android.widget.Button;
            import android.widget.TextView;

            public class MainActivity extends Activity {

                private static final String PREFS_NAME = "forge_app_prefs";
                private static final String KEY_COUNT = "tap_count";
                private int count = 0;
                private TextView tvCounter;
                private SharedPreferences prefs;

                @Override
                protected void onCreate(Bundle savedInstanceState) {
                    super.onCreate(savedInstanceState);
                    setContentView(R.layout.activity_main);

                    prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                    count = prefs.getInt(KEY_COUNT, 0);

                    tvCounter = findViewById(R.id.tvCounter);
                    Button btnIncrement = findViewById(R.id.btnIncrement);
                    Button btnReset = findViewById(R.id.btnReset);

                    renderCount();

                    btnIncrement.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            count++;
                            prefs.edit().putInt(KEY_COUNT, count).apply();
                            renderCount();
                        }
                    });

                    btnReset.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            count = 0;
                            prefs.edit().putInt(KEY_COUNT, 0).apply();
                            renderCount();
                        }
                    });
                }

                private void renderCount() {
                    tvCounter.setText("Counter: " + count);
                }
            }
        """.trimIndent()
    )

    private fun canvas2dGameFiles(
        appName: String,
        packageId: String,
        pkgPath: String
    ): Map<String, String> = linkedMapOf(
        "app/src/main/AndroidManifest.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="$packageId">

                <application
                    android:allowBackup="true"
                    android:label="@string/app_name"
                    android:theme="@android:style/Theme.Material.NoActionBar.Fullscreen">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true"
                        android:screenOrientation="portrait">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
        """.trimIndent(),

        "app/src/main/res/values/strings.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">$appName</string>
            </resources>
        """.trimIndent(),

        "app/src/main/res/values/colors.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <color name="arena_bg">#090D16</color>
                <color name="orb_player">#38BDF8</color>
                <color name="orb_target">#10B981</color>
                <color name="hud_text">#F8FAFC</color>
            </resources>
        """.trimIndent(),

        "app/src/main/res/layout/activity_main.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
                android:id="@+id/gameRoot"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:background="@color/arena_bg">

                <$packageId.GameSurfaceView
                    android:id="@+id/gameSurface"
                    android:layout_width="match_parent"
                    android:layout_height="match_parent" />
            </FrameLayout>
        """.trimIndent(),

        "app/src/main/java/$pkgPath/MainActivity.java" to """
            package $packageId;

            import android.app.Activity;
            import android.os.Bundle;

            public class MainActivity extends Activity {

                private GameSurfaceView gameSurface;

                @Override
                protected void onCreate(Bundle savedInstanceState) {
                    super.onCreate(savedInstanceState);
                    setContentView(R.layout.activity_main);
                    gameSurface = findViewById(R.id.gameSurface);
                }

                @Override
                protected void onResume() {
                    super.onResume();
                    if (gameSurface != null) {
                        gameSurface.resumeGame();
                    }
                }

                @Override
                protected void onPause() {
                    if (gameSurface != null) {
                        gameSurface.pauseGame();
                    }
                    super.onPause();
                }
            }
        """.trimIndent(),

        "app/src/main/java/$pkgPath/GameSurfaceView.java" to """
            package $packageId;

            import android.content.Context;
            import android.graphics.Canvas;
            import android.graphics.Color;
            import android.graphics.Paint;
            import android.media.AudioAttributes;
            import android.media.SoundPool;
            import android.media.ToneGenerator;
            import android.media.AudioManager;
            import android.util.AttributeSet;
            import android.view.MotionEvent;
            import android.view.SurfaceHolder;
            import android.view.SurfaceView;
            import java.util.Random;

            public class GameSurfaceView extends SurfaceView implements Runnable, SurfaceHolder.Callback {

                private Thread loopThread;
                private volatile boolean running = false;
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final Random random = new Random();
                private SoundPool soundPool;
                private ToneGenerator toneGen;

                private float playerX = 300f;
                private float playerY = 600f;
                private float targetX = 500f;
                private float targetY = 300f;
                private float vx = 0f;
                private float vy = 0f;
                private int score = 0;
                private int widthPx = 1080;
                private int heightPx = 1920;

                public GameSurfaceView(Context context) {
                    super(context);
                    initAudio();
                }

                public GameSurfaceView(Context context, AttributeSet attrs) {
                    super(context, attrs);
                    initAudio();
                }

                private void initAudio() {
                    getHolder().addCallback(this);
                    AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                    soundPool = new SoundPool.Builder()
                        .setMaxStreams(4)
                        .setAudioAttributes(attrs)
                        .build();
                    try {
                        toneGen = new ToneGenerator(AudioManager.STREAM_MUSIC, 45);
                    } catch (Throwable ignored) {
                    }
                }

                @Override
                public void surfaceCreated(SurfaceHolder holder) {
                    widthPx = Math.max(1, getWidth());
                    heightPx = Math.max(1, getHeight());
                    playerX = widthPx * 0.5f;
                    playerY = heightPx * 0.65f;
                    spawnTarget();
                    resumeGame();
                }

                @Override
                public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                    widthPx = Math.max(1, width);
                    heightPx = Math.max(1, height);
                }

                @Override
                public void surfaceDestroyed(SurfaceHolder holder) {
                    pauseGame();
                    if (soundPool != null) {
                        soundPool.release();
                    }
                    if (toneGen != null) {
                        toneGen.release();
                    }
                }

                public void resumeGame() {
                    if (running) return;
                    running = true;
                    loopThread = new Thread(this, "GameLoop60FPS");
                    loopThread.start();
                }

                public void pauseGame() {
                    running = false;
                    if (loopThread != null) {
                        try {
                            loopThread.join(400);
                        } catch (InterruptedException ignored) {
                        }
                        loopThread = null;
                    }
                }

                @Override
                public void run() {
                    final long frameNs = 16_666_666L;
                    long prevNs = System.nanoTime();
                    while (running) {
                        long nowNs = System.nanoTime();
                        float dt = Math.min(0.05f, (nowNs - prevNs) / 1_000_000_000f);
                        prevNs = nowNs;

                        updatePhysics(dt);
                        renderFrame();

                        long elapsed = System.nanoTime() - nowNs;
                        long sleepMs = (frameNs - elapsed) / 1_000_000L;
                        if (sleepMs > 1) {
                            try {
                                Thread.sleep(sleepMs);
                            } catch (InterruptedException ignored) {
                            }
                        }
                    }
                }

                private void updatePhysics(float dt) {
                    playerX += vx * dt;
                    playerY += vy * dt;
                    vx *= 0.94f;
                    vy *= 0.94f;

                    float r = 36f;
                    if (playerX < r) { playerX = r; vx = Math.abs(vx) * 0.8f; }
                    if (playerX > widthPx - r) { playerX = widthPx - r; vx = -Math.abs(vx) * 0.8f; }
                    if (playerY < r) { playerY = r; vy = Math.abs(vy) * 0.8f; }
                    if (playerY > heightPx - r) { playerY = heightPx - r; vy = -Math.abs(vy) * 0.8f; }

                    float dx = playerX - targetX;
                    float dy = playerY - targetY;
                    if (dx * dx + dy * dy < 64f * 64f) {
                        score += 10;
                        spawnTarget();
                        if (toneGen != null) {
                            toneGen.startTone(ToneGenerator.TONE_PROP_ACK, 60);
                        }
                    }
                }

                private void spawnTarget() {
                    float pad = 80f;
                    targetX = pad + random.nextFloat() * Math.max(1f, widthPx - pad * 2);
                    targetY = pad + 100f + random.nextFloat() * Math.max(1f, heightPx - pad * 2 - 100f);
                }

                private void renderFrame() {
                    SurfaceHolder holder = getHolder();
                    if (!holder.getSurface().isValid()) return;
                    Canvas canvas = holder.lockCanvas();
                    if (canvas == null) return;
                    try {
                        canvas.drawColor(Color.parseColor("#090D16"));

                        paint.setColor(Color.parseColor("#10B981"));
                        canvas.drawCircle(targetX, targetY, 26f, paint);

                        paint.setColor(Color.parseColor("#38BDF8"));
                        canvas.drawCircle(playerX, playerY, 36f, paint);

                        paint.setColor(Color.parseColor("#F8FAFC"));
                        paint.setTextSize(46f);
                        canvas.drawText("Score: " + score, 42f, 84f, paint);

                        paint.setColor(Color.parseColor("#94A3B8"));
                        paint.setTextSize(28f);
                        canvas.drawText("Drag or tap anywhere to steer", 42f, 128f, paint);
                    } finally {
                        holder.unlockCanvasAndPost(canvas);
                    }
                }

                @Override
                public boolean onTouchEvent(MotionEvent event) {
                    if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
                        float dx = event.getX() - playerX;
                        float dy = event.getY() - playerY;
                        vx = dx * 4.5f;
                        vy = dy * 4.5f;
                        return true;
                    }
                    return super.onTouchEvent(event);
                }
            }
        """.trimIndent()
    )

    private fun webGlShellFiles(
        appName: String,
        packageId: String,
        pkgPath: String
    ): Map<String, String> = linkedMapOf(
        "app/src/main/AndroidManifest.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="$packageId">

                <uses-permission android:name="android.permission.INTERNET" />

                <application
                    android:allowBackup="true"
                    android:label="@string/app_name"
                    android:theme="@android:style/Theme.Material.NoActionBar.Fullscreen">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true"
                        android:screenOrientation="portrait">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
        """.trimIndent(),

        "app/src/main/res/values/strings.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">$appName</string>
            </resources>
        """.trimIndent(),

        "app/src/main/res/values/colors.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <color name="shell_bg">#0B1020</color>
            </resources>
        """.trimIndent(),

        "app/src/main/res/layout/activity_main.xml" to """
            <?xml version="1.0" encoding="utf-8"?>
            <FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
                android:id="@+id/webShellRoot"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:background="@color/shell_bg">

                <WebView
                    android:id="@+id/gameWebView"
                    android:layout_width="match_parent"
                    android:layout_height="match_parent" />
            </FrameLayout>
        """.trimIndent(),

        "app/src/main/java/$pkgPath/MainActivity.java" to """
            package $packageId;

            import android.app.Activity;
            import android.content.SharedPreferences;
            import android.os.Bundle;
            import android.webkit.JavascriptInterface;
            import android.webkit.WebResourceRequest;
            import android.webkit.WebResourceResponse;
            import android.webkit.WebSettings;
            import android.webkit.WebView;
            import android.webkit.WebViewClient;
            import java.io.IOException;
            import java.io.InputStream;

            public class MainActivity extends Activity {

                private WebView webView;
                private SharedPreferences prefs;

                @Override
                protected void onCreate(Bundle savedInstanceState) {
                    super.onCreate(savedInstanceState);
                    setContentView(R.layout.activity_main);
                    prefs = getSharedPreferences("webgl_shell_prefs", MODE_PRIVATE);

                    webView = findViewById(R.id.gameWebView);
                    WebSettings settings = webView.getSettings();
                    settings.setJavaScriptEnabled(true);
                    settings.setDomStorageEnabled(true);
                    settings.setAllowFileAccess(false);

                    webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
                    webView.setWebViewClient(new WebViewClient() {
                        @Override
                        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                            String url = request.getUrl().toString();
                            String prefix = "https://appassets.androidplatform.net/assets/";
                            if (url.startsWith(prefix)) {
                                String assetPath = url.substring(prefix.length());
                                return openAssetResponse(assetPath);
                            }
                            return super.shouldInterceptRequest(view, request);
                        }
                    });
                    webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html");
                }

                private WebResourceResponse openAssetResponse(String assetPath) {
                    try {
                        InputStream stream = getAssets().open(assetPath);
                        String mime = "application/octet-stream";
                        if (assetPath.endsWith(".html")) mime = "text/html";
                        else if (assetPath.endsWith(".js")) mime = "application/javascript";
                        else if (assetPath.endsWith(".css")) mime = "text/css";
                        else if (assetPath.endsWith(".json")) mime = "application/json";
                        return new WebResourceResponse(mime, "UTF-8", stream);
                    } catch (IOException e) {
                        return null;
                    }
                }

                public class AndroidBridge {
                    @JavascriptInterface
                    public void saveHighScore(int score) {
                        int best = prefs.getInt("best_score", 0);
                        if (score > best) {
                            prefs.edit().putInt("best_score", score).apply();
                        }
                    }

                    @JavascriptInterface
                    public int getHighScore() {
                        return prefs.getInt("best_score", 0);
                    }
                }
            }
        """.trimIndent(),

        "app/src/main/assets/www/index.html" to """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no" />
              <title>$appName</title>
              <link rel="stylesheet" href="style.css" />
            </head>
            <body>
              <div id="hud">
                <span id="scoreLabel">Score: 0</span>
                <span id="bestLabel">Best: 0</span>
              </div>
              <canvas id="gameCanvas"></canvas>
              <script src="game.js"></script>
            </body>
            </html>
        """.trimIndent(),

        "app/src/main/assets/www/style.css" to """
            * { box-sizing: border-box; margin: 0; padding: 0; }
            html, body { width: 100%; height: 100%; overflow: hidden; background: #0B1020; font-family: sans-serif; color: #F8FAFC; }
            #hud { position: fixed; top: 16px; left: 16px; right: 16px; display: flex; justify-content: space-between; font-weight: 700; font-size: 18px; pointer-events: none; z-index: 2; }
            canvas { display: block; width: 100%; height: 100%; touch-action: none; }
        """.trimIndent(),

        "app/src/main/assets/www/game.js" to """
            const canvas = document.getElementById('gameCanvas');
            const ctx = canvas.getContext('2d');
            const scoreLabel = document.getElementById('scoreLabel');
            const bestLabel = document.getElementById('bestLabel');

            let score = 0;
            let best = (window.AndroidBridge && window.AndroidBridge.getHighScore) ? window.AndroidBridge.getHighScore() : 0;
            bestLabel.textContent = 'Best: ' + best;

            function resize() {
              canvas.width = window.innerWidth * devicePixelRatio;
              canvas.height = window.innerHeight * devicePixelRatio;
              ctx.setTransform(devicePixelRatio, 0, 0, devicePixelRatio, 0, 0);
            }
            window.addEventListener('resize', resize);
            resize();

            const player = { x: window.innerWidth / 2, y: window.innerHeight * 0.72, r: 22 };
            const gem = { x: window.innerWidth / 2, y: window.innerHeight * 0.3, r: 16 };

            function placeGem() {
              gem.x = 40 + Math.random() * (window.innerWidth - 80);
              gem.y = 80 + Math.random() * (window.innerHeight - 160);
            }

            canvas.addEventListener('pointermove', (e) => {
              player.x = e.clientX;
              player.y = e.clientY;
            });
            canvas.addEventListener('pointerdown', (e) => {
              player.x = e.clientX;
              player.y = e.clientY;
            });

            function tick() {
              ctx.fillStyle = '#0B1020';
              ctx.fillRect(0, 0, window.innerWidth, window.innerHeight);

              const dx = player.x - gem.x;
              const dy = player.y - gem.y;
              if (Math.hypot(dx, dy) < player.r + gem.r) {
                score += 10;
                scoreLabel.textContent = 'Score: ' + score;
                if (score > best) {
                  best = score;
                  bestLabel.textContent = 'Best: ' + best;
                  if (window.AndroidBridge && window.AndroidBridge.saveHighScore) {
                    window.AndroidBridge.saveHighScore(best);
                  }
                }
                placeGem();
              }

              ctx.fillStyle = '#10B981';
              ctx.beginPath();
              ctx.arc(gem.x, gem.y, gem.r, 0, Math.PI * 2);
              ctx.fill();

              ctx.fillStyle = '#38BDF8';
              ctx.beginPath();
              ctx.arc(player.x, player.y, player.r, 0, Math.PI * 2);
              ctx.fill();

              requestAnimationFrame(tick);
            }
            requestAnimationFrame(tick);
        """.trimIndent()
    )
}
