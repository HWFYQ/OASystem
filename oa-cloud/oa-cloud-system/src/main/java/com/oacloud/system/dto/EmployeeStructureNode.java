package com.oacloud.system.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class EmployeeStructureNode {

    private String id;
    private String nodeType;
    private Long deptId;
    private Long employeeId;
    /** 关联的登录账号 aoa_user.user_id，供考勤等按人统计的功能使用 */
    private Long userId;
    private String name;
    private String employeeNo;
    private String positionName;
    /** 部门节点：本部门直属员工数 */
    private Integer directEmployeeCount;
    /** 部门节点：本部门及所有子部门下的员工总数 */
    private Integer employeeCount;
    private List<EmployeeStructureNode> children = new ArrayList<>();
}
