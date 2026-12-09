package com.oacloud.process.controller;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.process.entity.Process;
import com.oacloud.process.entity.ProcessQuery;
import com.oacloud.process.scheduler.ProcessAutoUrgeScheduler;
import com.oacloud.process.service.ProcessService;
import com.oacloud.process.support.BizProcessStarter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流程审批服务 Controller（精简表适配版）
 * 路由前缀 /api/process - **保持所有子路由完全不变**
 *
 * 之前的多表（holiday/bursement/evection/overtime/regular/resign/notepaper + 钱表 + reviewed）
 * 现在统一走 aoa_process：
 *   - process_type 区分表单类型
 *   - form_json = 各表单专属字段
 *   - money_json = 钱明细数组 [{type,name,money,time}]
 *   - review_flow = 审批历史 [{userId,advice,status_key,time}]
 *
 * <p>当前登录人统一从请求头 {@code X-User-Id} 读取：网关注入，前端不传；个别查询接口为兼容老前端
 * 在请求头缺失时退回 URL 上的 userId 参数。权限不足 / 参数非法统一由 Service 或 PermissionGuard 抛业务异常。</p>
 */
@Tag(name = "流程审批", description = "流程创建、审批、我发起的、我待办的，以及各类表单管理")
// @RestController = @Controller + @ResponseBody：方法返回的 R / PageResult 会自动被 Jackson 转成 JSON
@RestController
// 本类所有接口统一前缀，完整地址 = context-path(/process) + /api/process + 各方法的子路径
@RequestMapping("/api/process")
// @RequiredArgsConstructor（Lombok）：为下面 4 个 final 字段生成构造器，Spring 用构造器注入，无需 @Autowired
@RequiredArgsConstructor
// @Validated 打开方法级参数校验：方法参数上若加了 @NotBlank/@Min 等注解，不满足时框架直接拒绝请求
@Validated
public class ProcessController {

    /** 流程服务：创建、审批、撤回、催办、各类单据的读写全在这一层 */
    private final ProcessService processService;
    /** 自动催办调度器：本类只提供"手动跑一次"的入口，定时触发在调度器自己的 @Scheduled 上 */
    private final ProcessAutoUrgeScheduler autoUrgeScheduler;
    /** 权限校验：管理员类动作（如自动催办）在这里拦 */
    private final PermissionGuard permissionGuard;
    /** 业务单据发起器：按 aoa_biz_form_meta 里注册的单据类型动态发起流程，不写死单据 */
    private final BizProcessStarter bizProcessStarter;

    // ==================== 核心流程接口 ====================

    /**
     * 通用业务单据发起入口：单据类型不写死，由 aoa_biz_form_meta 注册后按 type 动态匹配。
     * 与下面 createProcess 的区别：这里不强制覆盖 userId，请求体已有就尊重请求体。
     */
    @Operation(summary = "业务单据发起审批（单据类型注册在 aoa_biz_form_meta）")
    // @PostMapping：新增流程用 POST；路径 /biz/start，即 POST /api/process/biz/start
    @PostMapping("/biz/start")
    public R<Map<String, Object>> startBizProcess(
            // @RequestBody：把请求体 JSON 整体读成 Map（单据字段不固定，所以不用 DTO）
            @RequestBody Map<String, Object> params,
            // required = false：请求头可以没有（内部调用/调试时没有网关注入），此时 requesterId 为 null
            @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 请求体没指定申请人、但请求头带了当前登录人时，用当前登录人补齐
        if (params.get("userId") == null && requesterId != null) {
            // params.put 直接改这个 Map，后面交给 bizProcessStarter.start 用
            params.put("userId", requesterId);
        }
        // bizProcessStarter.start(params)：按 bizType 查登记表 → 取流程定义 → 落 aoa_process → 启动首节点 → 回写单据，
        // 返回 {processId, defId, processType, bizId, bizType, statusKey}
        return R.ok(bizProcessStarter.start(params));
    }

    /**
     * 创建流程（通用入口）：userId 是操作人，processUserId 是流程归属人，
     * 单人对自己的单据两者相同，所以这里都写成当前登录用户。
     */
    @Operation(summary = "创建流程")
    // 类上已有 /api/process 前缀，这里不写路径 = 直接 POST /api/process
    @PostMapping
    public R<Map<String, Object>> createProcess(@RequestBody Map<String, Object> params, // 请求体：processType + 各表单字段
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        // 强制用请求头里的登录人覆盖请求体，防止前端传别人的 userId 冒名发起
        params.put("userId", requesterId);
        // processUserId 是"这条流程属于谁"，个人单据就是自己
        params.put("processUserId", requesterId);
        // createProcess 内部会校验类型/必填项、落库并启动首节点，返回流程关键字段
        return R.ok(processService.createProcess(params));
    }

    /** 考勤补卡申请：单独开接口是因为提交时要校验原打卡记录，逻辑与通用创建不同。 */
    @Operation(summary = "提交考勤补卡申请")
    @PostMapping("/attendance-patch")
    public R<Map<String, Object>> createAttendancePatch(
            @RequestBody Map<String, Object> params, // 请求体：补卡日期、原打卡时间、补卡事由
            @RequestHeader("X-User-Id") Long requesterId) { // 当前登录人：补卡只能给自己补
        // 补卡只能给自己补，userId 一律以登录人为准
        params.put("userId", requesterId);
        params.put("processUserId", requesterId);
        // 返回流程信息 + 补卡校验结果（Service 里会先比对原打卡时间再落库）
        return R.ok(processService.createAttendancePatch(params));
    }

    /** 补卡上下文：返回指定日期当天的考勤/打卡数据，供前端表单回显"原打卡时间"。 */
    @Operation(summary = "获取补卡日期的考勤上下文")
    @GetMapping("/attendance-patch/context")
    public R<Map<String, Object>> getAttendancePatchContext(
            // @RequestParam：取 URL 上的 ?date=2026-12-01，required 默认为 true，不传直接 400
            @RequestParam String date,
            @RequestHeader("X-User-Id") Long requesterId) {
        // 第一个参数是"查谁的考勤"，第二个是"查哪一天"（yyyy-MM-dd 字符串，Service 里解析）
        return R.ok(processService.getAttendancePatchContext(requesterId, date));
    }

    /**
     * 【演示功能2·审批】审批一个流程。
     * 前端在 myTodo.vue 的审批弹窗调这个接口；
     * body 里 reviewForm.result 为 "1" 通过 / "2" 驳回，驳回必须带 opinion（业务规则在 ProcessServiceImpl.doReview 里）。
     * 审批后流程引擎自动判定节点完结并按连线推进到下一节点，前端不需要关心流转逻辑。
     */
    @Operation(summary = "审批流程")
    // {processId} 是路径占位符，实际请求形如 POST /api/process/12/review
    @PostMapping("/{processId}/review")
    public R<Void> reviewProcess(
            @Parameter(description = "流程ID") @PathVariable Long processId,
            @RequestBody Map<String, Object> params, // result=1通过/2驳回，opinion 为审批意见
            @RequestHeader("X-User-Id") Long requesterId) { // 审批操作人：Service 据此校验有没有审批权
        // 用登录人覆盖 userId，Service 靠它判断"这次审批是谁做的"以及有没有审批权
        params.put("userId", requesterId);
        // 无返回值：审批结果通过异常表达（无权限/已被处理/驳回没填意见都会抛 BusinessException）
        processService.reviewProcess(processId, params);
        // R.ok()：成功但无 data
        return R.ok();
    }

    /** 转办：当前审批人把本节点任务整体交给另一个人处理。 */
    @Operation(summary = "转办：当前审批人把任务交给他人")
    @PostMapping("/{processId}/transfer")
    public R<Void> transferProcess(@PathVariable Long processId,
                                   @RequestBody Map<String, Object> params, // toUserId 转给谁、remark 转办理由
                                   @RequestHeader("X-User-Id") Long requesterId) { // 转出人 = 当前登录人
        // toUserId 是"转给谁"：有则转成 Long，没有给 null，由 Service 抛"请选择转办人"
        Long toUserId = params.get("toUserId") != null ? Long.valueOf(params.get("toUserId").toString()) : null; // 三元：有值转 Long，没传给 null
        // remark 是转办说明，可以为空
        String remark = params.get("remark") == null ? null : params.get("remark").toString();
        // 参数顺序：流程ID、转出人（当前登录人）、转入人、说明
        processService.transferProcess(processId, requesterId, toUserId, remark);
        return R.ok();
    }

    /** 加签：临时往本节点追加审批人，追加后本节点变为会签（所有人都要处理完才流转）。 */
    @Operation(summary = "加签：当前审批人临时增加本节点审批人（加签后按会签处理）")
    @PostMapping("/{processId}/add-sign")
    public R<Void> addSignProcess(@PathVariable Long processId,
                                  @RequestBody Map<String, Object> params, // userIds 被加签人（数组或单值）、remark 说明
                                  @RequestHeader("X-User-Id") Long requesterId) { // 加签操作人 = 当前登录人
        // 准备接收"要加签的人"，最终交给 Service
        List<Long> userIds = new ArrayList<>();
        // 前端传的原始值可能是数组也可能是单值，先取出来再判断
        Object raw = params.get("userIds");
        // userIds 前端可能传数组 ["1","2"]，也可能只传单个值 "1"，两种都兼容
        if (raw instanceof List<?> list) {
            // instanceof List<?> list 是模式匹配：判断是 List 的同时把值赋给 list，省一次强转
            for (Object o : list) userIds.add(Long.valueOf(o.toString()));
        } else if (raw != null) {
            // 不是数组但有值，就当单个用户处理
            userIds.add(Long.valueOf(raw.toString()));
        }
        // 加签说明，可为空
        String remark = params.get("remark") == null ? null : params.get("remark").toString();
        // 参数顺序：流程ID、操作人、被加签的人、说明
        processService.addSignProcess(processId, requesterId, userIds, remark);
        return R.ok();
    }

    /**
     * 【演示功能2·催办】发起人催促当前节点审批人处理。
     * 前端在 myStarted.vue 的详情 Drawer 里点"催办"按钮调这个接口；
     * 后端会给 aoa_process_urge 落记录、催办次数 +1、写站内信给当前待审人，
     * 只有流程发起人本人能调（权限校验在 ProcessServiceImpl.urgeProcess 里）。
     */
    @Operation(summary = "催办：发起人催促当前审批人处理")
    @PostMapping("/{processId}/urge")
    public R<Void> urgeProcess(@PathVariable Long processId,
                               // required = false：请求体可以完全不传（只点一下催办，不写催促语）
                               @RequestBody(required = false) Map<String, Object> params,
                               @RequestHeader("X-User-Id") Long requesterId) { // 催办人：只能是流程发起人（Service 校验）
        // 三重判断：请求体为 null、请求体没有 content、content 有值——都没有就给 null，Service 用默认催促语
        String content = params == null || params.get("content") == null ? null : params.get("content").toString(); // 三元：没传催促语给 null，Service 用默认话术
        // 参数顺序：流程ID、催办人（发起人）、催促内容
        processService.urgeProcess(processId, requesterId, content);
        return R.ok();
    }

    /** 手动跑一次自动催办：传 false 表示不看总开关，方便演示/测试。需管理员权限。 */
    @Operation(summary = "手动执行一次 Agent 自动催办（忽略总开关，便于演示）")
    @PostMapping("/admin/auto-urge/run")
    public R<Map<String, Object>> runAutoUrge(@RequestHeader("X-User-Id") Long requesterId) {
        // 管理员专属动作，先校验 process:urge:auto 权限，没有权限会抛业务异常
        permissionGuard.require(requesterId, "process:urge:auto");
        // runOnce(false) 的参数表示"不看 oa.process.urge.enabled 总开关"，返回本次扫描/催办统计
        return R.ok(autoUrgeScheduler.runOnce(false));
    }

    /** 终止流程：管理员在任意节点直接作废流程，之后不能再审批。 */
    @Operation(summary = "终止：管理员在任意节点终止流程")
    @PostMapping("/{processId}/terminate")
    public R<Void> terminateProcess(@PathVariable Long processId,
                                    @RequestBody(required = false) Map<String, Object> params, // reason 终止原因，可空
                                    @RequestHeader("X-User-Id") Long requesterId) { // 操作人：Service 内校验必须是管理员
        // 终止原因是可选字段：不填就记空，Service 里会写进审批轨迹
        String reason = params == null || params.get("reason") == null ? null : params.get("reason").toString(); // 三元：终止原因可为空
        // 参数顺序：流程ID、操作人（Service 内校验是否为管理员）、原因
        processService.terminateProcess(processId, requesterId, reason);
        return R.ok();
    }

    /** 审批链查询：返回流程各节点的审批人和处理状态，供前端画流程图。只读接口，无需登录校验。 */
    @Operation(summary = "审批链：查看该流程的节点、审批人与处理状态")
    @GetMapping("/{processId}/flow")
    public R<List<Map<String, Object>>> getProcessFlow(@PathVariable Long processId) {
        // 返回列表：每项含节点编码、节点中文名、审批人、状态（待审/通过/驳回）、处理时间
        return R.ok(processService.getProcessFlow(processId));
    }

    /** 撤回：发起人把自己的流程撤回来，前提是流程还没终结。 */
    @Operation(summary = "撤回流程（仅发起人，且流程尚未终结）")
    @PostMapping("/{processId}/recall")
    public R<Boolean> recallProcess(@PathVariable Long processId,
                                    // userId 查询参数是给老前端留的：老版本把用户ID拼在 URL 上
                                    @RequestParam(required = false) Long userId,
                                    @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 优先用网关注入的请求头；只有请求头缺失（内部调用）才退回查询参数
        if (requesterId == null) requesterId = userId;
        // Service 校验"是不是发起人""流程是否已终结"，不满足抛业务异常
        processService.recallProcess(processId, requesterId);
        // 撤回没有数据要返回，给 true 表示成功
        return R.ok(true);
    }

    /** 我发起的流程：按当前用户过滤，支持名称/类型/状态/日期区间筛选，数据库分页。 */
    @Operation(summary = "获取我发起的流程（分页）")
    @GetMapping("/myStarted")
    public R<PageResult<Map<String, Object>>> getMyStartedProcesses(
            // defaultValue：不传时按第 1 页、每页 10 条
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            // 下面这些都是可选筛选条件，不传即 null（Service 里按"不过滤"处理）
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String processName,
            @RequestParam(required = false) String processType,
            @RequestParam(required = false) Integer processStatus,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 优先信任网关下发的请求头；只有在没有请求头（内部调用/调试）时才用查询参数 userId 兜底
        if (requesterId == null) requesterId = userId;
        // MyBatis-Plus 的分页对象：current 第几页、size 每页条数，交给 Service 传给 Mapper 后会自动拼 LIMIT
        Page<Process> page = new Page<>(current, size);
        // buildQuery 把零散参数收成一个筛选条件对象；返回 PageResult{records,total,current,size} 供前端表格分页
        return R.ok(processService.getMyStartedProcesses(page, requesterId,
                buildQuery(processName, processType, processStatus, startDate, endDate)));
    }

    /** 我待办的流程：当前用户作为当前节点审批人、还没处理的流程。 */
    @Operation(summary = "获取我待办的流程（分页）")
    @GetMapping("/myTodo")
    public R<PageResult<Map<String, Object>>> getMyTodoProcesses(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String processName,
            @RequestParam(required = false) String processType,
            @RequestParam(required = false) Integer processStatus,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 同上：请求头优先，查询参数兜底
        if (requesterId == null) requesterId = userId;
        // 分页对象与筛选条件一起下传；待办口径（任务表 status='PENDING' 且审批人是我）在 Service 里
        Page<Process> page = new Page<>(current, size);
        return R.ok(processService.getMyTodoProcesses(page, requesterId,
                buildQuery(processName, processType, processStatus, startDate, endDate)));
    }

    /** /mine 是老前端用的路径，内部直接转调 getMyStartedProcesses，避免维护两份逻辑。 */
    @Operation(summary = "我发起的流程（别名 /mine）")
    @GetMapping("/mine")
    public R<PageResult<Map<String, Object>>> mine(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String processName,
            @RequestParam(required = false) String processType,
            @RequestParam(required = false) Integer processStatus,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 先把当前登录人确定下来，后面转调时两处都要用
        if (requesterId == null) requesterId = userId;
        // 参数按被调方法的签名顺序传：翻页、条数、用户ID（作为 userId 查询参数）、四个筛选、最后是请求头身份
        return getMyStartedProcesses(current, size, requesterId, processName, processType,
                processStatus, startDate, endDate, requesterId);
    }

    /**
     * 流程分页列表（别名 /page）。
     * 注意这里 Service 返回的是全量结果，没有走数据库分页，
     * 所以下面用 for 循环手动切片；数据量大时应改成 Page 交给 MyBatis-Plus。
     */
    @Operation(summary = "流程分页列表（别名 /page）")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String processName,
            @RequestParam(required = false) String processType,
            @RequestParam(required = false) Integer processStatus,
            @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 身份兜底：请求头优先级高于查询参数
        if (requesterId == null) requesterId = userId;
        // searchProcesses 返回的是"全部命中"，不分页，所以下面要自己切
        List<Map<String, Object>> all = processService.searchProcesses(processName, processType, processStatus, requesterId); // 一次取全量命中结果
        // 手动分页：start 是本页第一条在全量里的下标，取到 start + size 为止（末尾不足一页时只取到 total）
        long total = all.size();
        long start = (current - 1) * size;
        List<Map<String, Object>> rows = new ArrayList<>();
        // Math.min 防止最后一页越界；下标要用 int，因为 List.get 只接受 int
        for (long i = start; i < Math.min(start + size, total); i++) rows.add(all.get((int) i)); // 逐条拷进本页结果，末尾不足一页时自动截断
        // PageResult.of 的参数依次是：本页数据、总条数、当前页码、每页条数——前端据 total 算总页数
        return R.ok(PageResult.of(rows, total, current, size));
    }

    /** /pending 是待办的别名，内部转调 getMyTodoProcesses，筛选条件全部传 null 表示不过滤。 */
    @Operation(summary = "待办流程（别名 /pending）")
    @GetMapping("/pending")
    public R<PageResult<Map<String, Object>>> pending(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) Long userId,
            @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 身份兜底
        if (requesterId == null) requesterId = userId;
        // 中间四个 null 依次是 processName/processType/processStatus/startDate/endDate 中的前五个位置里的四个筛选值
        // （实际顺序见被调方法签名：名称、类型、状态、开始、结束），这里全部不筛
        return getMyTodoProcesses(current, size, requesterId, null, null, null, null, null, requesterId); // 五个 null 表示不按名称/类型/状态/日期过滤
    }

    /** 已办审批：当前用户审批过的流程（通过和驳回都算），按 review_flow 里的记录判断。 */
    @Operation(summary = "已审批流程（别名 /approved）")
    @GetMapping("/approved")
    public R<PageResult<Map<String, Object>>> approved(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String processName,
            @RequestParam(required = false) String processType,
            @RequestParam(required = false) Integer processStatus,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 身份兜底
        if (requesterId == null) requesterId = userId;
        // 已办的口径在 Service 里：用 JSON_CONTAINS 判断 review_flow 中是否存在本人 pass/reject 记录
        Page<Process> page = new Page<>(current, size);
        return R.ok(processService.getMyApprovedProcesses(page, requesterId,
                buildQuery(processName, processType, processStatus, startDate, endDate)));
    }

    /** 首页/工作台统计：返回当前用户的发起数、待办数、已办数等汇总数字。 */
    @Operation(summary = "流程统计")
    @GetMapping("/statistics")
    public R<Map<String, Object>> getProcessStatistics(
            @RequestParam(required = false) Long userId,
            @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        // 身份兜底
        if (requesterId == null) requesterId = userId;
        // 返回 {started, todo, done, cc, trend:{started:[], todo:[], done:[], cc:[]}}，数字与迷你图都后端算好
        return R.ok(processService.getProcessStatistics(requesterId));
    }

    /** 流程类型下拉项：名称、标签、图标统一由后端维护，前端不用硬编码。 */
    @Operation(summary = "流程类型下拉项（类型名称/标签/图标由后端维护）")
    @GetMapping("/types")
    public R<List<Map<String, Object>>> getProcessTypes() {
        // 每项形如 {value:'holiday', label:'请假申请', tag:'success', icon:'Calendar', background:'#e5f5e9'}
        return R.ok(processService.getProcessTypes());
    }

    /** 字典查询：model 传 process_status 或 process_type，实际读取 aoa_dict 表。 */
    @Operation(summary = "流程字典项（process_status / process_type，读 aoa_dict）")
    // {model} 是路径变量，例如 GET /api/process/dict/process_status
    @GetMapping("/dict/{model}")
    public R<List<Map<String, Object>>> getDict(@PathVariable String model) {
        // 返回 [{id, name, color}]，按 sortValue 排序；前端下拉与状态标签都直接用
        return R.ok(processService.getDict(model));
    }

    /** 流程详情：先做可见性校验（只有发起人/审批人可看），再返回表单数据和审批记录。 */
    @Operation(summary = "获取流程详情（含对应表单和审批记录）")
    // 注意路径只有 /{processId}，上面更具体的 /myStarted、/types 等会被优先匹配，不会冲突
    @GetMapping("/{processId}")
    public R<Map<String, Object>> getProcessDetail(@PathVariable Long processId,
                                                    @RequestHeader(value = "X-User-Id", required = false) Long requesterId,
                                                    @RequestParam(required = false) Long userId) {
        // 身份兜底
        if (requesterId == null) requesterId = userId;
        // 先校验可见性，没权限会抛业务异常，后面就不会再查数据
        processService.assertCanView(processId, requesterId);
        // 返回表单 + 审批轨迹 + 当前节点等；第二个参数是"谁在看"，用于算"我能否审批"这类标记
        return R.ok(processService.getProcessDetail(processId, requesterId));
    }

    /** 流程表单：相比详情多了字段级权限，每个字段带 read/edit/hide 标记，前端据此决定能否编辑。 */
    @Operation(summary = "流程表单（带当前节点字段级权限 read/edit/hide）")
    @GetMapping("/{processId}/form")
    public R<Map<String, Object>> getProcessForm(@PathVariable Long processId,
                                                 @RequestHeader(value = "X-User-Id", required = false) Long requesterId,
                                                 @RequestParam(required = false) Long userId) {
        // 身份兜底
        if (requesterId == null) requesterId = userId;
        // 与详情一样先过可见性校验，避免未授权的人拿到字段结构
        processService.assertCanView(processId, requesterId);
        // 第二个参数决定字段权限：是当前节点审批人才能拿到 edit，其余降级为 read，hide 的不返回
        return R.ok(processService.getProcessForm(processId, requesterId));
    }

    /**
     * 搜索流程列表：只返回列表不返回分页对象，供搜索框联想使用。
     *
     * <p>注意 {@code processUserId} 参数目前没有往下传：可见范围实际由 requesterId（当前登录人）决定，
     * 无条件传别人的 userId 也查不到别人的数据。这个参数是为兼容老前端保留的。</p>
     */
    @Operation(summary = "搜索流程列表")
    @GetMapping("/search")
    public R<List<Map<String, Object>>> searchProcesses(
            @RequestParam(required = false) String processName,
            @RequestParam(required = false) String processType,
            @RequestParam(required = false) Integer processStatus,
            // 这个参数收了但没用，仅为兼容老前端不报"多传参数"
            @RequestParam(required = false) Long processUserId,
            // 这里必须是登录态，所以没写 required = false
            @RequestHeader("X-User-Id") Long requesterId) {
        // 只传了前三个筛选 + 当前登录人；可见范围由 requesterId 决定
        return R.ok(processService.searchProcesses(processName, processType, processStatus, requesterId)); // 返回列表，可见范围由当前登录人决定
    }

    // ==================== 请假 /holiday ====================

    /**
     * 【演示功能1·请假提交】请假申请专用入口。
     * 前端 new.vue 表单填完（或 AI 智能填单后点"应用到表单"）点"提交"调这个接口；
     * 后端 ProcessServiceImpl.submitHoliday 会落 aoa_process（type=holiday，表单字段存 form_json）、
     * 校验起止时间和重复请假，然后流程引擎自动启动首节点的审批任务。
     */
    @Operation(summary = "提交请假申请")
    @PostMapping("/holiday")
    public R<Long> submitHoliday(@RequestBody Map<String, Object> params, // 请假类型、起止时间、事由
                                 @RequestHeader("X-User-Id") Long requesterId) { // 请假人 = 当前登录人
        // 请假人只能是当前登录人
        params.put("userId", requesterId);
        // 返回新建流程的 processId（R<Long> 的 data 就是一个数字），前端拿它跳详情
        return R.ok(processService.submitHoliday(params));
    }

    /** 请假详情：先校验可见性（仅发起人/审批人），再返回请假单字段。 */
    @Operation(summary = "获取请假详情")
    @GetMapping("/holiday/{holidayId}")
    public R<Map<String, Object>> getHolidayDetail(@PathVariable Long holidayId, // 请假单ID，等同流程ID
                                                    @RequestHeader("X-User-Id") Long requesterId) { // 用于可见性校验
        // 请假单的 ID 就是流程ID（精简表后同一套主键），所以可见性校验直接传它
        processService.assertCanView(holidayId, requesterId);
        // 返回 form_json 解析出的请假字段（开始/结束时间、类型、事由等）
        return R.ok(processService.getHolidayDetail(holidayId));
    }

    /** 修改请假单：holidayId 藏在请求体里，所以先 requireId 取出再做权限校验。 */
    @Operation(summary = "更新请假记录")
    // @PutMapping：更新用 PUT；路径上没有 ID，ID 在请求体里
    @PutMapping("/holiday")
    public R<Void> updateHoliday(@RequestBody Map<String, Object> params, // holidayId + 要改的请假字段
                                 @RequestHeader("X-User-Id") Long requesterId) { // 修改人，防止改到别人名下
        // requireId 从 Map 里取 holidayId 并转 Long，缺失或格式不对直接抛业务异常
        processService.assertCanEdit(requireId(params, "holidayId"), requesterId);
        // 记录最后修改人
        params.put("userId", requesterId);
        // 三元运算符：更新成功返回成功响应，失败返回带"更新失败"的失败响应
        return processService.updateHolidayById(params) ? R.ok() : R.fail("更新失败");
    }

    // ==================== 报销 /bursement ====================

    /**
     * 提交报销：主表和明细一起传。请求体兼容两种结构——
     * 嵌套式 {bursement:{...}, details:[...]} 与平铺式 {...主表字段..., details:[...]}。
     */
    // @SuppressWarnings("unchecked")：下面要把 Object 强转成 Map<String,Object>，编译器会提示"未检查的转换"，
    // 这里显式压掉警告——JSON 反序列化出来的 Map 键本来就是字符串，转换是安全的
    @SuppressWarnings("unchecked")
    @Operation(summary = "提交报销申请（含明细）")
    @PostMapping("/bursement")
    public R<Long> submitBursement(@RequestBody Map<String, Object> params, // 报销主表 + details 明细数组
                                   @RequestHeader("X-User-Id") Long requesterId) { // 报销人 = 当前登录人
        // 新建一个有序 Map 放"报销主表字段"，避免直接改调用方传进来的 params
        Map<String, Object> bm = new LinkedHashMap<>();
        // 嵌套式：请求体里有 bursement 这个子对象，就把它展开成主表字段
        if (params.get("bursement") instanceof Map) {
            // 强转是安全的：JSON 对象反序列化出来一定是 Map<String,Object>
            bm.putAll((Map<String, Object>) params.get("bursement"));
        } else {
            // 直接平铺
            bm.putAll(params);
        }
        // 报销人 = 当前登录人
        bm.put("userId", requesterId);
        // 明细数组先准备好，最后和主表一起交给 Service
        List<Map<String, Object>> details = new ArrayList<>();
        // 明细统一转成 Map：前端传 JSON 对象时已是 Map，传实体时用 BeanUtil 转
        if (params.get("details") instanceof List) {
            for (Object o : (List<?>) params.get("details")) {
                // 已是 Map 直接用；否则用 BeanUtil.beanToMap 把 Java 对象的 getter 反射成 键=值（键就是属性名）
                if (o instanceof Map) details.add((Map<String, Object>) o);
                // LinkedHashMap 包一层是为了保留原字段顺序，落库/回显时明细列的顺序才不会乱
                else details.add(new LinkedHashMap<>(BeanUtil.beanToMap(o)));
            }
        }
        // 返回新流程ID；Service 里会校验金额、明细必填项并写入 money_json
        return R.ok(processService.submitBursement(bm, details));
    }

    /** 报销详情：返回主表字段 + details 明细数组。 */
    @Operation(summary = "获取报销详情（含明细）")
    @GetMapping("/bursement/{bursementId}")
    public R<Map<String, Object>> getBursementDetail(@PathVariable Long bursementId, // 报销单ID，等同流程ID
                                                      @RequestHeader("X-User-Id") Long requesterId) { // 用于可见性校验
        // 先校验可见性，避免拿到别人的报销明细
        processService.assertCanView(bursementId, requesterId);
        // 返回主表 + 明细列表（明细来自 money_json）
        return R.ok(processService.getBursementDetail(bursementId));
    }

    // ==================== 出差 /evection ====================

    /**
     * 提交出差：em 是出差主表（行程、目的地等），mm 是费用信息（交通/住宿等）。
     * 同样兼容 {evection:{...}, money:{...}} 嵌套式和直接平铺式两种请求体。
     */
    @SuppressWarnings("unchecked")
    @Operation(summary = "提交出差申请")
    @PostMapping("/evection")
    public R<Long> submitEvection(@RequestBody Map<String, Object> params, // evection 行程 + money 费用
                                  @RequestHeader("X-User-Id") Long requesterId) { // 出差人 = 当前登录人
        // em 存行程主表字段，mm 存费用字段
        Map<String, Object> em = new LinkedHashMap<>();
        Map<String, Object> mm = new LinkedHashMap<>();
        // 嵌套式优先；没有 evection 子对象就把整个请求体当主表
        if (params.get("evection") instanceof Map) em.putAll((Map<String, Object>) params.get("evection")); // 嵌套式：展开 evection 子对象为主表字段
        else em.putAll(params);
        // 出差人 = 当前登录人
        em.put("userId", requesterId);
        // 费用是可选的：请求体没有 money 子对象时 mm 保持空 Map
        if (params.get("money") instanceof Map) mm.putAll((Map<String, Object>) params.get("money")); // 费用可选：有 money 子对象才合并，否则保持空 Map
        // 返回新流程ID
        return R.ok(processService.submitEvection(em, mm));
    }

    /** 出差详情：返回出差主表 + money 费用信息。 */
    @Operation(summary = "获取出差详情")
    @GetMapping("/evection/{evectionId}")
    public R<Map<String, Object>> getEvectionDetail(@PathVariable Long evectionId, // 出差单ID，等同流程ID
                                                     @RequestHeader("X-User-Id") Long requesterId) { // 用于可见性校验
        // 先校验可见性
        processService.assertCanView(evectionId, requesterId);
        // 返回行程 + 费用；嵌套的 evection 层会被压平
        return R.ok(processService.getEvectionDetail(evectionId));
    }

    // ==================== 加班 /overtime ====================

    /** 提交加班申请：加班日期、时段、事由。 */
    @Operation(summary = "提交加班申请")
    @PostMapping("/overtime")
    public R<Long> submitOvertime(@RequestBody Map<String, Object> params, // 加班日期、时段、事由
                                  @RequestHeader("X-User-Id") Long requesterId) { // 加班人 = 当前登录人
        // 加班人 = 当前登录人
        params.put("userId", requesterId);
        // 返回新流程ID；Service 里会校验时间范围与时长
        return R.ok(processService.submitOvertime(params));
    }

    /** 加班详情：先校验可见性再返回。 */
    @Operation(summary = "获取加班详情")
    @GetMapping("/overtime/{overtimeId}")
    public R<Map<String, Object>> getOvertimeDetail(@PathVariable Long overtimeId, // 加班单ID，等同流程ID
                                                     @RequestHeader("X-User-Id") Long requesterId) { // 用于可见性校验
        processService.assertCanView(overtimeId, requesterId);
        // 返回加班日期、时段、时长、事由等
        return R.ok(processService.getOvertimeDetail(overtimeId));
    }

    /** 修改加班单：仅发起人可改，且需流程未终结。 */
    @Operation(summary = "更新加班记录")
    @PutMapping("/overtime")
    public R<Void> updateOvertime(@RequestBody Map<String, Object> params, // overtimeId + 要改的加班字段
                                  @RequestHeader("X-User-Id") Long requesterId) { // 修改人，防止改到别人名下
        // 先按请求体里的 overtimeId 做编辑权限校验，再更新
        processService.assertCanEdit(requireId(params, "overtimeId"), requesterId);
        params.put("userId", requesterId);
        // 更新失败（记录不存在等）返回失败响应而不是抛异常
        return processService.updateOvertimeById(params) ? R.ok() : R.fail("更新失败");
    }

    // ==================== 转正 /regular ====================

    /** 提交转正申请：入职日期、转正说明等。 */
    @Operation(summary = "提交转正申请")
    @PostMapping("/regular")
    public R<Long> submitRegular(@RequestBody Map<String, Object> params, // 入职日期、转正说明等
                                 @RequestHeader("X-User-Id") Long requesterId) { // 转正申请人 = 当前登录人
        // 转正人 = 当前登录人，防止替他人提交
        params.put("userId", requesterId);
        // 返回新流程ID，前端拿它跳转详情或时间线
        return R.ok(processService.submitRegular(params));
    }

    /** 转正详情。 */
    @Operation(summary = "获取转正详情")
    @GetMapping("/regular/{regularId}")
    public R<Map<String, Object>> getRegularDetail(@PathVariable Long regularId, // 转正单ID，等同流程ID
                                                    @RequestHeader("X-User-Id") Long requesterId) { // 用于可见性校验
        // 可见性校验后才返回表单字段
        processService.assertCanView(regularId, requesterId);
        return R.ok(processService.getRegularDetail(regularId));
    }

    /** 修改转正单。 */
    @Operation(summary = "更新转正记录")
    @PutMapping("/regular")
    public R<Void> updateRegular(@RequestBody Map<String, Object> params, // regularId + 要改的转正字段
                                 @RequestHeader("X-User-Id") Long requesterId) { // 修改人，防止改到别人名下
        // 按请求体里的 regularId 校验是否本人且流程未终结
        processService.assertCanEdit(requireId(params, "regularId"), requesterId);
        // 记录最后修改人
        params.put("userId", requesterId);
        // 三元：更新成功返回成功响应，记录不存在等失败情况返回"更新失败"
        return processService.updateRegularById(params) ? R.ok() : R.fail("更新失败");
    }

    // ==================== 离职 /resign ====================

    /** 提交离职申请：离职原因、预计离职日期。 */
    @Operation(summary = "提交离职申请")
    @PostMapping("/resign")
    public R<Long> submitResign(@RequestBody Map<String, Object> params, // 离职原因、预计离职日期
                                @RequestHeader("X-User-Id") Long requesterId) { // 离职申请人 = 当前登录人
        // 离职申请人 = 当前登录人
        params.put("userId", requesterId);
        // 返回新流程ID
        return R.ok(processService.submitResign(params));
    }

    /** 离职详情。 */
    @Operation(summary = "获取离职详情")
    @GetMapping("/resign/{resignId}")
    public R<Map<String, Object>> getResignDetail(@PathVariable Long resignId, // 离职单ID，等同流程ID
                                                   @RequestHeader("X-User-Id") Long requesterId) { // 用于可见性校验
        // 先校验可见性（发起人/审批人才能看）
        processService.assertCanView(resignId, requesterId);
        // 返回离职原因、预计离职日期等表单字段
        return R.ok(processService.getResignDetail(resignId));
    }

    /** 修改离职单。 */
    @Operation(summary = "更新离职记录")
    @PutMapping("/resign")
    public R<Void> updateResign(@RequestBody Map<String, Object> params, // resignId + 要改的离职字段
                                @RequestHeader("X-User-Id") Long requesterId) { // 修改人，防止改到别人名下
        // 按 resignId 校验编辑权限
        processService.assertCanEdit(requireId(params, "resignId"), requesterId);
        // 记录最后修改人
        params.put("userId", requesterId);
        // 三元：成功返回 ok，失败返回"更新失败"
        return processService.updateResignById(params) ? R.ok() : R.fail("更新失败");
    }

    // ==================== 便签 /notepaper ====================

    /** 创建便签：creater 字段在库里是字符串，所以要 toString。 */
    @Operation(summary = "创建便签")
    @PostMapping("/notepaper")
    public R<Void> createNotepaper(@RequestBody Map<String, Object> params, // 便签标题、内容、颜色等
                                   @RequestHeader("X-User-Id") Long requesterId) { // 创建人 = 当前登录人（存成字符串）
        // 便签表的历史设计里 creater 是 varchar，所以这里把数字ID转成字符串再存
        params.put("creater", requesterId.toString());
        // 创建失败返回失败响应
        return processService.createNotepaper(params) ? R.ok() : R.fail("创建便签失败");
    }

    /** 我的便签列表：只查当前登录用户自己的，creater 参数仅为兼容老前端保留。 */
    @Operation(summary = "获取用户便签列表")
    @GetMapping("/notepaper/list")
    public R<List<Map<String, Object>>> getNotepapers(@RequestParam(required = false) String creater, // 老前端的创建人参数，已不再使用
                                                       @RequestHeader("X-User-Id") Long requesterId) { // 真正按当前登录人查
        // 无论前端传什么 creater，都只查登录人自己的，避免越权
        return R.ok(processService.getNotepapersByCreater(requesterId.toString()));
    }

    /** 修改便签：只能改自己的。 */
    @Operation(summary = "更新便签")
    @PutMapping("/notepaper")
    public R<Void> updateNotepaper(@RequestBody Map<String, Object> params, // notepaperId + 要改的内容
                                   @RequestHeader("X-User-Id") Long requesterId) { // 修改人，防止改到别人名下
        // 用 notepaperId 做编辑权限校验（是否本人记录）
        processService.assertCanEdit(requireId(params, "notepaperId"), requesterId);
        // 覆盖 creater，防止改到别人名下
        params.put("creater", requesterId.toString());
        return processService.updateNotepaper(params) ? R.ok() : R.fail("更新失败");
    }

    /** 删除便签：只能删自己的。 */
    @Operation(summary = "删除便签")
    // @DeleteMapping：删除用 DELETE，ID 走路径
    @DeleteMapping("/notepaper/{notepaperId}")
    public R<Void> deleteNotepaper(@PathVariable Long notepaperId, // 便签ID，来自路径
                                   @RequestHeader("X-User-Id") Long requesterId) { // 用于校验是不是自己的便签
        // 先校验这条便签是不是当前登录人的，再删
        processService.assertCanEdit(notepaperId, requesterId);
        return processService.deleteNotepaper(notepaperId) ? R.ok() : R.fail("删除失败");
    }

    /** 把零散的查询参数收敛成筛选条件对象，条件如何翻译由 Service 决定 */
    private ProcessQuery buildQuery(String processName, String processType,
                                    Integer processStatus, String startDate, String endDate) {
        // ProcessQuery 是查询条件载体，setter 逐个赋值比传 5 个参数清晰
        ProcessQuery query = new ProcessQuery();
        // 流程名称关键字（模糊匹配）
        query.setProcessName(processName);
        // 流程类型（holiday/bursement/...，Service 里会做编码归一）
        query.setProcessType(processType);
        // 流程状态（1待审批 2审批中 3已通过 4已驳回 5已完成）
        query.setProcessStatus(processStatus);
        // 申请日期区间（yyyy-MM-dd 字符串，Service 里解析成当天 00:00:00 与 23:59:59）
        query.setStartDate(startDate);
        query.setEndDate(endDate);
        return query;
    }

    /**
     * 从请求体里取必填的记录 ID。
     * 这些更新接口的 ID 和业务字段混在同一个 JSON 里，没法用 @PathVariable 取，
     * 所以手动从 Map 捞出并做非空/格式校验，异常交给全局处理器转成统一错误响应。
     */
    private Long requireId(Map<String, Object> params, String key) {
        // params.get(key)：比如取 "holidayId"；没传就是 null
        Object value = params.get(key);
        // 缺失就直接拒绝，避免后面拿到 null 去查库
        if (value == null) throw new BusinessException("缺少记录ID");
        try {
            // 前端可能把 ID 传成字符串，所以用 toString 再转 Long
            return Long.valueOf(value.toString());
        } catch (NumberFormatException exception) {
            // 不是合法数字（如 "abc"）时给出明确提示，而不是抛原始异常
            throw new BusinessException("记录ID格式不正确");
        }
    }
}
