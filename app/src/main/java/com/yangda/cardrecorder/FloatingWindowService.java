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
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public class FloatingWindowService extends Service {
    private WindowManager windowManager;
    private ViewGroup floatView;
    private int LAYOUT_TYPE;
    private WindowManager.LayoutParams floatWindowLayoutParam;
    private Context context;
    private int[] cardCounts, player1Card, player2Card, player3Card, selfPlayedCard;
    private float ratio;
    private CardTemplateRecognizer cardTemplateRecognizer;
    private boolean fullCardTemplatesReady;
    private List<CardMatchResult> player1Matches = new ArrayList<>();
    private List<CardMatchResult> player2Matches = new ArrayList<>();
    private List<CardMatchResult> player3Matches = new ArrayList<>();
    private List<CardMatchResult> selfPlayedMatches = new ArrayList<>();
    private MediaProjection.Callback projectionCallback;
    private TextView hiddenToggle;
    private WindowManager.LayoutParams hiddenToggleParams;
    private boolean overlayVisible = true;
    private int emptyFrameCount = 0;
    private boolean firstFrameLogged = false;

    private int time;
    private HandlerThread screenshotThread;
    private Handler handler;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Override
    public void onCreate() {
        super.onCreate();
        this.context = this.getApplicationContext();
        screenshotThread = new HandlerThread("CardRecorder-Recognition");
        screenshotThread.start();
        handler = new Handler(screenshotThread.getLooper());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getMetrics(metrics);
        mScreenDensity = metrics.densityDpi;
        mScreenWidth = metrics.widthPixels;
        mScreenHeight = ImageUtils.getHasVirtualKey(windowManager);
        // The capture bitmap dimensions are authoritative. Region coordinates
        // are mapped from the 2048x921 mobile reference frame for each frame.
        LayoutInflater inflater = (LayoutInflater) getBaseContext().getSystemService(LAYOUT_INFLATER_SERVICE);
        floatView = (ViewGroup) inflater.inflate(R.layout.floating_layout, null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            LAYOUT_TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        } else {
            LAYOUT_TYPE = WindowManager.LayoutParams.TYPE_TOAST;
        }
        int overlayHeight = (int) (48 * getResources().getDisplayMetrics().density);
        floatWindowLayoutParam = new WindowManager.LayoutParams(mScreenWidth, overlayHeight, LAYOUT_TYPE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        floatWindowLayoutParam.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        floatWindowLayoutParam.x = 0;
        floatWindowLayoutParam.y = 0;
        SharedPreferences sharedPreferences = getSharedPreferences("MySettings", Context.MODE_PRIVATE);
        time = sharedPreferences.getInt("time", 2000);
        windowManager.addView(floatView, floatWindowLayoutParam);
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
        Button startButton = floatView.findViewById(R.id.startButton);
        startButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                createImageReader();
                virtualDisplay();
                initScreenShot();
            }
        });
        Button stopButton = floatView.findViewById(R.id.stopButton);
        stopButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopScreenShot();
            }
        });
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
        if (intent == null) {
            Log.e(TAG, "启动服务时没有收到授权 Intent");
            stopSelf();
            return START_NOT_STICKY;
        }
        int mResultCode = intent.getIntExtra("code", -1);
        Intent mResultData = intent.getParcelableExtra("data");
        mediaProjectionManager = (MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mResultCode != android.app.Activity.RESULT_OK || mResultData == null) {
            Log.e(TAG, "MediaProjection 授权数据缺失，停止服务");
            stopSelf();
            return START_NOT_STICKY;
        }
        mMediaProjection = mediaProjectionManager.getMediaProjection(mResultCode, mResultData);
        if (mMediaProjection == null) {
            Log.e(TAG, "MediaProjection 创建失败");
            stopSelf();
            return START_NOT_STICKY;
        }
        projectionCallback = new MediaProjection.Callback() {
            @Override
            public void onStop() {
                Log.w(TAG, "MediaProjection 已停止");
                isScreenshotEnabled = false;
                handler.removeCallbacksAndMessages(null);
                if (mVirtualDisplay != null) {
                    mVirtualDisplay.release();
                    mVirtualDisplay = null;
                }
                if (mImageReader != null) {
                    mImageReader.close();
                    mImageReader = null;
                }
            }
        };
        mMediaProjection.registerCallback(projectionCallback, handler);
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
        int big = Math.max(mScreenHeight, mScreenWidth), small = Math.min(mScreenHeight, mScreenWidth);
        // 检查是否是横屏模式
        if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            mScreenWidth = big;
            mScreenHeight = small;
        } else if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) {
            mScreenWidth = small;
            mScreenHeight = big;
        }
        // 更新窗口布局
        WindowManager windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (windowManager != null) {
            floatWindowLayoutParam.width = mScreenWidth;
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
                .setContentText("is running......") // 设置上下文内容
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
    private int mScreenWidth;
    private int mScreenHeight;
    private int mScreenDensity;
    private ImageReader mImageReader;
    private void createImageReader() {
        if (mImageReader != null)return;
        // 设置截屏的宽高
        mImageReader = ImageReader.newInstance(mScreenWidth, mScreenHeight, PixelFormat.RGBA_8888, 2);
    }

    private VirtualDisplay mVirtualDisplay;
    /**
     * 最终得到当前屏幕的内容，注意这里mImageReader.getSurface()被传入，屏幕的数据也将会在ImageReader中的Surface中
     */
    private void virtualDisplay() {
        if (mVirtualDisplay != null)return;
        mVirtualDisplay = mMediaProjection.createVirtualDisplay("screen-mirror",
                mScreenWidth, mScreenHeight, mScreenDensity, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                mImageReader.getSurface(), null, null);
    }

    private boolean isScreenshotEnabled = true;

private int[] getNewCards(int[] last, int[] current) {
    int[] result = new int[15];

    for (int i = 1; i < 15; i++) {
        if (current[i] > last[i]) {
            result[i] = current[i] - last[i];
        }
    }

    return result;
}
       public void initScreenShot() {
    handler.removeCallbacksAndMessages(null);
    isScreenshotEnabled = true;

    if (cardTemplateRecognizer == null) {
        cardTemplateRecognizer = new CardTemplateRecognizer(this);
    }
    fullCardTemplatesReady = cardTemplateRecognizer.loadTemplates();
    Log.i(TAG, "牌面模板加载结果：" + fullCardTemplatesReady
            + "，牌面数量=" + cardTemplateRecognizer.getCardCount()
            + "，星标数量=" + cardTemplateRecognizer.getStarCount());

    TextView textView1 = floatView.findViewById(
            getResources().getIdentifier("stopButton", "id", getPackageName()));
    textView1.setText("停止");

    this.cardCounts = new int[15];
    this.player1Card = new int[15];
    this.player2Card = new int[15];
    this.player3Card = new int[15];
    this.selfPlayedCard = new int[15];

    Arrays.fill(cardCounts, 4);
    cardCounts[14] = 2;

    updatePlayerCard();

    handler.postDelayed(new Runnable() {
        @Override
        public void run() {
            if (!isScreenshotEnabled) return;

            Bitmap bitmap = null;
            Bitmap handBitmap = null;

            try {
                Image image = mImageReader.acquireLatestImage();

                if (image == null) {
                    emptyFrameCount++;
                    if (emptyFrameCount == 1 || emptyFrameCount % 20 == 0) {
                        Log.w(TAG, "初始化阶段暂未收到截图帧，累计空帧=" + emptyFrameCount);
                    }
                    handler.postDelayed(this, 300);
                    return;
                }

                bitmap = ImageUtils.imageToBitmap(image);
                if (bitmap != null) {
                    emptyFrameCount = 0;
                    if (!firstFrameLogged) {
                        firstFrameLogged = true;
                        Log.i(TAG, "首次收到屏幕帧：" + bitmap.getWidth() + "x" + bitmap.getHeight());
                    }
                }

                if (bitmap == null) {
                    handler.postDelayed(this, 300);
                    return;
                }

                ratio = bitmap.getWidth() / 3200f;
                int[] handRegion = ScreenRegionMapper.getRegion(
                        ScreenRegionMapper.HAND, bitmap.getWidth(), bitmap.getHeight());
                handBitmap = ImageUtils.cropBitmap(bitmap, handRegion);

                if (handBitmap == null) {
                    handler.postDelayed(this, 300);
                    return;
                }

                int[] matches;
                String handDescription;
                if (fullCardTemplatesReady) {
                    List<CardMatchResult> detected = CardTemplateMatcher.recognize(
                            handBitmap, cardTemplateRecognizer, 0.78);
                    matches = toRankCounts(detected);
                    handDescription = formatCards(detected);
                } else {
                    matches = CardDetectionUtil.findMatches(
                            context, handBitmap, 0.85, true, ratio);
                    handDescription = Arrays.toString(matches);
                    Log.w(TAG, "54张牌模板未就绪，暂时使用旧版点数识别");
                }
                // Our remaining hand is not a played-card event.
                Log.i(TAG, "当前手牌（不扣减剩余牌数）：" + handDescription);

            } catch (Exception e) {
                Log.e(TAG, "初始化手牌识别失败", e);

            } finally {
                if (handBitmap != null) handBitmap.recycle();
                if (bitmap != null) bitmap.recycle();
            }

            startScreenShot();
        }
    }, 1000);
}

private void startScreenShot() {
    if (!isScreenshotEnabled) return;

    handler.postDelayed(new Runnable() {
        @Override
        public void run() {
            if (!isScreenshotEnabled) return;

            Bitmap bitmap = null;
            Bitmap bitmap1 = null;
            Bitmap bitmap2 = null;
            Bitmap bitmap3 = null;
            Bitmap bitmapSelf = null;

            try {
                if (mImageReader != null) {
                    Image image = mImageReader.acquireLatestImage();

                    if (image != null) {
                        bitmap = ImageUtils.imageToBitmap(image);
                        if (bitmap != null) {
                            emptyFrameCount = 0;
                            if (!firstFrameLogged) {
                                firstFrameLogged = true;
                                Log.i(TAG, "首次收到屏幕帧：" + bitmap.getWidth() + "x" + bitmap.getHeight());
                            }
                        }
                    } else {
                        emptyFrameCount++;
                        if (emptyFrameCount == 1 || emptyFrameCount % 20 == 0) {
                            Log.w(TAG, "识别循环暂未收到截图帧，累计空帧=" + emptyFrameCount);
                        }
                    }
                }

                if (bitmap != null) {
                    ratio = bitmap.getWidth() / 3200f;
                    int[] rightRegion = ScreenRegionMapper.getRegion(
                            ScreenRegionMapper.RIGHT_PLAYER, bitmap.getWidth(), bitmap.getHeight());
                    int[] leftRegion = ScreenRegionMapper.getRegion(
                            ScreenRegionMapper.LEFT_PLAYER, bitmap.getWidth(), bitmap.getHeight());
                    int[] topRegion = ScreenRegionMapper.getRegion(
                            ScreenRegionMapper.TOP_PLAYER, bitmap.getWidth(), bitmap.getHeight());
                    int[] selfRegion = ScreenRegionMapper.getRegion(
                            ScreenRegionMapper.SELF_PLAYED, bitmap.getWidth(), bitmap.getHeight());
                    bitmap1 = ImageUtils.cropBitmap(bitmap, rightRegion);
                    bitmap2 = ImageUtils.cropBitmap(bitmap, leftRegion);
                    bitmap3 = ImageUtils.cropBitmap(bitmap, topRegion);
                    bitmapSelf = ImageUtils.cropBitmap(bitmap, selfRegion);
                }

                if (bitmap1 != null && bitmap2 != null && bitmap3 != null && bitmapSelf != null) {

                    int[] matches1;
                    int[] matches2;
                    int[] matches3;
                    int[] matchesSelf;
                    if (fullCardTemplatesReady) {
                        player1Matches = CardTemplateMatcher.recognize(
                                bitmap1, cardTemplateRecognizer, 0.78);
                        player2Matches = CardTemplateMatcher.recognize(
                                bitmap2, cardTemplateRecognizer, 0.78);
                        player3Matches = CardTemplateMatcher.recognize(
                                bitmap3, cardTemplateRecognizer, 0.78);
                        selfPlayedMatches = CardTemplateMatcher.recognize(
                                bitmapSelf, cardTemplateRecognizer, 0.78);
                        matches1 = toRankCounts(player1Matches);
                        matches2 = toRankCounts(player2Matches);
                        matches3 = toRankCounts(player3Matches);
                        matchesSelf = toRankCounts(selfPlayedMatches);
                    } else {
                        matches1 = CardDetectionUtil.findMatches(
                                context, bitmap1, 0.85, false, ratio);
                        matches2 = CardDetectionUtil.findMatches(
                                context, bitmap2, 0.85, false, ratio);
                        matches3 = CardDetectionUtil.findMatches(
                                context, bitmap3, 0.85, false, ratio);
                        matchesSelf = CardDetectionUtil.findMatches(
                                context, bitmapSelf, 0.85, false, ratio);
                    }

                    updateContent(getNewCards(player1Card, matches1));
                    updateContent(getNewCards(player2Card, matches2));
                    updateContent(getNewCards(player3Card, matches3));
                    updateContent(getNewCards(selfPlayedCard, matchesSelf));

                    player1Card = matches1;
                    player2Card = matches2;
                    player3Card = matches3;
                    selfPlayedCard = matchesSelf;

                    updatePlayerCard();
                }

            } catch (Exception e) {
                Log.e(TAG, "截图识别失败", e);

            } finally {
                if (bitmap1 != null) bitmap1.recycle();
                if (bitmap2 != null) bitmap2.recycle();
                if (bitmap3 != null) bitmap3.recycle();
                if (bitmapSelf != null) bitmapSelf.recycle();
                if (bitmap != null) bitmap.recycle();

                // 安排下一次截图
                if (isScreenshotEnabled) {
                    startScreenShot();
                }
            }
        }
    }, time);
}
    String[] name = {" ","A","2","3","4","5","6","7","8","9","10","J","Q","K","王"};

    /**
     * 更新界面上记牌器的显示，传入的参数为此次更新需要减点的点数
     * @param value
     */
    public void updateContent(int[] value){
        // Keep the remaining-card calculation internally, but do not display
        // the rank-count strip: the overlay is reserved for four player records.
        for (int i = 1; i < 15; i++) {
            cardCounts[i] -= value[i];
            if (cardCounts[i] < 0) cardCounts[i] = 0;
        }
    }

    /**
     * 更新玩家当前的出牌数，以及当前时间
     */
public void updatePlayerCard() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
        mainHandler.post(this::updatePlayerCard);
        return;
    }
    if (floatView == null) return;
    StringBuilder s1 = new StringBuilder();
    StringBuilder s2 = new StringBuilder();
    StringBuilder s3 = new StringBuilder();

    for (int i = 1; i < 15; i++) {
        for (int j = 0; j < player1Card[i]; j++) {
            s1.append(name[i]);
        }

        for (int j = 0; j < player2Card[i]; j++) {
            s2.append(name[i]);
        }

        for (int j = 0; j < player3Card[i]; j++) {
            s3.append(name[i]);
        }
    }

    if (fullCardTemplatesReady) {
        s1 = new StringBuilder(formatCards(player1Matches));
        s2 = new StringBuilder(formatCards(player2Matches));
        s3 = new StringBuilder(formatCards(player3Matches));
    }
    if (s1.length() == 0) s1.append("空");
    if (s2.length() == 0) s2.append("空");
    if (s3.length() == 0) s3.append("空");

    TextView textView1 = floatView.findViewById(R.id.player1);
    TextView textView2 = floatView.findViewById(R.id.player2);
    TextView textView3 = floatView.findViewById(R.id.player3);
    TextView textView4 = floatView.findViewById(R.id.player4);

    String selfText = "空";
    if (fullCardTemplatesReady) {
        selfText = formatCards(selfPlayedMatches);
    } else {
        StringBuilder own = new StringBuilder();
        for (int i = 1; i < 15; i++) {
            for (int j = 0; j < selfPlayedCard[i]; j++) own.append(name[i]);
        }
        if (own.length() > 0) selfText = own.toString();
    }

    // Display order: self, next player (left seat), opposite player, previous player (right seat).
    textView1.setText("自己：" + selfText);
    textView2.setText("下家：" + s2);
    textView3.setText("对家：" + s3);
    textView4.setText("上家：" + s1);

    TextView statusView = floatView.findViewById(R.id.textView);
    statusView.setText(isScreenshotEnabled ? "●" : "○");
}
    private int[] toRankCounts(List<CardMatchResult> matches) {
        int[] counts = new int[15];
        if (matches == null) return counts;
        for (CardMatchResult match : matches) {
            if (match == null || match.cardCode == null) continue;
            String code = match.cardCode;
            if ("BJ".equals(code) || "RJ".equals(code)) {
                counts[14]++;
                continue;
            }
            String rank = code.length() > 1 ? code.substring(1) : code;
            int index;
            switch (rank) {
                case "A": index = 1; break;
                case "2": index = 2; break;
                case "3": index = 3; break;
                case "4": index = 4; break;
                case "5": index = 5; break;
                case "6": index = 6; break;
                case "7": index = 7; break;
                case "8": index = 8; break;
                case "9": index = 9; break;
                case "10": index = 10; break;
                case "J": index = 11; break;
                case "Q": index = 12; break;
                case "K": index = 13; break;
                case "BJ":
                case "RJ": index = 14; break;
                default: index = 0; break;
            }
            if (index > 0) counts[index]++;
        }
        return counts;
    }

    private String formatCards(List<CardMatchResult> matches) {
        if (matches == null || matches.isEmpty()) return "空";
        StringBuilder result = new StringBuilder();
        for (CardMatchResult match : matches) {
            if (result.length() > 0) result.append(" ");
            String code = match.cardCode;
            if ("BJ".equals(code)) result.append("大王");
            else if ("RJ".equals(code)) result.append("小王");
            else {
                String suit = code.substring(0, 1);
                String rank = code.substring(1);
                String symbol;
                switch (suit) {
                    case "C": symbol = "♣"; break;
                    case "D": symbol = "♦"; break;
                    case "H": symbol = "♥"; break;
                    case "S": symbol = "♠"; break;
                    default: symbol = suit; break;
                }
                result.append(symbol).append(rank);
            }
        }
        return result.toString();
    }

    // 在需要停止截图的地方调用此方法
    private void stopScreenShot() {
        if(isScreenshotEnabled){
            isScreenshotEnabled = false;
            handler.removeCallbacksAndMessages(null);
            TextView textView1 = floatView.findViewById(getResources().getIdentifier("stopButton", "id", getPackageName()));
            textView1.setText("继续");
        }else {
            isScreenshotEnabled = true;
            TextView textView1 = floatView.findViewById(getResources().getIdentifier("stopButton", "id", getPackageName()));
            textView1.setText("停止");
            startScreenShot();
        }
    }
    @Override
    public void onDestroy() {
        isScreenshotEnabled = false;
        handler.removeCallbacksAndMessages(null);
        mainHandler.removeCallbacksAndMessages(null);
        if (screenshotThread != null) {
            screenshotThread.quitSafely();
            screenshotThread = null;
        }
        if (mVirtualDisplay != null) {
            mVirtualDisplay.release();
            mVirtualDisplay = null;
        }
        if (mImageReader != null) {
            mImageReader.close();
            mImageReader = null;
        }
        if (mMediaProjection != null) {
            try {
                mMediaProjection.stop();
            } catch (Exception ignored) {
            }
            mMediaProjection = null;
        }
        if (cardTemplateRecognizer != null) {
            cardTemplateRecognizer.releaseTemplates();
            cardTemplateRecognizer = null;
        }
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
