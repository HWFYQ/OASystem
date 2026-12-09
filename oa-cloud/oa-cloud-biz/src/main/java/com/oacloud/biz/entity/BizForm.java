package com.oacloud.biz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 业务单据主表 - 所有业务模块单据的统一入口
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射单据主表 aoa_biz_form
@Data
@TableName("aoa_biz_form")
public class BizForm implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 单据主键，数据库自增 */
    // @TableId(type = IdType.AUTO)：主键映射 + 自增策略
    @TableId(value = "biz_id", type = IdType.AUTO)
    private Long bizId;

    /** 单据类型, 对应 aoa_biz_form_meta.biz_type */
    private String bizType;

    /** 单据编号（按注册表前缀生成，如 CG20261119001） */
    private String bizCode;

    /** 单据标题 */
    private String title;

    /** 单据金额（BigDecimal 保证金额精度） */
    private BigDecimal amount;

    /** 单据状态：DRAFT草稿/APPROVING审批中/APPROVED已通过/REJECTED已驳回/CANCELLED已取消 */
    private String status;

    /** 关联项目 */
    private Long projectId;

    /** 申请人 */
    private Long applicantId;

    /** 申请人部门 */
    private Long deptId;

    /** 关联流程 */
    private Long processId;

    /** 表单数据快照 JSON（发起审批时冻结，保证审批内容可追溯） */
    private String formData;

    /** 乐观锁版本号 */
    private Integer version;

    /** 备注 */
    private String remark;

    /** 创建人ID */
    private Long createBy;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;
}
