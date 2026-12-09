package com.oacloud.system.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.PageResult;
import com.oacloud.system.entity.User;

import java.util.List;
import java.util.Map;

/**
 * 用户服务接口
 */
public interface UserService {

    /**
     * 用户登录
     */
    Map<String, Object> login(String userName, String password, String ip, String browser, String deviceType);

    /**
     * 自助注册普通员工账号
     */
    boolean register(String userName, String employeeNo, String password, String realName, String mobile, String companyEmail);

    /** 管理员审核注册账号 */
    boolean reviewRegistration(Long userId, boolean approved, String remark, Long reviewerId);

    /**
     * 分页查询用户
     */
    PageResult<Map<String, Object>> getUserPage(Page<User> page, String userName, String realName,
                                                 Long deptId, Long roleId, Integer userIsoffice,
                                                 String employmentType, String accountStatus);

    /** 分页查询注册申请 */
    PageResult<Map<String, Object>> getRegistrationPage(Page<User> page, Integer registrationStatus,
                                                         String employeeNo, String realName, Long requesterId);

    /** 侧栏「注册审批」徽标：待审核注册申请数 */
    int getRegistrationPendingCount(Long requesterId);

    /**
     * 根据ID获取用户
     */
    Map<String, Object> getUserById(Long userId);

    /**
     * 根据用户名获取用户
     */
    Map<String, Object> getUserByUserName(String userName);

    /**
     * 新增用户
     */
    boolean addUser(User user);

    /**
     * 更新用户
     */
    boolean updateUser(User user);

    /**
     * 删除用户
     */
    boolean deleteUser(Long userId);

    /**
     * 修改密码
     */
    boolean changePassword(Long userId, String oldPwd, String newPwd);

    /** 管理员重置指定用户密码 */
    boolean resetPassword(Long userId, String newPwd);

    /**
     * 获取用户菜单权限树
     * 【关键变更】从角色的 menu_ids JSON 展开后查询 SystemMenu 再 buildMenuTree
     */
    List<Map<String, Object>> getUserMenus(Long userId);

    /**
     * 获取部门下用户
     */
    List<Map<String, Object>> getUsersByDept(Long deptId);

    /**
     * 获取部门及所有下级部门的在职成员（会议邀请等按部门名批量解析用）。
     * 「研发部所有成员」这类口径必须包含子部门，且排除离职/停用账号。
     */
    List<Map<String, Object>> getDeptMembersIncludingChildren(Long deptId);

    /**
     * 获取邮件联系人列表（发件/抄送下拉），排除当前用户
     */
    List<Map<String, Object>> listMailContacts(Long excludeUserId);

    /**
     * 用户选择器：全部在职用户的 id/姓名，供会议预约等下拉使用（任何登录用户可调）
     */
    List<Map<String, Object>> listUserOptions();

    List<Long> getUserRoleIds(Long userId);

    boolean saveUserRoles(Long userId, List<Long> roleIds, Long operatorId);

    /** 当前用户的外观主题偏好（持久化在 aoa_user.user_theme，登录后下发） */
    String getUserTheme(Long userId);

    /** 保存当前用户的外观主题偏好，theme 为空表示清除（回到系统默认主题） */
    String saveUserTheme(Long userId, String theme);
}
