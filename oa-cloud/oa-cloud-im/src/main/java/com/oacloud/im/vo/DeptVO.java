package com.oacloud.im.vo;

import lombok.Data;

/**
 * 部门 VO（联系人树的层级节点）
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class DeptVO {
    /** 部门ID */
    private Long deptId;
    /** 部门名称 */
    private String deptName;
    /** 部门电话 */
    private String deptTel;
    /** 上级部门ID（前端据此组树） */
    private Long parentId;
}
