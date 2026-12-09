package com.oacloud.system.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.ResultCode;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.common.util.JwtUtil;
import com.oacloud.system.entity.Role;
import com.oacloud.system.entity.SystemMenu;
import com.oacloud.system.entity.User;
import com.oacloud.system.entity.Position;
import com.oacloud.system.entity.Employee;
import com.oacloud.system.entity.Dept;
import com.oacloud.system.mapper.DeptMapper;
import com.oacloud.system.mapper.EmployeeMapper;
import com.oacloud.system.mapper.PositionMapper;
import com.oacloud.system.mapper.RoleMapper;
import com.oacloud.system.mapper.SystemMenuMapper;
import com.oacloud.system.mapper.UserMapper;
import com.oacloud.system.mapper.UserRoleMapper;
import com.oacloud.system.service.AuditService;
import com.oacloud.system.service.UserService;
import com.oacloud.system.entity.UserRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.stream.Collectors;

/**
 * 用户服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private static final Set<String> CORE_ROLE_CODES = Set.of(
            "SYS_ADMIN", "COMPANY_LEADER", "DEPT_MANAGER", "EMPLOYEE"
    );
    private static final Set<String> FUNCTIONAL_ROLE_CODES = Set.of(
            "HR_SPECIALIST", "FINANCE", "ADMIN_SPECIALIST"
    );
    private static final Set<String> APPEARANCE_THEMES = Set.of("light", "dark", "glass", "midnight");

    private final UserMapper userMapper;
    private final EmployeeMapper employeeMapper;
    private final DeptMapper deptMapper;
    private final PositionMapper positionMapper;
    private final RoleMapper roleMapper;
    private final SystemMenuMapper systemMenuMapper;
    private final UserRoleMapper userRoleMapper;
    private final AuditService auditService;
    private final PermissionGuard permissionGuard;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public Map<String, Object> login(String userName, String password, String ip, String browser, String deviceType) {
        User user = userMapper.selectByUserName(userName);
        if (user == null) {
            auditService.logLogin(null, userName, ip, browser, deviceType, 0);
            throw new BusinessException(ResultCode.LOGIN_ERROR);
        }
        if (!Objects.equals(user.getPassword(), password)) {
            auditService.logLogin(user.getUserId(), userName, ip, browser, deviceType, 0);
            throw new BusinessException(ResultCode.LOGIN_ERROR);
        }
        if (user.getRegistrationStatus() != null && user.getRegistrationStatus() != 1) {
            String message = user.getRegistrationStatus() == 0
                    ? "账号注册申请正在等待系统管理员审核"
                    : "账号注册申请未通过，请联系系统管理员";
            auditService.logLogin(user.getUserId(), userName, ip, browser, deviceType, 0);
            throw new BusinessException(message);
        }
        if (Objects.equals(user.getUserIsoffice(), 0)) {
            auditService.logLogin(user.getUserId(), userName, ip, browser, deviceType, 0);
            throw new BusinessException("账号已停用，请联系系统管理员");
        }
        try {
            validateAccountWindow(user);
        } catch (BusinessException exception) {
            auditService.logLogin(user.getUserId(), userName, ip, browser, deviceType, 0);
            throw exception;
        }
        // 生成Token
        String token = JwtUtil.generateToken(user.getUserId(), user.getUserName(), user.getRoleId());
        // 更新登录信息
        User update = new User();
        update.setUserId(user.getUserId());
        update.setUserLastlogintime(new Date());
        userMapper.updateById(update);
        // 返回用户信息
        Map<String, Object> detail = userMapper.selectUserDetail(user.getUserId());
        if (detail == null) {
            detail = new HashMap<>();
            detail.put("userId", user.getUserId());
            detail.put("userName", user.getUserName());
            detail.put("userRealname", user.getUserRealname());
            detail.put("roleId", user.getRoleId());
        }
        addRoleDetails(detail);
        detail.put("token", token);
        // 记录登录成功日志
        auditService.logLogin(user.getUserId(), userName, ip, browser, deviceType, 1);
        return detail;
    }

    @Override
    public String getUserTheme(Long userId) {
        User user = userMapper.selectById(userId);
        return user == null ? null : user.getUserTheme();
    }

    @Override
    public String saveUserTheme(Long userId, String theme) {
        String normalized = StrUtil.isBlank(theme) ? null : theme.trim().toLowerCase();
        if (normalized != null && !APPEARANCE_THEMES.contains(normalized)) {
            throw new BusinessException("主题设置无效");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getUserId, userId)
                .set(User::getUserTheme, normalized));
        return normalized;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean register(String userName, String employeeNo, String password, String realName, String mobile, String companyEmail) {
        String normalizedUserName = userName == null ? null : userName.trim();
        String normalizedEmployeeNo = employeeNo == null ? null : employeeNo.trim();
        String normalizedPassword = password == null ? null : password.trim();
        String normalizedRealName = realName == null ? null : realName.trim();
        String normalizedMobile = mobile == null ? null : mobile.trim();
        String normalizedEmail = companyEmail == null ? null : companyEmail.trim();

        if (StrUtil.isBlank(normalizedUserName) || !normalizedUserName.matches("^[a-zA-Z0-9_]{3,20}$")) {
            throw new BusinessException("用户名须为3-20位字母、数字或下划线");
        }
        if (StrUtil.isBlank(normalizedEmployeeNo) || !normalizedEmployeeNo.matches("^[a-zA-Z0-9_-]{2,30}$")) {
            throw new BusinessException("工号须为2-30位字母、数字、下划线或横线");
        }
        if (StrUtil.isBlank(normalizedPassword) || normalizedPassword.length() < 6 || normalizedPassword.length() > 50) {
            throw new BusinessException("密码长度须为6-50位");
        }
        if (StrUtil.isBlank(normalizedRealName) || normalizedRealName.length() > 50) {
            throw new BusinessException("请填写真实姓名");
        }
        if (StrUtil.isBlank(normalizedMobile) || !normalizedMobile.matches("^1[3-9]\\d{9}$")) {
            throw new BusinessException("手机号格式不正确");
        }
        if (StrUtil.isBlank(normalizedEmail)
                || !normalizedEmail.matches("^[A-Za-z0-9+._%\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")) {
            throw new BusinessException("公司邮箱格式不正确");
        }
        if (userMapper.selectByUserName(normalizedUserName) != null) {
            throw new BusinessException(ResultCode.USER_ALREADY_EXISTS);
        }
        if (userMapper.selectByEmployeeNo(normalizedEmployeeNo) != null) {
            throw new BusinessException("该工号已被注册");
        }

        Employee employee = employeeMapper.selectByEmployeeNo(normalizedEmployeeNo);
        if (employee == null || !"APPROVED".equalsIgnoreCase(employee.getStatus())) {
            throw new BusinessException("未找到人事部门已审核的员工档案，请联系管理员");
        }
        if (!normalizedRealName.equals(employee.getRealName())) {
            throw new BusinessException("姓名与员工档案不一致");
        }
        if (StrUtil.isNotBlank(employee.getMobile()) && !normalizedMobile.equals(employee.getMobile())) {
            throw new BusinessException("手机号与员工档案不一致");
        }
        if (StrUtil.isNotBlank(employee.getCompanyEmail()) && !normalizedEmail.equalsIgnoreCase(employee.getCompanyEmail())) {
            throw new BusinessException("公司邮箱与员工档案不一致");
        }

        User user = new User();
        user.setUserName(normalizedUserName);
        user.setEmployeeNo(normalizedEmployeeNo);
        user.setPassword(normalizedPassword);
        user.setUserRealname(normalizedRealName);
        user.setUserSex(employee.getGender());
        user.setUserMobile(StrUtil.isBlank(normalizedMobile) ? null : normalizedMobile);
        user.setCompanyEmail(StrUtil.isBlank(normalizedEmail) ? null : normalizedEmail);
        user.setUserBirth(employee.getBirthDate() == null ? null : java.sql.Date.valueOf(employee.getBirthDate()));
        user.setUserAddress(employee.getHomeAddress());
        user.setUserIdcard(employee.getIdCard());
        user.setDeptId(employee.getDeptId());
        user.setPositionId(employee.getPositionId());
        user.setMentorId(employee.getMentorId());
        user.setEmploymentType(normalizeEmploymentType(employee.getEmploymentType()));
        user.setValidFrom(employee.getEmploymentStart());
        user.setValidUntil(employee.getEmploymentEnd());
        user.setRoleId(defaultRoleForEmployment(user.getEmploymentType()));
        user.setUserIsoffice(0);
        user.setAccountStatus("PENDING");
        user.setRegistrationStatus(0);
        user.setSelfRegistered(1);
        user.setUserJointime(new Date());
        return userMapper.insert(user) > 0;
    }

    @Override
    public PageResult<Map<String, Object>> getRegistrationPage(Page<User> page, Integer registrationStatus,
                                                                String employeeNo, String realName,
                                                                Long requesterId) {
        assertSystemAdmin(requesterId);
        var result = userMapper.selectRegistrationPage(page, registrationStatus,
                StrUtil.blankToDefault(employeeNo, null), StrUtil.blankToDefault(realName, null));
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public int getRegistrationPendingCount(Long requesterId) {
        assertSystemAdmin(requesterId);
        return userMapper.countRegistrationPending();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean reviewRegistration(Long userId, boolean approved, String remark, Long reviewerId) {
        assertSystemAdmin(reviewerId);
        User application = userMapper.selectById(userId);
        if (application == null) {
            throw new BusinessException(ResultCode.USER_NOT_FOUND);
        }
        if (!Objects.equals(application.getRegistrationStatus(), 0)) {
            throw new BusinessException("该注册申请已经审核，不能重复操作");
        }
        User update = new User();
        update.setUserId(userId);
        update.setRegistrationStatus(approved ? 1 : 2);
        update.setUserIsoffice(approved ? 1 : 0);
        update.setAccountStatus(approved ? "ACTIVE" : "SUSPENDED");
        update.setRegistrationReviewBy(reviewerId);
        update.setRegistrationReviewTime(new Date());
        update.setRegistrationReviewRemark(StrUtil.isBlank(remark) ? null : remark.trim());
        boolean updated = userMapper.updateById(update) > 0;
        if (updated && approved) {
            Employee existingEmployee = employeeMapper.selectByUsername(application.getUserName());
            if (existingEmployee == null && StrUtil.isNotBlank(application.getEmployeeNo())) {
                existingEmployee = employeeMapper.selectByEmployeeNo(application.getEmployeeNo());
            }
            if (existingEmployee == null || !"APPROVED".equalsIgnoreCase(existingEmployee.getStatus())) {
                throw new BusinessException("注册账号必须匹配人事部门已审核的员工档案");
            }
            if (StrUtil.isNotBlank(existingEmployee.getUsername())
                    && !Objects.equals(existingEmployee.getUsername(), application.getUserName())) {
                throw new BusinessException("工号 " + application.getEmployeeNo() + " 已绑定其他用户名");
            }
            Employee employeeUpdate = new Employee();
            employeeUpdate.setEmployeeId(existingEmployee.getEmployeeId());
            employeeUpdate.setUsername(application.getUserName());
            employeeUpdate.setReviewRemark(StrUtil.isBlank(remark) ? "注册申请审核通过" : remark.trim());
            employeeMapper.updateById(employeeUpdate);

            String employmentType = normalizeEmploymentType(existingEmployee.getEmploymentType());
            Long primaryRoleId = defaultRoleForEmployment(employmentType);
            User accountUpdate = new User();
            accountUpdate.setUserId(userId);
            accountUpdate.setDeptId(existingEmployee.getDeptId());
            accountUpdate.setPositionId(existingEmployee.getPositionId());
            accountUpdate.setUserBirth(existingEmployee.getBirthDate() == null ? null : java.sql.Date.valueOf(existingEmployee.getBirthDate()));
            accountUpdate.setUserAddress(existingEmployee.getHomeAddress());
            accountUpdate.setUserIdcard(existingEmployee.getIdCard());
            accountUpdate.setMentorId(existingEmployee.getMentorId());
            accountUpdate.setEmploymentType(employmentType);
            accountUpdate.setValidFrom(existingEmployee.getEmploymentStart());
            accountUpdate.setValidUntil(existingEmployee.getEmploymentEnd());
            accountUpdate.setRoleId(primaryRoleId);
            accountUpdate.setAccountStatus("ACTIVE");
            accountUpdate.setUserIsoffice(1);
            userMapper.updateById(accountUpdate);
            List<Long> approvedRoleIds = new ArrayList<>(List.of(primaryRoleId));
            ensureFunctionalRolesForPosition(accountUpdate, approvedRoleIds);
            validateRoleModel(accountUpdate, approvedRoleIds);
            replaceUserRoles(userId, approvedRoleIds, reviewerId, existingEmployee.getEmploymentEnd());
        }
        return updated;
    }

    @Override
    public PageResult<Map<String, Object>> getUserPage(Page<User> page, String userName, String realName,
                                                        Long deptId, Long roleId, Integer userIsoffice,
                                                        String employmentType, String accountStatus) {
        var result = userMapper.selectUserPage(page, userName, realName, deptId, roleId, userIsoffice,
                StrUtil.blankToDefault(employmentType, null), StrUtil.blankToDefault(accountStatus, null));
        result.getRecords().forEach(this::addRoleDetails);
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public Map<String, Object> getUserById(Long userId) {
        Map<String, Object> detail = userMapper.selectUserDetail(userId);
        addRoleDetails(detail);
        return detail;
    }

    @Override
    public Map<String, Object> getUserByUserName(String userName) {
        User user = userMapper.selectByUserName(userName);
        if (user == null) return null;
        Map<String, Object> detail = userMapper.selectUserDetail(user.getUserId());
        addRoleDetails(detail);
        return detail;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addUser(User user) {
        validatePositionDepartment(user);
        prepareEmployment(user);
        User exist = userMapper.selectByUserName(user.getUserName());
        if (exist != null) {
            throw new BusinessException(ResultCode.USER_ALREADY_EXISTS);
        }
        // 未填写时使用明文默认密码。
        if (user.getPassword() == null || user.getPassword().isBlank()) {
            user.setPassword("123456");
        }
        if (user.getUserJointime() == null) {
            user.setUserJointime(new Date());
        }
        boolean inserted = userMapper.insert(user) > 0;
        if (inserted) {
            List<Long> roleIds = CollUtil.isEmpty(user.getRoleIds())
                    ? new ArrayList<>(List.of(user.getRoleId())) : new ArrayList<>(user.getRoleIds());
            if (!roleIds.contains(user.getRoleId())) roleIds.add(0, user.getRoleId());
            ensureFunctionalRolesForPosition(user, roleIds);
            validateRoleModel(user, roleIds);
            replaceUserRoles(user.getUserId(), roleIds, null, user.getValidUntil());
        }
        return inserted;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateUser(User user) {
        validatePositionDepartment(user);
        User existing = userMapper.selectById(user.getUserId());
        if (existing == null) throw new BusinessException(ResultCode.USER_NOT_FOUND);
        // 用户管理不再编辑导师和账号有效期，更新其他资料时保留历史值，避免被空请求覆盖。
        if (user.getValidFrom() == null) user.setValidFrom(existing.getValidFrom());
        if (user.getValidUntil() == null) user.setValidUntil(existing.getValidUntil());
        if (user.getMentorId() == null) user.setMentorId(existing.getMentorId());
        prepareEmployment(user);
        List<Long> roleIds = CollUtil.isNotEmpty(user.getRoleIds())
                ? new ArrayList<>(user.getRoleIds())
                : new ArrayList<>(getUserRoleIds(user.getUserId()));
        roleIds.removeIf(roleId -> {
            Role role = roleMapper.selectById(roleId);
            return isCoreRole(role) && !Objects.equals(roleId, user.getRoleId());
        });
        if (!roleIds.contains(user.getRoleId())) roleIds.add(0, user.getRoleId());
        ensureFunctionalRolesForPosition(user, roleIds);
        validateRoleModel(user, roleIds);
        boolean updated = userMapper.updateById(user) > 0;
        if (updated) {
            replaceUserRoles(user.getUserId(), roleIds, null, user.getValidUntil());
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(ResultCode.USER_NOT_FOUND);

        // 工资条是财务凭证，删了补不回来。有记录就不许删账号，引导去停用。
        Integer payslips = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_payslip WHERE user_id = ?", Integer.class, userId);
        if (payslips != null && payslips > 0) {
            throw new BusinessException("该用户有 " + payslips
                    + " 条工资条记录，删除会丢失财务凭证。请改为停用账号。");
        }

        // 下面三张表对 aoa_user 是 ON DELETE RESTRICT，不先清掉，
        // deleteById 一定抛外键约束（考勤预警就常撞这个）。
        // 内容是个人过程数据，账号不在了也没有留存意义。
        // 消息先于会话删：消息表可能还挂着会话的外键。
        jdbcTemplate.update("DELETE FROM aoa_ai_message WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM aoa_ai_conversation WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM aoa_attendance_warning WHERE user_id = ?", userId);

        userRoleMapper.deleteByUserId(userId);
        return userMapper.deleteById(userId) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean changePassword(Long userId, String oldPwd, String newPwd) {
        User user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(ResultCode.USER_NOT_FOUND);
        if (!Objects.equals(user.getPassword(), oldPwd)) {
            throw new BusinessException("原密码错误");
        }
        if (StrUtil.isBlank(newPwd) || newPwd.length() < 6 || newPwd.length() > 50) {
            throw new BusinessException("新密码长度须为6-50位");
        }
        User update = new User();
        update.setUserId(userId);
        update.setPassword(newPwd);
        return userMapper.updateById(update) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean resetPassword(Long userId, String newPwd) {
        if (StrUtil.isBlank(newPwd) || newPwd.length() < 6 || newPwd.length() > 50) {
            throw new BusinessException("新密码长度须为6-50位");
        }
        if (userMapper.selectById(userId) == null) {
            throw new BusinessException(ResultCode.USER_NOT_FOUND);
        }
        User update = new User();
        update.setUserId(userId);
        update.setPassword(newPwd);
        return userMapper.updateById(update) > 0;
    }

    private void validatePositionDepartment(User user) {
        if (user.getPositionId() == null) return;
        Position position = positionMapper.selectById(user.getPositionId());
        if (position == null) {
            throw new BusinessException("职位不存在");
        }
        if (user.getDeptId() != null && !user.getDeptId().equals(position.getDeptId())) {
            throw new BusinessException("所选职位不属于当前部门");
        }
    }

    private void prepareEmployment(User user) {
        String type = normalizeEmploymentType(user.getEmploymentType());
        user.setEmploymentType(type);
        // 用户管理不再维护账号有效期；有员工档案时由后端使用档案合同时间完成同步。
        if (StrUtil.isNotBlank(user.getEmployeeNo())) {
            Employee employee = employeeMapper.selectByEmployeeNo(user.getEmployeeNo().trim());
            if (employee != null) {
                if (user.getValidFrom() == null) {
                    user.setValidFrom(employee.getEmploymentStart() != null
                            ? employee.getEmploymentStart() : employee.getHireDate());
                }
                if (user.getValidUntil() == null) user.setValidUntil(employee.getEmploymentEnd());
            }
        }
        if (StrUtil.isBlank(user.getAccountStatus())) user.setAccountStatus("ACTIVE");
        if (user.getValidFrom() == null) user.setValidFrom(LocalDate.now());
        if ("INTERN".equals(type) && user.getValidUntil() == null) {
            throw new BusinessException("实习生账号必须设置有效期");
        }
        if (user.getValidUntil() != null && user.getValidFrom().isAfter(user.getValidUntil())) {
            throw new BusinessException("账号失效日期不能早于生效日期");
        }
        if (user.getValidUntil() != null && user.getValidUntil().isBefore(LocalDate.now())) {
            user.setAccountStatus("EXPIRED");
            user.setUserIsoffice(0);
        }
        if (user.getRoleId() == null) user.setRoleId(defaultRoleForEmployment(type));
    }

    private void validateAccountWindow(User user) {
        LocalDate today = LocalDate.now();
        if (StrUtil.isNotBlank(user.getAccountStatus()) && !"ACTIVE".equalsIgnoreCase(user.getAccountStatus())) {
            throw new BusinessException("账号当前状态不可登录：" + user.getAccountStatus());
        }
        if (user.getValidFrom() != null && today.isBefore(user.getValidFrom())) {
            throw new BusinessException("账号尚未到生效日期");
        }
        if (user.getValidUntil() != null && today.isAfter(user.getValidUntil())) {
            User expired = new User();
            expired.setUserId(user.getUserId());
            expired.setAccountStatus("EXPIRED");
            expired.setUserIsoffice(0);
            userMapper.updateById(expired);
            throw new BusinessException("账号已到期，请联系管理员延期或办理转正");
        }
    }

    private String normalizeEmploymentType(String value) {
        String type = StrUtil.blankToDefault(value, "REGULAR").trim().toUpperCase(Locale.ROOT);
        if (!Set.of("INTERN", "PROBATION", "REGULAR", "OUTSOURCED").contains(type)) {
            throw new BusinessException("不支持的用工类型：" + value);
        }
        return type;
    }

    private Long defaultRoleForEmployment(String employmentType) {
        return roleIdByCode("EMPLOYEE");
    }

    private void validateRoleModel(User user, List<Long> roleIds) {
        Role primaryRole = user.getRoleId() == null ? null : roleMapper.selectById(user.getRoleId());
        if (primaryRole == null || !isCoreRole(primaryRole)) {
            throw new BusinessException("请选择系统管理员、公司领导、部门经理或普通员工中的一个核心角色");
        }
        for (Role role : roleMapper.selectBatchIds(roleIds)) {
            if (isCoreRole(role) && !Objects.equals(role.getRoleId(), primaryRole.getRoleId())) {
                throw new BusinessException("每个用户只能拥有一个核心角色");
            }
            if (!isCoreRole(role) && !isFunctionalRole(role)) {
                throw new BusinessException("角色 " + role.getRoleName() + " 不能分配给用户");
            }
        }
        if ("INTERN".equalsIgnoreCase(user.getEmploymentType())) {
            boolean hasFunctionalRole = roleMapper.selectBatchIds(roleIds).stream().anyMatch(this::isFunctionalRole);
            if (hasFunctionalRole) throw new BusinessException("实习人员不能承担人事、财务或行政审批职责");
        }
    }

    /** 岗位和审批职责保持一致，具体流程审批人仍由流程服务在后端选择。 */
    private void ensureFunctionalRolesForPosition(User user, List<Long> roleIds) {
        if (user.getDeptId() == null || user.getPositionId() == null) return;
        Dept dept = deptMapper.selectById(user.getDeptId());
        Position position = positionMapper.selectById(user.getPositionId());
        if (dept == null || position == null) return;
        String positionName = position.getName();
        if ("财务部".equals(dept.getDeptName())
                && Set.of("会计", "会计专员", "财务经理", "财务审批人").contains(positionName))
            addRoleByCode(roleIds, "FINANCE");
        if ("人事部".equals(dept.getDeptName())
                && Set.of("人事专员", "招聘专员", "薪酬绩效专员", "培训专员").contains(positionName))
            addRoleByCode(roleIds, "HR_SPECIALIST");
        if ("行政部".equals(dept.getDeptName())
                || Set.of("行政专员", "行政主管", "行政经理").contains(positionName))
            addRoleByCode(roleIds, "ADMIN_SPECIALIST");
    }

    private void addRoleByCode(List<Long> roleIds, String roleCode) {
        Long roleId = roleIdByCode(roleCode);
        if (!roleIds.contains(roleId)) roleIds.add(roleId);
    }

    private Long roleIdByCode(String roleCode) {
        return roleMapper.selectRoleList().stream()
                .filter(role -> roleCode.equals(role.getRoleCode()))
                .map(Role::getRoleId).findFirst()
                .orElseThrow(() -> new BusinessException("系统缺少角色配置：" + roleCode));
    }

    private boolean isCoreRole(Role role) {
        return role != null && ("CORE".equalsIgnoreCase(role.getRoleType())
                || CORE_ROLE_CODES.contains(role.getRoleCode()));
    }

    private boolean isFunctionalRole(Role role) {
        return role != null && ("FUNCTIONAL".equalsIgnoreCase(role.getRoleType())
                || FUNCTIONAL_ROLE_CODES.contains(role.getRoleCode()));
    }

    private void replaceUserRoles(Long userId, List<Long> roleIds, Long operatorId, LocalDate validUntil) {
        List<Long> normalized = roleIds.stream().filter(Objects::nonNull).distinct().toList();
        if (normalized.isEmpty()) throw new BusinessException("用户至少需要一个角色");
        if (roleMapper.selectBatchIds(normalized).size() != normalized.size()) {
            throw new BusinessException("用户角色中包含不存在的角色");
        }
        userRoleMapper.deleteByUserId(userId);
        for (Long roleId : normalized) {
            UserRole assignment = new UserRole();
            assignment.setUserId(userId);
            assignment.setRoleId(roleId);
            assignment.setValidFrom(LocalDate.now());
            assignment.setValidUntil(validUntil);
            assignment.setIsActive(1);
            assignment.setSource("MANUAL");
            assignment.setCreatedBy(operatorId);
            assignment.setCreateTime(LocalDateTime.now());
            userRoleMapper.insert(assignment);
        }
    }

    private void addRoleDetails(Map<String, Object> detail) {
        if (detail == null) return;
        Object rawId = detail.get("userId");
        if (rawId == null) rawId = detail.get("user_id");
        if (rawId == null) return;
        Long userId = Long.valueOf(rawId.toString());
        List<Long> roleIds = getUserRoleIds(userId);
        detail.put("roleIds", roleIds);
        // 一并下发权限码：前端按钮级显隐依赖它，避免普通角色看到自己无权操作的入口。
        detail.put("permissions", permissionGuard.permissionCodes(userId));
        if (!roleIds.isEmpty()) {
            List<Role> roles = roleMapper.selectBatchIds(roleIds);
            List<String> roleNames = roles.stream().map(Role::getRoleName).filter(Objects::nonNull).toList();
            detail.put("roleNames", roleNames);
            detail.put("functionalRoleIds", roles.stream().filter(this::isFunctionalRole)
                    .map(Role::getRoleId).toList());
            detail.put("functionalRoleNames", roles.stream().filter(this::isFunctionalRole)
                    .map(Role::getRoleName).toList());
        }
    }

    /**
     * 账号治理类操作鉴权。
     * 系统管理员（SYS_ADMIN）负责平台治理，人事专员（HR_SPECIALIST）负责员工档案与注册审核。
     */
    private void assertSystemAdmin(Long userId) {
        if (userId == null || (!permissionGuard.hasPermission(userId, "system:user:write")
                && !permissionGuard.hasPermission(userId, "system:employee:review"))) {
            throw new BusinessException("仅系统管理员或人事专员可执行此操作");
        }
    }

    /**
     * 【关键变更】从角色 menu_ids JSON 展开 -> 查 SystemMenu -> buildMenuTree
     */
    @Override
    public List<Map<String, Object>> getUserMenus(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return new ArrayList<>();
        }
        LinkedHashSet<Long> effectiveRoleIds = new LinkedHashSet<>(permissionGuard.effectiveRoleIds(userId));
        if (effectiveRoleIds.isEmpty()) {
            return new ArrayList<>();
        }
        LinkedHashSet<Long> menuIdSet = new LinkedHashSet<>();
        boolean rdmRootFromRole = false;
        for (Role role : roleMapper.selectBatchIds(effectiveRoleIds)) {
            if (StrUtil.isBlank(role.getMenuIds())) continue;
            try {
                List<Long> roleMenuIds = JSONUtil.toList(role.getMenuIds(), Long.class);
                menuIdSet.addAll(roleMenuIds);
                /* 角色配置里带着完整研发目录（73）的，视为研发线角色，不做研发菜单过滤 */
                if (roleMenuIds.contains(MENU_RDM)) rdmRootFromRole = true;
            } catch (Exception e) {
                log.warn("角色 {} 的 menu_ids JSON 解析失败: {}", role.getRoleId(), role.getMenuIds());
            }
        }
        List<Long> menuIds = new ArrayList<>(menuIdSet);
        if (CollUtil.isEmpty(menuIds)) {
            return new ArrayList<>();
        }
        // 2. 批量查询 SystemMenu
        String idsStr = menuIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        List<SystemMenu> menus = systemMenuMapper.selectMenusByIds(idsStr);
        // 3. 过滤 isShow='true' (可选)
        menus = menus.stream()
                .filter(m -> !"false".equalsIgnoreCase(m.getIsShow()))
                .collect(Collectors.toList());
        // 4. 构建前端使用的菜单树
        return buildMenuTree(relocateProjectLedger(filterRdmMenus(menus, user, effectiveRoleIds), userId));
    }

    /** 项目台账 menu_id，默认挂在「项目经营管理」下 */
    private static final Long MENU_PROJECT_LEDGER = 74L;
    /** 研发项目管理 menu_id */
    private static final Long MENU_RDM = 73L;
    /** 研发部 dept_id（产品组/前端组/后端组/测试组/运维组都是它的下级） */
    private static final Long DEPT_RD = 2L;
    /** 研发部基础菜单：研发部所有人可见（项目台账/迭代/版本/仓库/测试/任务/交付物/待办） */
    private static final Set<Long> RDM_BASE_MENUS = Set.of(
            74L, 90L, 91L, 99L, 102L, 103L, 110L, 114L);
    /** 开发岗所在组（前端/后端）与运维组 */
    private static final Set<Long> DEV_DEPT_IDS = Set.of(20L, 21L);
    private static final Long OPS_DEPT_ID = 23L;
    /** 测试组 dept_id：只做验证，不给发布与运维入口 */
    private static final Long TEST_DEPT_ID = 22L;
    /** 产品组 dept_id：需求管理的主责组 */
    private static final Long PRODUCT_DEPT_ID = 19L;
    /** 测试组固定剔除的菜单：版本发布(91) / 部署运维(107) / 运维闭环(108) */
    private static final Set<Long> TESTER_DENY_MENUS = Set.of(91L, 107L, 108L);
    /** 研发管理视角菜单：研发看板(101) / 任务视图(111) / 逾期台账(116) / 考核台账(117) */
    private static final Set<Long> RDM_MANAGER_MENUS = Set.of(101L, 111L, 116L, 117L);
    /** 上述管理视角菜单仅这三类角色可见：系统管理员 / 研发中心总监 / 研发项目经理 */
    private static final Set<Long> RDM_MANAGER_ROLE_IDS = Set.of(1L, 14L, 15L);
    /** 自动化运行日志(112)：只有系统管理员 */
    private static final Long MENU_AUTOMATION_LOG = 112L;
    private static final Long ROLE_SYS_ADMIN = 1L;
    /** 研发线角色：系统管理员/公司领导（看全量）/研发中心总监/研发项目经理/产品需求主管/运维工程师/质量测试工程师 */
    private static final Set<Long> RDM_ROLE_IDS = Set.of(1L, 7L, 14L, 15L, 16L, 18L, 19L);
    /** 需求管理(88)归属产品组：产品组、产品/管理岗角色可见 */
    private static final Long MENU_REQUIREMENT = 88L;
    private static final Set<Long> REQUIREMENT_ROLE_IDS = Set.of(1L, 14L, 15L, 16L);
    /** 缺陷管理(89)归属测试组：测试组、测试角色，以及要修单的开发组与管理岗可见 */
    private static final Long MENU_BUG = 89L;
    private static final Set<Long> BUG_ROLE_IDS = Set.of(1L, 14L, 15L, 19L);

    /**
     * 「研发项目管理」（73）及其子页面按身份细分配。
     *
     * <p>普通员工这类全公司共用角色的 menu_ids 里残留着任务看板（103）、交付物审批（114）
     * 等研发页面 ID，却没有父目录 73——前端 buildMenuTree 找不到父级，就把它们提升成
     * 顶级菜单挂在侧边栏上，看起来人人都有研发入口。页面归研发部，入口也该只归研发部。</p>
     *
     * <p>下发的页面分两层：</p>
     * <ul>
     *   <li>基础层（RDM_BASE_MENUS）：研发部所有人（部门在研发部树内）或研发线角色可见；</li>
     *   <li>扩展层按岗位给：合并请求/部署运维 → 前端、后端、运维；
     *       运维闭环/自动化运行日志 → 运维；结项归档/计划体检 → 项目经理与总监；
     *       设计文档 → 项目经理、产品需求主管、架构师。</li>
     * </ul>
     */
    private List<SystemMenu> filterRdmMenus(List<SystemMenu> menus, User user, Set<Long> roleIds) {
        /* 系统管理员的研发入口固定只有「自动化运行日志(112)」与「计划体检(113)」：
           即使角色 menu_ids 或下方通用补全逻辑带了别的研发页面，也在这里统一收口，
           整个「项目经营管理(100)」树则完全不在管理员菜单里下发 */
        if (roleIds.contains(ROLE_SYS_ADMIN)) {
            Set<Long> adminRdmAllow = Set.of(MENU_AUTOMATION_LOG, 113L);
            menus.removeIf(m -> MENU_RDM.equals(m.getParentId()) && !adminRdmAllow.contains(m.getMenuId()));
            Set<Long> present = menus.stream().map(SystemMenu::getMenuId).collect(Collectors.toSet());
            for (SystemMenu m : systemMenuMapper.selectAllMenus()) {
                Long mid = m.getMenuId();
                if ((MENU_RDM.equals(mid) || (MENU_RDM.equals(m.getParentId()) && adminRdmAllow.contains(mid)))
                        && present.add(mid)) {
                    menus.add(m);
                }
            }
            return menus;
        }
        boolean inRdDept = user.getDeptId() != null
                && permissionGuard.deptTreeIds(DEPT_RD).contains(user.getDeptId());
        boolean rdmRole = CollUtil.containsAny(roleIds, RDM_ROLE_IDS);
        if (!inRdDept && !rdmRole) {
            return menus.stream()
                    .filter(m -> !MENU_RDM.equals(m.getMenuId()) && !MENU_RDM.equals(m.getParentId()))
                    .collect(Collectors.toList());
        }
        String positionName = "";
        if (user.getPositionId() != null) {
            Position pos = positionMapper.selectById(user.getPositionId());
            if (pos != null && pos.getName() != null) positionName = pos.getName();
        }
        boolean isLeader = roleIds.contains(1L) || roleIds.contains(7L) || roleIds.contains(14L);
        /* PM 判定只看角色：职位叫“项目经理”但角色是普通员工的人没有项目管理权限码，
           若按职位给扩展菜单会出现“菜单可见、接口 403”的错位 */
        boolean isPm = roleIds.contains(15L);
        boolean isSupervisor = roleIds.contains(16L);
        boolean isOps = OPS_DEPT_ID.equals(user.getDeptId()) || roleIds.contains(18L);
        boolean isDev = DEV_DEPT_IDS.contains(user.getDeptId());
        boolean isArch = positionName.contains("架构师");
        /* 测试组：基础层里带着版本发布(91)，角色 menu_ids 里也可能残留 107/108，
           统一在末尾剔除。仅当不具备总监/领导角色时才收口——总监挂测试组时仍按管理层放行 */
        boolean isTester = !isLeader && !isDev && !isOps
                && (TEST_DEPT_ID.equals(user.getDeptId()) || roleIds.contains(19L));

        Set<Long> allow = new HashSet<>(RDM_BASE_MENUS);
        if (isDev || isOps || isPm || isLeader) {
            allow.add(106L); // 合并请求
            allow.add(107L); // 部署运维
        }
        if (isOps || isPm || isLeader) {
            allow.add(108L); // 运维闭环
        }
        if (isPm || isLeader) {
            allow.add(109L); // 结项归档
            allow.add(113L); // 计划体检
        }
        /* 研发看板 / 任务视图 / 逾期台账 / 考核台账 = 管理视角，只给研发经理与项目经理；
           不再放进基础层，否则研发部所有人（含测试、开发、产品、运维）都会看到入口 */
        if (CollUtil.containsAny(roleIds, RDM_MANAGER_ROLE_IDS)) {
            allow.addAll(RDM_MANAGER_MENUS);
        }
        /* 自动化运行日志只给系统管理员：总监 / 项目经理 / 运维一律不给 */
        if (roleIds.contains(ROLE_SYS_ADMIN)) {
            allow.add(MENU_AUTOMATION_LOG);
        }
        /* 需求管理(88)归产品组：产品组或产品/管理岗角色才补，开发/测试/运维不再有全员入口 */
        if (PRODUCT_DEPT_ID.equals(user.getDeptId())
                || CollUtil.containsAny(roleIds, REQUIREMENT_ROLE_IDS)) {
            allow.add(MENU_REQUIREMENT);
        }
        /* 缺陷管理(89)归测试组：测试组/测试角色、要修单的开发组、管理岗才补；
           产品与运维不再有入口（产品主管的残留由数据脚本同步移除） */
        if (isDev || TEST_DEPT_ID.equals(user.getDeptId()) || roleIds.contains(19L)
                || CollUtil.containsAny(roleIds, BUG_ROLE_IDS)) {
            allow.add(MENU_BUG);
        }
        if (isPm || isSupervisor || isArch || isLeader) {
            allow.add(105L); // 设计文档
        }
        Set<Long> present = menus.stream()
                .map(SystemMenu::getMenuId).collect(Collectors.toSet());
        for (SystemMenu m : systemMenuMapper.selectAllMenus()) {
            Long mid = m.getMenuId();
            if ((MENU_RDM.equals(mid) || (MENU_RDM.equals(m.getParentId()) && allow.contains(mid)))
                    && present.add(mid)) {
                menus.add(m);
            }
        }
        /* 测试组最终剔除发布/运维入口：无论来自基础层补全还是角色 menu_ids 残留，一并去掉 */
        if (isTester) {
            menus.removeIf(m -> TESTER_DENY_MENUS.contains(m.getMenuId()));
        }
        return menus;
    }

    /**
     * 项目台账默认挂在「项目经营管理」下，但研发部的角色菜单里只有「研发项目管理」，
     * 没有「项目经营管理」，台账就会因为没有父菜单而被当成一级菜单孤单地挂在顶上——
     * 在顶上没人点，也不像研发的东西。研发部登录时挪到「研发项目管理」下，其他部门不变。
     */
    private List<SystemMenu> relocateProjectLedger(List<SystemMenu> menus, Long userId) {
        Long deptId = permissionGuard.userDept(userId);
        if (deptId == null || !permissionGuard.deptTreeIds(DEPT_RD).contains(deptId)) {
            return menus;
        }
        // 连「研发项目管理」都不在菜单里，挪过去只是换个地方孤立，不如不动
        boolean hasRdm = menus.stream().anyMatch(m -> MENU_RDM.equals(m.getMenuId()));
        if (!hasRdm) {
            return menus;
        }
        for (SystemMenu m : menus) {
            if (MENU_PROJECT_LEDGER.equals(m.getMenuId())) {
                m.setParentId(MENU_RDM);
            }
        }
        return menus;
    }

    @Override
    public List<Map<String, Object>> getUsersByDept(Long deptId) {
        return userMapper.selectUsersByDept(deptId);
    }

    @Override
    public List<Map<String, Object>> getDeptMembersIncludingChildren(Long deptId) {
        return userMapper.selectDeptMembersIncludingChildren(deptId);
    }

    @Override
    public List<Map<String, Object>> listMailContacts(Long excludeUserId) {
        return userMapper.selectMailContacts(excludeUserId);
    }

    @Override
    public List<Map<String, Object>> listUserOptions() {
        return userMapper.selectList(new LambdaQueryWrapper<User>()
                        .eq(User::getAccountStatus, "ACTIVE")
                        .orderByAsc(User::getUserId)).stream()
                .map(u -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("userId", u.getUserId());
                    m.put("userName", u.getUserName());
                    m.put("userRealname", u.getUserRealname());
                    return m;
                })
                .collect(Collectors.toList());
    }

    @Override
    public List<Long> getUserRoleIds(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(ResultCode.USER_NOT_FOUND);
        LinkedHashSet<Long> roleIds = new LinkedHashSet<>(userRoleMapper.selectEffectiveRoleIds(userId));
        if (user.getRoleId() != null) roleIds.add(user.getRoleId());
        return new ArrayList<>(roleIds);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean saveUserRoles(Long userId, List<Long> roleIds, Long operatorId) {
        User user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(ResultCode.USER_NOT_FOUND);
        List<Long> normalized = roleIds == null ? List.of() : roleIds.stream()
                .filter(Objects::nonNull).distinct().toList();
        if (normalized.isEmpty()) throw new BusinessException("用户至少需要一个角色");
        List<Role> roles = roleMapper.selectBatchIds(normalized);
        List<Role> coreRoles = roles.stream().filter(this::isCoreRole).toList();
        if (coreRoles.size() != 1) throw new BusinessException("用户必须且只能拥有一个核心角色");
        user.setRoleId(coreRoles.get(0).getRoleId());
        validateRoleModel(user, normalized);
        replaceUserRoles(userId, normalized, operatorId, user.getValidUntil());
        User primary = new User();
        primary.setUserId(userId);
        primary.setRoleId(user.getRoleId());
        return userMapper.updateById(primary) > 0;
    }

    // ================= 私有工具方法 =================

    /**
     * 基于 List<SystemMenu> 构建前端菜单树
     * 保持字段: name/path/icon/menuId/children 与前端兼容
     */
    private List<Map<String, Object>> buildMenuTree(List<SystemMenu> flat) {
        if (CollUtil.isEmpty(flat)) return new ArrayList<>();

        Map<Long, List<SystemMenu>> childrenByParent = flat.stream()
                .collect(Collectors.groupingBy(m -> m.getParentId() == null ? 0L : m.getParentId()));

        List<Map<String, Object>> roots = new ArrayList<>();
        // 找出顶层 (parentId = 0 或 parentId 不在 flat.menuId 中)
        Set<Long> menuIdSet = flat.stream().map(SystemMenu::getMenuId).collect(Collectors.toSet());
        for (SystemMenu menu : flat) {
            Long pid = menu.getParentId() == null ? 0L : menu.getParentId();
            boolean isTop = (pid == 0L) || !menuIdSet.contains(pid);
            if (isTop) {
                roots.add(buildNode(menu, childrenByParent));
            }
        }
        return roots;
    }

    private Map<String, Object> buildNode(SystemMenu menu, Map<Long, List<SystemMenu>> childrenMap) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("name", menu.getMenuName());
        node.put("path", menu.getMenuUrl());
        node.put("icon", menu.getMenuIcon());
        node.put("menuId", menu.getMenuId());
        node.put("sortId", menu.getSortId());
        node.put("menuGrade", menu.getMenuGrade());
        node.put("menuType", menu.getMenuType());
        node.put("permCode", menu.getPermCode());

        List<SystemMenu> children = childrenMap.getOrDefault(menu.getMenuId(), new ArrayList<>());
        if (CollUtil.isNotEmpty(children)) {
            List<Map<String, Object>> childList = new ArrayList<>();
            for (SystemMenu c : children) {
                childList.add(buildNode(c, childrenMap));
            }
            node.put("children", childList);
        }
        return node;
    }
}
