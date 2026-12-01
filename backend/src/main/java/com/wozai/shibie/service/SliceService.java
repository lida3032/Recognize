package com.wozai.shibie.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.Rect;
import org.opencv.imgcodecs.Imgcodecs;
import org.springframework.stereotype.Service;

import com.wozai.shibie.common.BizException;
import com.wozai.shibie.common.ErrorCode;
import com.wozai.shibie.service.ImageMatchService.Box;

/**
 * 「另存切片」：把命中框里的图切出来，临时存在系统临时目录（Q2-C）。
 *
 * 口径：只做临时存放，不做归档、不进 Pictures；Q6-A —— 每次识别前先清上一组，永远只剩最近一次。
 * 目录：%TEMP%\wozai-shibie-slices\<HHmmss>\，文件名 001.png 递增，一次最多 50 张。
 */
@Service
public class SliceService {

    public static final int MAX_SLICES = 50;

    private static final Path ROOT = Paths.get(System.getProperty("java.io.tmpdir"), "wozai-shibie-slices");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    public record SliceResult(String dir, List<String> files, int count) {
    }

    /** Q6-A：识别前清掉上一组，只保留最近一次。 */
    public void clearPrevious() {
        if (!Files.exists(ROOT)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(ROOT)) {
            walk.sorted(Comparator.reverseOrder())
                    .filter(path -> !path.equals(ROOT))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // 临时目录被占用时忽略，下次再清
                        }
                    });
        } catch (IOException ignored) {
            // 目录不存在或不可写，交给 save 时再报
        }
    }

    public Path baseDir() {
        return ROOT;
    }

    public SliceResult save(byte[] sceneBytes, List<Box> boxes) {
        if (sceneBytes == null || sceneBytes.length == 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "image 不能为空");
        }
        if (boxes == null || boxes.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "没有可另存的命中框");
        }

        Mat scene = Imgcodecs.imdecode(new MatOfByte(sceneBytes), Imgcodecs.IMREAD_COLOR);
        if (scene == null || scene.empty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "image 不是可解析的图片");
        }

        int limit = Math.min(boxes.size(), MAX_SLICES);
        Path dir = ROOT.resolve(LocalDateTime.now().format(STAMP));
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL, "临时目录创建失败：" + e.getMessage());
        }

        List<String> files = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            Box box = boxes.get(i);
            Rect rect = clamp(box, scene.width(), scene.height());
            if (rect.width <= 0 || rect.height <= 0) {
                continue;
            }
            Mat slice = new Mat(scene, rect).clone();
            String name = String.format("%03d.png", files.size() + 1);
            Path file = dir.resolve(name);
            if (!Imgcodecs.imwrite(file.toString(), slice)) {
                slice.release();
                throw new BizException(ErrorCode.INTERNAL, "切片写入失败：" + file);
            }
            slice.release();
            files.add(name);
        }
        scene.release();

        if (files.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "命中框都在图片之外，没有可切的内容");
        }
        return new SliceResult(dir.toAbsolutePath().toString(), files, files.size());
    }

    private Rect clamp(Box box, int width, int height) {
        int x = Math.max(0, box.x());
        int y = Math.max(0, box.y());
        int w = Math.min(box.w(), width - x);
        int h = Math.min(box.h(), height - y);
        return new Rect(x, y, Math.max(0, w), Math.max(0, h));
    }
}
