package com.yangda.cardrecorder;

import static android.content.ContentValues.TAG;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.ImageView;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.List;

public class FloatingWindowService extends Service {
    private WindowManager windowManager;
    private ViewGroup floatView;
    private int LAYOUT_TYPE;
    private WindowManager.LayoutParams floatWindowLayoutParam;
    private CardTemplateRecognizer recognizer;
    private final int[] seats = {ScreenRegionMapper.SELF_PLAYED, ScreenRegionMapper.LEFT_PLAYER,
            ScreenRegionMapper.TOP_PLAYER, ScreenRegionMapper.RIGHT_PLAYER};
    private final String[] labels = {"自己：", "下家：", "对家：", "上家："};
    private final int[] fields = {R.id.player1, R.id.player2, R.id.player3, R.id.player4};
    private final TrumpSuit.State bid = new TrumpSuit.State();
    private TrumpSuit lastRenderedSuit;
    private final DealDetector deals = new DealDetector();
    private final PlayTracker tracker = new PlayTracker();
    private volatile boolean destroyed;
    private boolean running;
    // Only accessed on the recognition handler. Shared app bounds can differ from the display.
    private int captureWidth, captureHeight, frameNumber;
    private boolean contentVisible = true;
    private String[] lastRendered;
    private volatile boolean started;
    private volatile boolean previewEnabled;
    private final int[] thumbnail = new int[228*96];
    private final String[] previewLabels = {"自己", "左侧", "对家", "右侧"};
    private MediaProjection.Callback projectionCallback;
    private TextView hiddenToggle;
    private WindowManager.LayoutParams hiddenToggleParams;
    private boolean overlayVisible;

    // Activity and service share the process main thread. Never store or reuse a consent Intent.
    private static java.lang.ref.WeakReference<FloatingWindowService> session =
            new java.lang.ref.WeakReference<>(null);

    static boolean hasSession() {
        FloatingWindowService current = session.get();
        return current != null && !current.destroyed && current.mMediaProjection != null;
    }

    static boolean restoreSession() {
        FloatingWindowService current = session.get();
        if (current == null || current.destroyed || current.mMediaProjection == null) return false;
        current.showOverlay();
        return true;
    }
    private boolean onScoreSheet;
    private int emptyFrameCount = 0;
    private int time;
    private HandlerThread screenshotThread;
    private Handler handler;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Override
    public void onCreate() {
        super.onCreate();
        screenshotThread = new HandlerThread("CardRecorder-Recognition");
        screenshotThread.start();
        handler = new Handler(screenshotThread.getLooper());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(metrics);
        mScreenDensity = metrics.densityDpi;
        mScreenWidth = metrics.widthPixels;
        mScreenHeight = metrics.heightPixels;
        LayoutInflater inflater = (LayoutInflater) getBaseContext().getSystemService(LAYOUT_INFLATER_SERVICE);
        floatView = (ViewGroup) inflater.inflate(R.layout.floating_layout, null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            LAYOUT_TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        } else {
            LAYOUT_TYPE = WindowManager.LayoutParams.TYPE_TOAST;
        }
        int overlayHeight = (int) (48 * getResources().getDisplayMetrics().density);
        floatWindowLayoutParam = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, overlayHeight, LAYOUT_TYPE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        floatWindowLayoutParam.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        floatWindowLayoutParam.x = 0;
        floatWindowLayoutParam.y = 0;
        SharedPreferences sharedPreferences = getSharedPreferences("MySettings", Context.MODE_PRIVATE);
        time = Math.max(150, sharedPreferences.getInt("time", 180));
        createHiddenToggle();
        //触摸移动悬浮框
        floatView.setOnTouchListener(new View.OnTouchListener() {
            final WindowManager.LayoutParams floatWindowLayoutUpdateParam = floatWindowLayoutParam;
            double x,y,px,py;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        x = floatWindowLayoutUpdateParam.x;
                        y = floatWindowLayoutUpdateParam.y;
                        px = event.getRawX();
                        py = event.getRawY();
                        break;
                    case MotionEvent.ACTION_MOVE:
                        floatWindowLayoutUpdateParam.x = (int) ((x + event.getRawX()) - px);
                        floatWindowLayoutUpdateParam.y = (int) ((y + event.getRawY()) - py);
                        windowManager.updateViewLayout(floatView, floatWindowLayoutUpdateParam);
                        break;
                }
                return false;
            }
        });

        Button toggleButton = floatView.findViewById(R.id.toggleButton);
        toggleButton.setOnClickListener(v -> hideOverlay());
        floatView.findViewById(R.id.previewButton).setOnClickListener(v -> {
            if (previewEnabled) {
                setPreview(false);
            } else {
                handler.post(() -> {
                    if (!running) {
                        mainHandler.post(() -> {
                            if (!destroyed) android.widget.Toast.makeText(this,
                                    "请先开始或继续识别", android.widget.Toast.LENGTH_SHORT).show();
                        });
                    } else {
                        mainHandler.post(() -> {
                            if (!destroyed && overlayVisible) setPreview(true);
                        });
                    }
                });
            }
        });
        floatView.findViewById(R.id.menuButton).setOnClickListener(v ->
                setControls(floatView.findViewById(R.id.controls).getVisibility() != View.VISIBLE));
        floatView.findViewById(R.id.runButton).setOnClickListener(v -> handler.post(() -> {
            if (!running) {
                begin();
                return;
            }
            running = false;
            handler.removeCallbacks(scan);
            clearPending();
            render();
            status("暂停", "继续");
        }));
    }

    private void createHiddenToggle() {
        hiddenToggle = new TextView(this);
        hiddenToggle.setText("显");
        hiddenToggle.setTextColor(0xFFFFFFFF);
        hiddenToggle.setTextSize(12);
        hiddenToggle.setGravity(Gravity.CENTER);
        hiddenToggle.setBackgroundColor(0xE6337DCE);
        hiddenToggle.setClickable(true);
        int size = (int) (64 * getResources().getDisplayMetrics().density);
        hiddenToggleParams = new WindowManager.LayoutParams(
                size, size, LAYOUT_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        hiddenToggleParams.gravity = Gravity.LEFT | Gravity.BOTTOM;
        hiddenToggleParams.x = 0;
        hiddenToggleParams.y = 0;
        hiddenToggle.setOnClickListener(v -> showOverlay());
    }

    private void hideOverlay() {
        if (!overlayVisible || floatView == null) return;
        try {
            setPreview(false);
            windowManager.removeView(floatView);
            overlayVisible = false;
            if (hiddenToggle != null && hiddenToggle.getParent() == null) {
                windowManager.addView(hiddenToggle, hiddenToggleParams);
            }
        } catch (Exception e) {
            Log.e(TAG, "隐藏悬浮窗失败", e);
        }
    }

    private void showOverlay() {
        if (overlayVisible || floatView == null) return;
        try {
            if (hiddenToggle != null && hiddenToggle.getParent() != null) {
                windowManager.removeView(hiddenToggle);
            }
            windowManager.addView(floatView, floatWindowLayoutParam);
            overlayVisible = true;
        } catch (Exception e) {
            Log.e(TAG, "显示悬浮窗失败", e);
            android.widget.Toast.makeText(this,"系统拒绝显示悬浮窗，请检查本应用的悬浮窗权限",android.widget.Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    MediaProjectionManager mediaProjectionManager;
    MediaProjection mMediaProjection;

    /**
     * 由于创建MediaProjection必须要code和Data数据而这数据只能在activity里获取，所以使用Intent传递来自Activity的数据
     * @param intent
     * @param flags
     * @param startId
     * @return
     */
    @Override
    public int onStartCommand(final Intent intent, int flags, int startId) {
        createNotificationChannel();
        if (!android.provider.Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (mMediaProjection != null) {
            showOverlay();
            return START_NOT_STICKY;
        }
        if (intent == null) {
            Log.e(TAG, "启动服务时没有收到授权 Intent");
            stopSelf();
            return START_NOT_STICKY;
        }
        int mResultCode = intent.getIntExtra("code", 0);
        Intent mResultData = intent.getParcelableExtra("data");
        mediaProjectionManager = (MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mResultCode != android.app.Activity.RESULT_OK || mResultData == null) {
            Log.e(TAG, "MediaProjection 授权数据缺失，停止服务");
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            mMediaProjection = mediaProjectionManager.getMediaProjection(mResultCode, mResultData);
        } catch (RuntimeException e) {
            Log.e(TAG, "屏幕授权失效", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (mMediaProjection == null) {
            Log.e(TAG, "MediaProjection 创建失败");
            stopSelf();
            return START_NOT_STICKY;
        }
        projectionCallback = new MediaProjection.Callback() {
            @Override
            public void onCapturedContentResize(int width, int height) {
                if (destroyed || width <= 0 || height <= 0) return;
                captureWidth = width;
                captureHeight = height;
                if (mVirtualDisplay != null) {
                    try {
                        configureCapture();
                    } catch (RuntimeException e) {
                        fail("调整失败", e);
                    }
                }
            }

            @Override
            public void onCapturedContentVisibilityChanged(boolean visible) {
                if (destroyed) return;
                contentVisible = visible;
                emptyFrameCount = 0;
                if (started) {
                    clearPending();
                    render();
                    if (running) status(visible ? "等画面" : "窗口不可见", "暂停");
                }
            }

            @Override
            public void onStop() {
                Log.w(TAG, "MediaProjection 已停止");
                if (destroyed) return;
                running = false;
                handler.removeCallbacks(scan);
                getSharedPreferences("MySettings", MODE_PRIVATE).edit()
                        .putString("captureEnd", "上次屏幕共享已停止，请重新授权").apply();
                stopSelf();
            }
        };
        mMediaProjection.registerCallback(projectionCallback, handler);
        showOverlay();
        if (overlayVisible) session = new java.lang.ref.WeakReference<>(this);
        Log.i(TAG, "MediaProjection created and callback registered");
        return START_NOT_STICKY;
    }

    /**
     * 当切换横屏竖屏时需要转换的数据
     * @param newConfig
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        DisplayMetrics metrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(metrics);
        mScreenWidth = metrics.widthPixels;
        mScreenHeight = metrics.heightPixels;
        mScreenDensity = metrics.densityDpi;
        handler.post(() -> {
            if (!destroyed && captureWidth == 0 && mVirtualDisplay != null) {
                try {
                    configureCapture();
                    clearPending();
                } catch (RuntimeException e) {
                    fail("旋转失败", e);
                }
            }
        });
        // 更新窗口布局
        WindowManager windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (windowManager != null) {
            floatWindowLayoutParam.width = WindowManager.LayoutParams.MATCH_PARENT;
            floatWindowLayoutParam.height = (int) (48 * getResources().getDisplayMetrics().density);
            floatWindowLayoutParam.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            if (floatView != null && floatView.getParent() != null) {
                windowManager.updateViewLayout(floatView, floatWindowLayoutParam);
            }
            if (hiddenToggle != null && hiddenToggle.getParent() != null) {
                int size = (int) (64 * getResources().getDisplayMetrics().density);
                hiddenToggleParams.width = size;
                hiddenToggleParams.height = size;
                windowManager.updateViewLayout(hiddenToggle, hiddenToggleParams);
            }
        }
    }

    private void createNotificationChannel() {
        Notification.Builder builder = new Notification.Builder(this.getApplicationContext()); //获取一个Notification构造器
        Intent nfIntent = new Intent(this, MainActivity.class); //点击后跳转的界面，可以设置跳转数据
        builder.setContentIntent(PendingIntent.getActivity(this, 0, nfIntent, PendingIntent.FLAG_IMMUTABLE)) // 设置PendingIntent
                .setLargeIcon(BitmapFactory.decodeResource(this.getResources(), R.mipmap.ic_launcher)) // 设置下拉列表中的图标(大图标)
                .setSmallIcon(R.mipmap.ic_launcher) // 设置状态栏内的小图标
                .setContentText("二七王记牌器运行中") // 设置上下文内容
                .setWhen(System.currentTimeMillis()); // 设置该通知发生的时间
        /*以下是对Android 8.0的适配*/
        //普通notification适配
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setChannelId("notification_id");
        }
        //前台服务notification适配
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager notificationManager = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel channel = new NotificationChannel("notification_id", "notification_name", NotificationManager.IMPORTANCE_LOW);
            notificationManager.createNotificationChannel(channel);
        }
        Notification notification = builder.build(); // 获取构建好的Notification
        notification.defaults = Notification.DEFAULT_SOUND; //设置为默认的声音
        startForeground(110, notification);
    }
    private volatile int mScreenWidth;
    private volatile int mScreenHeight;
    private volatile int mScreenDensity;
    private ImageReader mImageReader;
    private VirtualDisplay mVirtualDisplay;

    private void configureCapture() {
        int w = captureWidth > 0 ? captureWidth : mScreenWidth;
        int h = captureHeight > 0 ? captureHeight : mScreenHeight;
        if (mImageReader != null && mImageReader.getWidth() == w && mImageReader.getHeight() == h) return;
        ImageReader next = ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2);
        try {
            if (mVirtualDisplay == null) {
                mVirtualDisplay = mMediaProjection.createVirtualDisplay("screen-mirror",w,h,mScreenDensity,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,next.getSurface(),null,handler);
                if (mVirtualDisplay == null) throw new IllegalStateException("No virtual display");
            } else {
                mVirtualDisplay.resize(w,h,mScreenDensity);
                mVirtualDisplay.setSurface(next.getSurface());
            }
        } catch (RuntimeException e) {
            next.close();
            throw e;
        }
        ImageReader previous = mImageReader;
        mImageReader = next;
        if (previous != null) previous.close();
        emptyFrameCount = 0;
        clearPending();
        if (started) render();
        Log.i(TAG, "Capture " + w + "x" + h);
    }

    private void setControls(boolean visible) {
        if (!visible && previewEnabled) setPreview(false);
        floatView.findViewById(R.id.controls).setVisibility(visible ? View.VISIBLE : View.GONE);
        ((Button) floatView.findViewById(R.id.menuButton)).setText(visible ? "折叠" : "菜单");
    }

    private void setPreview(boolean enabled) {
        previewEnabled = enabled;
        ImageView view = floatView.findViewById(R.id.previewImage);
        view.setImageDrawable(null);
        view.setVisibility(enabled ? View.VISIBLE : View.GONE);
        floatView.findViewById(R.id.records).setVisibility(enabled ? View.GONE : View.VISIBLE);
        ((Button) floatView.findViewById(R.id.previewButton)).setText(enabled ? "记录" : "预览");
    }

    private void preview(Image frame, String[] values) {
        if (!previewEnabled) return;
        Bitmap strip = Bitmap.createBitmap(928,120,Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(strip);
        canvas.drawColor(0xff151c24);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(20);
        paint.setColor(0xffffffff);
        for (int i = 0; i < seats.length; i++) {
            CardTemplateRecognizer.sampleRegion(frame,seats[i],thumbnail,228,96);
            strip.setPixels(thumbnail,0,228,i*232,0,228,96);
            float x = i*232+4;
            String prefix = previewLabels[i] + " ";
            paint.setColor(0xffffffff);
            canvas.drawText(prefix,x,116,paint);
            x += paint.measureText(prefix);
            for (String token : values[i].split(" +")) {
                paint.setColor(bid.current().highlights(token) ? CardText.RED : 0xffffffff);
                token = CardText.plainSuits(token);
                canvas.drawText(token,x,116,paint);
                x += paint.measureText(token + " ");
            }
        }
        mainHandler.post(() -> {
            if (!destroyed && previewEnabled) {
                ((ImageView) floatView.findViewById(R.id.previewImage)).setImageBitmap(strip);
            }
        });
    }

    private void status(String message, String button) {
        status(message, button, false);
    }

    private void status(String message, String button, boolean liveFrame) {
        boolean active = running;
        mainHandler.post(() -> {
            if (destroyed) return;
            if (previewEnabled && !active) {
                setPreview(false);
            } else if (previewEnabled && !liveFrame) {
                ((ImageView) floatView.findViewById(R.id.previewImage)).setImageDrawable(null);
            }
            ((TextView) floatView.findViewById(R.id.textView)).setText(message);
            ((TextView) floatView.findViewById(R.id.runButton)).setText(button);
        });
    }

    private void fail(String message, Exception error) {
        Log.e(TAG,message,error);
        running = false;
        handler.removeCallbacks(scan);
        mainHandler.post(() -> { if (!destroyed) setControls(true); });
        status(message, started ? "继续" : "开始");
    }

    private void begin() {
        if (destroyed || mMediaProjection == null) return;
        handler.removeCallbacks(scan);
        try {
            if (recognizer == null) recognizer = new CardTemplateRecognizer(this);
            configureCapture();
        } catch (Exception e) {
            fail(recognizer == null ? "模板错误" : "截屏失败", e);
            return;
        }
        if (!started) render();
        clearPending();
        emptyFrameCount = 0;
        started = running = true;
        mainHandler.post(() -> {
            if (destroyed) return;
            setControls(false);
        });
        status("等画面","暂停");
        handler.post(scan);
    }

    private void clearPending() {
        deals.interrupt();
        tracker.clearPending();
        bid.observe(TrumpSuit.UNKNOWN);
    }

    private void render() {
        String[] snapshot = tracker.snapshot();
        TrumpSuit suit = bid.current();
        if (suit == lastRenderedSuit && java.util.Arrays.equals(lastRendered, snapshot)) return;
        lastRenderedSuit = suit;
        lastRendered = snapshot;
        mainHandler.post(() -> {
            if (destroyed) return;
            TextView indicator = floatView.findViewById(R.id.trump);
            indicator.setText(CardText.plainSuits("主" + suit.symbol));
            for (int i = 0; i < fields.length; i++) {
                TextView field = floatView.findViewById(fields[i]);
                field.setText(CardText.styled(labels[i] + snapshot[i].replace(' ','\u2009'),suit));
            }
        });
    }

    private boolean darkFrame(Image frame) {
        Image.Plane plane = frame.getPlanes()[0];
        java.nio.ByteBuffer buffer = plane.getBuffer();
        for (int i = 1; i < 10; i++) {
            for (int k = 1; k < 7; k++) {
                int offset = buffer.position() + frame.getHeight()*k/8*plane.getRowStride()
                        + frame.getWidth()*i/10*plane.getPixelStride();
                if ((buffer.get(offset)&255) > 20 || (buffer.get(offset+1)&255) > 20
                        || (buffer.get(offset+2)&255) > 20) return false;
            }
        }
        return true;
    }

    private final Runnable scan = new Runnable() {
        @Override public void run() {
            if (!running || destroyed) return;
            long tick = android.os.SystemClock.uptimeMillis();
            int nextInterval = time;
            try (Image frame = mImageReader.acquireLatestImage()) {
                if (!contentVisible) {
                    status("窗口不可见","暂停");
                } else if (frame == null) {
                    if (++emptyFrameCount == 5) {
                        clearPending();
                        render();
                        status("无新帧","暂停");
                    }
                } else if (frame.getWidth() <= frame.getHeight() || darkFrame(frame)) {
                    emptyFrameCount = 0;
                    clearPending();
                    render();
                    status((frame.getWidth() <= frame.getHeight() ? "竖屏帧" : "黑画面")
                            + "\n" + frame.getWidth() + "×" + frame.getHeight(), "暂停");
                } else {
                    emptyFrameCount = 0;
                    frameNumber = (frameNumber + 1) % 1000;
                    if (CardTemplateRecognizer.settlement(frame)) {
                        if (!onScoreSheet) {
                            tracker.reset();
                            deals.reset();
                            bid.reset();
                            render();
                            status("本局结束，已清空","暂停");
                        }
                        onScoreSheet = true;
                        return;
                    }
                    onScoreSheet = false;
                    if (deals.observe(recognizer.hand(frame),tracker.longestHistory())) {
                        tracker.newDeal();
                        bid.reset();
                    }
                    bid.observe(recognizer.bid(frame));
                    int count = 0;
                    String[] values = previewEnabled ? new String[seats.length] : null;
                    for (int i = 0; i < seats.length; i++) {
                        List<CardMatchResult> cards = recognizer.read(frame,seats[i]);
                        count += cards.size();
                        String value = cards.isEmpty() ? null : CardTemplateRecognizer.formatCards(cards);
                        if (values != null) values[i] = (value == null ? "空" : value) + "  边缘" + recognizer.edgeCount();
                        tracker.observe(i, cards);
                        // Confirm a brief top play before the clock covers it.
                        // Only accelerate the next scan, never the whole game.
                        if (seats[i] == ScreenRegionMapper.TOP_PLAYER && tracker.awaitingConfirmation(i))
                            nextInterval = Math.min(time,85);
                    }
                    render();
                    if (values != null) preview(frame,values);
                    status((count == 0 ? "未见牌" : count + "张") + " " + frameNumber
                            + "\n" + frame.getWidth() + "×" + frame.getHeight(), "暂停", true);
                }
            } catch (RuntimeException e) {
                fail("识别异常",e);
            } finally {
                if (running && !destroyed) {
                    long elapsed = android.os.SystemClock.uptimeMillis() - tick;
                    handler.postDelayed(this,Math.max(40L,nextInterval-elapsed));
                }
            }
        }
    };

    @Override
    public void onDestroy() {
        destroyed = true;
        if (session.get() == this) session.clear();
        mainHandler.removeCallbacksAndMessages(null);
        handler.removeCallbacksAndMessages(null);
        // Close the reader only after any frame currently being inspected is released.
        handler.post(() -> {
            try {
                if (mMediaProjection != null) {
                    mMediaProjection.unregisterCallback(projectionCallback);
                    mMediaProjection.stop();
                }
            } catch (RuntimeException e) {
                Log.w(TAG,"停止屏幕共享失败",e);
            } finally {
                if (mVirtualDisplay != null) mVirtualDisplay.release();
                if (mImageReader != null) mImageReader.close();
                screenshotThread.quitSafely();
            }
        });
        if (floatView != null && windowManager != null) {
            try {
                if (floatView.getParent() != null) windowManager.removeView(floatView);
            } catch (Exception ignored) {
            }
            floatView = null;
        }
        if (hiddenToggle != null && windowManager != null) {
            try {
                if (hiddenToggle.getParent() != null) windowManager.removeView(hiddenToggle);
            } catch (Exception ignored) {
            }
            hiddenToggle = null;
        }
        try {
            stopForeground(true);
        } catch (Exception e) {
            Log.w(TAG, "停止前台通知失败", e);
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
