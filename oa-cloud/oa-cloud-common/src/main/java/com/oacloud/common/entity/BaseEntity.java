package com.oacloud.common.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 实体基类 (显式 getter/setter)
 *
 * <p>所有业务实体的公共父类：统一主键与审计字段（创建/更新时间、创建/更新人），
 * 配合 {@link com.oacloud.common.config.MybatisMetaObjectHandler} 在插入/更新时自动填充，
 * 业务代码无需手工 set 这些字段。</p>
 */
public class BaseEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键ID */
    // @TableId(type = IdType.AUTO)：标记 MyBatis-Plus 主键字段，AUTO 表示使用数据库自增
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 创建时间 */
    // @TableField(fill = FieldFill.INSERT)：插入时由 MetaObjectHandler 自动填充该字段
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /** 更新时间 */
    // FieldFill.INSERT_UPDATE：插入和更新时都自动填充
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    /** 创建人ID */
    @TableField(fill = FieldFill.INSERT)
    private Long createBy;

    /** 更新人ID */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;

    /** 备注 */
    private String remark;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
    public Long getCreateBy() { return createBy; }
    public void setCreateBy(Long createBy) { this.createBy = createBy; }
    public Long getUpdateBy() { return updateBy; }
    public void setUpdateBy(Long updateBy) { this.updateBy = updateBy; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
}
