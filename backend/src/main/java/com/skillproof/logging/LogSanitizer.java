package com.skillproof.logging;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * 日志脱敏：字段级白名单 + 值级掩码。任何进入日志/审计的 detail 都会先经过这里。
 */
@Component
public class LogSanitizer {

    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "passwd", "pwd", "passwordhash",
            "token", "accesstoken", "refreshtoken", "idtoken",
            "authorization", "cookie", "setcookie",
            "secret", "clientsecret", "apikey", "accesskey", "secretkey",
            "sessionid", "jwt", "idcard", "phone", "email", "bankcard");

    private static final Pattern EMAIL = Pattern.compile("([A-Za-z0-9._%+-]+)@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._-]+");
    private static final Pattern CN_MOBILE = Pattern.compile("(?<!\\d)(1[3-9]\\d{9})(?!\\d)");

    public boolean isSensitiveKey(String key) {
        return key != null && SENSITIVE_KEYS.contains(key.toLowerCase().replace("_", ""));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> sanitizeDetail(Map<String, Object> detail) {
        if (detail == null || detail.isEmpty()) {
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : detail.entrySet()) {
            String key = e.getKey();
            if (isSensitiveKey(key)) {
                out.put(key, "******");
                continue;
            }
            Object value = e.getValue();
            if (value instanceof Map<?, ?> map) {
                out.put(key, sanitizeDetail((Map<String, Object>) map));
            } else if (value instanceof List<?> list) {
                List<Object> items = new ArrayList<>();
                for (Object item : list) {
                    items.add(item instanceof Map<?, ?> m ? sanitizeDetail((Map<String, Object>) m) : item);
                }
                out.put(key, items);
            } else {
                out.put(key, sanitizeValue(key, value));
            }
        }
        return out;
    }

    private Object sanitizeValue(String key, Object value) {
        if (value == null) {
            return null;
        }
        String k = key.toLowerCase();
        if (value instanceof Number || value instanceof Boolean) {
            return value;
        }
        String text = String.valueOf(value);
        return switch (k) {
            case "username", "usernameMasked" -> maskUsername(text);
            case "studentno" -> maskStudentNo(text);
            case "ip", "clientip" -> maskIp(text);
            case "email" -> maskEmail(text);
            case "phone" -> maskPhone(text);
            case "idcard" -> maskIdCard(text);
            case "bankcard" -> maskBankCard(text);
            default -> sanitizeText(text);
        };
    }

    public String sanitizeText(String text) {
        if (text == null) {
            return null;
        }
        String s = BEARER.matcher(text).replaceAll("Bearer ******");
        s = EMAIL.matcher(s).replaceAll(m -> maskEmail(m.group()));
        s = CN_MOBILE.matcher(s).replaceAll(m -> maskPhone(m.group()));
        return s;
    }

    public String maskUsername(String username) {
        if (username == null) {
            return null;
        }
        int len = username.length();
        if (len <= 2) {
            return "******";
        }
        if (len <= 6) {
            return username.charAt(0) + "****" + username.charAt(len - 1);
        }
        return username.substring(0, Math.min(4, len - 2)) + "****" + username.substring(len - 2);
    }

    public String maskStudentNo(String studentNo) {
        return maskUsername(studentNo);
    }

    public String maskIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        if (ip.contains(".")) {
            String[] parts = ip.split("\\.");
            if (parts.length == 4) {
                return parts[0] + "." + parts[1] + "." + parts[2] + ".*";
            }
        }
        return "****";
    }

    public String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "******";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    public String maskEmail(String email) {
        if (email == null || email.indexOf('@') <= 0) {
            return "******";
        }
        int at = email.indexOf('@');
        return email.charAt(0) + "***" + email.substring(at);
    }

    public String maskIdCard(String idCard) {
        if (idCard == null || idCard.length() < 8) {
            return "******";
        }
        return idCard.substring(0, 3) + "***********" + idCard.substring(idCard.length() - 4);
    }

    public String maskBankCard(String card) {
        if (card == null || card.length() < 8) {
            return "******";
        }
        return "**** **** **** " + card.substring(card.length() - 4);
    }

    public String maskToken(String token) {
        return token == null ? null : "******";
    }
}