package com.oacloud.address.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 通用关系实体 aoa_rel
 * CONTACT_SHARE: source=contact_id, target=userId, status_key=PENDING|ACCEPTED
 * extra: {catelogName, shareUserId(原分享人)}
 */
// @Data：Lombok 自动生成 getter/setter 等
// @TableName(autoResultMap = true)：启用自动结果映射，配合 typeHandler 使 extra 的 JSON 列能正确转 Map
@Data
@TableName(value = "aoa_rel", autoResultMap = true)
public class Rel implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关系记录主键，数据库自增 */
    @TableId(value = "rel_id", type = IdType.AUTO)
    private Long relId;

    /** 关系类型（本表使用 CONTACT_SHARE 通讯录分享） */
    private String relType;

    /** 来源ID = 联系人ID */
    private Long sourceId;

    /** 目标ID = 被分享用户ID */
    private Long targetId;

    /** 是否已读 */
    private Integer readFlag;

    /** 是否标星 */
    private Integer starFlag;

    /** 是否移入回收站 */
    private Integer trashFlag;

    /** 分享处理状态：PENDING待处理 / ACCEPTED已接受 / REJECTED已拒绝 */
    private String statusKey;

    /** 排序值 */
    private Integer sortValue;

    /** 扩展 JSON（catelogName 分组名、shareUserId 分享人） */
    // @TableField(typeHandler=...)：指定 JSON 类型处理器，读写时自动做 Map 与 JSON 字符串互转
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;

    /** 创建时间 */
    private LocalDateTime createTime;
}
