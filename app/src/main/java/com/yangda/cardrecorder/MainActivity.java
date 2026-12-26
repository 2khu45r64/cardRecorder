package com.yangda.cardrecorder;

import static android.content.ContentValues.TAG;

import androidx.appcompat.app.AppCompatActivity;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import java.util.List;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.TextView;
import java.io.InputStream;
import java.io.IOException;

public class MainActivity extends AppCompatActivity {
    private CaptureStart launch;
    private final Runnable refresh = this::refreshOverlay;

    @Override protected void onResume() {
        super.onResume();
        refreshOverlay();
        // Some devices publish the permission change after returning from Settings.
        findViewById(R.id.init).postDelayed(refresh,800);
    }

    @Override protected void onPause() {
        findViewById(R.id.init).removeCallbacks(refresh);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBoolean("sharingRequest",launch.pending());
        super.onSaveInstanceState(out);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        launch = new CaptureStart(savedInstanceState != null && savedInstanceState.getBoolean("sharingRequest"));
        findViewById(R.id.overlaySettings).setOnClickListener(v -> openOverlaySettings());
        try {
            showLastExit();
        } catch (RuntimeException error) {
            Log.w(TAG, "无法读取上次退出原因", error);
        }
        findViewById(R.id.pickScreenshot).setOnClickListener(v ->
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_SCREENSHOT));
        findViewById(R.id.init).setOnClickListener(v -> startRecording());

        SharedPreferences sharedPreferences = getSharedPreferences("MySettings", Context.MODE_PRIVATE);
        int time = sharedPreferences.getInt("time", 180);
        EditText editText = findViewById(R.id.editTextNumberSigned);
        editText.setText(String.valueOf(time));

        Button save = findViewById(R.id.button);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                SharedPreferences sharedPreferences = getSharedPreferences("MySettings", Context.MODE_PRIVATE);
                SharedPreferences.Editor editor = sharedPreferences.edit();
                EditText editText = findViewById(R.id.editTextNumberSigned);
                int time;
                try {
                    time = Integer.parseInt(editText.getText().toString().trim());
                    if (time < 150 || time > 60000) throw new NumberFormatException();
                } catch (NumberFormatException e) {
                    editText.setError("请输入 150 到 60000 毫秒");
                    return;
                }
                editor.putInt("time",time);
                editor.apply();  // 提交保存
                Toast.makeText(MainActivity.this, "保存成功", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showLastExit() {
        SharedPreferences settings = getSharedPreferences("MySettings", MODE_PRIVATE);
        String reason = settings.getString("captureEnd", "");
        settings.edit().remove("captureEnd").apply();
        if (Build.VERSION.SDK_INT >= 30) {
            ActivityManager manager = getSystemService(ActivityManager.class);
            List<ApplicationExitInfo> exits = manager.getHistoricalProcessExitReasons(getPackageName(), 0, 1);
            if (!exits.isEmpty()) {
                ApplicationExitInfo last = exits.get(0);
                if (last.getTimestamp() > settings.getLong("lastReported", 0L)) {
                    settings.edit().putLong("lastReported", last.getTimestamp()).apply();
                    String detail;
                    switch (last.getReason()) {
                        case ApplicationExitInfo.REASON_ANR: detail = "应用无响应"; break;
                        case ApplicationExitInfo.REASON_LOW_MEMORY: detail = "内存不足"; break;
                        case ApplicationExitInfo.REASON_CRASH: detail = "程序崩溃"; break;
                        case ApplicationExitInfo.REASON_CRASH_NATIVE: detail = "原生代码崩溃"; break;
                        default: detail = "系统原因码 " + last.getReason();
                    }
                    reason += " 上次进程退出：" + detail;
                }
            }
        }
        if (!reason.isEmpty()) Toast.makeText(this, reason.trim(), Toast.LENGTH_LONG).show();
    }

    private void openOverlaySettings() {
        Uri app = Uri.parse("package:" + getPackageName());
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,app));
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,app));
            } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(this,"请在系统设置中为本应用允许显示悬浮窗",Toast.LENGTH_LONG).show();
            }
        }
    }

    private void refreshOverlay() {
        boolean allowed = Settings.canDrawOverlays(this);
        boolean active = FloatingWindowService.hasSession();
        TextView state = findViewById(R.id.overlayStatus);
        state.setText(!allowed ? "未检测到悬浮窗权限。请在设置中选择「" +
                getApplicationInfo().loadLabel(getPackageManager()) + "」，允许显示在其他应用上层后返回。" :
                active ? "屏幕共享进行中，可直接恢复悬浮窗。" :
                "悬浮窗权限已开启。启动时请确认系统的屏幕共享请求。");
        findViewById(R.id.overlaySettings).setVisibility(allowed ? View.GONE : View.VISIBLE);
        Button start = findViewById(R.id.init);
        start.setEnabled(!launch.pending());
        start.setText(!allowed ? "重新检测悬浮窗权限" : active ? "恢复悬浮窗" : "启动实时记牌");
    }

    private static final int PICK_SCREENSHOT = 19;

    private CharSequence checkScreenshot(Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in,null,options);
        }
        if (options.outWidth <= options.outHeight || options.outHeight <= 0) {
            return "请选完整的横屏游戏截图";
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (options.outWidth / options.inSampleSize > 4096 ||
                (long)options.outWidth * options.outHeight / options.inSampleSize / options.inSampleSize > 8000000L) {
            options.inSampleSize *= 2;
        }
        Bitmap image;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            image = BitmapFactory.decodeStream(in,null,options);
        }
        if (image == null) return "读取失败，请选择原始截图";
        try {
            if (((TableImage)image::getPixel).settlement(image.getWidth(),image.getHeight()))
                return "已识别单局结算页，实时记牌时将自动清空四家记录";
            CardTemplateRecognizer reader = new CardTemplateRecognizer(getApplicationContext());
            TrumpSuit trump = reader.bid(image);
            String heading = "主花色  " + (trump == TrumpSuit.UNKNOWN ? "未识别" : trump.symbol);
            if (CardTemplateRecognizer.bidPanelOnly(image)) return heading;
            int[] seats = {ScreenRegionMapper.SELF_PLAYED, ScreenRegionMapper.LEFT_PLAYER,
                    ScreenRegionMapper.TOP_PLAYER, ScreenRegionMapper.RIGHT_PLAYER};
            String[] labels = {"自己","左侧","对家","右侧"};
            StringBuilder result = new StringBuilder(heading + "    图片  " + image.getWidth() + "×" + image.getHeight());
            for (int i = 0; i < seats.length; i++) {
                List<CardMatchResult> cards = reader.readBitmap(image,seats[i]);
                result.append("\n").append(labels[i]).append("   ")
                        .append(CardTemplateRecognizer.formatCards(cards))
                        .append("      边缘 ").append(reader.edgeCount());
            }
            return CardText.styled(result.toString(),trump);
        } finally {
            image.recycle();
        }
    }

    private void inspect(Uri uri) {
        TextView report = findViewById(R.id.report);
        View picker = findViewById(R.id.pickScreenshot);
        picker.setEnabled(false);
        report.setText("正在读取截图…");
        new Thread(() -> {
            CharSequence message;
            try {
                message = checkScreenshot(uri);
            } catch (Exception e) {
                Log.e(TAG, "截图自检失败", e);
                message = "自检失败：" + e.getClass().getSimpleName();
            }
            CharSequence result = message;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                report.setText(result);
                picker.setEnabled(true);
            });
        }, "ScreenshotCheck").start();
    }

    public static final int REQUEST_MEDIA_PROJECTION = 18;

    private void startRecording() {
        CaptureStart.Action action = launch.tap(Settings.canDrawOverlays(this),FloatingWindowService.hasSession());
        if (action == CaptureStart.Action.WAIT) return;
        if (action == CaptureStart.Action.CHECK_PERMISSION) {
            refreshOverlay();
            Toast.makeText(this,"暂未检测到权限，请核对设置中的应用名称",Toast.LENGTH_SHORT).show();
            return;
        }
        if (action == CaptureStart.Action.RESTORE) {
            if (FloatingWindowService.restoreSession()) finish();
            else refreshOverlay();
            return;
        }
        refreshOverlay();
        try {
            MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION);
        } catch (RuntimeException e) {
            launch.finishRequest(false,false);
            refreshOverlay();
            Log.e(TAG,"无法请求屏幕共享",e);
            Toast.makeText(this,"无法启动系统屏幕共享",Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_SCREENSHOT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            inspect(data.getData());
            return;
        }
        if (requestCode == REQUEST_MEDIA_PROJECTION) {
            boolean proceed = launch.finishRequest(resultCode == RESULT_OK && data != null,
                    Settings.canDrawOverlays(this));
            refreshOverlay();
            if (!proceed) return;
            if (FloatingWindowService.restoreSession()) {
                finish();
                return;
            }
            Intent intent = new Intent(MainActivity.this, FloatingWindowService.class);
            intent.putExtra("code", resultCode);
            intent.putExtra("data", data);
            try {
                startForegroundService(intent);
                finish();
            } catch (RuntimeException e) {
                Log.e(TAG,"无法启动记牌服务",e);
                Toast.makeText(this,"记牌服务启动失败，请检查系统限制",Toast.LENGTH_LONG).show();
            }
        }
    }
}