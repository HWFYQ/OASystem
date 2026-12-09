package com.oacloud.biz.controller;

import com.oacloud.biz.entity.BizFormMeta;
import com.oacloud.biz.service.BizFormService;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 单据类型注册接口（流程引擎按此装配表单，避免硬编码）
 *
 * <p>写操作仅限系统管理员：注册表是流程引擎的契约，改错会影响所有单据的审批。</p>
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "单据类型注册", description = "单据类型注册表 CRUD")
// @RestController：返回 JSON；@RequestMapping：路径前缀 /api/biz/meta
@RestController
@RequestMapping("/api/biz/meta")
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class BizFormMetaController {

    /** 单据业务接口 */
    private final BizFormService bizFormService;

    /** JdbcTemplate：requireAdmin 直接查库校验系统管理员角色 */
    private final JdbcTemplate jdbcTemplate;

    @Operation(summary = "单据类型列表")
    @GetMapping
    public R<List<BizFormMeta>> list() {
        return R.ok(bizFormService.listMeta());
    }

    @Operation(summary = "查询单据类型")
    @GetMapping("/{bizType}")
    public R<BizFormMeta> get(@PathVariable String bizType) {
        BizFormMeta meta = bizFormService.getMeta(bizType);
        return meta == null ? R.fail("单据类型不存在") : R.ok(meta);
    }

    @Operation(summary = "注册新单据类型（仅系统管理员）")
    @PostMapping
    public R<BizFormMeta> create(@RequestBody BizFormMeta meta,
                                 @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        requireAdmin(requesterId);
        return R.ok(bizFormService.createMeta(meta));
    }

    @Operation(summary = "修改单据类型（仅系统管理员，bizType 不可改）")
    @PutMapping
    public R<BizFormMeta> update(@RequestBody BizFormMeta meta,
                                 @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        requireAdmin(requesterId);
        return R.ok(bizFormService.updateMeta(meta));
    }

    @Operation(summary = "停用单据类型（仅系统管理员，逻辑停用）")
    @DeleteMapping("/{bizType}")
    public R<Void> disable(@PathVariable String bizType,
                           @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        requireAdmin(requesterId);
        bizFormService.disableMeta(bizType);
        return R.ok();
    }

    /** 注册表是流程引擎契约，写操作仅限系统管理员角色 */
    private void requireAdmin(Long userId) {
        if (userId == null) throw new BusinessException("缺少用户身份");
        // 文本块 SQL：用户连角色表，校验是否持有 SYS_ADMIN 角色码
        Integer cnt = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM aoa_user u JOIN aoa_role_ r ON r.role_id = u.role_id
                WHERE u.user_id = ? AND r.role_code = 'SYS_ADMIN'
                """, Integer.class, userId);
        if (cnt == null || cnt == 0) throw new BusinessException("仅系统管理员可维护单据类型注册表");
    }
}
