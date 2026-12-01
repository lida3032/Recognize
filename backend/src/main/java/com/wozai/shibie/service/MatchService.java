package com.wozai.shibie.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.IntStream;

import org.springframework.stereotype.Service;

import com.benjaminwan.ocrlibrary.Point;
import com.benjaminwan.ocrlibrary.TextBlock;
import com.wozai.shibie.common.BizException;
import com.wozai.shibie.common.ErrorCode;
import com.wozai.shibie.entity.CfgKeywordItem;

/**
 * 业务层：把文本块按规则筛出命中项，并把四点多边形归一成左上角 + 宽高。
 * 不碰 HTTP、不碰 OCR 引擎。
 *
 * 多条目规则：一行里可以命中多条，每条各自产出一个命中项（不再取"最靠前的那条"）。
 * 同一个词在一行里出现多次时，每个出现位置也各产出一条（WORD 模式）；LINE 模式仍每块每词一条，
 * 避免同一行被叠上多个完全相同的整行框。
 * 每条带自己的框选范围：
 *   LINE —— 框住整行；
 *   WORD —— 只框住命中的那几个字。引擎只返回行框，因此按字符单位宽度（中日韩等宽字符记 2、
 *            其余记 1）估算词在行内的横向占比，再切出行框的一段。这是估算，不是引擎给的字框。
 */
@Service
public class MatchService {

    /**
     * 规则：一组关键词（或正则）+ 整组统一的匹配方式与大小写开关。
     * colorIndexes / scopes 与 keywords 一一对应，指明每个词在配置列表里的原始位置与框选范围。
     */
    public record Rule(List<String> keywords, List<Integer> colorIndexes, List<String> scopes,
                       String matchType, boolean caseInsensitive) {

        public Rule(List<String> keywords, List<Integer> colorIndexes, String matchType, boolean caseInsensitive) {
            this(keywords, colorIndexes, defaultScopes(keywords == null ? 0 : keywords.size()), matchType, caseInsensitive);
        }

        public static Rule of(List<String> keywords, String matchType, boolean caseInsensitive) {
            return new Rule(keywords, sequentialIndexes(keywords.size()), defaultScopes(keywords.size()),
                    matchType, caseInsensitive);
        }

        public static Rule of(List<String> keywords, List<Integer> colorIndexes, List<String> scopes,
                              String matchType, boolean caseInsensitive) {
            return new Rule(keywords, colorIndexes, scopes, matchType, caseInsensitive);
        }

        public static Rule single(String keyword, String matchType, boolean caseInsensitive) {
            return of(List.of(keyword), matchType, caseInsensitive);
        }

        private static List<Integer> sequentialIndexes(int size) {
            return IntStream.range(0, size).boxed().toList();
        }

        private static List<String> defaultScopes(int size) {
            return IntStream.range(0, size).mapToObj(i -> CfgKeywordItem.SCOPE_LINE).toList();
        }
    }

    /**
     * 命中项：坐标是图片像素坐标（相对传入图左上角）。
     * matched = 命中的那条文本，colorIndex = 它在配置列表里的位置（从 0 起），scope = 框的范围。
     */
    public record Hit(String text, int x, int y, int w, int h, float score,
                      String matched, int colorIndex, String scope) {
    }

    /**
     * 字位微调：只作用在"只框词"的框上。
     * offsetX = 左右平移像素；offsetY = 上下平移像素；
     * scaleX = 以行框左边为原点把词位横向缩放（1.0 不动）。
     * 默认值等价于不改动。
     */
    public record Adjust(int offsetX, int offsetY, double scaleX) {
        public static final Adjust NONE = new Adjust(0, 0, 1.0d);

        public Adjust(int offsetX, double scaleX) {
            this(offsetX, 0, scaleX);
        }
    }

    public List<Hit> match(List<TextBlock> blocks, Rule rule) {
        return match(blocks, rule, null, Adjust.NONE);
    }

    /**
     * grid 不为空时，WORD 模式的字位优先用像素列投影标定（更准）；标定失败再退回比例估算。
     * LINE 模式不受影响，始终框整行。
     */
    public List<Hit> match(List<TextBlock> blocks, Rule rule, GlyphGrid grid) {
        return match(blocks, rule, grid, Adjust.NONE);
    }

    public List<Hit> match(List<TextBlock> blocks, Rule rule, GlyphGrid grid, Adjust adjust) {
        List<String> keywords = rule.keywords() == null
                ? List.of()
                : rule.keywords().stream()
                        .filter(keyword -> keyword != null && !keyword.isBlank())
                        .map(String::trim)
                        .toList();
        if (keywords.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "识别内容为空");
        }
        if (rule.scopes() != null && rule.scopes().size() != keywords.size()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "scopes 与 keywords 数量不一致");
        }

        List<Integer> marks = rule.colorIndexes() != null && rule.colorIndexes().size() == keywords.size()
                ? rule.colorIndexes()
                : IntStream.range(0, keywords.size()).boxed().toList();
        List<String> scopes = rule.scopes() != null && rule.scopes().size() == keywords.size()
                ? rule.scopes()
                : IntStream.range(0, keywords.size()).mapToObj(i -> CfgKeywordItem.SCOPE_LINE).toList();

        boolean regex = "REGEX".equalsIgnoreCase(rule.matchType());
        List<Pattern> patterns = regex ? compileAll(keywords, rule.caseInsensitive()) : null;
        List<String> needles = rule.caseInsensitive()
                ? keywords.stream().map(keyword -> keyword.toLowerCase()).toList()
                : keywords;

        List<Hit> hits = new ArrayList<>();
        if (blocks == null) {
            return hits;
        }
        for (TextBlock block : blocks) {
            String text = block.getText();
            if (text == null || text.isEmpty()) {
                continue;
            }
            String lower = rule.caseInsensitive() ? text.toLowerCase() : text;
            for (int i = 0; i < keywords.size(); i++) {
                // 找出这个词在这一行里的所有出现区间：同一个词出现多次要各出一条
                List<int[]> spans = new ArrayList<>();
                if (regex) {
                    Matcher matcher = patterns.get(i).matcher(text);
                    while (matcher.find()) {
                        if (matcher.end() > matcher.start()) {
                            spans.add(new int[] { matcher.start(), matcher.end() });
                        }
                    }
                } else {
                    String needle = needles.get(i);
                    if (needle.isEmpty()) {
                        continue;
                    }
                    int at = lower.indexOf(needle);
                    while (at >= 0) {
                        spans.add(new int[] { at, at + needle.length() });
                        at = lower.indexOf(needle, at + needle.length());
                    }
                }
                if (spans.isEmpty()) {
                    continue;
                }

                String scope = scopes.get(i);
                if (CfgKeywordItem.SCOPE_WORD.equals(scope)) {
                    for (int[] span : spans) {
                        hits.add(toHit(block, keywords.get(i), marks.get(i), scope, span[0], span[1], grid, adjust));
                    }
                } else {
                    // 整行模式下同一块只出一条，否则同一行会被叠一个同样的整行框
                    int[] first = spans.get(0);
                    hits.add(toHit(block, keywords.get(i), marks.get(i), scope, first[0], first[1], grid, adjust));
                }
            }
        }
        return hits;
    }

    private List<Pattern> compileAll(List<String> keywords, boolean caseInsensitive) {
        List<Pattern> patterns = new ArrayList<>(keywords.size());
        int flags = caseInsensitive ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
        for (String keyword : keywords) {
            try {
                patterns.add(Pattern.compile(keyword, flags));
            } catch (PatternSyntaxException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "正则不合法：" + e.getDescription());
            }
        }
        return patterns;
    }

    private Hit toHit(TextBlock block, String matched, int colorIndex, String scope, int startChar, int endChar,
                      GlyphGrid grid, Adjust adjust) {
        String text = block.getText();
        List<Point> points = block.getBoxPoint();
        if (points == null || points.isEmpty()) {
            return new Hit(text, 0, 0, 0, 0, block.getBoxScore(), matched, colorIndex, scope);
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (Point point : points) {
            minX = Math.min(minX, point.getX());
            minY = Math.min(minY, point.getY());
            maxX = Math.max(maxX, point.getX());
            maxY = Math.max(maxY, point.getY());
        }
        int lineW = maxX - minX;
        int lineH = maxY - minY;

        if (CfgKeywordItem.SCOPE_WORD.equals(scope) && lineW > 0 && endChar > startChar) {
            // 先用像素列投影标定字位（准），标不出来再退回按字符宽度占比估算
            int[] span = grid == null
                    ? null
                    : grid.refine(minX, minY, lineW, lineH, text, startChar, endChar);
            if (span == null) {
                span = spanOf(text, startChar, endChar, lineW);
            }
            if (span != null && span[1] > 0) {
                // 字位微调：以行框左边为原点缩放词位，再整体平移
                int sx = (int) Math.round(span[0] * adjust.scaleX()) + adjust.offsetX();
                int sw = (int) Math.round(span[1] * adjust.scaleX());
                if (sw < 1) {
                    sw = 1;
                }
                if (sx < 0) {
                    sx = 0;
                }
                int sy = minY + adjust.offsetY();
                if (sy < 0) {
                    sy = 0;
                }
                return new Hit(text, minX + sx, sy, sw, lineH, block.getBoxScore(),
                        matched, colorIndex, scope);
            }
        }
        return new Hit(text, minX, minY, lineW, lineH, block.getBoxScore(), matched, colorIndex, scope);
    }

    /**
     * 估算某段文字在给定宽度内的横向区间：返回 {偏移, 宽度}，单位像素。
     * 按"字符单位宽度"占比切分——东亚全角按 2、其他按 1。比例字体下会有几像素误差。
     * 供 WordRefiner 在二次 OCR 的小块里复用（块越窄，误差越小）。
     */
    static int[] spanOf(String text, int startChar, int endChar, int width) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        double total = 0;
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            total += unitWidth(cp);
            i += Character.charCount(cp);
        }
        if (total <= 0) {
            return null;
        }

        double before = 0;
        i = 0;
        while (i < startChar && i < text.length()) {
            int cp = text.codePointAt(i);
            before += unitWidth(cp);
            i += Character.charCount(cp);
        }

        double inside = 0;
        i = startChar;
        while (i < endChar && i < text.length()) {
            int cp = text.codePointAt(i);
            inside += unitWidth(cp);
            i += Character.charCount(cp);
        }
        if (inside <= 0) {
            return null;
        }

        int offset = (int) Math.round(width * (before / total));
        int w = (int) Math.round(width * (inside / total));
        if (offset < 0) {
            offset = 0;
        }
        if (offset + w > width) {
            w = Math.max(1, width - offset);
        }
        return new int[] { offset, Math.max(1, w) };
    }

    /** 东亚宽字符判定（East Asian Width 的近似实现）。 */
    private static double unitWidth(int cp) {
        boolean wide = (cp >= 0x1100 && (
                cp <= 0x115F
                || cp == 0x2329 || cp == 0x232A
                || (cp >= 0x2E80 && cp <= 0xA4CF && cp != 0x303F)
                || (cp >= 0xAC00 && cp <= 0xD7A3)
                || (cp >= 0xF900 && cp <= 0xFAFF)
                || (cp >= 0xFE10 && cp <= 0xFE19)
                || (cp >= 0xFE30 && cp <= 0xFE6F)
                || (cp >= 0xFF00 && cp <= 0xFF60)
                || (cp >= 0xFFE0 && cp <= 0xFFE6)
                || (cp >= 0x20000 && cp <= 0x3FFFD)));
        return wide ? 2 : 1;
    }
}
