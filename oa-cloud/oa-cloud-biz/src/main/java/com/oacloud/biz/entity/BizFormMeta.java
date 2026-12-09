package com.oacloud.biz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 单据类型注册表 - 新增单据类型=插一条配置, 流程引擎不再硬编码
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射注册表 aoa_biz_form_meta
@Data
@TableName("aoa_biz_form_meta")
public class BizFormMeta implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 注册表主键，数据库自增 */
    @TableId(value = "meta_id", type = IdType.AUTO)
    private Long metaId;

    /** 单据类型编码 */
    private String bizType;

    /** 单据类型名称 */
    private String bizName;

    /** 编号前缀 */
    private String codePrefix;

    /** 绑定的流程类型 */
    private String processType;

    /** 表单主字段 JSON */
    private String mainFields;

    /** 标题拼接规则 */
    private String titleRule;

    /** 1启用 0停用 */
    private Integer status;

    private String remark;

    private Date createTime;
}
