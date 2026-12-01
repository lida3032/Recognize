package com.wozai.shibie.mapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Repository;

import com.wozai.shibie.entity.CfgHotkey;

/**
 * cfg_hotkey 的内存实现，只放假数据，不连库。
 * 接 MyBatis-Plus 时：删除本类，把 CfgHotkeyMapper 改成 extends BaseMapper&lt;CfgHotkey&gt;。
 */
@Repository
public class CfgHotkeyMapperStub implements CfgHotkeyMapper {

    private final List<CfgHotkey> rows = new ArrayList<>();

    public CfgHotkeyMapperStub() {
        rows.add(new CfgHotkey(1, "Ctrl+1", LocalDateTime.now()));
    }

    @Override
    public synchronized CfgHotkey selectById(Integer id) {
        if (id == null) {
            return null;
        }
        for (CfgHotkey row : rows) {
            if (id.equals(row.getId())) {
                return copy(row);
            }
        }
        return null;
    }

    @Override
    public synchronized List<CfgHotkey> selectAll() {
        List<CfgHotkey> result = new ArrayList<>(rows.size());
        for (CfgHotkey row : rows) {
            result.add(copy(row));
        }
        return result;
    }

    @Override
    public synchronized CfgHotkey upsert(CfgHotkey row) {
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
            nextId = rows.stream().mapToInt(CfgHotkey::getId).max().orElse(0) + 1;
            row.setId(nextId);
        }
        rows.add(copy(row));
        return copy(row);
    }

    @Override
    public synchronized long count() {
        return rows.size();
    }

    private CfgHotkey copy(CfgHotkey src) {
        return new CfgHotkey(src.getId(), src.getHotkey(), src.getUpdatedAt());
    }
}
