package com.wozai.shibie.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

/**
 * 行内字位标定：把"按字符宽度比例估算"的字位置，用像素列投影吸附到真实字形间隙。
 *
 * 为什么需要它：
 * OCR 引擎只回一整行的外框，不回逐字坐标。老做法是拿行框宽度按字符权重（中日韩宽字符记 2、
 * 其余记 1）等比切分，误差有两个来源——行框左右常带留白、行内混排半角字符（SQL / Solr /
 * Elasticsearch）的实际宽度远大于权重估计，于是越往行尾偏得越多，框会落到旁边的字上。
 *
 * 这里的做法：
 *   1) 只在该行框内做列投影，跳过透明像素，用行内 Otsu 阈值判墨；
 *   2) 把"有墨的列"连成前景段，段起点天然落在字与字的间隙上；
 *   3) 若前景段数正好等于该行字符数，直接一对一映射（最准）；
 *      否则按权重逐字推进，并在每个字符起点处把漂移吸附到最近的前景段起点。
 *
 * 失败（读不出字、投影全空）返回 null，由调用方退回原来的比例估算，不影响既有行为。
 */
public final class GlyphGrid {

    private final int width;
    private final int height;
    /** 灰度值，行优先；0-255。 */
    private final int[] gray;
    /** 行内 Otsu 阈值：灰度 <= threshold 视为墨。 */
    private final int threshold;
    /** 行框 → 前景段，缓存一次识别内重复的行。 */
    private final Map<String, List<int[]>> rowCache = new HashMap<>();

    private GlyphGrid(int width, int height, int[] gray, int threshold) {
        this.width = width;
        this.height = height;
        this.gray = gray;
        this.threshold = threshold;
    }

    /** 解码失败返回 null（调用方退回比例估算即可）。 */
    public static GlyphGrid of(byte[] png) {
        if (png == null || png.length == 0) {
            return null;
        }
        BufferedImage image = null;
        try {
            image = ImageIO.read(new ByteArrayInputStream(png));
        } catch (Exception e) {
            return null;
        }
        if (image == null) {
            return null;
        }
        int w = image.getWidth();
        int h = image.getHeight();
        if (w < 8 || h < 8) {
            return null;
        }
        int[] gray = new int[w * h];
        int[] hist = new int[256];
        // 一次性取整张像素：逐像素 getRGB 是 JNI 调用，40 万次会白吃两百毫秒
        int[] pixels = new int[w * h];
        image.getRGB(0, 0, w, h, pixels, 0, w);
        for (int i = 0; i < pixels.length; i++) {
            int rgb = pixels[i];
            int alpha = (rgb >>> 24) & 0xFF;
            int v;
            if (alpha < 32) {
                // 透明处当作背景，不参与投影
                v = 255;
            } else {
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                v = (r * 299 + g * 587 + b * 114) / 1000;
            }
            gray[i] = v;
            hist[v]++;
        }
        return new GlyphGrid(w, h, gray, otsu(hist, w * h));
    }

    /**
     * 在行框内标定 [startChar, endChar) 这段字的横向位置。
     * 返回 {相对行框左边的偏移, 宽度}，单位像素；标定不出来返回 null。
     */
    public int[] refine(int lineX, int lineY, int lineW, int lineH,
                        String text, int startChar, int endChar) {
        if (text == null || text.isEmpty() || endChar <= startChar || lineW < 8 || lineH < 6) {
            return null;
        }
        int x0 = Math.max(0, lineX);
        int y0 = Math.max(0, lineY);
        int x1 = Math.min(width - 1, lineX + lineW - 1);
        int y1 = Math.min(height - 1, lineY + lineH - 1);
        int cw = x1 - x0 + 1;
        int ch = y1 - y0 + 1;
        if (cw < 8 || ch < 6) {
            return null;
        }

        // 1) 列投影 + 前景段（同一行框被多个命中项复用时走缓存）
        List<int[]> spans = rowSpans(lineX, lineY, x0, y0, x1, y1, cw, ch);
        if (spans.isEmpty()) {
            return null;
        }
        int textL = spans.get(0)[0];
        int textR = spans.get(spans.size() - 1)[1];
        if (textR - textL + 1 < 4) {
            return null;
        }

        // 3) 码点与权重
        int[] cps = text.codePoints().toArray();
        int n = cps.length;
        if (n == 0) {
            return null;
        }
        double[] weights = new double[n];
        double total = 0;
        for (int k = 0; k < n; k++) {
            weights[k] = unitWidth(cps[k]);
            total += weights[k];
        }
        if (total <= 0) {
            return null;
        }

        int cpStart = text.codePointCount(0, Math.min(startChar, text.length()));
        int cpEnd = text.codePointCount(0, Math.min(endChar, text.length()));
        if (cpEnd <= cpStart || cpStart >= n) {
            return null;
        }
        if (cpEnd > n) {
            cpEnd = n;
        }

        int off;
        int wid;
        if (spans.size() == n) {
            // 理想情况：一个字一个前景段，直接用段边界
            off = spans.get(cpStart)[0];
            wid = spans.get(cpEnd - 1)[1] - spans.get(cpStart)[0] + 1;
        } else {
            // 混排情况：按权重推进，逐字把漂移吸附到最近的段起点
            double textW = textR - textL + 1;
            double unitW = textW / total;

            double[] pos = new double[n + 1];
            double cursor = textL;
            int segPtr = 0;
            for (int k = 0; k < n; k++) {
                while (segPtr < spans.size() && spans.get(segPtr)[0] < cursor - unitW * 0.6) {
                    segPtr++;
                }
                if (segPtr < spans.size()) {
                    double d = spans.get(segPtr)[0] - cursor;
                    if (Math.abs(d) <= unitW * 0.6) {
                        cursor = spans.get(segPtr)[0];
                    }
                }
                pos[k] = cursor;
                cursor += weights[k] * unitW;
            }
            pos[n] = Math.min(cursor, textR + 1);

            double s = pos[cpStart];
            double e = pos[cpEnd];
            if (cpEnd == n) {
                // 末字右界对齐到段终点，避免框尾吃掉半个右邻字
                e = textR + 1;
            }
            s = Math.max(textL, s);
            e = Math.min(textR + 1, e);
            if (e <= s) {
                return null;
            }
            off = (int) Math.round(s);
            wid = (int) Math.round(e - s);
        }

        if (wid < 2) {
            return null;
        }
        // off 以 x0 为基准，换回"相对行框左边"
        off += (x0 - lineX);
        return new int[] { Math.max(0, off), wid };
    }

    /**
     * 诊断用：返回该行框的 {前景段数, 文字左界, 文字右界}，相对 x0。
     * 不参与生产逻辑，只为看清"框内到底有几个字形段"。
     */
    public int[] rowStats(int lineX, int lineY, int lineW, int lineH) {
        int x0 = Math.max(0, lineX);
        int y0 = Math.max(0, lineY);
        int x1 = Math.min(width - 1, lineX + lineW - 1);
        int y1 = Math.min(height - 1, lineY + lineH - 1);
        int cw = x1 - x0 + 1;
        int ch = y1 - y0 + 1;
        if (cw < 8 || ch < 6) {
            return null;
        }
        List<int[]> spans = rowSpans(lineX, lineY, x0, y0, x1, y1, cw, ch);
        if (spans.isEmpty()) {
            return new int[] { 0, 0, 0 };
        }
        return new int[] { spans.size(), spans.get(0)[0], spans.get(spans.size() - 1)[1] };
    }

    /**
     * 行框内的前景段（相对 x0 的像素列区间）。
     * 同一行里有多个命中词时会重复调用，按行框缓存一份，避免重复投影。
     */
    private List<int[]> rowSpans(int lineX, int lineY, int x0, int y0, int x1, int y1, int cw, int ch) {
        String key = lineX + "," + lineY + "," + cw + "," + ch;
        List<int[]> cached = rowCache.get(key);
        if (cached != null) {
            return cached;
        }

        int[] col = new int[cw];
        for (int y = y0; y <= y1; y++) {
            int base = y * width;
            for (int x = x0; x <= x1; x++) {
                if (gray[base + x] <= threshold) {
                    col[x - x0]++;
                }
            }
        }

        // 门槛取行高的 10%，挡住噪点与细边
        int minInk = Math.max(1, (int) Math.round(ch * 0.10));
        List<int[]> spans = new ArrayList<>();
        int i = 0;
        while (i < cw) {
            if (col[i] < minInk) {
                i++;
                continue;
            }
            int s = i;
            while (i < cw && col[i] >= minInk) {
                i++;
            }
            spans.add(new int[] { s, i - 1 });
        }
        rowCache.put(key, spans);
        return spans;
    }

    /** 东亚宽字符判定（East Asian Width 的近似实现），与匹配层口径保持一致。 */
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

    /** 行内 Otsu：深字浅底的图上把墨与底分开。 */
    private static int otsu(int[] hist, int total) {
        double sum = 0;
        for (int t = 0; t < 256; t++) {
            sum += (double) t * hist[t];
        }
        double sumB = 0;
        int wB = 0;
        double best = -1;
        int threshold = 160;
        for (int t = 0; t < 256; t++) {
            wB += hist[t];
            if (wB == 0) {
                continue;
            }
            int wF = total - wB;
            if (wF == 0) {
                break;
            }
            sumB += (double) t * hist[t];
            double mB = sumB / wB;
            double mF = (sum - sumB) / wF;
            double between = (double) wB * wF * (mB - mF) * (mB - mF);
            if (between > best) {
                best = between;
                threshold = t;
            }
        }
        return threshold;
    }
}
