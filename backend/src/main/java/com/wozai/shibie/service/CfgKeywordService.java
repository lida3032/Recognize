package com.wozai.shibie.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.springframework.stereotype.Service;

import com.wozai.shibie.common.BizException;
import com.wozai.shibie.common.ErrorCode;
import com.wozai.shibie.common.PageResult;
import com.wozai.shibie.entity.CfgKeyword;
import com.wozai.shibie.entity.CfgKeywordItem;
import com.wozai.shibie.mapper.CfgKeywordMapper;

/**
 * 业务层：只管规则与校验，不碰 HTTP 对象、不写 SQL。
 * V1 数据来自 Stub，不连库。
 */
@Service
public class CfgKeywordService {

    /** 上限 12 条：自用够，且不至于把整屏框满。 */
    public static final int MAX_ITEMS = 12;
    private static final int MAX_TEXT_LENGTH = 100;

    private final CfgKeywordMapper mapper;

    public CfgKeywordService(CfgKeywordMapper mapper) {
        this.mapper = mapper;
    }

    public PageResult<CfgKeyword> page(int page, int size) {
        if (page < 1) {
            throw new BizException(ErrorCode.BAD_REQUEST, "page 必须 ≥ 1");
        }
        if (size < 1 || size > 200) {
            throw new BizException(ErrorCode.BAD_REQUEST, "size 需在 1-200");
        }
        List<CfgKeyword> all = mapper.selectAll();
        long total = all.size();
        int from = Math.min((page - 1) * size, all.size());
        int to = Math.min(from + size, all.size());
        return PageResult.of(new ArrayList<>(all.subList(from, to)), total, page, size);
    }

    public CfgKeyword get(Integer id) {
        CfgKeyword row = mapper.selectById(id);
        if (row == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "找不到 keyword id=" + id);
        }
        return row;
    }

    /**
     * 保存一组识别内容：条数、单条长度、正则合法性、至少启用一条都在这里把关。
     * 旧的单值入参（只有 keyword）会转成一条启用项，保证老调用方不受影响。
     */
    public CfgKeyword save(CfgKeyword row) {
        if (row == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }

        String matchType = row.getMatchType() == null || row.getMatchType().isBlank()
                ? "KEYWORD"
                : row.getMatchType().trim().toUpperCase();
        if (!"KEYWORD".equals(matchType) && !"REGEX".equals(matchType)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "matchType 只能是 KEYWORD 或 REGEX");
        }
        boolean caseInsensitive = row.getCaseInsensitive() == null || row.getCaseInsensitive() == 1;

        String mode = row.getMode() == null || row.getMode().isBlank()
                ? CfgKeyword.MODE_TEXT
                : row.getMode().trim().toUpperCase();
        if (!CfgKeyword.MODE_TEXT.equals(mode) && !CfgKeyword.MODE_IMAGE.equals(mode)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "mode 只能是 TEXT 或 IMAGE");
        }
        double threshold = row.getThreshold() == null ? CfgKeyword.DEFAULT_THRESHOLD : row.getThreshold();
        if (threshold < 0.6d || threshold > 0.95d) {
            throw new BizException(ErrorCode.BAD_REQUEST, "threshold 需在 0.6-0.95 之间");
        }

        // 字位微调：范围收紧，避免把框甩到别的字上
        int offsetX = row.getOffsetX() == null ? CfgKeyword.DEFAULT_OFFSET_X : row.getOffsetX();
        if (offsetX < -40 || offsetX > 40) {
            throw new BizException(ErrorCode.BAD_REQUEST, "字位偏移需在 -40 到 40 像素之间");
        }
        int offsetY = row.getOffsetY() == null ? CfgKeyword.DEFAULT_OFFSET_Y : row.getOffsetY();
        if (offsetY < -40 || offsetY > 40) {
            throw new BizException(ErrorCode.BAD_REQUEST, "上下偏移需在 -40 到 40 像素之间");
        }
        double scaleX = row.getScaleX() == null ? CfgKeyword.DEFAULT_SCALE_X : row.getScaleX();
        if (scaleX < 0.85d || scaleX > 1.15d) {
            throw new BizException(ErrorCode.BAD_REQUEST, "字位缩放需在 0.85 到 1.15 之间");
        }
        row.setOffsetX(offsetX);
        row.setOffsetY(offsetY);
        row.setScaleX(scaleX);

        List<CfgKeywordItem> raw = row.getItems();
        if (raw == null || raw.isEmpty()) {
            if (row.getKeyword() == null || row.getKeyword().isBlank()) {
                throw new BizException(ErrorCode.BAD_REQUEST, "识别内容不能为空");
            }
            raw = List.of(new CfgKeywordItem(row.getKeyword(), true));
        }
        if (raw.size() > MAX_ITEMS) {
            throw new BizException(ErrorCode.BAD_REQUEST, "最多 " + MAX_ITEMS + " 条识别内容");
        }

        List<CfgKeywordItem> cleaned = new ArrayList<>(raw.size());
        int enabled = 0;
        for (int i = 0; i < raw.size(); i++) {
            CfgKeywordItem item = raw.get(i);
            String text = item == null || item.text() == null ? "" : item.text().trim();
            int no = i + 1;
            if (text.isEmpty()) {
                throw new BizException(ErrorCode.BAD_REQUEST, "第 " + no + " 条识别内容为空");
            }
            if (text.length() > MAX_TEXT_LENGTH) {
                throw new BizException(ErrorCode.BAD_REQUEST, "第 " + no + " 条超过 " + MAX_TEXT_LENGTH + " 字");
            }
            if ("REGEX".equals(matchType)) {
                compileRegex(text, caseInsensitive, no);
            }
            boolean on = item != null && item.enabled();
            String scope = item == null ? CfgKeywordItem.SCOPE_LINE : item.scope();
            cleaned.add(new CfgKeywordItem(text, on, scope));
            if (on) {
                enabled++;
            }
        }
        if (enabled == 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "至少要启用一条识别内容");
        }

        row.setItems(cleaned);
        row.setKeyword(CfgKeywordItem.enabledTexts(cleaned).get(0));
        row.setMatchType(matchType);
        row.setMode(mode);
        row.setThreshold(threshold);
        row.setCaseInsensitive(caseInsensitive ? 1 : 0);
        row.setUpdatedAt(LocalDateTime.now());
        return mapper.upsert(row);
    }

    /** 当前生效的那一条（V1 只有 id=1）。 */
    public CfgKeyword current() {
        List<CfgKeyword> all = mapper.selectAll();
        if (all.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "cfg_keyword 为空");
        }
        return all.get(0);
    }

    /** 把一行配置还原成条目列表：没有 items 的老数据按单条处理。 */
    public static List<CfgKeywordItem> normalizeItems(CfgKeyword cfg) {
        if (cfg == null) {
            return List.of();
        }
        if (cfg.getItems() != null && !cfg.getItems().isEmpty()) {
            return cfg.getItems();
        }
        if (cfg.getKeyword() != null && !cfg.getKeyword().isBlank()) {
            return List.of(new CfgKeywordItem(cfg.getKeyword(), true));
        }
        return List.of();
    }

    private void compileRegex(String text, boolean caseInsensitive, int no) {
        try {
            Pattern.compile(text, caseInsensitive ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0);
        } catch (PatternSyntaxException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "第 " + no + " 条正则不合法：" + e.getDescription());
        }
    }
}
