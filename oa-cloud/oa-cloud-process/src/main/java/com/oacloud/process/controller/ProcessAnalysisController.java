package com.oacloud.process.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.process.service.ProcessAnalysisService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 流程审批数据分析：瓶颈定位、趋势统计。
 *
 * <p>两个接口都只读历史审批数据做统计，不会改动任何流程；统计口径由 Service 决定，
 * 前端只负责画图。权限统一用 {@code process:analysis:bottleneck} 控制。</p>
 */
// @Tag 是 Swagger 文档的分组标题，接口文档页里这一组接口会显示成「流程审批数据分析」
@Tag(name = "流程审批数据分析", description = "流程瓶颈分析、审批时效趋势")
// @RestController = @Controller + @ResponseBody：方法返回值会被自动转成 JSON 写回响应体
@RestController
// @RequestMapping 给本类所有接口加统一路径前缀，最终地址 = /process（application.yml 里的 context-path）+ /api/process/analysis
@RequestMapping("/api/process/analysis")
// @RequiredArgsConstructor（Lombok）：为下面所有 final 字段生成一个构造器，Spring 用构造器完成依赖注入，不用写 @Autowired
@RequiredArgsConstructor
public class ProcessAnalysisController {

    /** 分析服务：把审批记录按节点/类型聚合成耗时统计 */
    private final ProcessAnalysisService analysisService;
    /** 权限校验：两个接口都要求 process:analysis:bottleneck（通常给管理层） */
    private final PermissionGuard permissionGuard;

    /**
     * 流程瓶颈分析：哪个节点平均停留最久、哪类流程最慢，并给出优化建议。
     * 权限 process:analysis:bottleneck；无参数；只读。
     */
    @Operation(summary = "流程瓶颈分析：各节点平均停留时长、流程类型耗时、优化建议")
    // @GetMapping("/bottleneck")：只接受 GET 请求，实际路径 /api/process/analysis/bottleneck
    @GetMapping("/bottleneck")
    public R<Map<String, Object>> bottleneck(@RequestHeader("X-User-Id") Long requesterId) {
        // @RequestHeader("X-User-Id")：从请求头里取当前登录人ID（前端不传，由网关注入），
        // 方法参数叫 requesterId，表示"发请求的人"。R&lt;Map&gt; 是统一返回体，data 里放 Map
        // require(用户ID, 权限编码)：去角色权限关系表里查这个人有没有该权限，没有就抛业务异常，请求到此为止
        permissionGuard.require(requesterId, "process:analysis:bottleneck");
        // R.ok(x)：把 x 包成统一成功响应 {code:200, message:"success", data:x}。
        // bottleneckAnalysis() 返回 {summary, byType, byStage, slowProcesses, suggestions, updateTime}
        return R.ok(analysisService.bottleneckAnalysis());
    }

    /**
     * 审批时长趋势：按流程类型和日期段统计每天的审批耗时，供前端画折线。
     *
     * @param processType 流程类型编码（如 holiday/bursement），不传表示全部类型
     * @param startDate   起始日期 yyyy-MM-dd，不传由 Service 给默认区间
     * @param endDate     结束日期 yyyy-MM-dd，不传表示到今天
     */
    @Operation(summary = "流程审批时长趋势（按类型 + 日期）")
    @GetMapping("/trend")
    public R<Map<String, Object>> trend(@RequestHeader("X-User-Id") Long requesterId,
                                        // @RequestParam：从 URL 查询参数取，如 ?processType=holiday；
                                        // required = false 表示可以不传，没传时值为 null（Service 里按"不过滤"处理）
                                        @RequestParam(required = false) String processType,
                                        @RequestParam(required = false) String startDate,
                                        @RequestParam(required = false) String endDate) {
        // 趋势数据和瓶颈分析同属管理报表，共用同一个权限点
        permissionGuard.require(requesterId, "process:analysis:bottleneck");
        // 三个参数按"类型、开始日期、结束日期"的顺序传给 Service，任一为 null 都由 Service 兜底
        return R.ok(analysisService.trend(processType, startDate, endDate));
    }
}
