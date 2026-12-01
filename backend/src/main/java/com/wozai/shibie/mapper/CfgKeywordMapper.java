package com.wozai.shibie.mapper;

import java.util.List;

import com.wozai.shibie.entity.CfgKeyword;

/**
 * 数据层接口：cfg_keyword。
 * V1 由 CfgKeywordMapperStub 提供内存实现；接 MyBatis-Plus 时本接口改为继承 BaseMapper，方法签名不变。
 */
public interface CfgKeywordMapper {

    CfgKeyword selectById(Integer id);

    List<CfgKeyword> selectAll();

    CfgKeyword upsert(CfgKeyword row);

    long count();
}
