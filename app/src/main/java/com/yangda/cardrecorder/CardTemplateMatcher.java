package com.yangda.cardrecorder;

import android.graphics.Bitmap;

import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Multi-scale matcher for the 54 rank-and-suit corner templates.
 *
 * This class is deliberately separate from the legacy point-only detector.
 * It returns candidate card codes and confidence values; callers must apply
 * temporal confirmation before changing the card counter.
 */
public final class CardTemplateMatcher {
    private static final String[] SUITS = {"C", "D", "H", "S"};
    private static final String[] RANKS = {
            "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A"
    };
    private static final double[] SCALES = {0.70, 0.82, 0.94, 1.06, 1.18};
    private static final int MAX_PEAKS_PER_TEMPLATE = 4;

    private CardTemplateMatcher() {
    }

    public static List<CardMatchResult> recognize(
            Bitmap bitmap, CardTemplateRecognizer templates, double threshold) {
        List<CardMatchResult> candidates = new ArrayList<>();
        if (bitmap == null || templates == null || bitmap.isRecycled()) {
            return candidates;
        }

        Mat sourceRgba = new Mat();
        Mat sourceGray = new Mat();
        Utils.bitmapToMat(bitmap, sourceRgba);
        toGray(sourceRgba, sourceGray);

        try {
            for (String suit : SUITS) {
                for (String rank : RANKS) {
                    addTemplateMatches(candidates, sourceGray, templates,
                            suit + rank, threshold);
                }
            }
            addTemplateMatches(candidates, sourceGray, templates, "BJ", threshold);
            addTemplateMatches(candidates, sourceGray, templates, "RJ", threshold);
        } finally {
            sourceRgba.release();
            sourceGray.release();
        }

        Collections.sort(candidates, new Comparator<CardMatchResult>() {
            @Override
            public int compare(CardMatchResult a, CardMatchResult b) {
                return Double.compare(b.confidence, a.confidence);
            }
        });

        List<CardMatchResult> accepted = new ArrayList<>();
        for (CardMatchResult candidate : candidates) {
            boolean duplicate = false;
            for (CardMatchResult existing : accepted) {
                if (intersectionOverUnion(candidate, existing) > 0.35) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                accepted.add(candidate);
            }
        }
        return accepted;
    }

    private static void addTemplateMatches(List<CardMatchResult> output,
                                           Mat sourceGray,
                                           CardTemplateRecognizer templates,
                                           String code,
                                           double threshold) {
        Mat template = templates.getCardTemplate(code);
        if (template == null || template.empty()) {
            if (template != null) template.release();
            return;
        }

        Mat templateGray = new Mat();
        toGray(template, templateGray);
        template.release();

        try {
            for (double scale : SCALES) {
                int width = Math.max(1, (int) Math.round(templateGray.cols() * scale));
                int height = Math.max(1, (int) Math.round(templateGray.rows() * scale));
                if (width < 4 || height < 4
                        || width > sourceGray.cols() || height > sourceGray.rows()) {
                    continue;
                }

                Mat resized = new Mat();
                Imgproc.resize(templateGray, resized, new Size(width, height));
                Mat matchMap = new Mat();
                Imgproc.matchTemplate(sourceGray, resized, matchMap,
                        Imgproc.TM_CCOEFF_NORMED);

                try {
                    for (int peak = 0; peak < MAX_PEAKS_PER_TEMPLATE; peak++) {
                        Core.MinMaxLocResult best = Core.minMaxLoc(matchMap);
                        if (best.maxVal < threshold) break;

                        output.add(new CardMatchResult(code, best.maxVal,
                                (int) best.maxLoc.x, (int) best.maxLoc.y,
                                width, height));

                        int left = Math.max(0, (int) best.maxLoc.x - width / 2);
                        int top = Math.max(0, (int) best.maxLoc.y - height / 2);
                        int right = Math.min(matchMap.cols(),
                                (int) best.maxLoc.x + width / 2 + 1);
                        int bottom = Math.min(matchMap.rows(),
                                (int) best.maxLoc.y + height / 2 + 1);
                        if (right <= left || bottom <= top) break;

                        Mat suppressed = matchMap.submat(
                                new Rect(left, top, right - left, bottom - top));
                        suppressed.setTo(new Scalar(-1));
                        suppressed.release();
                    }
                } finally {
                    matchMap.release();
                    resized.release();
                }
            }
        } finally {
            templateGray.release();
        }
    }

    private static void toGray(Mat source, Mat destination) {
        if (source.channels() == 1) {
            source.copyTo(destination);
        } else if (source.channels() == 4) {
            Imgproc.cvtColor(source, destination, Imgproc.COLOR_RGBA2GRAY);
        } else {
            Imgproc.cvtColor(source, destination, Imgproc.COLOR_BGR2GRAY);
        }
    }

    private static double intersectionOverUnion(CardMatchResult a,
                                                CardMatchResult b) {
        int left = Math.max(a.x, b.x);
        int top = Math.max(a.y, b.y);
        int right = Math.min(a.x + a.width, b.x + b.width);
        int bottom = Math.min(a.y + a.height, b.y + b.height);
        int intersection = Math.max(0, right - left) * Math.max(0, bottom - top);
        double union = (double) a.width * a.height
                + (double) b.width * b.height - intersection;
        return union <= 0 ? 0 : intersection / union;
    }
}
