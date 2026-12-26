package com.yangda.cardrecorder;

import static android.content.ContentValues.TAG;

import androidx.appcompat.app.AppCompatActivity;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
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
    private AlertDialog dialog;
    private Activation activation;

    private boolean authorized() {
        boolean ok = activation.refresh();
        ((TextView)findViewById(R.id.accessStatus)).setText(activation.status);
        findViewById(R.id.init).setEnabled(ok);
        findViewById(R.id.pickScreenshot).setEnabled(ok);
        return ok;
    }

    @Override protected void onResume() {
        super.onResume();
        authorized();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        activation = new Activation(this);
        Button code = findViewById(R.id.deviceCode);
        code.setText("复制设备码  " + activation.device);
        code.setEnabled(!activation.device.isEmpty());
        code.setOnClickListener(v -> {
            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                    android.content.ClipData.newPlainText("设备码",activation.device));
            Toast.makeText(this,"设备码已复制",Toast.LENGTH_SHORT).show();
        });
        EditText input = findViewById(R.id.licenseInput);
        findViewById(R.id.activate).setOnClickListener(v -> {
            try {
                activation.activate(input.getText().toString());
                input.setText("");
                Toast.makeText(this,"已激活 · " + activation.status,Toast.LENGTH_LONG).show();
            } catch (IllegalArgumentException e) {
                input.setError(e.getMessage());
                input.requestFocus();
            }
            authorized();
        });
        try {
            showLastExit();
        } catch (RuntimeException error) {
            Log.w(TAG, "无法读取上次退出原因", error);
        }
        findViewById(R.id.pickScreenshot).setOnClickListener(v ->
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_SCREENSHOT));
        Button initButton = findViewById(R.id.init);
        initButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
               if (authorized()) initMediaProjectionManager();
            }
        });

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

    private void requestOverlayDisplayPermission() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setCancelable(true);
        builder.setTitle("需要打开悬浮窗权限");
        builder.setMessage("在系统设置中为本应用打开悬浮窗权限,或允许该应用显示在其他应用上层。");
        builder.setPositiveButton("打开设置", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                startActivityForResult(intent, RESULT_OK);
            }
        });
        dialog = builder.create();
        dialog.show();
    }

    /**
     * 检查是否已经打开悬浮窗权限
     * @return
     */
    private boolean checkOverlayDisplayPermission() {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.M) {
            if (!Settings.canDrawOverlays(this)) {
                return false;
            } else {
                return true;
            }
        } else {
            return true;
        }
    }
    MediaProjectionManager mediaProjectionManager;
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
                authorized();
            });
        }, "ScreenshotCheck").start();
    }

    public static final int REQUEST_MEDIA_PROJECTION = 18;

    private void initMediaProjectionManager() {
        if (!checkOverlayDisplayPermission()) {
            requestOverlayDisplayPermission();
            return;
        }
        mediaProjectionManager = (MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mediaProjectionManager.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (!authorized()) return;
        if (requestCode == PICK_SCREENSHOT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            inspect(data.getData());
            return;
        }
        if (requestCode == REQUEST_MEDIA_PROJECTION && resultCode == RESULT_OK && data != null) {
            Intent intent = new Intent(MainActivity.this, FloatingWindowService.class);
            intent.putExtra("code", resultCode);
            intent.putExtra("data", data);
            startForegroundService(intent);
            finish();
        }
    }
}