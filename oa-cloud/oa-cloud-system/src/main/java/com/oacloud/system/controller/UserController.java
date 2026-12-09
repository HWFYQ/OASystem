package com.oacloud.system.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.result.ResultCode;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.audit.AuditClientInfo;
import com.oacloud.system.audit.AuditClientInfoResolver;
import com.oacloud.system.entity.User;
import com.oacloud.system.service.CaptchaService;
import com.oacloud.system.service.AuditService;
import com.oacloud.system.service.SystemSettingService;
import com.oacloud.system.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 用户登录与用户管理 Controller
 */
@Tag(name = "用户管理", description = "用户登录、CRUD、菜单权限")
@RestController
@RequestMapping({"/api/user", "/api/system/user"})
@RequiredArgsConstructor
@Validated
public class UserController {

    private final UserService userService;
    private final AuditService auditService;
    private final AuditClientInfoResolver auditClientInfoResolver;
    private final CaptchaService captchaService;
    private final SystemSettingService systemSettingService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "用户登录")
    @GetMapping("/login")
    public R<Map<String, Object>> login(@RequestParam @NotBlank String userName,
                                        @RequestParam @NotBlank String password,
                                        @RequestParam(required = false) String captchaId,
                                        @RequestParam(required = false) String captchaCode,
                                        HttpServletRequest request) {
        AuditClientInfo client = auditClientInfoResolver.resolve(request);
        if (systemSettingService.booleanValue("login.captcha")
                && !captchaService.verify(captchaId, captchaCode)) {
            auditService.logLogin(null, userName, client.ip(), client.browser(), client.deviceType(), 0);
            throw new BusinessException(ResultCode.CAPTCHA_ERROR);
        }
        return R.ok(userService.login(userName, password, client.ip(), client.browser(), client.deviceType()));
    }

    @Operation(summary = "用户登录(POST)")
    @PostMapping("/login")
    public R<Map<String, Object>> loginPost(@RequestBody Map<String, String> params, HttpServletRequest request) {
        if (params == null) throw new BusinessException(ResultCode.BAD_REQUEST);
        AuditClientInfo client = auditClientInfoResolver.resolve(request);
        if (systemSettingService.booleanValue("login.captcha")
                && !captchaService.verify(params.get("captchaId"), params.get("captchaCode"))) {
            auditService.logLogin(null, params.get("userName"), client.ip(), client.browser(), client.deviceType(), 0);
            throw new BusinessException(ResultCode.CAPTCHA_ERROR);
        }
        return R.ok(userService.login(params.get("userName"), params.get("password"),
                client.ip(), client.browser(), client.deviceType()));
    }

    @Operation(summary = "获取登录验证码")
    @GetMapping("/captcha")
    public R<Map<String, String>> captcha() {
        if (!systemSettingService.booleanValue("login.captcha")) {
            return R.ok(Map.of("enabled", "false"));
        }
        return R.ok(captchaService.create());
    }

    @Operation(summary = "用户注册")
    @PostMapping("/register")
    public R<Void> register(@RequestBody Map<String, String> params) {
        if (params == null) {
            throw new BusinessException(ResultCode.BAD_REQUEST.getCode(), "注册信息不能为空");
        }
        if (!systemSettingService.booleanValue("login.enableRegister")) {
            throw new BusinessException(ResultCode.FORBIDDEN.getCode(), "系统当前未开放自助注册");
        }
        boolean created = userService.register(
                params.get("userName"),
                params.get("employeeNo"),
                params.get("password"),
                params.get("realName"),
                params.get("mobile"),
                params.get("companyEmail"));
        return created ? R.ok() : R.fail("注册申请提交失败，请稍后重试");
    }

    @Operation(summary = "分页查询注册申请")
    @GetMapping("/registration/page")
    public R<PageResult<Map<String, Object>>> registrationPage(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String employeeNo,
            @RequestParam(required = false) String realName,
            @RequestHeader("X-User-Id") Long reviewerId) {
        Page<User> page = new Page<>(current, size);
        return R.ok(userService.getRegistrationPage(page, status, employeeNo, realName, reviewerId));
    }

    @Operation(summary = "待审核注册申请数（侧栏徽标）")
    @GetMapping("/registration/pending-count")
    public R<Integer> registrationPendingCount(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(userService.getRegistrationPendingCount(requesterId));
    }

    @Operation(summary = "管理员审核注册申请")
    @PutMapping("/registration/{id}/review")
    public R<Void> reviewRegistration(@PathVariable Long id,
                                      @RequestBody Map<String, Object> params,
                                      @RequestHeader("X-User-Id") Long reviewerId) {
        boolean approved = Boolean.TRUE.equals(params.get("approved"));
        String remark = params.get("remark") == null ? null : String.valueOf(params.get("remark"));
        return userService.reviewRegistration(id, approved, remark, reviewerId) ? R.ok() : R.fail("审核失败");
    }

    @Operation(summary = "分页查询用户列表")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") Long current,
                                                   @RequestParam(defaultValue = "10") Long size,
                                                   @RequestParam(required = false) String userName,
                                                   @RequestParam(required = false) String realName,
                                                   @RequestParam(required = false) Long deptId,
                                                   @RequestParam(required = false) Long roleId,
                                                   @RequestParam(required = false) Integer userIsoffice,
                                                   @RequestParam(required = false) String employmentType,
                                                   @RequestParam(required = false) String accountStatus,
                                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:user:read");
        Page<User> page = new Page<>(current, size);
        return R.ok(userService.getUserPage(page, userName, realName, deptId, roleId, userIsoffice,
                employmentType, accountStatus));
    }

    @Operation(summary = "根据ID获取用户详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> getById(@PathVariable Long id,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        if (!requesterId.equals(id)) permissionGuard.require(requesterId, "system:user:read");
        return R.ok(userService.getUserById(id));
    }

    @Operation(summary = "根据用户名获取用户")
    @GetMapping("/byName")
    public R<Map<String, Object>> getByUserName(@RequestParam String userName) {
        return R.ok(userService.getUserByUserName(userName));
    }

    @Operation(summary = "新增用户")
    @PostMapping
    public R<Void> add(@RequestBody User user, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:user:write");
        return userService.addUser(user) ? R.ok() : R.fail("新增用户失败");
    }

    @Operation(summary = "更新用户")
    @PutMapping
    public R<Void> update(@RequestBody User user, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:user:write");
        return userService.updateUser(user) ? R.ok() : R.fail("更新用户失败");
    }

    @Operation(summary = "删除用户")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:user:write");
        return userService.deleteUser(id) ? R.ok() : R.fail("删除用户失败");
    }

    @Operation(summary = "修改密码")
    @PutMapping("/{id}/password")
    public R<Void> changePassword(@PathVariable Long id,
                                  @RequestParam String oldPwd,
                                  @RequestParam String newPwd,
                                  @RequestHeader("X-User-Id") Long requesterId) {
        if (!requesterId.equals(id)) permissionGuard.require(requesterId, "system:user:write");
        return userService.changePassword(id, oldPwd, newPwd) ? R.ok() : R.fail("修改密码失败");
    }

    @Operation(summary = "管理员重置用户密码")
    @PutMapping("/{id}/reset-password")
    public R<Void> resetPassword(@PathVariable Long id, @RequestBody Map<String, String> params,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:user:write");
        return userService.resetPassword(id, params.get("password")) ? R.ok() : R.fail("密码重置失败");
    }

    @Operation(summary = "获取用户菜单权限")
    @GetMapping("/{userId}/menus")
    public R<List<Map<String, Object>>> getUserMenus(@PathVariable Long userId,
                                                      @RequestHeader("X-User-Id") Long requesterId) {
        if (!requesterId.equals(userId)) permissionGuard.require(requesterId, "system:user:read");
        return R.ok(userService.getUserMenus(userId));
    }

    @Operation(summary = "获取用户当前生效角色")
    @GetMapping("/{userId}/roles")
    public R<List<Long>> getUserRoles(@PathVariable Long userId,
                                      @RequestHeader("X-User-Id") Long requesterId) {
        if (!requesterId.equals(userId)) permissionGuard.require(requesterId, "system:user:read");
        return R.ok(userService.getUserRoleIds(userId));
    }

    @Operation(summary = "设置用户多角色")
    @PutMapping("/{userId}/roles")
    public R<Void> saveUserRoles(@PathVariable Long userId,
                                 @RequestBody List<Long> roleIds,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:user:write");
        return userService.saveUserRoles(userId, roleIds, requesterId) ? R.ok() : R.fail("角色保存失败");
    }

    @Operation(summary = "获取部门下的用户")
    @GetMapping("/byDept")
    public R<List<Map<String, Object>>> getByDept(@RequestParam Long deptId) {
        return R.ok(userService.getUsersByDept(deptId));
    }

    @Operation(summary = "获取部门及所有下级部门的在职成员（会议邀请按部门批量解析用）")
    @GetMapping("/deptMembers")
    public R<List<Map<String, Object>>> deptMembers(@RequestParam Long deptId) {
        return R.ok(userService.getDeptMembersIncludingChildren(deptId));
    }

    @Operation(summary = "获取邮件联系人列表")
    @GetMapping("/contacts")
    public R<List<Map<String, Object>>> contacts(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(userService.listMailContacts(requesterId));
    }

    @Operation(summary = "用户选择器：全部在职用户的 id/姓名（会议预约等下拉用，登录即可调）")
    @GetMapping("/options")
    public R<List<Map<String, Object>>> options() {
        return R.ok(userService.listUserOptions());
    }

    @Operation(summary = "获取当前用户的外观主题（登录后跨设备跟随账号）")
    @GetMapping("/theme")
    public R<String> getTheme(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(userService.getUserTheme(requesterId));
    }

    @Operation(summary = "保存当前用户的外观主题")
    @PutMapping("/theme")
    public R<String> saveTheme(@RequestBody Map<String, String> params,
                               @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(userService.saveUserTheme(requesterId, params.get("theme")));
    }

}
