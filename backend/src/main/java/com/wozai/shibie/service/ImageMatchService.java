package com.wozai.shibie.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;
import org.springframework.stereotype.Service;

import com.wozai.shibie.common.BizException;
import com.wozai.shibie.common.ErrorCode;

import nu.pattern.OpenCV;

/**
 * 图片识别模式：OpenCV 模板匹配（TM_CCOEFF_NORMED）+ 多尺度 ±10% + 局部极大 + 全局 NMS。
 *
 * 卡口径（Q5-A）：只认几乎同尺寸（±10%），尺度只取 0.90 / 1.00 / 1.10 三档，不做旋转、不做透视。
 * 卡口径（Q4-B）：多模板，每模板带自己的 colorIndex，界面按此取色。
 * 模板图只在内存里用，不落盘（Q1-A）。
 */
@Service
public class ImageMatchService {

    private static final double[] SCALES = {0.9d, 1.0d, 1.1d};
    private static final double NMS_IOU = 0.35d;
    private static final int MAX_HITS_PER_TEMPLATE = 60;
    private static final int MIN_TEMPLATE_SIDE = 12;

    private static final boolean NATIVE_READY;

    static {
        boolean ready;
        try {
            OpenCV.loadLocally();
            ready = true;
        } catch (Throwable e) {
            ready = false;
        }
        NATIVE_READY = ready;
    }

    /** 一个模板：名字只用于界面显示，colorIndex 决定框颜色，image 是 PNG/JPEG 原始字节。 */
    public record Template(String name, byte[] image, int colorIndex) {
    }

    /** 命中框：坐标是"传入图片的像素坐标"，与文字模式同一套换算口径。 */
    public record Box(int x, int y, int w, int h, double score, int colorIndex, String matched) {
    }

    public List<Box> match(byte[] sceneBytes, List<Template> templates, double threshold) {
        if (!NATIVE_READY) {
            throw new BizException(ErrorCode.INTERNAL, "OpenCV 本地库加载失败，图片识别不可用");
        }
        if (sceneBytes == null || sceneBytes.length == 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "image 不能为空");
        }
        if (templates == null || templates.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "图片模式至少要一张模板");
        }

        Mat scene = toGray(sceneBytes, "截图");
        List<Box> accepted = new ArrayList<>();
        List<Box> candidates = new ArrayList<>();

        for (Template template : templates) {
            if (template == null || template.image() == null || template.image().length == 0) {
                throw new BizException(ErrorCode.BAD_REQUEST, "模板图不能为空");
            }
            Mat tpl = toGray(template.image(), "模板 " + (template.name() == null ? "" : template.name()));
            if (tpl.width() < MIN_TEMPLATE_SIDE || tpl.height() < MIN_TEMPLATE_SIDE) {
                throw new BizException(ErrorCode.BAD_REQUEST, "模板太小（短边需 ≥ " + MIN_TEMPLATE_SIDE + " 像素）");
            }

            String name = template.name() == null || template.name().isBlank() ? "模板" : template.name();

            for (double scale : SCALES) {
                int tw = (int) Math.round(tpl.width() * scale);
                int th = (int) Math.round(tpl.height() * scale);
                if (tw > scene.width() || th > scene.height() || tw < MIN_TEMPLATE_SIDE) {
                    continue;
                }

                Mat scaled = new Mat();
                Imgproc.resize(tpl, scaled, new Size(tw, th), 0, 0, Imgproc.INTER_AREA);

                Mat result = new Mat();
                Imgproc.matchTemplate(scene, scaled, result, Imgproc.TM_CCOEFF_NORMED);

                int rows = result.rows();
                int cols = result.cols();
                if (rows <= 0 || cols <= 0) {
                    continue;
                }
                float[] buf = new float[rows * cols];
                result.get(0, 0, buf);

                List<Box> local = new ArrayList<>();
                for (int y = 0; y < rows; y++) {
                    int base = y * cols;
                    for (int x = 0; x < cols; x++) {
                        float score = buf[base + x];
                        if (Float.isNaN(score) || score < threshold) {
                            continue;
                        }
                        if (isLocalMax(buf, rows, cols, x, y, score)) {
                            local.add(new Box(x, y, tw, th, score, template.colorIndex(), name));
                        }
                    }
                }
                candidates.addAll(local);

                result.release();
                scaled.release();
            }
            tpl.release();
        }

        scene.release();

        // 三个尺度的候选一起排：同一点上 1.00 的分通常最高，先让高分赢，框才落在真实边界上
        candidates.sort(Comparator.comparingDouble(Box::score).reversed());
        Map<Integer, Integer> perTemplateCount = new HashMap<>();
        for (Box candidate : candidates) {
            int used = perTemplateCount.getOrDefault(candidate.colorIndex(), 0);
            if (used >= MAX_HITS_PER_TEMPLATE) {
                continue;
            }
            if (overlapsAny(candidate, accepted)) {
                continue;
            }
            accepted.add(candidate);
            perTemplateCount.put(candidate.colorIndex(), used + 1);
        }

        accepted.sort(Comparator.comparingInt(Box::y).thenComparingInt(Box::x));
        return accepted;
    }

    /** 3×3 邻域取最大，压掉同一峰值的相邻像素，避免一个目标出十几个框。 */
    private boolean isLocalMax(float[] buf, int rows, int cols, int x, int y, float score) {
        for (int dy = -1; dy <= 1; dy++) {
            int yy = y + dy;
            if (yy < 0 || yy >= rows) {
                continue;
            }
            int base = yy * cols;
            for (int dx = -1; dx <= 1; dx++) {
                int xx = x + dx;
                if (xx < 0 || xx >= cols) {
                    continue;
                }
                if (buf[base + xx] > score) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean overlapsAny(Box box, List<Box> accepted) {
        for (Box kept : accepted) {
            if (iou(box, kept) > NMS_IOU) {
                return true;
            }
        }
        return false;
    }

    private double iou(Box a, Box b) {
        int x1 = Math.max(a.x(), b.x());
        int y1 = Math.max(a.y(), b.y());
        int x2 = Math.min(a.x() + a.w(), b.x() + b.w());
        int y2 = Math.min(a.y() + a.h(), b.y() + b.h());
        int iw = x2 - x1;
        int ih = y2 - y1;
        if (iw <= 0 || ih <= 0) {
            return 0;
        }
        double inter = (double) iw * ih;
        double union = (double) a.w() * a.h() + (double) b.w() * b.h() - inter;
        return union <= 0 ? 0 : inter / union;
    }

    /** 解码成灰度：4 通道先裁到非透明包围盒、透明像素铺白，避免图标模板带着一圈黑边。 */
    private Mat toGray(byte[] bytes, String label) {
        Mat raw = Imgcodecs.imdecode(new MatOfByte(bytes), Imgcodecs.IMREAD_UNCHANGED);
        if (raw == null || raw.empty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + " 不是可解析的图片");
        }

        Mat source = raw;
        if (source.channels() == 4) {
            Mat alpha = new Mat();
            Core.extractChannel(source, alpha, 3);

            Mat nonZero = new Mat();
            Core.findNonZero(alpha, nonZero);
            if (!nonZero.empty()) {
                MatOfPoint points = new MatOfPoint();
                nonZero.copyTo(points);
                Rect bbox = Imgproc.boundingRect(points);
                if (bbox.width > 0 && bbox.height > 0
                        && (bbox.width < source.width() || bbox.height < source.height())) {
                    source = new Mat(raw, bbox).clone();
                    alpha.release();
                    alpha = new Mat();
                    Core.extractChannel(source, alpha, 3);
                }
            }

            Mat bgr = new Mat();
            Imgproc.cvtColor(source, bgr, Imgproc.COLOR_BGRA2BGR);

            Mat transparent = new Mat();
            Imgproc.threshold(alpha, transparent, 0, 255, Imgproc.THRESH_BINARY_INV);
            bgr.setTo(new Scalar(255, 255, 255), transparent);

            transparent.release();
            alpha.release();
            source = bgr;
        }

        Mat gray = new Mat();
        if (source.channels() == 3) {
            Imgproc.cvtColor(source, gray, Imgproc.COLOR_BGR2GRAY);
        } else if (source.channels() == 1) {
            source.copyTo(gray);
        } else {
            Imgproc.cvtColor(source, gray, Imgproc.COLOR_BGRA2GRAY);
        }
        return gray;
    }
}
