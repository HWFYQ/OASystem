package com.oacloud.biz.service;

import com.oacloud.biz.entity.BizForm;
import com.oacloud.biz.entity.BizFormMeta;

import java.util.List;
import java.util.Map;

/**
 * 业务单据总线服务
 *
 * <p>约定：单据编号、单据-流程绑定、状态流转全部在后端完成，调用方只传业务字段。</p>
 */
public interface BizFormService {

    /** 单据类型列表 */
    List<BizFormMeta> listMeta();

    /** 查询单据类型 */
    BizFormMeta getMeta(String bizType);

    /** 新增单据类型（bizType 唯一，重复报错） */
    BizFormMeta createMeta(BizFormMeta meta);

    /** 修改单据类型（bizType 不可改） */
    BizFormMeta updateMeta(BizFormMeta meta);

    /** 停用单据类型（逻辑停用，不物理删除，历史单据仍可追溯） */
    void disableMeta(String bizType);

    /**
     * 创建单据（生成编号 + 落库 + 返回 bizId）
     *
     * @param bizType     单据类型
     * @param title       单据标题
     * @param amount      金额
     * @param projectId   关联项目（可空）
     * @param applicantId 申请人
     * @param formData    表单数据
     * @return 单据主表记录
     */
    BizForm createForm(String bizType, String title, java.math.BigDecimal amount,
                       Long projectId, Long applicantId, Map<String, Object> formData);

    /** 单据详情（含表单数据解析后的 map） */
    Map<String, Object> detail(Long bizId);

    /** 我发起的单据 */
    List<Map<String, Object>> myForms(Long applicantId, String bizType);

    /** 按项目查询单据 */
    List<Map<String, Object>> formsByProject(Long projectId, String bizType);

    /** 绑定流程并置为审批中 */
    void bindProcess(String bizType, Long bizId, Long processId);

    /** 更新单据状态（审批回调） */
    void updateStatus(Long bizId, String status);

    /** 单据列表（按类型分页外层的简化列表） */
    List<BizForm> listByType(String bizType, String status);

    /** 按流程ID反查单据 */
    Map<String, Object> detailByProcess(Long processId);
}
