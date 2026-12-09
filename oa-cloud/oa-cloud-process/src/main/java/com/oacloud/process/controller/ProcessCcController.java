package com.oacloud.process.controller;

import com.oacloud.common.result.R;
import com.oacloud.process.service.ProcessCcService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 流程抄送 Controller —— 抄送我的 / 已读标记 / 补抄送。
 *
 * <p>抄送和审批是两件事：抄送人只看不改，不占审批节点，也不影响流程流转。
 * 权限：登录即可查看自己的抄送；补抄送需为流程发起人或当前审批人（在 Service 里校验）。</p>
 */
@Tag(name = "流程抄送", description = "抄送我的列表、已读标记与补抄送")
@RestController
// 本类所有接口的路径前缀：/api/process/cc
@RequestMapping("/api/process/cc")
@RequiredArgsConstructor
public class ProcessCcController {

    /** 抄送服务：抄送记录的查询、已读标记与追加抄送人 */
    private final ProcessCcService ccService;

    /**
     * 抄送我的（分页列表）。
     *
     * @param isRead      是否已读：0 未读、1 已读，不传表示全部
     * @param statusKey   流程状态过滤（1待审批 2审批中 3已通过 4已驳回 5已完成），不传表示全部
     * @param processName 流程名称关键字，不传表示不过滤
     * @param current     第几页，来自 {@code ?current=1}
     * @param size        每页条数，来自 {@code ?size=10}
     */
    @Operation(summary = "抄送我的（分页）")
    // @GetMapping("/mine")：GET 请求，完整路径 /api/process/cc/mine
    @GetMapping("/mine")
    public R<Map<String, Object>> mine(
            // @Parameter(description=...)：只影响接口文档里的参数说明，不参与逻辑
            @Parameter(description = "是否已读 0未读 1已读，不传表示全部") @RequestParam(required = false) Integer isRead,
            @Parameter(description = "流程状态过滤") @RequestParam(required = false) Integer statusKey,
            @Parameter(description = "流程名称关键字") @RequestParam(required = false) String processName,
            // defaultValue = "1"：前端不传 current 时按第 1 页；同理 size 不传默认 10 条
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            // 当前登录人ID 由网关放进请求头，这里直接接成 Long，Service 用它限定"只能看我自己的抄送"
            @RequestHeader("X-User-Id") Long userId) {
        // userId 来自请求头，Service 内部只查"抄送给这个人的"记录，不会越权看到别人的抄送
        // 返回 {list:[抄送卡片...], total:总条数, current:当前页, size:每页条数, unread:未读数}，
        // 前端表格取 list，分页组件用 total/current/size，顶栏红点用 unread
        return R.ok(ccService.listMine(userId, isRead, statusKey, processName, current, size));
    }

    /** 抄送未读数量：给顶栏红点用，只返回一个数字，包在 {unread:n} 里。 */
    @Operation(summary = "抄送未读数量")
    @GetMapping("/unread")
    public R<Map<String, Object>> unread(@RequestHeader("X-User-Id") Long userId) {
        // Map.of(键, 值)：快速造一个不可变 Map，这里只有一个键 unread，
        // 值来自 ccService.countUnread(userId)，即该用户 is_read = 0 的抄送条数
        return R.ok(Map.of("unread", ccService.countUnread(userId)));
    }

    /**
     * 标记单条抄送已读。
     *
     * @param ccId 抄送记录ID，来自路径 {@code /api/process/cc/12/read} 里的 12（不是流程ID）
     */
    @Operation(summary = "标记单条抄送已读")
    // @PutMapping：用 PUT 表示"更新一条已存在的记录"；{ccId} 是路径变量占位符
    @PutMapping("/{ccId}/read")
    public R<Void> markRead(
            // @PathVariable 把路径里 {ccId} 那段取出来转成 Long 赋给 ccId
            @Parameter(description = "抄送记录ID") @PathVariable Long ccId,
            @RequestHeader("X-User-Id") Long userId) {
        // Service 内会校验这条抄送是不是发给 userId 的，不是则不更新（防止改别人的已读状态）
        ccService.markRead(ccId, userId);
        // R.ok() 不带参数：表示成功但没有 data，前端只看 code
        return R.ok();
    }

    /** 一键全部已读：把该用户所有未读抄送批量置为已读，返回本次更新条数 {updated:n}。 */
    @Operation(summary = "一键全部已读")
    @PutMapping("/read-all")
    public R<Map<String, Object>> markAllRead(@RequestHeader("X-User-Id") Long userId) {
        // 先把返回值接出来，才能在下面拼进返回体
        int n = ccService.markAllRead(userId);
        // Map.of("updated", n)：返回本次真正更新了多少条，前端可据此提示"已读 N 条"
        return R.ok(Map.of("updated", n));
    }

    /**
     * 补抄送：流程还在流转时追加抄送人（走完或撤销后不能再加）。
     *
     * <p>请求体：{@code {"userIds":[2,3],"nodeCode":"manager"}}。
     * userIds 是新增加的抄送人；nodeCode 可选，表示只抄送该节点之后的进展，不传表示全程抄送。</p>
     *
     * @param processId 流程ID，来自路径
     */
    @Operation(summary = "补抄送（流程在途时追加抄送人）")
    // @PostMapping：新增数据用 POST；路径变量 {processId} 指定"给哪个流程加抄送人"
    @PostMapping("/{processId}/users")
    public R<Map<String, Object>> addCc(
            @Parameter(description = "流程ID") @PathVariable Long processId,
            // @RequestBody：把请求里的 JSON 整体读成 Map（这里字段少且不固定，所以没用 DTO 类）
            @RequestBody Map<String, Object> body,
            @RequestHeader("X-User-Id") Long userId) {
        // body.get("userIds") 拿出来的是 Object，前端可能传 [2,3] 也可能传 ["2","3"]；
        // instanceof List<?> l 是"模式匹配"写法：既判断是不是 List，又在成立时把值赋给变量 l。
        // 不是数组就退化成空列表 List.of()，后面 added 会是 0，不会抛空指针
        @SuppressWarnings("unchecked")
        List<Long> userIds = body.get("userIds") instanceof List<?> l
                ? (List<Long>) l : List.of(); // 三元：是数组就强转使用，否则给空列表（后续 added=0）
        // nodeCode 没传就是 null（body.get 返回 null），交给 Service 按"全程抄送"处理；
        // 传了就统一转成字符串，避免前端传数字导致类型不一致
        String nodeCode = body.get("nodeCode") == null ? null : String.valueOf(body.get("nodeCode")); // 三元：没传 = null（全程抄送），传了统一转字符串
        // 第三个参数是操作人：Service 用它校验"只有发起人或当前审批人才能补抄送"
        int added = ccService.addCc(processId, userIds, nodeCode, userId);
        // added 是真正新增的条数（已在抄送名单里的会被跳过，所以可能小于 userIds 的长度）
        return R.ok(Map.of("added", added));
    }
}
