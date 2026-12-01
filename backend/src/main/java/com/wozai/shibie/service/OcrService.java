package com.wozai.shibie.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.springframework.stereotype.Service;

import com.benjaminwan.ocrlibrary.OcrResult;
import com.benjaminwan.ocrlibrary.TextBlock;
import com.wozai.shibie.common.BizException;
import com.wozai.shibie.common.ErrorCode;

import io.github.mymonstercat.Model;
import io.github.mymonstercat.ocr.InferenceEngine;

/**
 * 业务层：只负责"图片字节 → 文本块"，不涉及匹配、不涉及 HTTP。
 *
 * 说明：RapidOCR 0.0.7 的 runOcr 只接受文件路径（官方明确不支持传二进制），
 * 所以这里把字节落一个临时文件、识别完立刻删除。
 * 这个临时文件不进任何持久目录，也不保留，符合"不留原图"的约束。
 */
@Service
public class OcrService {

    /** 引擎是重量级单例，懒加载 + 双检锁，首次调用会解压模型（约 25MB），耗时数秒。 */
    private volatile InferenceEngine engine;

    public List<TextBlock> read(byte[] imageBytes) {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "图片内容为空");
        }
        Path temp = null;
        try {
            temp = Files.createTempFile("shibie-", ".png");
            Files.write(temp, imageBytes);
            OcrResult result = engine().runOcr(temp.toAbsolutePath().toString());
            return result.getTextBlocks() == null ? List.of() : result.getTextBlocks();
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL, "OCR 临时文件读写失败：" + e.getMessage());
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL, "OCR 识别失败：" + e.getMessage());
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // 删除失败不影响结果，临时目录由系统回收
                }
            }
        }
    }

    private InferenceEngine engine() {
        InferenceEngine local = this.engine;
        if (local == null) {
            synchronized (this) {
                if (this.engine == null) {
                    this.engine = InferenceEngine.getInstance(Model.ONNX_PPOCR_V3);
                }
                local = this.engine;
            }
        }
        return local;
    }
}
