package com.wozai.shibie.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.wozai.shibie.common.BizException;
import com.wozai.shibie.common.ErrorCode;
import com.wozai.shibie.common.PageResult;
import com.wozai.shibie.entity.CfgHotkey;
import com.wozai.shibie.mapper.CfgHotkeyMapper;

/**
 * 业务层：热键值的读写与校验。V1 数据来自 Stub，不连库。
 */
@Service
public class CfgHotkeyService {

    private final CfgHotkeyMapper mapper;

    public CfgHotkeyService(CfgHotkeyMapper mapper) {
        this.mapper = mapper;
    }

    public PageResult<CfgHotkey> page(int page, int size) {
        if (page < 1) {
            throw new BizException(ErrorCode.BAD_REQUEST, "page 必须 ≥ 1");
        }
        if (size < 1 || size > 200) {
            throw new BizException(ErrorCode.BAD_REQUEST, "size 需在 1-200");
        }
        List<CfgHotkey> all = mapper.selectAll();
        long total = all.size();
        int from = Math.min((page - 1) * size, all.size());
        int to = Math.min(from + size, all.size());
        return PageResult.of(new ArrayList<>(all.subList(from, to)), total, page, size);
    }

    public CfgHotkey get(Integer id) {
        CfgHotkey row = mapper.selectById(id);
        if (row == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "找不到 hotkey id=" + id);
        }
        return row;
    }

    public CfgHotkey save(CfgHotkey row) {
        if (row == null || row.getHotkey() == null || row.getHotkey().isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "hotkey 不能为空");
        }
        row.setUpdatedAt(LocalDateTime.now());
        return mapper.upsert(row);
    }

    /** 当前生效的那一条（V1 只有 id=1）。 */
    public CfgHotkey current() {
        List<CfgHotkey> all = mapper.selectAll();
        if (all.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "cfg_hotkey 为空");
        }
        return all.get(0);
    }
}
