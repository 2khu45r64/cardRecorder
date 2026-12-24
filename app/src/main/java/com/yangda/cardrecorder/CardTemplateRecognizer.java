
package com.yangda.cardrecorder;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.opencv.android.Utils;
import org.opencv.core.Mat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 牌面与星标模板加载器
 * 从 app/src/main/assets/card_templates.zip 读取模板。
 */
public class CardTemplateRecognizer {

    private final Context context;

    private final Map<String, Mat> cardTemplates = new HashMap<>();
    private final Map<String, Mat> starTemplates = new HashMap<>();

    public CardTemplateRecognizer(Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * 加载全部牌面和星标模板。
     * 成功时应加载54张牌和2张星标。
     */
    public synchronized boolean loadTemplates() {
        releaseTemplates();

        int cardCount = 0;
        int starCount = 0;

        try (InputStream input =
                     context.getAssets().open("card_templates.zip");
             ZipInputStream zip = new ZipInputStream(input)) {

            ZipEntry entry;

            while ((entry = zip.getNextEntry()) != null) {

                if (entry.isDirectory()) {
                    zip.closeEntry();
                    continue;
                }

                String name = entry.getName();

                if (!name.toLowerCase().endsWith(".png")) {
                    zip.closeEntry();
                    continue;
                }

                ByteArrayOutputStream output =
                        new ByteArrayOutputStream();

                byte[] buffer = new byte[4096];
                int length;

                while ((length = zip.read(buffer)) != -1) {
                    output.write(buffer, 0, length);
                }

                byte[] imageBytes = output.toByteArray();

                Bitmap bitmap = BitmapFactory.decodeByteArray(
                        imageBytes, 0, imageBytes.length
                );

                if (bitmap != null) {
                    Mat mat = new Mat();

                    Utils.bitmapToMat(bitmap, mat);

                    bitmap.recycle();

                    if (name.startsWith("cards/")) {
                        String key = getFileName(name);
                        cardTemplates.put(key, mat);
                        cardCount++;

                    } else if (name.startsWith("stars/")) {
                        String key = getFileName(name);
                        starTemplates.put(key, mat);
                        starCount++;

                    } else {
                        mat.release();
                    }
                }

                zip.closeEntry();
            }

        } catch (Exception e) {
            e.printStackTrace();
            releaseTemplates();
            return false;
        }

        return cardCount == 54 && starCount == 2;
    }

    private String getFileName(String path) {
        int index = path.lastIndexOf('/');
        String name = index >= 0
                ? path.substring(index + 1)
                : path;

        int dot = name.lastIndexOf('.');
        return dot >= 0
                ? name.substring(0, dot)
                : name;
    }

    /**
     * 获取牌面模板的副本。
     * 使用完毕后，调用者需要 release()。
     */
    public synchronized Mat getCardTemplate(String cardCode) {
        Mat mat = cardTemplates.get(cardCode);

        return mat == null ? null : mat.clone();
    }

    /**
     * 获取星标模板的副本。
     * 参数使用 blue 或 yellow。
     */
    public synchronized Mat getStarTemplate(String starColor) {
        Mat mat = starTemplates.get(starColor);

        return mat == null ? null : mat.clone();
    }

    public synchronized int getCardCount() {
        return cardTemplates.size();
    }

    public synchronized int getStarCount() {
        return starTemplates.size();
    }

    /**
     * 释放全部模板占用的 OpenCV 内存。
     */
    public synchronized void releaseTemplates() {
        for (Mat mat : cardTemplates.values()) {
            if (mat != null) {
                mat.release();
            }
        }

        for (Mat mat : starTemplates.values()) {
            if (mat != null) {
                mat.release();
            }
        }

        cardTemplates.clear();
        starTemplates.clear();
    }
}
