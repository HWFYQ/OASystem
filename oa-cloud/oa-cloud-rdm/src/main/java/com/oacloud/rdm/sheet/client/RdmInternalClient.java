package com.oacloud.rdm.sheet.client;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.service.RdmProjectService;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 表格内核取业务能力的门面。
 *
 * <p>表格模块已并入研发服务，这里不再跨服务 HTTP 调用，直接复用业务侧的同一份实现。
 * 重要的不是省了一次网络往返，而是<b>行级可见范围与建任务的参数校验仍然只有一份</b>——
 * 表格里能看到的，和门禁查的，永远来自同一套权限口径。</p>
 */
@Component
@RequiredArgsConstructor
public class RdmInternalClient {

    private final RdmScope scope;
    private final RdmProjectService projectService;

    /**
     * 批量建 WBS 任务：走业务服务的 addTask 落库。
     *
     * <p>不做"部分成功"处理——中途失败会抛异常，由调用方整单失败提示，
     * 避免模板应用了一半、任务包残缺。</p>
     */
    public Map<String, Object> createTasks(Long userId, Long projectId, List<Map<String, Object>> tasks) {
        if (tasks == null || tasks.isEmpty()) throw new BusinessException("没有要创建的任务");
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> task : tasks) ids.add(projectService.addTask(userId, projectId, task));
        return Map.of("created", ids.size(), "taskIds", ids);
    }

    /** 当前用户可见的项目 ID 集合 */
    public List<Long> visibleProjectIds(Long userId) {
        return List.copyOf(scope.visibleProjectIds(userId));
    }
}
