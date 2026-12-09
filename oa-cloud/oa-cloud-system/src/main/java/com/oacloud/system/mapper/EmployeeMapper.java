package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.system.dto.EmployeeOverview;
import com.oacloud.system.entity.Employee;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface EmployeeMapper extends BaseMapper<Employee> {

    @Select("SELECT e.employee_id, e.username, e.employee_no, e.real_name, e.gender, e.mobile, " +
            "COALESCE(e.company_email, u.company_email) AS company_email, " +
            "COALESCE(u.personal_mail, e.personal_mail) AS personal_mail, " +
            "e.source, e.dept_id, e.position_id, e.hire_date, e.employment_type, e.employment_status, " +
            "e.employment_start, e.employment_end, e.mentor_id, e.status, e.submitted_by, e.submit_time, " +
            "e.reviewed_by, e.review_time, e.review_remark, " +
            "d.dept_name AS dept_name, p.name AS position_name, " +
            "submitter.user_realname AS submitter_name, reviewer.user_realname AS reviewer_name, mentor.user_realname AS mentor_name " +
            "FROM aoa_employee e " +
            "LEFT JOIN aoa_dept d ON e.dept_id = d.dept_id " +
            "LEFT JOIN aoa_position p ON e.position_id = p.position_id " +
            "LEFT JOIN aoa_user submitter ON e.submitted_by = submitter.user_id " +
            "LEFT JOIN aoa_user reviewer ON e.reviewed_by = reviewer.user_id " +
            "LEFT JOIN aoa_user mentor ON e.mentor_id = mentor.user_id " +
            "LEFT JOIN aoa_user u ON e.username = u.user_name " +
            "WHERE (#{status} IS NULL OR e.status = #{status}) " +
            "AND (#{keyword} IS NULL OR e.username LIKE CONCAT('%', #{keyword}, '%') " +
            "OR e.employee_no LIKE CONCAT('%', #{keyword}, '%') " +
            "OR e.real_name LIKE CONCAT('%', #{keyword}, '%')) " +
            "ORDER BY e.submit_time DESC, e.employee_id DESC")
    IPage<Employee> selectEmployeePage(Page<Employee> page,
                                       @Param("status") String status,
                                       @Param("keyword") String keyword);

    @Select("SELECT * FROM aoa_employee WHERE employee_no = #{employeeNo} LIMIT 1")
    Employee selectByEmployeeNo(@Param("employeeNo") String employeeNo);

    @Select("SELECT * FROM aoa_employee WHERE username = #{username} LIMIT 1")
    Employee selectByUsername(@Param("username") String username);

    @Select("SELECT e.employee_id, e.username, e.employee_no, e.real_name, e.gender, e.mobile, " +
            "COALESCE(e.company_email, u.company_email) AS company_email, " +
            "COALESCE(u.personal_mail, e.personal_mail) AS personal_mail, " +
            "e.source, COALESCE(e.dept_id, u.dept_id, u2.dept_id) AS dept_id, " +
            "e.position_id, e.hire_date, e.employment_type, e.employment_status, " +
            "e.employment_start, e.employment_end, e.mentor_id, e.status, e.submitted_by, e.submit_time, " +
            "e.reviewed_by, e.review_time, e.review_remark, " +
            "COALESCE(u.user_id, u2.user_id) AS user_id, p.name AS position_name " +
            "FROM aoa_employee e " +
            "LEFT JOIN aoa_position p ON e.position_id = p.position_id " +
            "LEFT JOIN aoa_user u ON e.username = u.user_name " +
            "LEFT JOIN aoa_user u2 ON u.user_id IS NULL AND e.employee_no IS NOT NULL AND e.employee_no = u2.employee_no " +
            "WHERE (#{status} IS NULL OR e.status = #{status}) " +
            "ORDER BY COALESCE(e.dept_id, u.dept_id, u2.dept_id), e.employee_no, e.real_name, e.employee_id")
    List<Employee> selectOrganizationEmployees(@Param("status") String status);

    /**
     * 员工信息页统计卡片：在册员工按 aoa_user 在职账号计，覆盖部门按 aoa_dept 实际部门计，
     * 均不含结构树中的「未分配部门」虚拟节点。
     */
    @Select("SELECT " +
            "(SELECT COUNT(*) FROM aoa_user WHERE user_isoffice = 1 AND account_status = 'ACTIVE') AS employee_total, " +
            "(SELECT COUNT(*) FROM aoa_dept) AS department_total, " +
            "(SELECT COUNT(*) FROM aoa_employee WHERE status = 'PENDING') AS pending_total")
    EmployeeOverview selectOverview();
}
