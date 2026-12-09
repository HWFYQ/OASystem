package com.oacloud.system.dto;

import lombok.Data;

/**
 * 员工信息页顶部统计卡片：口径全部在后端算好，前端只负责渲染。
 */
@Data
public class EmployeeOverview {

    /** 在册员工：aoa_user 中在职(user_isoffice=1)且账号有效(ACTIVE)的人数 */
    private Long employeeTotal;

    /** 覆盖部门：aoa_dept 部门总数，不含结构树里的「未分配部门」等虚拟节点 */
    private Long departmentTotal;

    /** 待审核：aoa_employee 中 status = PENDING 的档案数 */
    private Long pendingTotal;
}
