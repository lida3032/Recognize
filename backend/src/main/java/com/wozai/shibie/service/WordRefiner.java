package com.wozai.shibie.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

import org.springframework.stereotype.Service;

import com.benjaminwan.ocrlibrary.Point;
import com.benjaminwan.ocrlibrary.TextBlock;
import com.wozai.shibie.entity.CfgKeywordItem;
import com.wozai.shibie.service.MatchService.Adjust;
import com.wozai.shibie.service.MatchService.Hit;
import com.wozai.shibie.service.MatchService.Rule;

/**
 * A 方案：局部二次 OCR 精定位。
 *
 * 初次命中是"整行框 + 推算词位"，这里把该词所在的一条窄带重新裁出来、放大后再跑一次 OCR，
 * 用检测器自己给出的块框替换推算框——把"估"换成"测"。
 *
 * 三条硬约束：
 *   1. 只处理"只框词"的命中，整行命中一个像素都不动；
 *   2. 识别不到该词、或结果与原框差太远，一律保留原框，绝不返回更差的结果；
 *   3. 二次 OCR 的临时图只在内存里转 PNG，不落盘（走 OcrService 已有的临时文件机制并立即删除）。
 */
@Service
public class WordRefiner {

    /** 放大倍数：小字直接送 OCR 容易连字，放大 2 倍识别率明显更高。 */
    private static final int UPSCALE = 2;
    /** 左右各扩多少个词宽；第一轮窄、输了再放宽。 */
    private static final double PAD_RATIO = 0.85d;
    private static final double PAD_RATIO_WIDE = 1.7d;
    private static final int MIN_PAD = 10;

    private final OcrService ocrService;

    public WordRefiner(OcrService ocrService) {
        this.ocrService = ocrService;
    }

    public List<Hit> refine(byte[] png, List<Hit> hits, Rule rule, Adjust adjust) {
        if (png == null || hits == null || hits.isEmpty() || rule == null) {
            return hits;
        }
        boolean anyWord = false;
        for (Hit hit : hits) {
            if (CfgKeywordItem.SCOPE_WORD.equals(hit.scope())) {
                anyWord = true;
                break;
            }
        }
        if (!anyWord) {
            return hits;
        }
        BufferedImage image = decode(png);
        if (image == null) {
            return hits;
        }

        List<Hit> out = new ArrayList<>(hits.size());
        for (Hit hit : hits) {
            if (!CfgKeywordItem.SCOPE_WORD.equals(hit.scope())) {
                out.add(hit);
                continue;
            }
            Hit refined = null;
            try {
                refined = refineOne(image, hit, rule, adjust);
            } catch (Exception ignored) {
                // 精修是增强项，任何异常都退回原框
            }
            out.add(refined == null ? hit : refined);
        }
        return out;
    }

    private Hit refineOne(BufferedImage image, Hit hit, Rule rule, Adjust adjust) {
        if (hit.w() <= 0 || hit.h() <= 0 || hit.matched() == null || hit.matched().isBlank()) {
            return null;
        }
        int x0 = hit.x();
        int y0 = hit.y();
        int w = hit.w();
        int h = hit.h();

        double[] pads = { PAD_RATIO, PAD_RATIO_WIDE };
        for (double ratio : pads) {
            int padX = Math.max(MIN_PAD, (int) Math.round(w * ratio));
            int padY = Math.max(4, (int) Math.round(h * 0.32d));
            int cx0 = Math.max(0, x0 - padX);
            int cy0 = Math.max(0, y0 - padY);
            int cx1 = Math.min(image.getWidth(), x0 + w + padX);
            int cy1 = Math.min(image.getHeight(), y0 + h + padY);
            int cw = cx1 - cx0;
            int ch = cy1 - cy0;
            if (cw < 10 || ch < 10) {
                continue;
            }
            byte[] crop = upscalePng(image, cx0, cy0, cw, ch, UPSCALE);
            if (crop == null) {
                continue;
            }
            List<TextBlock> blocks;
            try {
                blocks = ocrService.read(crop);
            } catch (Exception e) {
                continue;
            }
            Hit result = pick(blocks, hit, rule, cx0, cy0);
            if (result != null) {
                return shift(tighten(image, result), adjust);
            }
        }
        return null;
    }

    /** 在二次 OCR 的块里挑"含该词"的那一块，并把词位换算回原图坐标。 */
    private Hit pick(List<TextBlock> blocks, Hit hit, Rule rule, int cx0, int cy0) {
        if (blocks == null || blocks.isEmpty()) {
            return null;
        }
        TextBlock chosen = null;
        int[] range = null;
        for (TextBlock block : blocks) {
            String text = block.getText();
            if (text == null || text.isEmpty()) {
                continue;
            }
            int[] r = locate(text, hit.matched(), rule);
            if (r != null) {
                chosen = block;
                range = r;
                break;
            }
        }
        if (chosen == null) {
            return null;
        }

        int[] box = bounds(chosen);
        if (box == null) {
            return null;
        }
        int bx0 = box[0];
        int by0 = box[1];
        int bx1 = box[2];
        int by1 = box[3];
        int blockW = bx1 - bx0;
        if (blockW < 2) {
            return null;
        }

        int[] span = MatchService.spanOf(chosen.getText(), range[0], range[1], blockW);
        if (span == null || span[1] < 1) {
            return null;
        }

        int nx = cx0 + (bx0 + span[0]) / UPSCALE;
        int ny = cy0 + by0 / UPSCALE;
        int nw = Math.max(1, span[1] / UPSCALE);
        int nh = Math.max(1, (by1 - by0) / UPSCALE);

        // 校验：宽度不能离谱、中心不能跑到别处，否则宁可用原框
        if (nw < hit.w() * 0.45d || nw > hit.w() * 1.9d) {
            return null;
        }
        int oldCenter = hit.x() + hit.w() / 2;
        int newCenter = nx + nw / 2;
        int tolerance = Math.max(hit.w(), 24) * 2;
        if (Math.abs(newCenter - oldCenter) > tolerance) {
            return null;
        }

        // 微调不在这里做：要等纵向收紧完成、坐标定稿后再平移（否则收紧会读错位置）
        return new Hit(chosen.getText(), nx, ny, nw, nh, chosen.getBoxScore(), hit.matched(),
                hit.colorIndex(), hit.scope());
    }

    /** 精修定稿后的最后一步：横向/纵向平移。宽度以检测器为准，不再施加缩放。 */
    private static Hit shift(Hit hit, Adjust adjust) {
        if (adjust == null) {
            return hit;
        }
        int nx = Math.max(0, hit.x() + adjust.offsetX());
        int ny = Math.max(0, hit.y() + adjust.offsetY());
        if (nx == hit.x() && ny == hit.y()) {
            return hit;
        }
        return new Hit(hit.text(), nx, ny, hit.w(), hit.h(), hit.score(), hit.matched(),
                hit.colorIndex(), hit.scope());
    }

    /**
     * 纵向收紧：OCR 的块框常把行距一起吃进去，框看起来上下都空一截。
     * 在窄框上下各放一点余量做行投影，只保留"墨迹连续"的那几行，让框贴着字身走。
     * 判不准（纯色区、空隙行、收出来过瘦/过胖）就原样返回。
     */
    private static Hit tighten(BufferedImage image, Hit hit) {
        int padY = Math.max(3, (int) Math.round(hit.h() * 0.45d));
        int y0 = Math.max(0, hit.y() - padY);
        int y1 = Math.min(image.getHeight() - 1, hit.y() + hit.h() + padY);
        int x0 = Math.max(0, hit.x() + 1);
        int x1 = Math.min(image.getWidth() - 1, hit.x() + hit.w() - 2);
        if (x1 - x0 < 4 || y1 - y0 < 6) {
            return hit;
        }

        int lo = 255;
        int hi = 0;
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                int v = gray(image.getRGB(x, y));
                if (v < lo) {
                    lo = v;
                }
                if (v > hi) {
                    hi = v;
                }
            }
        }
        if (hi - lo < 40) {
            return hit;
        }
        int thr = lo + (int) ((hi - lo) * 0.45d);
        int need = Math.max(2, (int) Math.round((x1 - x0) * 0.02d));

        boolean[] ink = new boolean[y1 - y0 + 1];
        for (int y = y0; y <= y1; y++) {
            int count = 0;
            for (int x = x0; x <= x1; x++) {
                if (gray(image.getRGB(x, y)) <= thr) {
                    count++;
                }
            }
            ink[y - y0] = count >= need;
        }

        int mid = hit.y() + hit.h() / 2 - y0;
        if (mid < 0 || mid >= ink.length || !ink[mid]) {
            return hit;
        }
        int s = mid;
        while (s - 1 >= 0 && ink[s - 1]) {
            s--;
        }
        int e = mid;
        while (e + 1 < ink.length && ink[e + 1]) {
            e++;
        }

        int nh = e - s + 1;
        // 只允许"小幅修剪"：只把行距余量切掉，不允许把字身切掉一半（大字标题常被判瘦，宁可不动）
        if (nh < Math.max(6, (int) Math.round(hit.h() * 0.62d)) || nh > Math.round(hit.h() * 1.15d)) {
            return hit;
        }
        int newCenterY = y0 + s + nh / 2;
        int oldCenterY = hit.y() + hit.h() / 2;
        if (Math.abs(newCenterY - oldCenterY) > hit.h() * 0.3d) {
            return hit;
        }
        int ny = Math.max(0, y0 + s - 1);
        int bottom = Math.min(image.getHeight() - 1, y0 + e + 1);
        nh = bottom - ny + 1;
        if (nh >= hit.h()) {
            return hit;
        }
        return new Hit(hit.text(), hit.x(), ny, hit.w(), nh, hit.score(), hit.matched(),
                hit.colorIndex(), hit.scope());
    }

    private static int gray(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }

    /** 词在块文本里的字符区间（按匹配方式取第一处）。 */
    private int[] locate(String text, String matched, Rule rule) {
        if (matched == null || matched.isEmpty()) {
            return null;
        }
        if ("REGEX".equalsIgnoreCase(rule.matchType())) {
            int flags = rule.caseInsensitive() ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
            try {
                Matcher matcher = Pattern.compile(matched, flags).matcher(text);
                while (matcher.find()) {
                    if (matcher.end() > matcher.start()) {
                        return new int[] { matcher.start(), matcher.end() };
                    }
                }
            } catch (Exception e) {
                return null;
            }
            return null;
        }
        String haystack = rule.caseInsensitive() ? text.toLowerCase() : text;
        String needle = rule.caseInsensitive() ? matched.toLowerCase() : matched;
        int at = haystack.indexOf(needle);
        return at < 0 ? null : new int[] { at, at + needle.length() };
    }

    private static int[] bounds(TextBlock block) {
        List<Point> points = block.getBoxPoint();
        if (points == null || points.isEmpty()) {
            return null;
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
        if (maxX <= minX || maxY <= minY) {
            return null;
        }
        return new int[] { minX, minY, maxX, maxY };
    }

    private static BufferedImage decode(byte[] png) {
        try {
            return ImageIO.read(new ByteArrayInputStream(png));
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] upscalePng(BufferedImage src, int x, int y, int w, int h, int k) {
        try {
            BufferedImage sub = src.getSubimage(x, y, w, h);
            BufferedImage dst = new BufferedImage(w * k, h * k, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = dst.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w * k, h * k);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(sub, 0, 0, w * k, h * k, null);
            g.dispose();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(dst, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }
}
