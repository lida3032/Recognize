package com.wozai.shibie.entity;

import java.util.List;

/**
 * 一条可识别内容：文本 + 是否启用 + 框选范围。
 *
 * scope：
 *   LINE —— 命中后框住整行（默认，老数据没有这个字段时按 LINE 处理）
 *   WORD —— 命中后只框住命中的那几个字（引擎只给行框，坐标由 MatchService 按字符宽度估算）
 */
public record CfgKeywordItem(String text, boolean enabled, String scope) {

    public static final String SCOPE_LINE = "LINE";
    public static final String SCOPE_WORD = "WORD";

    public CfgKeywordItem {
        text = text == null ? null : text.trim();
        scope = normalizeScope(scope);
    }

    /** 兼容只有 text + enabled 的旧构造（默认整行）。 */
    public CfgKeywordItem(String text, boolean enabled) {
        this(text, enabled, SCOPE_LINE);
    }

    public static String normalizeScope(String scope) {
        return SCOPE_WORD.equalsIgnoreCase(scope == null ? "" : scope.trim()) ? SCOPE_WORD : SCOPE_LINE;
    }

    public boolean wordScope() {
        return SCOPE_WORD.equals(scope);
    }

    /** 只取启用项的文本，供匹配层使用。 */
    public static List<String> enabledTexts(List<CfgKeywordItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        return items.stream()
                .filter(item -> item != null && item.enabled() && item.text() != null && !item.text().isBlank())
                .map(item -> item.text().trim())
                .toList();
    }
}
