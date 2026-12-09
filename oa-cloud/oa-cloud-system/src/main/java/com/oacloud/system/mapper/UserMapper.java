package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.system.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 用户 Mapper - 对齐 aoa_user 精简字段 (新增 settings JSON)
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {

    /**
     * 分页查询用户（含部门、职位、角色名称）
     */
    @Select("SELECT u.company_email AS companyEmail, u.personal_mail AS personalMail, u.*, d.dept_name, r.role_name, p.name as position_name " +
            "FROM aoa_user u " +
            "LEFT JOIN aoa_dept d ON u.dept_id = d.dept_id " +
            "LEFT JOIN aoa_role_ r ON u.role_id = r.role_id " +
            "LEFT JOIN aoa_position p ON u.position_id = p.position_id " +
            "WHERE 1=1 " +
            "AND (#{userName} IS NULL OR u.user_name LIKE CONCAT('%', #{userName}, '%')) " +
            "AND (#{realName} IS NULL OR u.user_realname LIKE CONCAT('%', #{realName}, '%')) " +
            "AND (#{deptId} IS NULL OR u.dept_id = #{deptId}) " +
            "AND (#{roleId} IS NULL OR u.role_id = #{roleId} OR EXISTS " +
            "  (SELECT 1 FROM aoa_user_role ur WHERE ur.user_id = u.user_id AND ur.role_id = #{roleId} AND ur.is_active = 1)) " +
            "AND (#{userIsoffice} IS NULL OR u.user_isoffice = #{userIsoffice}) " +
            "AND (#{employmentType} IS NULL OR u.employment_type = #{employmentType}) " +
            "AND (#{accountStatus} IS NULL OR u.account_status = #{accountStatus}) " +
            "ORDER BY u.user_id DESC")
    IPage<Map<String, Object>> selectUserPage(Page<User> page,
                                              @Param("userName") String userName,
                                              @Param("realName") String realName,
                                              @Param("deptId") Long deptId,
                                              @Param("roleId") Long roleId,
                                              @Param("userIsoffice") Integer userIsoffice,
                                              @Param("employmentType") String employmentType,
                                              @Param("accountStatus") String accountStatus);

    @Select("SELECT u.user_id AS userId, u.user_name AS userName, u.employee_no AS employeeNo, u.user_realname AS realName, " +
            "u.user_mobile AS mobile, u.company_email AS companyEmail, u.personal_mail AS personalMail, u.registration_status AS registrationStatus, " +
            "u.user_jointime AS applyTime, u.registration_review_time AS reviewTime, " +
            "u.registration_review_remark AS reviewRemark, reviewer.user_realname AS reviewerName " +
            "FROM aoa_user u LEFT JOIN aoa_user reviewer ON u.registration_review_by = reviewer.user_id " +
            "WHERE u.self_registered = 1 " +
            "AND (#{registrationStatus} IS NULL OR u.registration_status = #{registrationStatus}) " +
            "AND (#{employeeNo} IS NULL OR u.employee_no LIKE CONCAT('%', #{employeeNo}, '%')) " +
            "AND (#{realName} IS NULL OR u.user_realname LIKE CONCAT('%', #{realName}, '%')) " +
            "ORDER BY u.user_jointime DESC, u.user_id DESC")
    IPage<Map<String, Object>> selectRegistrationPage(Page<User> page,
                                                       @Param("registrationStatus") Integer registrationStatus,
                                                       @Param("employeeNo") String employeeNo,
                                                       @Param("realName") String realName);

    /** 侧栏「注册审批」徽标：待审核的自注册账号数 */
    @Select("SELECT COUNT(*) FROM aoa_user WHERE self_registered = 1 AND registration_status = 0")
    int countRegistrationPending();

    /**
     * 邮件联系人：用于发件/抄送下拉，排除当前用户。
     * 带上所属部门（deptId/deptName），前端按部门分组展示；未分配部门的排在最后。
     */
    @Select("SELECT u.user_id AS userId, u.user_realname AS realName, u.company_email AS companyEmail, " +
            "u.dept_id AS deptId, d.dept_name AS deptName " +
            "FROM aoa_user u " +
            "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
            "WHERE (u.company_email IS NOT NULL AND u.company_email != '') " +
            "AND (#{excludeUserId} IS NULL OR u.user_id != #{excludeUserId}) " +
            "ORDER BY (u.dept_id IS NULL), d.dept_name, u.user_realname, u.user_id")
    List<Map<String, Object>> selectMailContacts(@Param("excludeUserId") Long excludeUserId);

    /**
     * 获取用户详情（含部门、职位、角色名称）
     * 注: Map 结果不受 map-underscore-to-camel-case 影响, 需显式别名保证前端拿到驼峰字段
     */
    @Select("SELECT u.user_id AS userId, u.user_name AS userName, u.user_realname AS userRealname, " +
            "u.employee_no AS employeeNo, u.user_sex AS userSex, u.role_id AS roleId, u.dept_id AS deptId, u.position_id AS positionId, " +
            "u.father_id AS fatherId, u.user_mobile AS userMobile, u.company_email AS companyEmail, u.personal_mail AS personalMail, " +
            "u.user_tel AS userTel, u.user_address AS userAddress, u.user_image AS userImage, " +
            "u.user_theme AS userTheme, " +
            "u.user_jointime AS userJointime, u.user_lastlogintime AS userLastlogintime, " +
            "u.user_isoffice AS userIsoffice, u.holiday AS holiday, " +
            "u.registration_status AS registrationStatus, u.employment_type AS employmentType, " +
            "u.account_status AS accountStatus, u.valid_from AS validFrom, u.valid_until AS validUntil, " +
            "u.mentor_id AS mentorId, mentor.user_realname AS mentorName, " +
            "d.dept_name AS deptName, r.role_name AS roleName, r.role_code AS roleCode, p.name AS positionName " +
            "FROM aoa_user u " +
            "LEFT JOIN aoa_dept d ON u.dept_id = d.dept_id " +
            "LEFT JOIN aoa_role_ r ON u.role_id = r.role_id " +
            "LEFT JOIN aoa_position p ON u.position_id = p.position_id " +
            "LEFT JOIN aoa_user mentor ON u.mentor_id = mentor.user_id " +
            "WHERE u.user_id = #{userId}")
    Map<String, Object> selectUserDetail(@Param("userId") Long userId);

    /**
     * 根据用户名查询
     */
    @Select("SELECT * FROM aoa_user WHERE user_name = #{userName} LIMIT 1")
    User selectByUserName(@Param("userName") String userName);

    @Select("SELECT * FROM aoa_user WHERE employee_no = #{employeeNo} LIMIT 1")
    User selectByEmployeeNo(@Param("employeeNo") String employeeNo);

    /**
     * 获取某部门下的用户列表
     */
    @Select("SELECT u.*, p.name as position_name FROM aoa_user u " +
            "LEFT JOIN aoa_position p ON u.position_id = p.position_id " +
            "WHERE u.dept_id = #{deptId} ORDER BY u.user_id")
    List<Map<String, Object>> selectUsersByDept(@Param("deptId") Long deptId);

    /**
     * 获取部门及所有下级部门的在职成员：WITH RECURSIVE 展开部门树，
     * 只取在职且账号 ACTIVE 的人，避免把离职/待审账号拉进会议邀请。
     * 「研发部所有成员」这类口径必须包含子部门，故单独提供，不改动 byDept 既有语义。
     */
    @Select("WITH RECURSIVE dept_tree AS (" +
            "SELECT dept_id FROM aoa_dept WHERE dept_id = #{deptId} " +
            "UNION ALL " +
            "SELECT d.dept_id FROM aoa_dept d JOIN dept_tree t ON d.parent_id = t.dept_id" +
            ") " +
            "SELECT u.user_id AS userId, u.user_name AS userName, u.user_realname AS realName, " +
            "u.dept_id AS deptId, d.dept_name AS deptName, p.name AS positionName " +
            "FROM aoa_user u JOIN dept_tree t ON t.dept_id = u.dept_id " +
            "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
            "LEFT JOIN aoa_position p ON p.position_id = u.position_id " +
            "WHERE u.user_isoffice = 1 " +
            "AND (u.account_status IS NULL OR u.account_status = 'ACTIVE') " +
            "ORDER BY u.dept_id, u.user_id")
    List<Map<String, Object>> selectDeptMembersIncludingChildren(@Param("deptId") Long deptId);

    /**
     * 查询可担任部门经理的在职、有效用户。
     * 同时兼容用户主角色和多角色关联表中的部门经理角色。
     */
    @Select("SELECT DISTINCT u.user_id AS userId, u.user_name AS userName, " +
            "u.user_realname AS realName, u.dept_id AS deptId, d.dept_name AS deptName " +
            "FROM aoa_user u " +
            "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
            "WHERE u.user_isoffice = 1 " +
            "AND (u.account_status IS NULL OR u.account_status = 'ACTIVE') " +
            "AND (u.valid_from IS NULL OR u.valid_from <= CURRENT_DATE) " +
            "AND (u.valid_until IS NULL OR u.valid_until >= CURRENT_DATE) " +
            "AND (EXISTS (SELECT 1 FROM aoa_role_ r " +
            "            WHERE r.role_id = u.role_id " +
            "              AND r.role_code IN ('DEPT_MANAGER', 'DEPARTMENT_MANAGER')) " +
            "     OR EXISTS (SELECT 1 FROM aoa_user_role ur " +
            "                INNER JOIN aoa_role_ r ON r.role_id = ur.role_id " +
            "                WHERE ur.user_id = u.user_id AND ur.is_active = 1 " +
            "                  AND (ur.valid_until IS NULL OR ur.valid_until >= CURRENT_DATE) " +
            "                  AND r.role_code IN ('DEPT_MANAGER', 'DEPARTMENT_MANAGER'))) " +
            "ORDER BY u.user_realname, u.user_name, u.user_id")
    List<Map<String, Object>> selectDepartmentManagers();

    @Select("SELECT COUNT(1) FROM aoa_user u " +
            "WHERE u.user_id = #{userId} AND u.user_isoffice = 1 " +
            "AND (u.account_status IS NULL OR u.account_status = 'ACTIVE') " +
            "AND (u.valid_from IS NULL OR u.valid_from <= CURRENT_DATE) " +
            "AND (u.valid_until IS NULL OR u.valid_until >= CURRENT_DATE) " +
            "AND (EXISTS (SELECT 1 FROM aoa_role_ r " +
            "            WHERE r.role_id = u.role_id " +
            "              AND r.role_code IN ('DEPT_MANAGER', 'DEPARTMENT_MANAGER')) " +
            "     OR EXISTS (SELECT 1 FROM aoa_user_role ur " +
            "                INNER JOIN aoa_role_ r ON r.role_id = ur.role_id " +
            "                WHERE ur.user_id = u.user_id AND ur.is_active = 1 " +
            "                  AND (ur.valid_until IS NULL OR ur.valid_until >= CURRENT_DATE) " +
            "                  AND r.role_code IN ('DEPT_MANAGER', 'DEPARTMENT_MANAGER')))")
    int countActiveDepartmentManager(@Param("userId") Long userId);
}
