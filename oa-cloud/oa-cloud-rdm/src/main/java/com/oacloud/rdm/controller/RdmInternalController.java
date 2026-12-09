package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.rdm.service.RdmProjectService;
import com.oacloud.rdm.support.RdmScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 研发服务内部接口：只给其它微服务用（表格服务取行级可见范围、批量生成任务包）。
 *
 * <p>刻意不加权限码——身份由 X-User-Id 提供，可见范围本身就是按人算的，
 * 加权限码反而会让"有表格权限但没研发菜单权限"的人查不到自己的任务。</p>
 *
 * <p>注意：批量建任务仍然走 {@link RdmProjectService#addTask}，
 * 项目可见性与参数校验只有一份，这里不做任何绕过。</p>
 */
@Tag(name = "研发内部接口", description = "供其它微服务调用，不对外暴露菜单")
@RestController
@RequestMapping("/api/rdm/internal")
@RequiredArgsConstructor
public class RdmInternalController {

    private final RdmScope scope;
    private final RdmProjectService projectService;

    @Operation(summary = "当前用户可见的项目 ID 集合")
    @GetMapping("/visible-project-ids")
    public R<List<Long>> visibleProjectIds(@RequestHeader("X-User-Id") Long userId) {
        List<Long> ids = List.copyOf(scope.visibleProjectIds(userId));
        return R.ok(ids);
    }

    @Operation(summary = "批量建 WBS 任务（表格 WBS 模板生成任务包）")
    @PostMapping("/projects/{projectId}/tasks/batch")
    public R<Map<String, Object>> createTasks(@PathVariable Long projectId,
                                              @RequestBody Map<String, Object> params,
                                              @RequestHeader("X-User-Id") Long userId) {
        Object raw = params.get("tasks");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return R.fail("没有要创建的任务");
        }
        List<Long> ids = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> task = (Map<String, Object>) m;
            ids.add(projectService.addTask(userId, projectId, task));
        }
        return R.ok(Map.of("created", ids.size(), "taskIds", ids));
    }
}
