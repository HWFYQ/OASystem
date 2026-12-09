package com.oacloud.biz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 单据与流程的关联关系
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射单据-流程关联表
@Data
@TableName("aoa_biz_process_link")
public class BizProcessLink implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关联记录主键，数据库自增 */
    @TableId(value = "link_id", type = IdType.AUTO)
    private Long linkId;

    /** 单据类型编码 */
    private String bizType;

    /** aoa_biz_form.biz_id */
    private Long bizId;

    /** aoa_process.process_id */
    private Long processId;

    /** ACTIVE/FINISHED/CANCELLED */
    private String status;

    private Date createTime;
}
