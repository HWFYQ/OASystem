package com.oacloud.screen.support;

/**
 * 当前登录人在数据大屏上的可见范围。
 *
 * <p>为什么要在后端判定：大屏指标涉及人员、部门、审批等敏感数据，可见范围必须由后端
 * 依据 <code>aoa_role_.data_scope</code> 裁定，前端只拿到 {@link View} 去做版式渲染，
 * 不能自己在前端拼「管理员 / 员工」的判断分支。</p>
 *
 * @param userId    当前用户
 * @param realName  姓名（大屏抬头展示）
 * @param deptId    所属部门
 * @param deptName  部门名
 * @param roleName  主角色名（多角色时取可见范围最宽的那个）
 * @param roleCode  主角色编码
 * @param roleNames 全部角色名（多角色用户展示用）
 * @param dataScope   角色数据范围：ALL / DEPT_TREE / DEPT / SELF
 * @param view        最终落到哪套大屏
 * @param systemAdmin 是否为系统管理员（role_code = SYS_ADMIN）。
 *                    注意与 {@code dataScope=ALL} 区分：人事/财务/行政/公司领导同样是全组织数据范围，
 *                    但他们看的是业务运营大屏；只有系统管理员额外多出「系统治理」屏。
 */
public record ScreenScope(
        Long userId,
        String realName,
        Long deptId,
        String deptName,
        String roleName,
        String roleCode,
        java.util.List<String> roleNames,
        String dataScope,
        View view,
        boolean systemAdmin
) {

    /** 大屏视图类型：组织运营版 / 部门运营版 / 个人工作台版 */
    public enum View {
        ORG, DEPT, SELF
    }

    public boolean isOrg() {
        return view == View.ORG;
    }

    public boolean isSelf() {
        return view == View.SELF;
    }

    /**
     * 是否可看「系统治理」屏 —— 仅系统管理员。
     *
     * <p>不能直接用 {@code dataScope=ALL} 判定：人事、财务、行政、公司领导同样是全组织数据范围，
     * 但他们关心的是业务运营（流程、考勤），平台治理（账号、角色、编制）只属于系统管理员。</p>
     */
    public boolean canViewGovernance() {
        return systemAdmin;
    }

    /** 抬头副标题：说明当前数据的统计范围 */
    public String scopeLabel() {
        return switch (view) {
            case ORG -> "全公司数据";
            case DEPT -> (deptName == null || deptName.isEmpty() ? "本部门" : deptName) + "数据";
            case SELF -> "仅本人数据";
        };
    }
}
