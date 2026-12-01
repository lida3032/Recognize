package com.wozai.shibie.mapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Repository;

import com.wozai.shibie.entity.CfgKeyword;
import com.wozai.shibie.entity.CfgKeywordItem;

/**
 * cfg_keyword 的内存实现，只放假数据，不连库。
 * 接 MyBatis-Plus 时：删除本类，把 CfgKeywordMapper 改成 extends BaseMapper&lt;CfgKeyword&gt;，
 * items 用 JSON TypeHandler 落到 TEXT 列。
 */
@Repository
public class CfgKeywordMapperStub implements CfgKeywordMapper {

    private final List<CfgKeyword> rows = new ArrayList<>();

    public CfgKeywordMapperStub() {
        rows.add(new CfgKeyword(1, "N/A", "KEYWORD", 1, LocalDateTime.now(),
                List.of(new CfgKeywordItem("N/A", true))));
        rows.add(new CfgKeyword(2, "订单号", "KEYWORD", 1, LocalDateTime.now(),
                List.of(new CfgKeywordItem("订单号", true))));
        rows.add(new CfgKeyword(3, "\\d{6,}", "REGEX", 0, LocalDateTime.now(),
                List.of(new CfgKeywordItem("\\d{6,}", true))));
    }

    @Override
    public synchronized CfgKeyword selectById(Integer id) {
        if (id == null) {
            return null;
        }
        for (CfgKeyword row : rows) {
            if (id.equals(row.getId())) {
                return copy(row);
            }
        }
        return null;
    }

    @Override
    public synchronized List<CfgKeyword> selectAll() {
        List<CfgKeyword> result = new ArrayList<>(rows.size());
        for (CfgKeyword row : rows) {
            result.add(copy(row));
        }
        return result;
    }

    @Override
    public synchronized CfgKeyword upsert(CfgKeyword row) {
        if (row == null) {
            return null;
        }
        for (int i = 0; i < rows.size(); i++) {
            if (row.getId() != null && row.getId().equals(rows.get(i).getId())) {
                rows.set(i, copy(row));
                return copy(rows.get(i));
            }
        }
        Integer nextId = row.getId();
        if (nextId == null) {
            nextId = rows.stream().mapToInt(CfgKeyword::getId).max().orElse(0) + 1;
            row.setId(nextId);
        }
        rows.add(copy(row));
        return copy(row);
    }

    @Override
    public synchronized long count() {
        return rows.size();
    }

    private CfgKeyword copy(CfgKeyword src) {
        List<CfgKeywordItem> items = src.getItems() == null ? null : new ArrayList<>(src.getItems());
        CfgKeyword copy = new CfgKeyword(src.getId(), src.getKeyword(), src.getMatchType(), src.getCaseInsensitive(),
                src.getUpdatedAt(), items, src.getMode(), src.getThreshold());
        copy.setOffsetX(src.getOffsetX());
        copy.setOffsetY(src.getOffsetY());
        copy.setScaleX(src.getScaleX());
        return copy;
    }
}
