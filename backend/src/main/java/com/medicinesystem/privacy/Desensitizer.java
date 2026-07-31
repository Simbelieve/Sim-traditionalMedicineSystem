package com.medicinesystem.privacy;

import java.util.regex.Pattern;

/**
 * 隐私脱敏：避免日志/响应中出现电话、邮箱、证件号等敏感信息。
 * 说明：这里只做基础模式替换，实际项目可按数据分布扩展规则。
 */
public class Desensitizer {

    // 简化电话号匹配：允许带/不带 +86，匹配常见 11 位手机号
    private static final Pattern PHONE = Pattern.compile("(\\+?86)?(\\d{3})\\d{4}(\\d{2})");
    private static final Pattern EMAIL = Pattern.compile("([a-zA-Z0-9._%+-]+)@([a-zA-Z0-9.-]+\\.[a-zA-Z]{2,})");
    // 简化身份证号匹配：前6位 + 中8位 + 后4位
    private static final Pattern ID_CARD = Pattern.compile("(\\d{6})\\d{8}(\\d{4})");

    public static String desensitize(String input) {
        if (input == null) {
            return null;
        }
        String v = input;

        // 电话：仅保留前缀和少量尾部信息
        v = PHONE.matcher(v).replaceAll(match -> {
            String prefix = match.group(2); // 前三位
            String tail = match.group(3);   // 后两位
            return "***" + prefix + "***" + tail;
        });

        // 邮箱：用户名保留首字符，其余脱敏，域名整段脱敏
        v = EMAIL.matcher(v).replaceAll(match -> {
            String user = match.group(1);
            String domain = match.group(2);
            String first = (user == null || user.isEmpty()) ? "*" : user.substring(0, 1);
            return first + "***@***";
        });

        // 身份证：中间8位脱敏
        v = ID_CARD.matcher(v).replaceAll(match -> {
            String head = match.group(1);
            String tail = match.group(2);
            return head + "********" + tail;
        });

        return v;
    }
}

