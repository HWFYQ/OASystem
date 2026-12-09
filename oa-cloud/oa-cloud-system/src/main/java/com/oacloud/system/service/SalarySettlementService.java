package com.oacloud.system.service;

import com.oacloud.common.result.PageResult;
import com.oacloud.system.dto.SalaryProfileDTO;

import java.util.Map;

/**
 * 工资条自动结算服务
 *
 * <p>口径（2026-11-06 定稿）：社保按"基数×比例"；先只做手动一键结算指定月份。</p>
 */
public interface SalarySettlementService {

    /**
     * 一键结算指定年月工资条。
     *
     * <p>对每个在职员工：按薪酬档案生成基本工资/岗位工资/社保个人/公积金个人/个税五个自动项
     * （bizKey 幂等，可重复执行）；项目提成等非自动项保留不动；已发布的工资条跳过。</p>
     *
     * @return 结算报告：成功数、锁定数、跳过名单、金额合计
     */
    Map<String, Object> settle(Integer year, Integer month, Long operatorId);

    /**
     * 薪酬档案分页列表（在职员工 + 最新档案版本）。
     */
    PageResult<Map<String, Object>> listProfiles(String keyword, long current, long size);

    /**
     * 保存薪酬档案（插入新版本，调薪留痕）。
     */
    Long saveProfile(SalaryProfileDTO dto, Long operatorId);

    /**
     * 结算口径配置：缴费参数 + 个税税率表。
     */
    Map<String, Object> getConfig();
}