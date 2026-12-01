package com.wozai.shibie.api;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wozai.shibie.common.ApiResponse;
import com.wozai.shibie.entity.CfgHotkey;
import com.wozai.shibie.entity.CfgKeyword;
import com.wozai.shibie.entity.CfgKeywordItem;
import com.wozai.shibie.service.CfgHotkeyService;
import com.wozai.shibie.service.CfgKeywordService;

/**
 * 对外聚合契约（Q5-B）：桌面端只认 GET/PUT /api/config，内部读写两张表。
 *
 * keywords 是当前的多条目形态（含停用项）；keyword 保留为"第一条启用项"，兼容旧调用方。
 * mode 是本轮新增（TEXT / IMAGE），threshold 只在 IMAGE 下生效（0.6–0.95，默认 0.8）。
 */
@RestController
@RequestMapping("/api/config")
public class ConfigController {

    public record ConfigView(String keyword, String matchType, boolean caseInsensitive, String hotkey,
                             List<CfgKeywordItem> keywords, String mode, Double threshold,
                             Integer offsetX, Integer offsetY, Double scaleX) {
    }

    private final CfgKeywordService keywordService;
    private final CfgHotkeyService hotkeyService;

    public ConfigController(CfgKeywordService keywordService, CfgHotkeyService hotkeyService) {
        this.keywordService = keywordService;
        this.hotkeyService = hotkeyService;
    }

    @GetMapping
    public ApiResponse<ConfigView> get() {
        CfgKeyword keyword = keywordService.current();
        CfgHotkey hotkey = hotkeyService.current();
        boolean caseInsensitive = keyword.getCaseInsensitive() != null && keyword.getCaseInsensitive() == 1;
        String mode = keyword.getMode() == null || keyword.getMode().isBlank()
                ? CfgKeyword.MODE_TEXT
                : keyword.getMode();
        Double threshold = keyword.getThreshold() == null ? CfgKeyword.DEFAULT_THRESHOLD : keyword.getThreshold();
        return ApiResponse.ok(new ConfigView(
                keyword.getKeyword(),
                keyword.getMatchType(),
                caseInsensitive,
                hotkey.getHotkey(),
                CfgKeywordService.normalizeItems(keyword),
                mode,
                threshold,
                keyword.getOffsetX(),
                keyword.getOffsetY(),
                keyword.getScaleX()));
    }

    @PutMapping
    public ApiResponse<ConfigView> put(@RequestBody ConfigView body) {
        List<CfgKeywordItem> items = body.keywords() == null || body.keywords().isEmpty()
                ? List.of(new CfgKeywordItem(body.keyword(), true))
                : body.keywords();

        CfgKeyword keyword = new CfgKeyword(1, body.keyword(), body.matchType(),
                body.caseInsensitive() ? 1 : 0, null, items, body.mode(), body.threshold());
        // 微调不传就按默认（不偏移、不缩放），不影响老调用方
        keyword.setOffsetX(body.offsetX() == null ? CfgKeyword.DEFAULT_OFFSET_X : body.offsetX());
        keyword.setOffsetY(body.offsetY() == null ? CfgKeyword.DEFAULT_OFFSET_Y : body.offsetY());
        keyword.setScaleX(body.scaleX() == null ? CfgKeyword.DEFAULT_SCALE_X : body.scaleX());
        keywordService.save(keyword);

        if (body.hotkey() != null && !body.hotkey().isBlank()) {
            hotkeyService.save(new CfgHotkey(1, body.hotkey(), null));
        }
        return get();
    }
}
