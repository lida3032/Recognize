package com.wozai.shibie.api;

import java.util.ArrayList;
import java.util.List;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wozai.shibie.common.ApiResponse;
import com.wozai.shibie.common.BizException;
import com.wozai.shibie.common.ErrorCode;
import com.wozai.shibie.common.Images;
import com.wozai.shibie.service.ImageMatchService.Box;
import com.wozai.shibie.service.SliceService;

/**
 * 「另存切片」入口：把命中框里的图临时切到 %TEMP%\wozai-shibie-slices\<HHmmss>\。
 *
 * 请求：{"image":"<与识别时同一张截图>", "boxes":[{"x":10,"y":20,"w":40,"h":40}]}
 * 响应：{"dir":"C:\\...\\wozai-shibie-slices\\20261129-120102","files":["001.png"],"count":1}
 *
 * 只做临时存放：不归档、不进 Pictures；识别接口每次会先清上一组（Q6-A）。
 */
@RestController
@RequestMapping("/api/slice")
public class SliceController {

    public record BoxRequest(int x, int y, int w, int h, Double score, Integer colorIndex, String matched) {
    }

    public record SliceRequest(String image, List<BoxRequest> boxes) {
    }

    public record SliceResult(String dir, List<String> files, int count) {
    }

    private final SliceService sliceService;

    public SliceController(SliceService sliceService) {
        this.sliceService = sliceService;
    }

    @PostMapping
    public ApiResponse<SliceResult> slice(@RequestBody(required = false) SliceRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        if (request.boxes() == null || request.boxes().isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "没有可另存的命中框");
        }
        byte[] image = Images.decodeBase64(request.image());

        List<Box> boxes = new ArrayList<>(request.boxes().size());
        for (BoxRequest item : request.boxes()) {
            if (item == null) {
                continue;
            }
            double score = item.score() == null ? 0d : item.score();
            int colorIndex = item.colorIndex() == null ? 0 : item.colorIndex();
            boxes.add(new Box(item.x(), item.y(), item.w(), item.h(), score, colorIndex,
                    item.matched() == null ? "" : item.matched()));
        }
        if (boxes.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "没有可另存的命中框");
        }

        SliceService.SliceResult saved = sliceService.save(image, boxes);
        return ApiResponse.ok(new SliceResult(saved.dir(), saved.files(), saved.count()));
    }
}
