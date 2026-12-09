package com.oacloud.ai.client;

import com.oacloud.ai.config.OaServiceProperties;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.ResultCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 工具箱回调业务服务的内部客户端。
 *
 * <p>所有调用都带上 {@code X-User-Id}，业务服务按正常请求鉴权——
 * AI 只是代替用户操作，不会因此获得额外权限。
 */
@Component
@Slf4j
public class OaInternalClient {

    /** 各业务服务的内部地址（oa.service.*），集群部署时换成网关地址即可 */
    private final OaServiceProperties properties;
    /** 复用的 HTTP 客户端：超时与基础请求头在这里统一配置（RestClient 是 Spring 6 的同步 HTTP 封装，get()/post()/put() 对应请求方法） */
    private final RestClient restClient;

    /** 创建内部调用客户端：连接超时 5 秒、读取超时 20 秒，防止业务服务无响应时拖住 AI 对话。 */
    public OaInternalClient(OaServiceProperties properties) {
        this.properties = properties;
        // SimpleClientHttpRequestFactory 是 JDK 原生连接的请求工厂，这里只用来设置两个超时
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        // 5 秒只等 TCP 建连；20 秒等业务服务返回，超时会抛异常，由工具转成提示回传给模型
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /** 查询待我审批的流程（分页结果取 records） */
    public List<Map<String, Object>> myTodoProcesses(Long userId, int size) {
        // {userId}/{size} 是 URI 模板占位符，按后面两个参数依次替换；X-User-Id 让流程服务按本人权限过滤
        Map<?, ?> body = restClient.get()
                .uri(properties.getProcessUrl() + "/api/process/myTodo?userId={userId}&current=1&size={size}",
                        userId, size)                                    // 两个模板变量依次是 userId 与 size
                .header("X-User-Id", String.valueOf(userId))              // 把当前用户身份带给流程服务做鉴权
                .retrieve()                                              // retrieve() 在这里才真正发出请求
                .body(Map.class);                                        // 响应体按 Map<String,Object> 反序列化
        // 调用流程服务 GET /api/process/myTodo 的待办列表；失败时 unwrap 抛中文异常由工具回传模型
        Object data = unwrap(body, "查询待办失败");
        // 分页接口返回 data={records:[...],total:n}，这里取 records；也兼容直接返回数组的情况
        if (data instanceof Map<?, ?> page && page.get("records") instanceof List<?> records) {
            return castList(records);
        }
        if (data instanceof List<?> list) return castList(list);
        return List.of();
    }

    /** 查询当前登录用户发起的流程（我申请的） */
    public List<Map<String, Object>> myStartedProcesses(Long userId, int size) {
        // 调用流程服务 GET /api/process/myStarted：{userId} 限定本人，current=1 固定第一页，{size} 是每页条数
        // X-User-Id 交给流程服务按登录人权限过滤，AI 不会因此拿到额外权限
        // 失败时 unwrap 抛带中文提示的 BusinessException，由工具捕获后作为失败原因回传模型
        // 分页返回 data={records:[...],total:n} 时只取 records；兼容直接返回数组，取不到则空列表
        Map<?, ?> body = restClient.get()
                .uri(properties.getProcessUrl() + "/api/process/myStarted?userId={userId}&current=1&size={size}",
                        userId, size)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "查询我发起的流程失败");
        if (data instanceof Map<?, ?> page && page.get("records") instanceof List<?> records) {
            return castList(records);
        }
        if (data instanceof List<?> list) return castList(list);
        return List.of();
    }

    /** 桌宠问答上下文：流程统计（发起数/待办数/已办数） */
    public Map<String, Object> processStatistics(Long userId) {
        // 调用流程服务 GET /api/process/statistics?userId=，取发起数/待办数/已办数，只读
        // 返回对象直接给桌宠摘要；类型不符时返回空 Map，调用方按“暂无数据”展示
        Map<?, ?> body = restClient.get()
                .uri(properties.getProcessUrl() + "/api/process/statistics?userId={userId}", userId)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "查询流程统计失败");
        return data instanceof Map<?, ?> m ? castMap(m) : Map.of();
    }

    /** 查询指定年月的考勤记录 */
    public List<Map<String, Object>> monthAttendance(Long userId, int year, int month) {
        // 调用考勤服务 GET /api/attend/month：{year}/{month} 指定自然月，{userId} 限定本人
        // X-User-Id 让考勤服务按本人权限过滤，避免看到他人打卡记录
        // 返回可能是数组也可能是分页 records，两种都兼容；失败由 unwrap 抛中文异常
        Map<?, ?> body = restClient.get()
                // 三个占位符依次绑定 userId、year、month，按名绑定不怕顺序改动
                .uri(properties.getAttendanceUrl() + "/api/attend/month?userId={userId}&year={year}&month={month}",
                        userId, year, month)
                // 带上下发人身份，考勤服务据此只返回本人的记录
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        // 统一拆包：取出 data 字段，code 非成功时抛中文异常
        Object data = unwrap(body, "查询考勤失败");
        // 情况一：直接返回数组，逐项转成 Map 列表
        if (data instanceof List<?> list) return castList(list);
        // 情况二：分页结构 {records:[...]}，取 records 再转
        if (data instanceof Map<?, ?> page && page.get("records") instanceof List<?> records) {
            return castList(records);
        }
        // 其它结构（null/空对象）按"没有考勤记录"处理
        return List.of();
    }

    /** 查询可见公告 */
    public List<Map<String, Object>> noticeList(Long userId, int size) {
        // 调用通知服务 GET /api/notice/list?userId=，取当前用户可见的公告，只读
        // toRows 把数组或分页 records 统一成列表并按 size 截断，避免提示词过长
        Map<?, ?> body = restClient.get()
                .uri(properties.getNoticeUrl() + "/api/notice/list?userId={userId}", userId)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "查询公告失败");
        return toRows(data, size);
    }

    /** 查询我收到的任务 */
    public List<Map<String, Object>> myReceivedTasks(Long userId, int size) {
        // 调用任务服务 GET /api/task/myReceived?userId=，取分配给我、我是接收人的任务
        // 结果按 size 截断后交给模型；data 是数组或 records 都能被 toRows 处理
        Map<?, ?> body = restClient.get()
                .uri(properties.getTaskUrl() + "/api/task/myReceived?userId={userId}", userId)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "查询任务失败");
        return toRows(data, size);
    }

    /** 以用户身份创建协作任务，供会议纪要行动项拆解使用 */
    public void createTask(Long userId, String title, String description, String endTime, List<Long> receiverIds) {
        // 键名对应任务服务 /api/task/create 的入参：标题、描述、截止时间、接收人用户编号
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("taskTitle", title);
        // 描述为空时传空串、接收人为空时传空列表，避免任务服务做非空判断时报错
        params.put("taskDescribe", description == null ? "" : description);
        params.put("taskEndTime", endTime);
        params.put("receiverIds", receiverIds == null ? List.of() : receiverIds);
        // 调用任务服务 POST /api/task/create 建协作任务；X-User-Id 决定创建人，写库
        // 失败时 unwrap 抛中文异常，工具把原因回传模型，不会静默丢任务
        Map<?, ?> body = restClient.post()
                .uri(properties.getTaskUrl() + "/api/task/create")
                .header("X-User-Id", String.valueOf(userId))
                .body(params)
                .retrieve()
                .body(Map.class);
        unwrap(body, "创建任务失败");
    }

    /** 查询单个流程详情（含表单与审批记录） */
    public Map<String, Object> getProcessDetail(Long userId, Long processId) {
        // 调用流程服务 GET /api/process/{processId}?userId=：{processId} 是流程主键，userId 交给服务端鉴权
        // 详情应含表单字段与审批轨迹；返回不是对象时给空 Map，由工具提示未找到
        Map<?, ?> body = restClient.get()
                .uri(properties.getProcessUrl() + "/api/process/{processId}?userId={userId}", processId, userId)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "查询流程详情失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 以用户身份提交一条流程（processType 由调用方指定：holiday / bursement 等） */
    public Map<String, Object> createProcess(Long userId, String processType, Map<String, Object> form) {
        // 表单字段原样透传，只在末尾补 processType，由它决定走请假、报销等哪张流程模板
        Map<String, Object> params = new LinkedHashMap<>(form);
        params.put("processType", processType);
        // 调用流程服务 POST /api/process 建单；X-User-Id 决定申请人，processType 决定走的模板
        Map<?, ?> body = restClient.post()
                .uri(properties.getProcessUrl() + "/api/process")
                .header("X-User-Id", String.valueOf(userId))
                .body(params)
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "提交流程失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 审批指定流程：pass 为通过、false 为驳回，opinion 是审批意见。 */
    public void reviewProcess(Long userId, Long processId, boolean pass, String opinion) {
        // reviewedResult 是流程服务约定的审批结论字段；本客户端只传 pass/reject，服务端把 reject 系列归一为驳回
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("reviewedResult", pass ? "pass" : "reject");
        params.put("content", opinion == null ? "" : opinion);
        // 调用流程服务 POST /api/process/{processId}/review 审批；X-User-Id 让服务端校验当前用户是否有该节点审批权
        Map<?, ?> body = restClient.post()
                .uri(properties.getProcessUrl() + "/api/process/{processId}/review", processId)
                .header("X-User-Id", String.valueOf(userId))
                .body(params)
                .retrieve()
                .body(Map.class);
        unwrap(body, "审批失败");
    }

    /**
     * 流程瓶颈统计：直接复用流程模块已经算好的口径（各节点停留、类型耗时、驳回率、建议），
     * AI 侧只做解读不做重算，避免两处统计口径漂移。
     */
    public Map<String, Object> processBottleneck(Long userId) {
        // 调用流程服务 GET /api/process/analysis/bottleneck，统计口径由流程模块维护，AI 只解读不重算
        // 返回对象含节点停留/类型耗时/驳回率；类型不符时返回空 Map，避免下游取值报错
        Map<?, ?> body = restClient.get()
                .uri(properties.getProcessUrl() + "/api/process/analysis/bottleneck")
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "查询流程瓶颈失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 定时邮件可选的发件账号列表（账号编号、发件邮箱、显示名）。 */
    public List<Map<String, Object>> scheduledMailAccounts(Long userId) {        Object data = unwrap(restClient.get().uri(properties.getMailUrl() + "/api/mail/scheduled/accounts")
                .header("X-User-Id", userId.toString()).retrieve().body(Map.class), "读取发件账号失败");
        // 邮件服务返回数组，直接转列表；读取失败时 unwrap 抛中文异常，由调用方提示用户
        return data instanceof List<?> list ? castList(list) : List.of();
    }

    /** 按邮箱前缀搜索定时邮件的收件人邮箱（返回地址与姓名），供 AI 补全收件人。 */
    public List<Map<String, Object>> scheduledMailRecipients(Long userId, String prefix) {
        // {prefix} 是 URI 占位符，用户输入的前缀会传给邮件服务做模糊匹配
        Object data = unwrap(restClient.get()
                .uri(properties.getMailUrl() + "/api/mail/scheduled/recipients?prefix={prefix}", prefix)
                .header("X-User-Id", userId.toString()).retrieve().body(Map.class), "搜索收件邮箱失败");
        // 返回 [{email,name}] 列表；搜不到就是空列表，AI 可继续按姓名追问用户
        return data instanceof List<?> list ? castList(list) : List.of();
    }

    /** 执行定时邮件动作：operation 传 validate（校验参数）或 deliver（真正发送）。 */
    public Map<String, Object> scheduledMail(Long userId, String operation, Map<String, Object> request) {
        // operation 直接拼进 URL 路径段，调用方只传固定的 validate/deliver
        Object data = unwrap(restClient.post().uri(properties.getMailUrl() + "/api/mail/scheduled/" + operation)
                .header("X-User-Id", userId.toString()).body(request).retrieve().body(Map.class), "邮件操作失败");
        // 返回体含校验结果或发送回执；失败时 unwrap 抛异常，定时任务据此记录失败原因
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 查询定时邮件的投递状态：key 是发送时使用的幂等键，用来回查结果。 */
    public Map<String, Object> scheduledMailStatus(Long userId, String key) {
        // {key} 是 URI 占位符，避免幂等键里的特殊字符直接拼进 URL
        Object data = unwrap(restClient.get().uri(properties.getMailUrl() + "/api/mail/scheduled/status/{key}", key)
                .header("X-User-Id", userId.toString()).retrieve().body(Map.class), "查询邮件状态失败");
        // 查询的是异步投递结果，key 不变可重复查；返回对象含投递状态与失败原因
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    // ==================== 研发经营服务（oa-cloud-rdm） ====================

    /** rdm 的 GET 通用包装：剥包装、失败抛业务异常给工具回传模型 */
    private Object rdmGet(Long userId, String path, String fallbackMessage) {
        // 通用 GET：path 已含查询串，统一拼研发服务域名；X-User-Id 由研发服务按本人权限过滤数据
        // 失败时 unwrap 抛中文 BusinessException，工具捕获后把原因回传模型；成功则原样返回 data
        Map<?, ?> body = restClient.get()
                .uri(properties.getRdmUrl() + path)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        return unwrap(body, fallbackMessage);
    }

    /** 项目台账（后端按登录人权限过滤可见范围） */
    public List<Map<String, Object>> rdmProjects(Long userId, int size) {
        // GET /api/rdm/project?view=all 取项目台账；view=all 表示全部可见项目，toRows 按 size 截断
        return toRows(rdmGet(userId, "/api/rdm/project?view=all", "查询项目台账失败"), size);
    }

    /** 单项目详情（含成本毛利概要） */
    public Map<String, Object> rdmProjectDetail(Long userId, Long projectId) {
        // GET /api/rdm/project/{projectId} 取单项目详情（含成本毛利概要）；projectId 是项目主键
        Object data = rdmGet(userId, "/api/rdm/project/" + projectId, "查询项目详情失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 经营驾驶舱总览（六指标 + 健康分） */
    public Map<String, Object> rdmCockpitOverview(Long userId) {
        // GET /api/rdm/cockpit/overview 取驾驶舱总览（六指标 + 健康分），AI 只解读
        Object data = rdmGet(userId, "/api/rdm/cockpit/overview", "查询经营驾驶舱失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 驾驶舱近 N 月趋势（成本/回款/新增应收月度序列，用于环比计算） */
    public Map<String, Object> rdmCockpitTrend(Long userId, int months) {
        // GET /api/rdm/cockpit/trend?months= 取近 N 月成本/回款/新增应收序列，供环比计算
        Object data = rdmGet(userId, "/api/rdm/cockpit/trend?months=" + months, "查询经营趋势失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 驾驶舱项目级毛利列表 */
    public List<Map<String, Object>> rdmCockpitProjects(Long userId, int size) {
        // GET /api/rdm/cockpit/projects 取项目级毛利列表，toRows 按 size 截断后交给模型
        return toRows(rdmGet(userId, "/api/rdm/cockpit/projects", "查询项目毛利列表失败"), size);
    }

    /** 经营预警汇总（我的待处理/今日全公司） */
    public Map<String, Object> rdmAlertSummary(Long userId) {
        // GET /api/rdm/alert/summary 取我的待处理与今日全公司预警数量，只读
        Object data = rdmGet(userId, "/api/rdm/alert/summary", "查询经营预警汇总失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 我的预警明细（可按状态过滤，含 alertId，供处理预警时引用真实编号） */
    public List<Map<String, Object>> rdmMyAlerts(Long userId, String status, int size) {
        // status 为空时查全部；有值时按 ?status= 追加过滤，避免拼出空参数
        String path = "/api/rdm/alert/my" + (status == null || status.isBlank() ? "" : "?status=" + status);
        // GET /api/rdm/alert/my 取预警明细；返回含 alertId，处理预警时要把它回传给后端
        return toRows(rdmGet(userId, path, "查询我的预警明细失败"), size);
    }

    /** 我的提成池 */
    public List<Map<String, Object>> rdmMyCommission(Long userId, int size) {
        // GET /api/rdm/commission/my 取我的提成池明细，按 size 截断后交给模型汇总
        return toRows(rdmGet(userId, "/api/rdm/commission/my", "查询我的提成失败"), size);
    }

    /** 处理经营预警（写操作）：HANDLED 已解决 / IGNORED 忽略 */
    public void rdmAlertHandle(Long userId, Long alertId, String status, String remark) {
        // rdm 后端 handle 端点用 @RequestParam 接收，必须走 URL 查询参数而不是 JSON body
        Map<?, ?> body = restClient.post()
                .uri(properties.getRdmUrl() + "/api/rdm/alert/{alertId}/handle?status={status}&remark={remark}",
                        alertId, status, remark == null ? "" : remark)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        // 写操作：成功后无返回体；失败抛异常，工具提示用户预警未处理
        unwrap(body, "处理预警失败");
    }

    /** 立即生成今日经营预警（与定时任务同源，含推送），需 rdm:alert:generate 权限 */
    public Map<String, Object> rdmAlertGenerate(Long userId) {
        // 调用研发服务 POST /api/rdm/alert/generate 立即跑一次预警生成，会写库并推送，属写操作
        // 需要 rdm:alert:generate 权限；无权限或生成失败时 unwrap 抛异常，工具提示用户
        Map<?, ?> body = restClient.post()
                .uri(properties.getRdmUrl() + "/api/rdm/alert/generate")
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "生成经营预警失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 保存结项报告草稿（写操作），返回 closureId */
    public Map<String, Object> rdmClosureSave(Long userId, Map<String, Object> params) {
        // 调用研发服务 POST /api/rdm/closure 保存结项报告草稿；params 是报告字段，写库
        // 返回对象里带 closureId，后续提交/查询结项报告要用它；失败由 unwrap 抛异常
        Map<?, ?> body = restClient.post()
                .uri(properties.getRdmUrl() + "/api/rdm/closure")
                .header("X-User-Id", String.valueOf(userId))
                .body(params)
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "保存结项报告失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    // ==================== 系统管理服务（oa-cloud-system） ====================

    /** 全部可预约会议室（编号/名称/位置/容量） */
    public List<Map<String, Object>> meetingRooms(Long userId) {
        // 调用系统服务 GET /api/system/meeting-rooms/list 取会议室字典；X-User-Id 仅标识当前登录人
        Map<?, ?> body = restClient.get()
                .uri(properties.getSystemUrl() + "/api/system/meeting-rooms/list")
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        // 会议室数量有限，最多回传 50 间，避免把整张表塞进提示词
        return toRows(unwrap(body, "查询会议室失败"), 50);
    }

    /** 指定会议室时间段的冲突会议（时间格式 yyyy-MM-dd HH:mm:ss，服务端 LocalDateTime.parse） */
    public List<Map<String, Object>> meetingConflicts(Long userId, Long roomId, String startTime, String endTime) {
        // 调用系统服务 GET /api/system/meetings/conflicts：roomId + 起止时间判断占用，只读
        Map<?, ?> body = restClient.get()
                .uri(properties.getSystemUrl() + "/api/system/meetings/conflicts?roomId={roomId}&startTime={start}&endTime={end}",
                        roomId, startTime, endTime)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        // 冲突会议只取前 20 条，足够模型判断这个时段是否已被占用
        return toRows(unwrap(body, "查询会议室占用失败"), 20);
    }

    /** 以用户身份创建会议预约（服务端做冲突检测与 meeting:assistant 权限校验） */
    public Map<String, Object> createMeeting(Long userId, Map<String, Object> params) {
        // 调用系统服务 POST /api/system/meetings 建会议预约；params 含主题/会议室/起止时间/参与人
        // X-User-Id 让服务端以本人身份做冲突检测和 meeting:assistant 权限校验，失败原因经 unwrap 回传
        Map<?, ?> body = restClient.post()
                .uri(properties.getSystemUrl() + "/api/system/meetings")
                .header("X-User-Id", String.valueOf(userId))
                .body(params)
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "预约会议室失败");
        return data instanceof Map<?, ?> map ? castMap(map) : Map.of();
    }

    /** 会议预约记录（分页取前 N 条，可按主题关键词与日期范围过滤） */
    public List<Map<String, Object>> meetingPage(Long userId, String keyword, String startDate, String endDate, int size) {
        // current=1 固定取第一页；{size}/{keyword}/{startDate}/{endDate} 的占位符顺序必须与 vars 的添加顺序一致
        StringBuilder uri = new StringBuilder(properties.getSystemUrl() + "/api/system/meetings/page?current=1&size={size}");
        List<Object> vars = new ArrayList<>();
        vars.add(size);
        if (keyword != null && !keyword.isBlank()) { uri.append("&keyword={keyword}"); vars.add(keyword); }
        if (startDate != null && !startDate.isBlank()) { uri.append("&startDate={startDate}"); vars.add(startDate); }
        if (endDate != null && !endDate.isBlank()) { uri.append("&endDate={endDate}"); vars.add(endDate); }
        Map<?, ?> body = restClient.get()
                .uri(uri.toString(), vars.toArray())
                // X-User-Id 让系统服务按当前用户过滤其可见的会议预约，分页 current=1 固定第一页
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        return toRows(unwrap(body, "查询会议记录失败"), size);
    }

    /** 员工自助：我的工资条（仅本人已发布的，含明细项） */
    public List<Map<String, Object>> myPayslips(Long userId, int size) {
        // 调用系统服务 GET /api/salary/payslip/my 取本人已发布工资条，只读，不返回他人数据
        // 返回数组或分页 records 均由 toRows 收口，size 控制拼进提示词的条数
        Map<?, ?> body = restClient.get()
                .uri(properties.getSystemUrl() + "/api/salary/payslip/my")
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        return toRows(unwrap(body, "查询我的工资条失败"), size);
    }

    /** 邮件联系人列表（姓名+部门+公司邮箱），供 AI 按姓名/职位解析真实收件邮箱 */
    public List<Map<String, Object>> mailContacts(Long userId) {
        // 调用系统服务 GET /api/user/contacts 取通讯录（姓名/部门/公司邮箱），用于把姓名解析成邮箱
        Map<?, ?> body = restClient.get()
                .uri(properties.getSystemUrl() + "/api/user/contacts")
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        // 通讯录最多取 200 人，避免整张表拼进提示词
        return toRows(unwrap(body, "查询通讯录失败"), 200);
    }

    /** 部门列表（编号+名称+经理），供 AI 把「人事部」这类部门名解析成 deptId */
    public List<Map<String, Object>> deptList(Long userId) {
        // 调用系统服务 GET /api/system/dept/list 取部门字典，用于把部门名解析成 deptId
        Map<?, ?> body = restClient.get()
                .uri(properties.getSystemUrl() + "/api/system/dept/list")
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        // 部门一般不超过 100 个，超出部分不再返回
        return toRows(unwrap(body, "查询部门列表失败"), 100);
    }

    /** 部门及所有下级部门的在职成员（userId+姓名+部门+职位），供 AI 把「研发部所有成员」解析成参与人 userId 列表 */
    public List<Map<String, Object>> usersByDept(Long userId, Long deptId) {
        // 调用系统服务 GET /api/system/user/deptMembers?deptId= 取该部门及下级部门在职成员
        Map<?, ?> body = restClient.get()
                .uri(properties.getSystemUrl() + "/api/system/user/deptMembers?deptId={deptId}", deptId)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        // 单个部门成员最多取 200 人，防止提示词过长
        return toRows(unwrap(body, "查询部门成员失败"), 200);
    }

    /** 分页结果与裸列表都收敛成列表，并按上限截断 */
    private List<Map<String, Object>> toRows(Object data, int size) {
        // 分页对象取 records，裸数组直接用；其他结构返回空列表，调用方无需再判空
        List<Map<String, Object>> rows;
        if (data instanceof List<?> list) {
            rows = castList(list);
        } else if (data instanceof Map<?, ?> page && page.get("records") instanceof List<?> records) {
            rows = castList(records);
        } else {
            return List.of();
        }
        // 只保留前 size 条，限制拼进提示词的行数
        return rows.size() > size ? rows.subList(0, size) : rows;
    }

    /** 桌宠：查询当前用户流程待办总数（不受展示条数限制，用大 size 取回后取 total） */
    public int myTodoCount(Long userId) {
        // GET /api/process/myTodo 用 size=500 一次取回，只为拿分页 total，不展示列表
        Map<?, ?> body = restClient.get()
                .uri(properties.getProcessUrl() + "/api/process/myTodo?userId={userId}&current=1&size=500", userId)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "查询待办总数失败");
        // total 是分页总条数，可能以数字或字符串返回；转不成整数就走下面的兜底
        if (data instanceof Map<?, ?> page && page.get("total") != null) {
            try { return Integer.parseInt(page.get("total").toString()); } catch (NumberFormatException ignored) {}
        }
        // 没有 total 时只能按本次取回的列表长度估算
        if (data instanceof List<?> list) return list.size();
        return 0;
    }

    /** 桌宠：查询研发待办分组（需要 rdm:project:read 权限，按当前用户身份） */
    public Map<String, Object> rdmMyWork(Long userId) {
        // 调用研发服务 GET /api/rdm/my/work 取我的研发待办分组（项目/任务/预警），只读
        // 需要 rdm:project:read 权限；返回对象直接给桌宠渲染，类型不符时给空 Map
        Map<?, ?> body = restClient.get()
                .uri(properties.getRdmUrl() + "/api/rdm/my/work")
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "查询研发待办失败");
        return data instanceof Map<?, ?> m ? castMap(m) : Map.of();
    }

    /** 桌宠：查询通知未读数 */
    public long noticeUnreadCount(Long userId) {
        // 调用通知服务 GET /api/notice/unreadCount；X-User-Id 决定统计谁的未读
        Map<?, ?> body = restClient.get()
                .uri(properties.getNoticeUrl() + "/api/notice/unreadCount")
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        Object data = unwrap(body, "查询通知未读数失败");
        if (data == null) return 0;
        // 未读数可能以数字或数字字符串返回；格式异常按 0 处理，桌宠角标不因统计失败报错
        try { return Long.parseLong(data.toString()); } catch (NumberFormatException e) { return 0; }
    }

    /** 桌宠：标记通知已读 */
    public boolean markNoticeRead(Long userId, Long noticeId) {
        // 调用通知服务 PUT /api/notice/{id}/read 标记单条已读；noticeId 是通知主键
        Map<?, ?> body = restClient.put()
                .uri(properties.getNoticeUrl() + "/api/notice/{id}/read", noticeId)
                .header("X-User-Id", String.valueOf(userId))
                .retrieve()
                .body(Map.class);
        // 标记已读是辅助操作，失败只记日志并返回 false，不打断桌宠对话
        try { unwrap(body, "标记已读失败"); return true; }
        catch (Exception e) { log.warn("桌宠标记通知已读失败 noticeId={} reason={}", noticeId, e.getMessage()); return false; }
    }

    /** 桌宠：催办流程（仅发起人可催办，按当前用户身份调用） */
    public boolean urgeProcess(Long userId, Long processId, String content) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("processId", processId);
        params.put("content", content == null ? "" : content);
        // 调用流程服务 POST /api/process/{processId}/urge 催办；只有发起人能催，服务端会校验
        Map<?, ?> body = restClient.post()
                .uri(properties.getProcessUrl() + "/api/process/{processId}/urge", processId)
                .header("X-User-Id", String.valueOf(userId))
                .body(params)
                .retrieve()
                .body(Map.class);
        // 催办失败同样只记日志并返回 false，由调用方提示用户
        try { unwrap(body, "催办失败"); return true; }
        catch (Exception e) { log.warn("桌宠催办失败 processId={} reason={}", processId, e.getMessage()); return false; }
    }

    /** 剥掉统一返回包装 R{code,msg,data}，失败时抛业务异常让工具把原因回传给模型 */
    private Object unwrap(Map<?, ?> body, String fallbackMessage) {
        if (body == null) throw new BusinessException(fallbackMessage + "：业务服务无响应");
        // 业务服务统一返回 R{code,msg,data}；code 可能是数字或字符串，统一转成整数再和成功码比较
        Object code = body.get("code");
        if (code != null && !ResultCode.SUCCESS.getCode().equals(Integer.valueOf(code.toString()))) {
            // 失败时优先用服务端的 msg，msg 为空才用调用方传入的兜底文案
            Object msg = body.get("msg");
            throw new BusinessException(msg == null || msg.toString().isBlank()
                    ? fallbackMessage : msg.toString());
        }
        // 成功时返回 data 字段，具体转 List 还是 Map 由调用方决定
        return body.get("data");
    }

    /** 上游 JSON 反序列化后每行都是字符串键的 Map，这里统一收口类型，调用方不用逐个强转。 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> castList(List<?> list) {
        return (List<Map<String, Object>>) list;
    }

    /** 把 Map<?,?> 收口成 Map<String,Object>，避免调用方到处强转。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }
}
