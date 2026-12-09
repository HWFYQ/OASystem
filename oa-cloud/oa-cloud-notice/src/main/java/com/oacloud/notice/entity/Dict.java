package com.oacloud.notice.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 字典实体（只读） - 对应 aoa_dict
 * 公告类型 notice_type / 公告状态 notice_status 的名称与颜色都从字典取，
 * 不再由前端硬编码。
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射字典表 aoa_dict
@Data
@TableName("aoa_dict")
public class Dict implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 字典主键，数据库自增 */
    @TableId(value = "dict_id", type = IdType.AUTO)
    private Long dictId;

    /** 字典模型：notice_type / notice_status */
    private String dictModel;

    /** 字典键：如 401 */
    private String dictKey;

    /** 字典值：如 公司公告 */
    private String dictValue;

    /** 展示颜色：如 #409EFF */
    private String dictColor;

    /** 排序 */
    private Integer sortValue;

    private String extra;
}
