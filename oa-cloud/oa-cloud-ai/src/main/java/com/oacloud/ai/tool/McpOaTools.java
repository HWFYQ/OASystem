package com.oacloud.ai.tool;

import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.config.OaAiProperties;
import com.oacloud.common.security.PermissionGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * MCP Server 工具：把 OA 的<b>只读</b>能力以 MCP 协议暴露给外部客户端
 * （Claude Desktop、Cursor、自研 Agent 等）。
 *
 * <p>三点约束：</p>
 * <ol>
 *   <li><b>只暴露读能力</b>：提交流程、审批这类写操作一律不开放。
 *       MCP 没有登录态，让外部客户端能改业务数据风险太大。</li>
 *   <li><b>固定身份</b>：MCP 请求没有用户上下文，统一用配置的
 *       {@code oa.ai.mcp.user-id} 执行，数据范围受该账号自身权限约束。</li>
 *   <li><b>默认关闭</b>：{@code oa.ai.mcp.enabled=false}，
 *       不配置就不会注册任何 MCP 端点，对现有功能零影响。</li>
 * </ol>
 */
// @ConditionalOnProperty：Spring 条件装配注解——只有配置 oa.ai.mcp.enabled=true 时才注册这个 Bean，默认不注册
@Slf4j
@Service
@ConditionalOnProperty(prefix = "oa.ai.mcp", name = "enabled", havingValue = "true")
public class McpOaTools {

    /** 业务服务内部客户端：只读查询都通过它调各服务内部接口 */
    private final OaInternalClient client;
    /** 权限守卫：下游服务按固定 MCP 身份的权限裁剪数据 */
    private final PermissionGuard permissionGuard;
    /** AI 配置：取 oa.ai.mcp.user-id 作为工具调用身份 */
    private final OaAiProperties properties;

    /** 构造器注入客户端、权限守卫与配置；启动时打一行日志，说明 MCP 已按配置身份就绪。 */
    public McpOaTools(OaInternalClient client, PermissionGuard permissionGuard,
                      OaAiProperties properties) {
        this.client = client;
        this.permissionGuard = permissionGuard;
        this.properties = properties;
        log.info("MCP Server 已启用，工具调用身份 userId={}", properties.getMcp().getUserId());
    }

    /** 每次调用按配置身份新建工具实例（与对话链路一致，用户身份不来自参数） */
    private OaTools tools() {
        return new OaTools(client, permissionGuard, properties, properties.getMcp().getUserId());
    }

    /** 暴露待办审批列表查询，返回流程编号、名称、类型、申请人与提交时间。 */
    @Tool(description = "查询 OA 系统中待我审批的流程列表，返回流程编号、名称、类型、申请人与提交时间。")
    public String queryMyTodoProcesses() {
        return tools().queryMyTodoProcesses();
    }

    /** 暴露本人指定年月的考勤打卡查询，含迟到、早退与缺卡情况。 */
    @Tool(description = "查询 OA 系统中指定年月的考勤打卡记录，包含迟到、早退与缺卡情况。")
    public String queryMyAttendance(
            @ToolParam(description = "年份，四位数字，例如 2026") Integer year,
            @ToolParam(description = "月份，1 到 12") Integer month) {
        return tools().queryMyAttendance(year, month);
    }

    /** 暴露公司公告列表查询，返回标题、发布时间与摘要。 */
    @Tool(description = "查询 OA 系统中的公司公告通知列表，返回标题、发布时间与摘要。")
    public String queryNotices() {
        return tools().queryNotices();
    }

    /** 暴露「我接收的任务」查询，返回任务名称、发布人、截止时间与状态。 */
    @Tool(description = "查询 OA 系统中分配给我的任务列表，返回任务名称、发布人、截止时间与状态。")
    public String queryMyTasks() {
        return tools().queryMyTasks();
    }

    /** 暴露单个流程的完整详情查询，含申请表单内容、审批记录与当前状态。 */
    @Tool(description = "查询 OA 系统中单个流程的完整详情，包含申请表单内容、审批记录与当前状态。")
    public String getProcessDetail(
            @ToolParam(description = "流程编号 processId，必须是真实存在的编号") Long processId) {
        return tools().getProcessDetail(processId);
    }

    /* ─────────── 研发经营数据（rdm）只读能力：供开发者用 Claude/Cursor 直查项目成本 ─────────── */

    /** 经营数据工具实例：同样使用配置的 MCP 身份，下游 rdm 服务按该账号的数据权限裁剪 */
    private RdmTools rdm() {
        return new RdmTools(client, properties, properties.getMcp().getUserId());
    }

    /** 暴露研发项目台账查询，只读，返回项目编号、名称、状态与合同金额。 */
    @Tool(description = "查询研发项目台账：项目编号、名称、状态、合同金额。")
    public String queryMyProjects() {
        return rdm().queryMyProjects();
    }

    /** 暴露单项目详情查询，返回合同额、已确认成本、毛利概要与回款情况。 */
    @Tool(description = "查询单个研发项目详情：合同额、已确认成本、毛利概要、回款情况。")
    public String queryProjectDetail(
            @ToolParam(description = "项目ID，必须是真实存在的编号，不确定时先调用 queryMyProjects 获取") Long projectId) {
        return rdm().queryProjectDetail(projectId);
    }

    /** 暴露经营驾驶舱总览查询，含合同毛利、回款、逾期应收、提成负债与环比数据。 */
    @Tool(description = "查询经营驾驶舱总览：合同毛利、回款、逾期应收、提成负债、健康分，以及本月与上月的成本/回款/新增应收环比。")
    public String queryCockpitOverview() {
        return rdm().queryCockpitOverview();
    }

    /** 暴露项目毛利贡献列表查询（驾驶舱口径），返回项目、合同毛利、成本与健康度。 */
    @Tool(description = "查询各项目的毛利贡献列表（驾驶舱口径）：项目、合同毛利、成本、健康度。")
    public String queryProjectProfits() {
        return rdm().queryProjectProfits();
    }

    /** 暴露本人经营预警查询，只读，含待处理预警汇总与明细（alertId、标题、金额）。 */
    @Tool(description = "查询经营预警：我的待处理预警汇总与明细（含 alertId、标题、金额）。只读，不能处理预警。")
    public String queryMyAlerts() {
        return rdm().queryMyAlerts();
    }

    /** 暴露本人提成池查询，涉及的项目按负责人/参与人范围裁剪，返回计提明细与状态。 */
    @Tool(description = "查询我作为项目负责人/参与人的提成池：计提明细与状态。")
    public String queryMyCommission() {
        return rdm().queryMyCommission();
    }
}
