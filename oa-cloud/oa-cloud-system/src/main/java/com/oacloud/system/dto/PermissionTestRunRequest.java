package com.oacloud.system.dto;

import lombok.Data;

import java.util.List;

/** 权限测试工作台提交的测试配置。 */
@Data
public class PermissionTestRunRequest {

    /** CURRENT_USER: 当前账号审计；ROLE_MATRIX: 角色权限矩阵。 */
    private String targetType;

    private List<Long> roleIds;

    private List<String> permissionCodes;
}
