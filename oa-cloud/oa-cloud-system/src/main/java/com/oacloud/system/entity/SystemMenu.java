package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 系统菜单实体 - 对应表 aoa_sys_menu
 * 字段: menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code
 */
@Data
@TableName("aoa_sys_menu")
public class SystemMenu implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId("menu_id")
    private Long menuId;

    /** 菜单名称 */
    @TableField("menu_name")
    private String menuName;

    /** 菜单图标 */
    @TableField("menu_icon")
    private String menuIcon;

    /** 菜单URL / 路由路径 */
    @TableField("menu_url")
    private String menuUrl;

    /** 父级菜单ID (0 表示顶级) */
    @TableField("parent_id")
    private Long parentId;

    /** 排序号 */
    @TableField("sort_id")
    private Integer sortId;

    /** 菜单层级 */
    @TableField("menu_grade")
    private Integer menuGrade;

    /** 菜单类型: 目录/菜单/按钮 */
    @TableField("menu_type")
    private String menuType;

    /** 是否显示: true/false */
    @TableField("is_show")
    private String isShow;

    /** 权限标识编码, 如 "system:user:add" */
    @TableField("perm_code")
    private String permCode;
}
