package com.oacloud.task.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.task.entity.Task;
import com.oacloud.task.service.TaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 任务管理 Controller（精简表适配版）
 * 路由前缀 /api/task - 保持不变
 *
 * 原 Tasklist / Tasklogger / Taskuser 三张表合并到：
 *  - 主表 aoa_task 保存任务信息
 *  - aoa_rel rel_type='TASK_USER' 保存接收人，每人独立 status_key
 *  - 进度/评论日志 存 aoa_task.extra JSON 数组：[{title,desc,status,userId,time}]
 *
 * <p>Controller 只做参数接收/校验与结果包装，业务规则（权限、状态推导、逾期判定）全部在 Service 层。</p>
 */
// @Tag：Swagger 文档分组标签，doc.html 中按"任务管理"归类展示
@Tag(name = "任务管理", description = "任务CRUD、我发布的、我接收的任务、修改任务状态、添加评论")
// @RestController：@Controller + @ResponseBody，返回值直接序列化为 JSON
@RestController
// @RequestMapping：本类所有接口的统一路径前缀
@RequestMapping("/api/task")
// @RequiredArgsConstructor：Lombok 为 final 字段生成构造器，实现依赖注入
@RequiredArgsConstructor
// @Validated：开启方法级参数校验（配合 @RequestParam 上的约束注解使用）
@Validated
public class TaskController {

    /** 任务业务接口（构造器注入，final 保证不可变） */
    private final TaskService taskService;

    /**
     * 分页查询任务列表
     *
     * @param current     页码，默认 1（@RequestParam defaultValue 给缺省值）
     * @param size        每页条数，默认 10
     * @param title       标题模糊查询，可不传
     * @param requesterId 当前登录用户ID（@RequestHeader 从网关透传的请求头取出）
     */
    @Operation(summary = "分页查询任务列表")
    // @GetMapping：映射 GET 请求
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") Long current,
                                                   @RequestParam(defaultValue = "10") Long size,
                                                   @RequestParam(required = false) String title,
                                                   @RequestParam(required = false) Long userId,
                                                   @RequestParam(required = false) Integer statusId,
                                                   @RequestParam(required = false) Integer typeId,
                                                   @RequestHeader("X-User-Id") Long requesterId) {
        // 数据权限：只允许查自己的任务，入参 userId 强制覆盖为请求头身份
        userId = requesterId;
        IPage<Map<String, Object>> page = taskService.getTaskPage(current, size, title, userId, statusId, typeId);
        // 把 MyBatis-Plus 的 IPage 转成统一分页结构返回
        PageResult<Map<String, Object>> result = PageResult.of(page.getRecords(), page.getTotal(),
                page.getCurrent(), page.getSize());
        return R.ok(result);
    }

    /**
     * 根据ID获取任务详情（先做可见性校验，无权限直接抛异常）
     */
    @Operation(summary = "根据ID获取任务详情")
    // @PathVariable：把 URL 中的 {id} 占位符绑定到方法参数
    @GetMapping("/{id}")
    public R<Map<String, Object>> getById(@PathVariable Long id,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        // 断言当前用户可以查看该任务（发布人或接收人），否则抛权限异常
        taskService.assertCanView(id, requesterId);
        Map<String, Object> detail = taskService.getDetail(id);
        if (detail == null) return R.fail("任务不存在");
        return R.ok(detail);
    }

    /**
     * 新增任务：接收前端 JSON 参数手动装配实体（Map 入参，兼容多种字段名），
     * 校验必填项后交给 Service 落库并写入接收人。
     */
    @Operation(summary = "新增任务")
    // @PostMapping 支持多个路径：空串 / 斜杠 / /create 三种写法都能命中
    @PostMapping({"", "/", "/create"})
    public R<Void> add(@RequestBody Map<String, Object> params,
                       @RequestHeader("X-User-Id") Long requesterId) {
        // @RequestBody：JSON 请求体反序列化为 Map，再逐字段取值装配 Task 实体
        Task task = new Task();
        task.setTaskTitle(stringValue(params, "taskTitle"));
        task.setTaskDescribe(stringValue(params, "taskDescribe", "taskDesc"));
        task.setTaskTicheng(stringValue(params, "taskTicheng", "score"));
        // 发布人取当前登录身份，不信任前端传入
        task.setTaskUserId(requesterId);
        task.setTypeId(longValue(params.get("typeId")));
        task.setStatusId(integerValue(params.get("statusId")));
        // 截止时间兼容 taskEndTime / endTime 两种字段名
        task.setTaskEndTime(dateValue(params.get("taskEndTime") != null ? params.get("taskEndTime") : params.get("endTime")));
        task.setTick(stringValue(params, "tick"));
        // ===== 必填项校验，任一不满足直接返回失败 =====
        if (task.getTaskTitle() == null || task.getTaskTitle().isBlank()) return R.fail("任务标题不能为空");
        if (task.getTaskDescribe() == null || task.getTaskDescribe().isBlank()) return R.fail("任务描述不能为空");
        if (task.getTaskUserId() == null) return R.fail("未获取到任务发布人");
        if (task.getTaskEndTime() == null) return R.fail("截止时间格式不正确");
        // 兜底值与字典 aoa_dict 真实编码保持一致：task_status=30(未开始) / task_type=301(开发任务)
        if (task.getTypeId() == null) task.setTypeId(301L);
        if (task.getStatusId() == null) task.setStatusId(30);
        // faultId -> extra：过错ID不属于表字段，转存到 extra JSON
        if (params.get("faultId") != null) {
            com.alibaba.fastjson2.JSONObject ex = new com.alibaba.fastjson2.JSONObject();
            ex.put("faultId", params.get("faultId"));
            task.setExtra(ex.toJSONString());
        }
        // 接收人ID列表：由 Service 统一写入 aoa_rel(TASK_USER)
        List<Long> receiverIds = toLongList(params.get("receiverIds"));
        return taskService.addTask(task, receiverIds) ? R.ok() : R.fail("新增任务失败");
    }

    /**
     * 更新任务：只更新前端传入的字段（containsKey 判断），接收人列表传入时全量替换。
     */
    @Operation(summary = "更新任务")
    @PutMapping({"", "/", "/update"})
    public R<Void> update(@RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        // 任务ID兼容 taskId / id 两种字段名
        Long taskId = longValue(params.get("taskId") != null ? params.get("taskId") : params.get("id"));
        if (taskId == null) return R.fail("任务ID不能为空");
        // 管理权限校验：仅发布人可改
        taskService.assertCanManage(taskId, requesterId);
        Task task = new Task();
        task.setTaskId(taskId);
        // ===== 按传入字段做增量更新，未传字段不覆盖 =====
        if (params.containsKey("taskTitle")) task.setTaskTitle(stringValue(params, "taskTitle"));
        if (params.containsKey("taskDescribe") || params.containsKey("taskDesc")) task.setTaskDescribe(stringValue(params, "taskDescribe", "taskDesc"));
        if (params.containsKey("taskTicheng") || params.containsKey("score")) task.setTaskTicheng(stringValue(params, "taskTicheng", "score"));
        if (params.containsKey("typeId")) task.setTypeId(longValue(params.get("typeId")));
        if (params.containsKey("statusId")) task.setStatusId(integerValue(params.get("statusId")));
        if (params.containsKey("taskEndTime") || params.containsKey("endTime")) {
            task.setTaskEndTime(dateValue(params.get("taskEndTime") != null ? params.get("taskEndTime") : params.get("endTime")));
        }
        // receiverIds 未传时保持 null（Service 据此跳过接收人更新）
        List<Long> receiverIds = params.containsKey("receiverIds") ? toLongList(params.get("receiverIds")) : null;
        return taskService.updateTask(task, receiverIds) ? R.ok() : R.fail("更新任务失败");
    }

    /**
     * 删除任务（删除前校验管理权限）
     */
    @Operation(summary = "删除任务")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        taskService.assertCanManage(id, requesterId);
        return taskService.removeById(id) ? R.ok() : R.fail("删除任务失败");
    }

    /**
     * 我发布的任务：忽略前端 userId，一律以请求头身份为准
     */
    @Operation(summary = "我发布的任务")
    @GetMapping("/myPublished")
    public R<List<Map<String, Object>>> getMyPublishedTasks(@RequestParam(required = false) Long userId,
                                                            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(taskService.getMyPublishedTasks(requesterId));
    }

    /**
     * 我接收的任务（分组与逾期判定由后端完成）
     */
    @Operation(summary = "我接收的任务（分组与逾期判定由后端完成）")
    @GetMapping("/myReceived")
    public R<List<Map<String, Object>>> getMyReceivedTasks(@RequestParam(required = false) String tab,
                                                           @RequestParam(required = false) Long userId,
                                                           @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 优先取请求头身份，降级取查询参数（兼容测试/内部调用）
        Long uid = requesterId != null ? requesterId : userId;
        if (uid == null) return R.fail("未获取到用户信息");
        return R.ok(taskService.getMyReceivedTasks(uid, tab));
    }

    /**
     * 我接收任务的页签数量（进行中/已完成/已逾期计数）
     */
    @Operation(summary = "我接收任务的页签数量")
    @GetMapping("/myReceived/tabCounts")
    public R<Map<String, Object>> getMyReceivedTabCounts(@RequestParam(required = false) Long userId,
                                                         @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        Long uid = requesterId != null ? requesterId : userId;
        if (uid == null) return R.fail("未获取到用户信息");
        return R.ok(taskService.getMyReceivedTabCounts(uid));
    }

    /**
     * 任务字典（task_status / task_type，取 aoa_dict）：
     * 状态/类型名称与颜色由后端返回，前端不做硬编码映射
     */
    @Operation(summary = "任务字典（task_status / task_type，取 aoa_dict）")
    @GetMapping("/dict/{model}")
    public R<List<Map<String, Object>>> dict(@PathVariable String model) {
        return R.ok(taskService.getDict(model));
    }

    /**
     * 任务看板左侧树（我的任务视图 + 按类型分组，计数由后端统计）
     */
    @Operation(summary = "任务看板左侧树（我的任务视图 + 按类型分组，计数由后端统计）")
    @GetMapping("/board/tree")
    public R<List<Map<String, Object>>> boardTree(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(taskService.getBoardTree(requesterId));
    }

    /**
     * 任务看板数据：状态字典分列 + 卡片列表
     */
    @Operation(summary = "任务看板：状态字典分列 + 卡片（view=all/published/received/overdue）")
    @GetMapping("/board/list")
    public R<Map<String, Object>> boardList(@RequestParam(defaultValue = "all") String view,
                                            @RequestParam(required = false) Integer typeId,
                                            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(taskService.getBoard(requesterId, view, typeId));
    }

    /**
     * 修改任务状态：同时更新任务主表状态与当前用户（接收人）的独立状态
     */
    @Operation(summary = "修改任务状态")
    @PutMapping("/{id}/status")
    public R<Void> updateTaskStatus(@PathVariable Long id,
                                    @RequestParam Integer statusId,
                                    @RequestParam(required = false) Long userId,
                                    @RequestHeader("X-User-Id") Long requesterId) {
        boolean ok = taskService.updateTaskStatus(id, statusId, requesterId);
        if (ok) {
            // 主状态更新成功后，同步刷新接收人视角的独立状态
            taskService.updateUserTaskStatus(id, requesterId, statusId);
        }
        return ok ? R.ok() : R.fail("修改任务状态失败");
    }

    /**
     * 添加处理日志（可带附件，并同步任务状态/进度）
     */
    @Operation(summary = "添加处理日志（可带附件，并同步任务状态/进度）")
    @PostMapping("/{id}/comment")
    public R<Void> addComment(@PathVariable Long id, @RequestBody Map<String, Object> params,
                              @RequestHeader("X-User-Id") Long requesterId) {
        Long userId = requesterId;
        String title = (String) params.get("loggerTitle");
        String describe = (String) params.get("taskDescribe");
        // 前端日志表单字段名为 loggerContent，兼容两种写法
        if (describe == null) describe = (String) params.get("loggerContent");
        Integer statusId = params.get("statusId") != null ? Integer.valueOf(params.get("statusId").toString()) : null;
        // 本次上传的附件ID列表与进度，提交日志时同步到任务节点
        List<Long> attachIds = toLongList(params.get("attachIds"));
        Integer progress = integerValue(params.get("progress"));
        return taskService.addComment(id, userId, title, describe, statusId, attachIds, progress)
                ? R.ok() : R.fail("添加评论失败");
    }

    /**
     * 获取任务评论列表（先校验可见性）
     */
    @Operation(summary = "获取任务评论列表")
    @GetMapping("/{id}/comments")
    public R<List<Map<String, Object>>> getComments(@PathVariable Long id,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        taskService.assertCanView(id, requesterId);
        return R.ok(taskService.getTaskLoggers(id));
    }

    /* ============ 私有参数转换工具：Map 入参手动装配时的类型安全转换 ============ */

    /**
     * 按 key 顺序取第一个非空的字符串值（支持同义字段名兜底，如 taskDesc）
     */
    private String stringValue(Map<String, Object> params, String... keys) {
        for (String key : keys) {
            Object value = params.get(key);
            if (value != null) return value.toString();
        }
        return null;
    }

    /** Object -> Long，转换失败返回 null（不抛异常，保证容错） */
    private Long longValue(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        try { return Long.valueOf(value.toString()); }
        catch (NumberFormatException ignored) { return null; }
    }

    /** Object -> Integer（复用 longValue 后窄化） */
    private Integer integerValue(Object value) {
        Long number = longValue(value);
        return number == null ? null : number.intValue();
    }

    /** Object -> List<Long>：把前端传来的数组元素逐个安全转为 Long，非法项跳过 */
    private List<Long> toLongList(Object value) {
        List<Long> result = new ArrayList<>();
        // instanceof 模式匹配：value 不是 List 时（如传了字符串）直接返回空列表
        if (!(value instanceof List<?> values)) return result;
        for (Object item : values) {
            Long id = longValue(item);
            if (id != null) result.add(id);
        }
        return result;
    }

    /** Object -> Date：兼容 Date 对象、"yyyy-MM-dd HH:mm:ss" 与 ISO-8601（Instant）三种格式 */
    private Date dateValue(Object value) {
        if (value instanceof Date date) return date;
        if (value == null || value.toString().isBlank()) return null;
        String text = value.toString().trim();
        try { return Timestamp.valueOf(text.replace('T', ' ').replace("Z", "")); }
        catch (IllegalArgumentException ignored) {
            // 兜底：ISO-8601 格式（前端 ISO 字符串）用 Instant 解析
            try { return Date.from(Instant.parse(text)); }
            catch (Exception ignoredAgain) { return null; }
        }
    }
}
