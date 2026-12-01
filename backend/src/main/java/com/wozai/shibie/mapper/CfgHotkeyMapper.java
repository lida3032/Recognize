package com.wozai.shibie.mapper;

import java.util.List;

import com.wozai.shibie.entity.CfgHotkey;

/**
 * 数据层接口：cfg_hotkey。
 * V1 由 CfgHotkeyMapperStub 提供内存实现；接 MyBatis-Plus 时本接口改为继承 BaseMapper，方法签名不变。
 */
public interface CfgHotkeyMapper {

    CfgHotkey selectById(Integer id);

    List<CfgHotkey> selectAll();

    CfgHotkey upsert(CfgHotkey row);

    long count();
}
