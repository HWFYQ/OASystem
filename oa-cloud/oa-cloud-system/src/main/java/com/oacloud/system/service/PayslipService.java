package com.oacloud.system.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.system.dto.PayslipDTO;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 工资条服务
 */
public interface PayslipService {

    /**
     * 分页查询工资条
     */
    PageResult<Map<String, Object>> page(Page<Map<String, Object>> page, String employeeName, Integer year, Integer month);

    /**
     * 员工自助：查询本人已发布的工资条（含明细项），按年月倒序。
     */
    List<Map<String, Object>> my(Long userId);

    /**
     * 可选员工列表（在职），供新增/编辑工资条选择员工用。
     */
    List<Map<String, Object>> listEmployees();

    /**
     * 按年月汇总统计（条数、已发布数、应发/应扣/实发合计）。
     */
    Map<String, Object> summary(Integer year, Integer month);

    /**
     * 根据ID获取工资条详情（含明细）
     */
    Map<String, Object> getById(Long id);

    /**
     * 新增或更新工资条
     */
    Long saveOrUpdate(PayslipDTO dto, Long operatorId);

    /**
     * 删除工资条
     */
    boolean delete(Long id);

    /**
     * 发布工资条
     */
    /**
     * 发布工资条并同步发送邮件给员工（站内信），返回 {mailSent, mailError}。
     */
    Map<String, Object> publish(Long id, Long senderId);

    /**
     * 批量发送工资条到员工邮箱（站内信）
     * @return 成功条数、失败条数、错误明细
     */
    R<Map<String, Object>> batchSend(List<Long> ids, Long senderId);

    /**
     * 从 Excel 批量导入工资条。
     * @return 成功条数、失败条数、错误信息列表
     */
    R<Map<String, Object>> importFromExcel(MultipartFile file, Long operatorId);

    /**
     * 生成 Excel 导入模板字节数组。
     */
    byte[] generateTemplate() throws IOException;

    /**
     * 追加一条提成工资项（跨服务调用）。
     *
     * <p>按 {@code bizKey} 幂等：已发放过的提成直接返回 duplicated=true，不重复加钱；
     * 工资条已发布的拒绝追加，必须先红冲。</p>
     */
    Map<String, Object> appendCommissionItem(Map<String, Object> params, Long operatorId);
}