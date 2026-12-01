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
import com.wozai.shibie.entity.CfgKeyword;
import com.wozai.shibie.entity.CfgKeywordItem;
import com.wozai.shibie.service.CfgKeywordService;
import com.wozai.shibie.service.GlyphGrid;
import com.wozai.shibie.service.ImageMatchService;
import com.wozai.shibie.service.MatchService;
import com.wozai.shibie.service.MatchService.Hit;
import com.wozai.shibie.service.MatchService.Rule;
import com.wozai.shibie.service.MatchService.Adjust;
import com.wozai.shibie.service.OcrService;
import com.wozai.shibie.service.SliceService;
import com.wozai.shibie.service.WordRefiner;

import com.benjaminwan.ocrlibrary.Point;
import com.benjaminwan.ocrlibrary.TextBlock;

/**
 * 识别接口：接单张图（框选区域），按当前模式分流。
 *
 * TEXT（默认）：离线 OCR 出文字，按规则筛命中，回坐标。
 * IMAGE（本轮新增）：用请求里带的模板图做 OpenCV 模板匹配，回命中框。
 *
 * 请求示例：
 *   {"image":"<base64>", "mode":"TEXT", "keywords":["N/A","订单号"], "matchType":"KEYWORD"}
 *   {"image":"<base64>", "mode":"IMAGE", "threshold":0.8,
 *    "templates":[{"name":"图标1","image":"<base64>","colorIndex":0}]}
 *
 * items 里带 matched 与 colorIndex（界面据此配色）；图片模式下 text 放模板名、scope 固定 IMAGE。
 * 响应坐标是"传入图片的像素坐标"，桌面端负责换算成屏幕 DIP。
 */
@RestController
@RequestMapping("/api/recognize")
public class RecognizeController {

    public record TemplateRequest(String name, String image, Integer colorIndex) {
    }

    public record RecognizeRequest(String image, String keyword, String matchType, Boolean caseInsensitive,
                                   List<String> keywords, String mode, Double threshold,
                                   List<TemplateRequest> templates) {
    }

    public record Item(String text, int x, int y, int w, int h, float score, String matched, int colorIndex,
                       String scope) {
    }

    public record RecognizeResult(List<Item> items, int hitCount, long elapsedMs, boolean mock, String mode) {
    }

    /** 调试用：原样返回 OCR 的文本块与其外框，排查"文本与框不一致"时看这个。 */
    public record BlockInfo(String text, int x0, int y0, int x1, int y1, int pointCount, float score,
                            int chars, int segs, int textL, int textR) {
    }

    private final OcrService ocrService;
    private final MatchService matchService;
    private final CfgKeywordService keywordService;
    private final ImageMatchService imageMatchService;
    private final SliceService sliceService;
    private final WordRefiner wordRefiner;

    public RecognizeController(OcrService ocrService, MatchService matchService, CfgKeywordService keywordService,
                               ImageMatchService imageMatchService, SliceService sliceService,
                               WordRefiner wordRefiner) {
        this.ocrService = ocrService;
        this.matchService = matchService;
        this.keywordService = keywordService;
        this.imageMatchService = imageMatchService;
        this.sliceService = sliceService;
        this.wordRefiner = wordRefiner;
    }

    @PostMapping
    public ApiResponse<RecognizeResult> recognize(@RequestBody(required = false) RecognizeRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        byte[] image = Images.decodeBase64(request.image());
        String mode = resolveMode(request.mode());

        if (CfgKeyword.MODE_IMAGE.equals(mode)) {
            return ApiResponse.ok(recognizeImage(image, request));
        }
        return ApiResponse.ok(recognizeText(image, request));
    }

    /** 只读诊断：把 OCR 的原始文本块连同四点外框吐出来，不参与任何生产逻辑。 */
    @PostMapping("/debug/blocks")
    public ApiResponse<List<BlockInfo>> debugBlocks(@RequestBody(required = false) RecognizeRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        byte[] image = Images.decodeBase64(request.image());
        List<TextBlock> blocks = ocrService.read(image);
        GlyphGrid grid = GlyphGrid.of(image);
        List<BlockInfo> out = new ArrayList<>();
        for (TextBlock block : blocks) {
            List<Point> points = block.getBoxPoint();
            int minX = 0, minY = 0, maxX = 0, maxY = 0;
            if (points != null && !points.isEmpty()) {
                minX = Integer.MAX_VALUE;
                minY = Integer.MAX_VALUE;
                maxX = Integer.MIN_VALUE;
                maxY = Integer.MIN_VALUE;
                for (Point point : points) {
                    minX = Math.min(minX, point.getX());
                    minY = Math.min(minY, point.getY());
                    maxX = Math.max(maxX, point.getX());
                    maxY = Math.max(maxY, point.getY());
                }
            }
            String text = block.getText();
            int chars = text == null ? 0 : text.codePointCount(0, text.length());
            int segs = -1, textL = -1, textR = -1;
            if (grid != null && points != null && !points.isEmpty() && maxX > minX && maxY > minY) {
                int[] stats = grid.rowStats(minX, minY, maxX - minX, maxY - minY);
                if (stats != null) {
                    segs = stats[0];
                    textL = stats[1];
                    textR = stats[2];
                }
            }
            out.add(new BlockInfo(text, minX, minY, maxX, maxY,
                    points == null ? 0 : points.size(), block.getBoxScore(), chars, segs, textL, textR));
        }
        return ApiResponse.ok(out);
    }

    private RecognizeResult recognizeText(byte[] image, RecognizeRequest request) {
        Rule rule = resolveRule(request);

        long start = System.currentTimeMillis();
        List<TextBlock> blocks = ocrService.read(image);
        // 只有"只框词"的配置才需要字位标定：先把图解码一次做列投影，否则一步也不多花
        boolean wordScope = hasWordScope(rule);
        GlyphGrid grid = wordScope ? GlyphGrid.of(image) : null;
        Adjust adjust = resolveAdjust();
        // A 方案 + 微调的正确顺序：精修裁切必须基于"未平移"的框，否则裁窗跟着漂、
        // 二次识别的结果又被自己的平移带跑；所以 match 阶段给 NONE，位移只在精修定稿后施加一次。
        List<Hit> hits = matchService.match(blocks, rule, grid, wordScope ? Adjust.NONE : adjust);
        // A 方案：只框词的命中原样保留，再对每条命中裁窄带做一次局部 OCR，
        // 用检测器给出的框替换推算框；识别不出或差太远就退回原框（不会更差）。
        List<Hit> refined = wordScope ? wordRefiner.refine(image, hits, rule, adjust) : hits;
        List<Item> items = refined.stream()
                .map(hit -> new Item(hit.text(), hit.x(), hit.y(), hit.w(), hit.h(), hit.score(),
                        hit.matched(), hit.colorIndex(), hit.scope()))
                .toList();
        long elapsed = System.currentTimeMillis() - start;

        return new RecognizeResult(items, items.size(), elapsed, false, CfgKeyword.MODE_TEXT);
    }

    private RecognizeResult recognizeImage(byte[] image, RecognizeRequest request) {
        List<TemplateRequest> raw = request.templates();
        if (raw == null || raw.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "图片模式至少要上传一张模板图");
        }

        List<ImageMatchService.Template> templates = new ArrayList<>(raw.size());
        int nextColor = 0;
        for (TemplateRequest template : raw) {
            if (template == null) {
                throw new BizException(ErrorCode.BAD_REQUEST, "模板项不能为空");
            }
            byte[] bytes = Images.decodeBase64(template.image());
            int colorIndex = template.colorIndex() == null ? nextColor : template.colorIndex();
            templates.add(new ImageMatchService.Template(template.name(), bytes, colorIndex));
            nextColor = colorIndex + 1;
        }

        double threshold = resolveThreshold(request.threshold());

        long start = System.currentTimeMillis();
        // Q6-A：每次识别前清上一组临时切片，只保留最近一次
        sliceService.clearPrevious();
        List<ImageMatchService.Box> boxes = imageMatchService.match(image, templates, threshold);
        List<Item> items = boxes.stream()
                .map(box -> new Item(box.matched(), box.x(), box.y(), box.w(), box.h(), (float) box.score(),
                        box.matched(), box.colorIndex(), CfgKeyword.MODE_IMAGE))
                .toList();
        long elapsed = System.currentTimeMillis() - start;

        return new RecognizeResult(items, items.size(), elapsed, false, CfgKeyword.MODE_IMAGE);
    }

    /** 字位微调从配置读；请求没带微调项，默认不偏移、不缩放。 */
    private MatchService.Adjust resolveAdjust() {
        CfgKeyword cfg = keywordService.current();
        int offsetX = cfg.getOffsetX() == null ? CfgKeyword.DEFAULT_OFFSET_X : cfg.getOffsetX();
        int offsetY = cfg.getOffsetY() == null ? CfgKeyword.DEFAULT_OFFSET_Y : cfg.getOffsetY();
        double scaleX = cfg.getScaleX() == null ? CfgKeyword.DEFAULT_SCALE_X : cfg.getScaleX();
        if (offsetX == 0 && offsetY == 0 && Math.abs(scaleX - 1.0d) < 1e-6) {
            return MatchService.Adjust.NONE;
        }
        return new MatchService.Adjust(offsetX, offsetY, scaleX);
    }

    /** 配置里只要有一项是"只框词"，就需要做字位标定。 */
    private boolean hasWordScope(Rule rule) {
        List<String> scopes = rule.scopes();
        if (scopes == null || scopes.isEmpty()) {
            return false;
        }
        for (String scope : scopes) {
            if (CfgKeywordItem.SCOPE_WORD.equals(scope)) {
                return true;
            }
        }
        return false;
    }

    private String resolveMode(String requested) {
        if (requested != null && !requested.isBlank()) {
            String mode = requested.trim().toUpperCase();
            if (!CfgKeyword.MODE_TEXT.equals(mode) && !CfgKeyword.MODE_IMAGE.equals(mode)) {
                throw new BizException(ErrorCode.BAD_REQUEST, "mode 只能是 TEXT 或 IMAGE");
            }
            return mode;
        }
        CfgKeyword cfg = keywordService.current();
        String mode = cfg.getMode() == null || cfg.getMode().isBlank() ? CfgKeyword.MODE_TEXT : cfg.getMode();
        return mode.trim().toUpperCase();
    }

    private double resolveThreshold(Double requested) {
        double threshold;
        if (requested != null) {
            threshold = requested;
        } else {
            CfgKeyword cfg = keywordService.current();
            threshold = cfg.getThreshold() == null ? CfgKeyword.DEFAULT_THRESHOLD : cfg.getThreshold();
        }
        if (threshold < 0.6d || threshold > 0.95d) {
            throw new BizException(ErrorCode.BAD_REQUEST, "threshold 需在 0.6-0.95 之间");
        }
        return threshold;
    }

    private Rule resolveRule(RecognizeRequest request) {
        List<String> keywords = request.keywords() == null
                ? List.of()
                : request.keywords().stream()
                        .filter(keyword -> keyword != null && !keyword.isBlank())
                        .map(String::trim)
                        .toList();
        if (keywords.isEmpty() && request.keyword() != null && !request.keyword().isBlank()) {
            keywords = List.of(request.keyword().trim());
        }

        String matchType = request.matchType();
        Boolean caseInsensitive = request.caseInsensitive();

        if (keywords.isEmpty() || matchType == null || matchType.isBlank() || caseInsensitive == null) {
            CfgKeyword cfg = keywordService.current();
            if (matchType == null || matchType.isBlank()) {
                matchType = cfg.getMatchType();
            }
            if (caseInsensitive == null) {
                caseInsensitive = cfg.getCaseInsensitive() != null && cfg.getCaseInsensitive() == 1;
            }
            if (keywords.isEmpty()) {
                // 取启用项，同时记住它们在配置列表里的原始位置，保证颜色不串
                List<CfgKeywordItem> items = CfgKeywordService.normalizeItems(cfg);
                List<String> texts = new ArrayList<>();
                List<Integer> marks = new ArrayList<>();
                List<String> scopes = new ArrayList<>();
                for (int i = 0; i < items.size(); i++) {
                    CfgKeywordItem item = items.get(i);
                    if (item != null && item.enabled() && item.text() != null && !item.text().isBlank()) {
                        texts.add(item.text().trim());
                        marks.add(i);
                        scopes.add(item.wordScope() ? CfgKeywordItem.SCOPE_WORD : CfgKeywordItem.SCOPE_LINE);
                    }
                }
                if (texts.isEmpty()) {
                    texts = List.of(cfg.getKeyword());
                    marks = List.of(0);
                    scopes = List.of(CfgKeywordItem.SCOPE_LINE);
                }
                return Rule.of(texts, marks, scopes, matchType == null ? "KEYWORD" : matchType,
                        Boolean.TRUE.equals(caseInsensitive));
            }
        }
        return Rule.of(keywords, matchType == null ? "KEYWORD" : matchType, Boolean.TRUE.equals(caseInsensitive));
    }
}
