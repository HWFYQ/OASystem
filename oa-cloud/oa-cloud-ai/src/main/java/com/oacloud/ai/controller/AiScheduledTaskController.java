package com.oacloud.ai.controller;

import com.oacloud.ai.dto.AiScheduledTaskRequest;
import com.oacloud.ai.service.AiScheduledTaskService;
import com.oacloud.ai.service.AiScheduleFeatures;
import com.oacloud.ai.service.AiScheduleIntentService;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

/**
 * AI 定时任务管理：用户用一句自然语言描述要定时做的事（如"每周一早上 9 点把上周的待办发我邮箱"），
 * AI 把它解析成{时间规则 + 动作 + 收件人}，存成定时任务后由调度器按期执行。
 *
 * <p>本类只负责"接收 HTTP 请求 → 转交给 Service → 用 R 包一层返回"，不做业务判断，
 * 所有校验、落库、调度注册都在 {@link AiScheduledTaskService} 里。</p>
 *
 * <p>身份来源：{@code @RequestHeader("X-User-Id") Long userId} —— 前端不传用户ID，
 * 网关注入这个请求头，Controller 方法里直接接成 Long，Service 再用它做"只能操作自己的任务"的校验。</p>
 */
@RestController
@RequestMapping("/api/ai/scheduled-tasks")
@RequiredArgsConstructor
public class AiScheduledTaskController {
    /** 定时任务服务：任务的增删改查、启停、立即执行、执行记录，业务全在这一层 */
    private final AiScheduledTaskService service;
    /** 附加能力：给前端下拉框用的「可选发件邮箱账号」和「收件人联想」 */
    private final AiScheduleFeatures features;
    /** 意图识别：调大模型把一句话解析成结构化的任务草稿（时间规则、动作类型、收件人） */
    private final AiScheduleIntentService scheduleIntent;

    /**
     * 一句话解析成任务配置，只解析不落库（用户还要在弹窗里确认/改完再点保存，才走下面的创建接口）。
     *
     * <p>请求体：{@code {"content":"每周一9点把待办发我邮箱"}}。返回：解析出的时间规则、动作、收件人等草稿字段，
     * 前端用它预填表单。</p>
     */
    @PostMapping("/parse")
    public R<Map<String, Object>> parse(@RequestHeader("X-User-Id") Long userId,
                                        @RequestBody Map<String, Object> request) {
        // request 是前端 POST 上来的 JSON 整体（这里用 Map 接收，因为只有一个 content 字段）；
        // null 当成空串，isBlank() 连"只有空格"也算空，直接拒绝——否则会把空提示词发给大模型白烧一次调用
        String content = request.get("content") == null ? "" : request.get("content").toString();
        // BusinessException 是本项目自定义的业务异常：全局异常处理器会把它转成 {code:500/400, message:"请描述..."} 的正常 JSON 返回，
        // 不会变成 500 堆栈，前端弹提示就是这句话
        if (content.isBlank()) throw new BusinessException("请描述你要定时执行的任务");
        // parseExplicit(userId, content)：调大模型做「显式解析」——要求模型严格按 JSON 模板输出
        // {触发时间(Cron/周期)、动作(发邮件/查数据/生成汇报)、收件人、任务名}；
        // 第一个参数 userId 用于读该用户可用的模型配置和身份信息，第二个参数是那句自然语言。
        // R.ok(x) 只是把 x 包成统一成功响应 {code:200, data:x, message:"success"}，业务结果本身在 data 里
        return R.ok(scheduleIntent.parseExplicit(userId, content));
    }

    /**
     * 可选发件邮箱账号（弹窗里"用哪个邮箱发"的下拉框）。
     * 不需要任何请求参数，返回当前用户有权使用的账号列表，每项含账号ID、邮箱地址、是否默认。
     */
    @GetMapping("/mail-accounts")
    public R<List<Map<String, Object>>> mailAccounts(@RequestHeader("X-User-Id") Long userId) {
        // accounts(userId)：去邮箱账号表查该用户可用的发件账号（含个人绑定账号+可共用的公共账号），
        // 只返回脱敏信息（邮箱地址、显示名），不含密码/授权码
        return R.ok(features.accounts(userId));
    }

    /**
     * 收件人联想（在收件人输入框里打字时弹候选）。
     *
     * @param prefix 已输入的前缀，来自查询参数 {@code ?prefix=张}；不传时为空串，等于按空条件查前若干人
     */
    @GetMapping("/mail-recipients")
    public R<List<Map<String, Object>>> mailRecipients(@RequestHeader("X-User-Id") Long userId,
                                                      @RequestParam(defaultValue = "") String prefix) {
        // recipients(userId, prefix)：按姓名/拼音/邮箱前缀模糊匹配通讯录，返回候选收件人（含用户ID、姓名、邮箱）；
        // 传 userId 是为了排除/标记自己，并限制只能看到自己有权限看到的组织范围
        return R.ok(features.recipients(userId, prefix));
    }

    /**
     * 我的定时任务列表（分页 + 搜索 + 状态筛选）。
     *
     * @param current 第几页，来自 {@code ?current=1}，默认第 1 页
     * @param size    每页条数，来自 {@code ?size=10}，默认 10 条
     * @param search  关键字，匹配任务名称/内容，不传则为 null（Service 里判断为"不加这个条件"）
     * @param filter  状态筛选：ENABLED 启用 / DISABLED 停用，不传则全部
     */
    @GetMapping
    public R<Map<String, Object>> list(@RequestHeader("X-User-Id") Long userId,
                                       @RequestParam(defaultValue = "1") int current,
                                       @RequestParam(defaultValue = "10") int size,
                                       @RequestParam(required = false) String search,
                                       @RequestParam(required = false) String filter) {
        // service.list 内部只查 owner = userId 的任务，并把总条数、当前页数据、是否还有下一页一起拼成 Map 返回；
        // 这里用 Map 而不是实体类，是因为前端列表要额外带上"下次执行时间""上次执行结果"等联表算出来的字段
        return R.ok(service.list(userId, current, size, search, filter));
    }

    /**
     * 任务详情（编辑弹窗回显）。
     *
     * @param taskId 任务编号，来自路径 {@code /api/ai/scheduled-tasks/12} 里的 12；传 -1 表示"新建"，
     *               前端借同一个弹窗做新增，Service 会返回一份带默认值的空模板
     */
    @GetMapping("/{taskId}")
    public R<Map<String, Object>> detail(@RequestHeader("X-User-Id") Long userId, @PathVariable Long taskId) {
        // Service 内会先校验该任务是否属于 userId，不是本人任务直接抛 BusinessException("任务不存在或无权访问")
        return R.ok(service.detail(userId, taskId));
    }

    /**
     * 新建定时任务。请求体是 {@link AiScheduledTaskRequest}。
     *
     * <p>{@code @Valid}：让 Jakarta Validation 先按 DTO 上的注解（如 @NotBlank、@Size）校验一遍，
     * 不合法直接返回 400 和字段错误提示，进不到方法体。</p>
     */
    @PostMapping
    public R<Map<String, Object>> create(@RequestHeader("X-User-Id") Long userId,
                                         @Valid @RequestBody AiScheduledTaskRequest request) {
        // 新增和修改共用 service.save：第二个参数 taskId 传 null 就表示"新建"（内部走 insert + 注册调度）
        return R.ok(service.save(userId, null, request));
    }

    /**
     * 修改定时任务。taskId 从路径取，其余字段从请求体取。
     * 内部若"启用状态"或"触发时间"变了，会先取消旧调度再按新配置重新注册。
     */
    @PutMapping("/{taskId}")
    public R<Map<String, Object>> update(@RequestHeader("X-User-Id") Long userId,
                                         @PathVariable Long taskId,
                                         @Valid @RequestBody AiScheduledTaskRequest request) {
        // 与 create 是同一个 save：这次传了 taskId，内部就走"更新"分支（update + 重排调度）
        return R.ok(service.save(userId, taskId, request));
    }

    /**
     * 启用/停用任务（开关）。
     * 请求体：{@code {"enabled":true}}。停用会把调度器里的触发器摘掉，启用则重新注册并按规则计算下次执行时间。
     */
    @PatchMapping("/{taskId}/enabled")
    public R<Map<String, Object>> enabled(@RequestHeader("X-User-Id") Long userId,
                                          @PathVariable Long taskId,
                                          @RequestBody Map<String, Boolean> request) {
        // 请求体用 Map<String,Boolean> 接收，是因为只有一个布尔开关；get("enabled") 没传时为 null，Service 里按 false 处理
        return R.ok(service.setEnabled(userId, taskId, request.get("enabled")));
    }

    /**
     * 删除任务及其执行记录。
     *
     * @return {@code R<Void>}：没有 data 可返回，只表示成功与否（code=200 即删除成功）
     */
    @DeleteMapping("/{taskId}")
    public R<Void> delete(@RequestHeader("X-User-Id") Long userId, @PathVariable Long taskId) {
        // Service 内先摘掉调度器里的触发器（否则删了还会继续触发），再删任务表和执行记录表
        service.delete(userId, taskId);
        // R.ok() 不带参数 = 成功但没有数据，前端只判断 code
        return R.ok();
    }

    /**
     * 立即执行一次，不等定时器到点（用户点"跑一次试试"）。
     * 会真实执行任务动作（如真的发出邮件），并写一条执行记录，返回这条记录的结果与耗时。
     */
    @PostMapping("/{taskId}/run")
    public R<Map<String, Object>> run(@RequestHeader("X-User-Id") Long userId, @PathVariable Long taskId) {
        // runNow 是同步执行：跑完才返回，所以前端要按"可能耗时几秒"做 loading；
        // 执行成功/失败都会落 rdm 执行记录表，返回里有 status、耗时、错误信息
        return R.ok(service.runNow(userId, taskId));
    }

    /**
     * 某任务的执行记录分页（详情页下方"执行历史"）。
     *
     * @param page 第几页，来自 {@code ?page=1}；每页条数固定由 Service 决定（20 条），所以这里没有 size 参数
     */
    @GetMapping("/{taskId}/runs")
    public R<Map<String, Object>> runs(@RequestHeader("X-User-Id") Long userId,
                                       @PathVariable Long taskId,
                                       @RequestParam(defaultValue = "1") int page) {
        // 返回 {items:[{执行时间, 状态(成功/失败), 耗时, 输出摘要, 错误信息}], total, page}
        return R.ok(service.runs(userId, taskId, page));
    }
}
