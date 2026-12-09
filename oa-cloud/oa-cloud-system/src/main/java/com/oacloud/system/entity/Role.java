package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 角色实体 - 对应表 aoa_role_
 * 字段: role_id, role_name, role_value, create_time, role_describe, menu_ids(JSON)
 * menu_ids 使用 String 存储 JSON 字符串，Service 层用 Hutool JSONUtil 互转
 */
@Data
@TableName(value = "aoa_role_")
public class Role implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId("role_id")
    private Long roleId;

    /** 角色名称 */
    private String roleName;

    /** 稳定的角色编码 */
    private String roleCode;

    /** CORE / FUNCTIONAL / LEGACY */
    private String roleType;

    /** 角色数值(等级/权重) */
    private Integer roleValue;

    /** 创建时间 */
    private Date createTime;

    /** 角色描述 */
    private String roleDescribe;

    /** SELF / DEPT / DEPT_TREE / ALL */
    private String dataScope;

    /**
     * 菜单ID数组 JSON 字符串
     * 例: "[1, 2, 3, 10, 11]"
     * Service 层使用 Hutool JSONUtil.toList / JSONUtil.toJsonStr 互转
     */
    private String menuIds;
}
