package com.yangda.cardrecorder;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class Activation {
    private final SharedPreferences store;
    final String device;
    String status;
    License license;

    Activation(Context context) {
        store = context.getSharedPreferences("activation",Context.MODE_PRIVATE);
        String id = Settings.Secure.getString(context.getContentResolver(),Settings.Secure.ANDROID_ID);
        device = id == null || id.isEmpty() ? "" : fingerprint(context.getPackageName()+"/"+id);
        refresh();
    }

    private static String fingerprint(String id) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8));
            StringBuilder code = new StringBuilder();
            for (int i=0; i<10; i++) code.append(String.format(Locale.ROOT,"%02X",hash[i]&255));
            return code.toString();
        } catch (GeneralSecurityException e) {
            return "";
        }
    }

    private License verify(String token) {
        if (device.isEmpty()) throw new IllegalArgumentException("无法读取设备码");
        if (token.isEmpty()) throw new IllegalArgumentException("未激活，请粘贴卡密");
        long now = System.currentTimeMillis();
        try {
            License checked = License.check(token,device,now,License.publicKey());
            if (checked.expires != Long.MAX_VALUE) {
                long last = store.getLong("last",0);
                if (now+300000L < last) throw new IllegalArgumentException("时间异常，请开启自动设置时间");
                if (now > last+60000L) store.edit().putLong("last",now).apply();
            }
            return checked;
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("卡密校验失败");
        }
    }

    boolean refresh() {
        try {
            license = verify(store.getString("token",""));
            status = license.plan + (license.expires == Long.MAX_VALUE ? " · 长期有效" :
                    " · 到期 " + Instant.ofEpochMilli(license.expires).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            return true;
        } catch (IllegalArgumentException e) {
            license = null;
            status = e.getMessage();
            return false;
        }
    }

    void activate(String input) {
        String token = input.replaceAll("\\s+","");
        refresh();
        License next = verify(token);
        if (license != null && next.expires < license.expires)
            throw new IllegalArgumentException("当前卡有效期更长，已保留原卡");
        store.edit().putString("token",token).apply();
        refresh();
    }
}
