package com.oacloud.system.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.PageResult;
import com.oacloud.system.dto.EmployeeOverview;
import com.oacloud.system.dto.EmployeeStructureNode;
import com.oacloud.system.entity.Employee;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface EmployeeService {

    PageResult<Employee> getPage(Page<Employee> page, String status, String keyword, Long requesterId);

    int importEmployees(MultipartFile file, Long submitterId);

    boolean review(Long employeeId, boolean approved, String remark, Long reviewerId);

    /** 人事总监撤销本人上传的待审核员工信息 */
    boolean withdraw(Long employeeId, Long requesterId);

    List<EmployeeStructureNode> getOrganizationTree(String status, Long requesterId);

    /** 员工信息页统计卡片：在册员工 / 覆盖部门 / 待审核 */
    EmployeeOverview getOverview(Long requesterId);

    boolean deleteEmployee(Long employeeId, Long requesterId);

    Workbook createTemplate();
}
