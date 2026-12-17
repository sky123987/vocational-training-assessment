package com.skillproof.service.ai;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.skillproof.domain.ScoreItem;

/**
 * 评分指纹：rubricVersion + 当前总分 + 逐项分数（按 dimensionCode::itemCode 排序）的 SHA-256。
 * 教师复核改分后指纹变化，用于判定旧 AI 复盘是否过期。
 */
public final class AiReviewFingerprint {

    private AiReviewFingerprint() {
    }

    public static String compute(Integer rubricVersion, Double totalScore, List<ScoreItem> items) {
        StringBuilder sb = new StringBuilder();
        sb.append("v=").append(rubricVersion == null ? 0 : rubricVersion);
        sb.append("|t=").append(totalScore == null ? "-" : fmt(totalScore));
        if (items != null) {
            List<ScoreItem> sorted = new ArrayList<>(items);
            sorted.sort(Comparator.comparing(it ->
                    (it.getDimensionCode() == null ? "" : it.getDimensionCode()) + "::"
                            + (it.getItemCode() == null ? "" : it.getItemCode())));
            for (ScoreItem it : sorted) {
                sb.append('|').append(it.getDimensionCode()).append("::").append(it.getItemCode())
                        .append('=').append(it.getScore() == null ? "-" : fmt(it.getScore()));
            }
        }
        return sha256(sb.toString());
    }

    /** 当前指纹非空且与存档不一致，或存档指纹为空（历史数据）时视为过期。 */
    public static boolean isExpired(String storedFingerprint, String currentFingerprint) {
        if (currentFingerprint == null) {
            return false;
        }
        return storedFingerprint == null || !storedFingerprint.equals(currentFingerprint);
    }

    private static String fmt(double v) {
        return String.valueOf(Math.round(v * 10.0) / 10.0);
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("指纹计算失败", e);
        }
    }
}