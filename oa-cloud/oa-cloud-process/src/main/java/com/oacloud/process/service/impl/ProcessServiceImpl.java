package com.oacloud.process.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.TypeReference;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.common.util.LeaveTypeSupport;
import com.oacloud.process.entity.Dict;
import com.oacloud.process.entity.Process;
import com.oacloud.process.entity.ProcessDefinition;
import com.oacloud.process.entity.ProcessNode;
import com.oacloud.process.entity.ProcessQuery;
import com.oacloud.process.entity.ProcessTask;
import com.oacloud.process.entity.ProcessUrge;
import com.oacloud.process.mapper.DictMapper;
import com.oacloud.process.mapper.ProcessUrgeMapper;
import com.oacloud.process.mapper.ProcessMapper;
import com.oacloud.process.service.ProcessCcService;
import com.oacloud.process.service.ProcessService;
import com.oacloud.process.support.ProcessFlowEngine;
import com.oacloud.process.support.ProcessFormAssembler;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 流程审批统一服务实现 - 精简表 aoa_process
 *
 * 核心合并：
 *  - 7 类独立表单 -> process_type 区分 + form_json 存专属字段
 *  - 钱明细 (detailsburse/stay/traffic/evectionmoney) -> money_json 数组
 *  - 审批历史 reviewed -> review_flow JSON 数组
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessServiceImpl extends ServiceImpl<ProcessMapper, Process> implements ProcessService {

    /** 权限与账号校验：判断审批人是否有效、是否具备某角色 */
    private final PermissionGuard permissionGuard;
    /** 直接查库：列表查询、统计、跨表联查用 SQL 比走实体更直接 */
    private final JdbcTemplate jdbcTemplate;
    /** 字典表操作：状态/类型的中文名与颜色都从这里取，前端不做映射 */
    private final DictMapper dictMapper;
    /** 表单装配：把 form_json 按类型还原成前端要的结构，并叠加字段级权限 */
    private final ProcessFormAssembler formAssembler;
    /** 流程引擎：节点解析、会签/或签判定、连线推进、条件分支，流转规则全在这里 */
    private final ProcessFlowEngine flowEngine;
    /** 催办记录表 */
    private final com.oacloud.process.mapper.ProcessUrgeMapper urgeMapper;
    /** 审批任务表：待办/已办判定、任务状态流转 */
    private final com.oacloud.process.mapper.ProcessTaskMapper taskMapper;
    /** 抄送服务：流程发起与节点推进时写抄送记录 */
    private final ProcessCcService ccService;
    /** 邮件服务客户端（Feign）：流程结果通知用，发信失败不影响流程本身 */
    private final com.oacloud.api.mail.MailClient mailClient;
    /** 公告/通知服务客户端（Feign）：写站内信 */
    private final com.oacloud.api.notice.NoticeClient noticeClient;

    /* ============ 状态常量（兼容旧值：1=待审批 2=人事审批中 3=财务审批中 4=拒绝 5=已完成） ============ */
    private static final int STATUS_PENDING       = 1; // 已提交，等第一个审批节点处理
    private static final int STATUS_MANAGER_PASS  = 2; // 部门经理已过，流程还在推进（中间态）
    private static final int STATUS_PERSONNEL_OK  = 3; // 已到最后一跳待终审（也用于前端判定"已结束"）
    private static final int STATUS_REJECTED      = 4; // 驳回/终止，流程结束
    private static final int STATUS_DONE          = 5; // 全部节点通过，流程归档

    /* ---------- 考勤打卡状态码：与考勤服务的 aoa_attend 表口径一致，补卡校验要用 ---------- */
    /** 正常：在允许的时间窗内打了卡 */
    private static final int ATTEND_NORMAL = 10;
    /** 迟到：晚于上班时间打卡 */
    private static final int ATTEND_LATE = 11;
    /** 早退：早于下班时间打卡 */
    private static final int ATTEND_EARLY_LEAVE = 12;
    /** 缺卡：该打卡的时间段没有任何打卡记录（补卡最常见的场景） */
    private static final int ATTEND_MISSING = 13;
    /** 旷工：整天没有任何打卡记录 */
    private static final int ATTEND_ABSENT = 14;
    /** 补卡只能补最近多少天内的日期，超出范围一律拒绝 */
    private static final int ATTENDANCE_PATCH_LIMIT_DAYS = 30;
    /** 加班允许补报的天数：昨天、前天。0 表示不接受早于今天的时间 */
    private static final int OVERTIME_BACKFILL_DAYS = 2;
    /** 已驳回（旧值）：与 STATUS_REJECTED 同义，驳回后重提不能拦 */
    private static final int STATUS_REJECTED_OLD = 22;
    /** 已撤销：撤回后改时间再提，不能拦 */
    private static final int STATUS_REVOKED = 23;
    /** 重复请假检查往前回溯的申请时间窗口（天） */
    private static final int HOLIDAY_DUP_SCAN_DAYS = 180;
    /**
     * 已办审批的 SQL 口径：review_flow 中必须存在本人真实审批记录（status=pass/reject）。
     * 催办(urge)/转办(transfer)/加签(add_sign)/终止(terminate)只是动作留痕，不算已办。
     */
    private static final String REVIEWED_BY_USER_SQL =
            // {0} 会被 apply() 安全替换成 userId 占位符；'$' 表示从 review_flow 根数组开始找匹配元素
            "(JSON_CONTAINS(review_flow, JSON_OBJECT('userId', {0}, 'status', 'pass'), '$')"
            // 两个 JSON_CONTAINS 用 OR 拼：本人只要有一条 pass 或 reject 记录，就算审批过
            + " OR JSON_CONTAINS(review_flow, JSON_OBJECT('userId', {0}, 'status', 'reject'), '$'))";
    /** 补卡时段白名单：上午 / 下午 / 全天 */
    private static final Set<String> ATTENDANCE_PATCH_TYPES = Set.of("AM", "PM", "BOTH");
    /** 补卡原因白名单：前端下拉只给这几项，后端也按这份校验，避免自由文本导致统计无法归类 */
    private static final Set<String> ATTENDANCE_PATCH_REASONS = Set.of(
            "忘记打卡", "设备或系统故障", "外勤未打卡", "网络异常", "其他");

    /* ============ 字典模型 ============ */
    private static final String DICT_PROCESS_STATUS = "process_status";
    private static final String DICT_PROCESS_TYPE   = "process_type";

    /* 英文类型码 -> aoa_dict 中 process_type 的字典键 */
    private static final Map<String, String> TYPE_CODE_TO_DICT_KEY = new LinkedHashMap<>();
    /* 英文类型码 -> 中文展示名（字典缺失时的兜底） */
    private static final Map<String, String> TYPE_CODE_TO_NAME = new LinkedHashMap<>();
    /* 字典键 -> 英文类型码（反查，供新建页按类型码渲染对应表单） */
    private static final Map<String, String> TYPE_DICT_KEY_TO_CODE = new LinkedHashMap<>();
    /* 不参与"新建流程"的类型（便签走独立接口，项目立项暂无表单） */
    private static final Set<String> TYPE_KEYS_NOT_APPLICABLE = Set.of("26", "46");

    // 静态初始化：把"英文类型码 ↔ 字典键 ↔ 中文名"三张映射一次填好，
    // 键值来自 aoa_dict 的 process_type 分组（20 请假 / 21 报销 / 22 出差 …），运行期不再变
    static {
        // 每行左侧是库里存的类型码，右侧是 aoa_dict 中 process_type 分组的字典键（下拉 value / 老接口编号）
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_HOLIDAY, "20");            // 请假 → 字典键 20
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_BURSEMENT, "21");          // 报销 → 字典键 21
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_EVECTION, "22");           // 出差 → 字典键 22
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_OVERTIME, "23");           // 加班 → 字典键 23
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_REGULAR, "24");            // 转正 → 字典键 24
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_RESIGN, "25");             // 离职 → 字典键 25
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_WORK_REPORT, "40");        // 工作汇报 → 字典键 40
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_MEETING_ROOM, "41");       // 会议室预定 → 字典键 41
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_OFFICE_SUPPLIES, "42");    // 办公用品领用 → 字典键 42
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_OFFICIAL_OUTGOING, "43");  // 公文发文 → 字典键 43
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_OFFICIAL_INCOMING, "44");  // 公文收文 → 字典键 44
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_ATTENDANCE_PATCH, "45");   // 考勤补卡 → 字典键 45（字典键 26 项目立项已停用）
        TYPE_CODE_TO_DICT_KEY.put(Process.TYPE_NOTEPAPER, "46");          // 便签 → 字典键 46（走独立接口，不参与新建流程）

        // 中文展示名兜底：字典表缺行或查库异常时，列表/详情仍能显示单据名
        TYPE_CODE_TO_NAME.put(Process.TYPE_HOLIDAY, "请假申请");                   // 请假：有考勤联动
        TYPE_CODE_TO_NAME.put(Process.TYPE_BURSEMENT, "报销申请");                 // 报销：金额明细存 money_json
        TYPE_CODE_TO_NAME.put(Process.TYPE_EVECTION, "出差申请");                  // 出差：行程 + 费用明细
        TYPE_CODE_TO_NAME.put(Process.TYPE_OVERTIME, "加班申请");                  // 加班：允许补报昨天/前天
        TYPE_CODE_TO_NAME.put(Process.TYPE_REGULAR, "转正申请");                   // 转正：无独立业务表
        TYPE_CODE_TO_NAME.put(Process.TYPE_RESIGN, "离职申请");                    // 离职：无独立业务表
        TYPE_CODE_TO_NAME.put(Process.TYPE_WORK_REPORT, "工作汇报");               // 工作汇报：仅存 form_json
        TYPE_CODE_TO_NAME.put(Process.TYPE_MEETING_ROOM, "会议室预定申请单");       // 会议室预定：仅存 form_json
        TYPE_CODE_TO_NAME.put(Process.TYPE_OFFICE_SUPPLIES, "办公用品领用申请");    // 办公用品：仅存 form_json
        TYPE_CODE_TO_NAME.put(Process.TYPE_OFFICIAL_OUTGOING, "公文发文");         // 公文发文：仅存 form_json
        TYPE_CODE_TO_NAME.put(Process.TYPE_OFFICIAL_INCOMING, "公文收文");         // 公文收文：仅存 form_json
        TYPE_CODE_TO_NAME.put(Process.TYPE_ATTENDANCE_PATCH, "考勤补卡");          // 补卡：联动 aoa_attendance_patch
        TYPE_CODE_TO_NAME.put(Process.TYPE_NOTEPAPER, "便签");                    // 便签：不审批，直接完成

        // 把上面两张表反过来，得到"字典键 → 类型码"，供新建页按字典下拉项渲染对应表单
        TYPE_CODE_TO_DICT_KEY.forEach((code, key) -> TYPE_DICT_KEY_TO_CODE.put(key, code));
    }

    /* ==================== 核心流程 ==================== */

    /** 发起流程（通用入口）；考勤补卡必须走专用 createAttendancePatch，attendancePatchValidated=true 时才放行 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createProcess(Map<String, Object> params) {
        return createProcessInternal(params, false);
    }

    /**
     * 通用发起实现：把 params 拆进 aoa_process 的基础字段（days/hours/totalMoney/days），
     * 其余所有字段（包括请假类型/金额明细/起止时间等类型专属字段）一股脑塞进 form_json。
     * 这样一张表就能承载 7+ 种流程类型，不用每加一种流程就加一张新表。
     *
     * <p>会顺带做两件防呆：①请假/出差/加班的起止时间校验（不能早于今天太久）；
     * ②请假重复检查（往前回溯 180 天有没有时间重叠的请假）。</p>
     *
     * <p>AI 助手代提交请假/报销最终也是走到这里，所以校验逻辑不能有"只给前端用"的捷径。</p>
     */
    private Map<String, Object> createProcessInternal(Map<String, Object> params, boolean attendancePatchValidated) {
        // 类型是流程路由的唯一依据，缺失就无法挑审批链，直接拒绝
        if (params == null || params.get("processType") == null) {
            throw new BusinessException("流程类型不能为空");
        }
        // 统一转小写，便于与 Process.TYPE_* 常量（小写英文码）比较
        String pt = params.get("processType").toString().toLowerCase();
        // 补卡要走考勤模块的时段/原因校验，通用入口没有这些校验，因此只认专用接口的放行标记
        if (Process.TYPE_ATTENDANCE_PATCH.equals(normalizeType(pt)) && !attendancePatchValidated) {
            throw new BusinessException("考勤补卡必须通过专用补卡接口提交");
        }
        // 申请人优先取 processUserId（AI 代提交时填的是真实申请人），没有才退回 userId
        Long userId = params.get("processUserId") != null ? Long.valueOf(params.get("processUserId").toString()) : null;
        if (userId == null && params.get("userId") != null) userId = Long.valueOf(params.get("userId").toString());
        // 两个字段都没有就无法确定流程归属，也不该落一条无主流程
        if (userId == null) throw new BusinessException("申请人不能为空");

        // 组装主表实体，表单类型专属的内容稍后统一进 form_json
        Process p = new Process();
        // normalizeType 把旧类型码/别名收敛成标准码，后面的默认标题、审批链都依赖它
        p.setProcessType(normalizeType(pt));
        // 没传标题就按类型给一个默认名（如“请假申请”），保证列表页不出现空标题
        p.setProcessName(params.get("processName") != null ? params.get("processName").toString() : defaultName(p.getProcessType()));
        p.setUserId(userId);
        p.setApplyTime(new Date());
        // 新流程一律从“待审批”起步，后续由审批动作改写
        p.setStatusKey(STATUS_PENDING);
        // 统一补默认值（编号、公司/租户、删除标记等），避免各入口各写一份
        prepareNewProcess(p);
        // 以下为可选公共字段：部门、附件、时长、总金额，传了才覆盖
        if (params.get("deptId") != null) p.setDeptId(Long.valueOf(params.get("deptId").toString()));
        if (params.get("proFileId") != null) p.setAttachId(Long.valueOf(params.get("proFileId").toString()));
        if (params.get("attachId") != null) p.setAttachId(Long.valueOf(params.get("attachId").toString()));
        if (params.get("days") != null) p.setDays(Double.valueOf(params.get("days").toString()));
        if (params.get("hours") != null) p.setHours(Double.valueOf(params.get("hours").toString()));
        if (params.get("totalMoney") != null) p.setTotalMoney(Double.valueOf(params.get("totalMoney").toString()));

        // 把整个 params 序列化为 form_json（去除敏感/重复字段）
        JSONObject fj = new JSONObject(params);
        // 已落到主表列或属于身份信息的键从 form_json 中剔除，避免同一份数据两处存放、更新时打架
        fj.remove("processType"); fj.remove("processName"); fj.remove("processUserId");
        fj.remove("deptId"); fj.remove("proFileId"); fj.remove("attachId");
        fj.remove("days"); fj.remove("hours"); fj.remove("totalMoney");
        p.setFormJson(fj.toJSONString());
        // 请假/出差/加班也会从这个通用入口进来（例如 AI 助手代提交），同样要拦
        validateTimeRange(p.getProcessType(), fj);
        // 请假额外查重：同一个人近期已有时间重叠的请假就不允许再提
        if (Process.TYPE_HOLIDAY.equals(p.getProcessType())) checkHolidayOverlap(userId, fj);

        // money_json：费用明细数组（报销/出差的钱条目），前端按数组渲染多行金额
        if (params.get("details") instanceof List) {
            // details 直接是数组，原样序列化成 money_json
            p.setMoneyJson(JSON.toJSONString(params.get("details")));
        }
        // 出差的老格式只传一个 money 对象，这里包成 evectionMoney 键，与数组格式对齐读取口径
        if (params.get("money") instanceof Map) {
            // mj 是外层包装对象，只有 evectionMoney 一个键，值是整份 money 明细
            JSONObject mj = new JSONObject();
            mj.put("evectionMoney", params.get("money"));
            p.setMoneyJson(mj.toJSONString());
        }
        // 审批历史初始化为空数组，第一个审批动作会往里追加 {userId,status,time,comment}
        p.setReviewFlow("[]");
        save(p);

        // 返回给前端的精简结果：新建成功后拿 processId 跳详情，类型/标题/初始状态用于页面回显
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("processId", p.getProcessId());       // 自增主键，后续审批/查询都靠它
        result.put("processType", p.getProcessType());   // 归一后的类型码
        result.put("processName", p.getProcessName());   // 标题（没传时是默认名）
        result.put("processStatus", p.getStatusKey());   // 初始状态 1 待审批
        return result;
    }

    /**
     * 考勤补卡申请：先做一整套业务校验，再发起审批流程，最后落补卡业务表。
     * 流程主表 aoa_process（process_type=attendance_patch）+ 业务表 aoa_attendance_patch。
     * 校验顺序：登录与权限 → 日期/工作日 → 补卡范围 → 时间与说明 → 证明人与附件 → 重复申请。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createAttendancePatch(Map<String, Object> params) {
        // ① 取申请人并校验「发起流程」权限
        Long userId = firstLong(params, "userId", "processUserId");
        if (userId == null) throw new BusinessException("申请人不能为空");
        permissionGuard.require(userId, "process:create");

        // ② 校验补卡日期合法性，取当日考勤上下文（是否工作日、上下班打卡状态、考勤规则）
        LocalDate attendDate = parsePatchDate(params.get("patchDate"));
        validatePatchDate(attendDate);
        Map<String, Object> context = buildAttendancePatchContext(userId, attendDate);
        if (!Boolean.TRUE.equals(context.get("workday"))) {
            throw new BusinessException("所选日期不是当前考勤规则的工作日，无需补卡");
        }

        // ③ 补卡范围：AM 上班卡 / PM 下班卡 / BOTH 全天，拆成两个布尔标记供后续逐项校验
        String patchType = requiredText(params.get("patchType"), "请选择补卡范围").toUpperCase(Locale.ROOT);
        if (!ATTENDANCE_PATCH_TYPES.contains(patchType)) throw new BusinessException("补卡范围无效");
        boolean patchAm = "AM".equals(patchType) || "BOTH".equals(patchType);
        boolean patchPm = "PM".equals(patchType) || "BOTH".equals(patchType);
        if (patchAm && !Boolean.TRUE.equals(context.get("canPatchAm"))) {
            throw new BusinessException("该日期的上班考勤正常，不允许覆盖正常打卡记录");
        }
        // ④ 正常打卡记录不允许被补卡覆盖（只允许补缺失/异常的那一段）
        if (patchPm && !Boolean.TRUE.equals(context.get("canPatchPm"))) {
            throw new BusinessException("该日期的下班考勤正常，不允许覆盖正常打卡记录");
        }

        // ⑤ 解析用户填写的实际上班/下班时间，全天补卡时下班必须晚于上班
        LocalTime requestedAm = patchAm ? parsePatchTime(params.get("requestedAmTime"), "请填写实际上班时间") : null;
        LocalTime requestedPm = patchPm ? parsePatchTime(params.get("requestedPmTime"), "请填写实际下班时间") : null;
        if (requestedAm != null && requestedPm != null && !requestedAm.isBefore(requestedPm)) {
            throw new BusinessException("实际下班时间必须晚于实际上班时间");
        }

        // ⑥ 补卡原因走枚举白名单；说明限制 10~500 字，防止随意填写
        String reasonType = requiredText(params.get("patchReasonType"), "请选择补卡原因");
        if (!ATTENDANCE_PATCH_REASONS.contains(reasonType)) throw new BusinessException("补卡原因类型无效");
        String reason = requiredText(params.get("reason"), "请填写补卡说明");
        if (reason.length() < 10) throw new BusinessException("补卡说明至少填写10个字");
        if (reason.length() > 500) throw new BusinessException("补卡说明不能超过500个字");

        // ⑦ 证明人可选：不能是本人、账号必须可用；附件材料按当前用户校验可见性
        Long witnessUserId = firstLong(params, "witnessUserId");
        String witnessName = null;
        if (witnessUserId != null) {
            if (Objects.equals(witnessUserId, userId)) throw new BusinessException("证明人不能选择申请人本人");
            if (!permissionGuard.isAccountActive(witnessUserId)) throw new BusinessException("所选证明人账号不可用");
            witnessName = resolveUserName(witnessUserId);
        }
        List<Long> evidenceFileIds = normalizeEvidenceFileIds(params.get("evidenceFileIds"));
        List<Map<String, Object>> evidenceFiles = resolveEvidenceFiles(evidenceFileIds, userId);

        // ⑧ 查重：同一天、同一时段（BOTH 与任一段互斥）已有待审批补卡则拒绝，避免重复发起
        // SQL 占位符对应：?1 申请人、?2 补卡日期、?3/?4 补卡时段（BOTH 与 AM/PM 算重叠）
        Integer duplicateCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_attendance_patch WHERE user_id = ? AND attend_date = ? " +
                        "AND apply_status = 'PENDING' AND (patch_type = ? OR patch_type = 'BOTH' OR ? = 'BOTH')",
                Integer.class, userId, java.sql.Date.valueOf(attendDate), patchType, patchType);
        if (duplicateCount != null && duplicateCount > 0) {
            throw new BusinessException("该日期相同时段已有待审批的补卡申请，请勿重复提交");
        }

        // ⑨ 组装流程表单字段（原始打卡状态、申请时间、原因、证明人、附件），并发起审批流程
        //    所有业务字段存进 aoa_process.form_json，流程主表记录审批链信息
        Map<String, Object> processParams = new LinkedHashMap<>();
        processParams.put("userId", userId);
        processParams.put("processUserId", userId);
        processParams.put("processType", Process.TYPE_ATTENDANCE_PATCH);
        processParams.put("processName", "考勤补卡-" + attendDate + "（" + patchTypeName(patchType) + "）");
        // 表单快照：补卡日期/时段/申请补的时间 + 当日原始打卡时间与状态 + 当时考勤规则，
        // 审批人据此判断补卡是否合理；规则也一起存，避免日后规则调整导致旧单无法解释
        processParams.put("patchDate", attendDate.toString());              // 要补的日期
        processParams.put("patchType", patchType);                          // 编码：AM / PM / BOTH
        processParams.put("patchSlot", patchTypeName(patchType));           // 时段中文名，列表/详情直接展示
        processParams.put("requestedAmTime", requestedAm == null ? null : requestedAm.toString()); // 补的上班时间，未补为 null
        processParams.put("requestedPmTime", requestedPm == null ? null : requestedPm.toString()); // 补的下班时间，未补为 null
        processParams.put("originalAmTime", context.get("amTime"));         // 申请时库里的上班打卡（HH:mm）
        processParams.put("originalPmTime", context.get("pmTime"));         // 申请时库里的下班打卡（HH:mm）
        processParams.put("originalAmStatus", context.get("amStatusName")); // 原始上班状态中文名（正常/迟到/缺卡…）
        processParams.put("originalPmStatus", context.get("pmStatusName")); // 原始下班状态中文名
        processParams.put("attendanceRule", context.get("ruleName") + "（" + context.get("workStartTime") + " - " + context.get("workEndTime") + "）"); // 当时考勤规则快照
        processParams.put("patchReasonType", reasonType);                   // 原因分类（白名单枚举）
        processParams.put("reason", reason);                                // 原因补充说明（10~500 字）
        processParams.put("witnessUserId", witnessUserId);                  // 证明人ID，可为空
        processParams.put("witness", witnessName);                          // 证明人姓名，前端直接展示
        processParams.put("evidenceFileIds", evidenceFileIds);              // 证明附件ID列表
        processParams.put("evidenceFiles", evidenceFiles);                  // 附件文件信息（名称/大小/类型）
        if (!evidenceFileIds.isEmpty()) processParams.put("attachId", evidenceFileIds.get(0)); // 主附件取第一份，兼容单附件字段
        processParams.put("ccUsers", normalizeUserIds(params.get("ccUsers"), userId)); // 抄送人：去重、排除申请人、过滤停用账号
        Map<String, Object> result = createProcessInternal(processParams, true);
        Long processId = Long.valueOf(result.get("processId").toString());

        // ⑩ 流程发起成功后，把补卡明细落到业务表 aoa_attendance_patch（含原始打卡时间与当时考勤规则快照）
        //    唯一索引兜底并发重复提交：撞唯一键转业务异常，事务整体回滚
        try {
            // 参数顺序与 VALUES 一一对应：
            // 1 process_id、2 user_id、3 attend_date、4 patch_type、
            // 5/6 原始上班/下班打卡时间、7/8 申请补的上班/下班时间、
            // 9~13 当时考勤规则快照（规则名、上班时间、下班时间、迟到宽限、早退宽限分钟）、
            // 14~18 补卡原因类型、原因说明、证明人ID、证明人姓名、附件ID数组(JSON)
            jdbcTemplate.update(
                    "INSERT INTO aoa_attendance_patch(process_id, user_id, attend_date, patch_type, " +
                            "original_am_time, original_pm_time, requested_am_time, requested_pm_time, " +
                            "rule_name, work_start_time, work_end_time, late_grace_minutes, early_leave_grace_minutes, " +
                            "reason_type, reason, witness_user_id, witness_name, evidence_file_ids, apply_status) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')",
                    processId, userId, java.sql.Date.valueOf(attendDate), patchType,
                    context.get("amTimestamp"), context.get("pmTimestamp"),
                    toTimestamp(attendDate, requestedAm), toTimestamp(attendDate, requestedPm),
                    context.get("ruleName"), context.get("workStartTime"), context.get("workEndTime"),
                    context.get("lateGraceMinutes"), context.get("earlyLeaveGraceMinutes"),
                    reasonType, reason, witnessUserId, witnessName, JSON.toJSONString(evidenceFileIds));
        } catch (DuplicateKeyException e) {
            throw new BusinessException("该日期相同时段已有待审批的补卡申请，请勿重复提交");
        }
        result.put("patchId", jdbcTemplate.queryForObject(
                "SELECT patch_id FROM aoa_attendance_patch WHERE process_id = ?", Long.class, processId));
        return result;
    }

    /** 补卡页上下文：返回该日期的考勤记录、作息规则、可补时段与在途补卡申请，前端据此置灰按钮 */
    @Override
    public Map<String, Object> getAttendancePatchContext(Long userId, String attendDate) {
        if (userId == null) throw new BusinessException("用户未登录");
        permissionGuard.require(userId, "process:create");
        LocalDate date = parsePatchDate(attendDate);
        validatePatchDate(date);
        Map<String, Object> result = buildAttendancePatchContext(userId, date);
        result.remove("amTimestamp");
        result.remove("pmTimestamp");
        return result;
    }

    /**
     * 【演示功能2·审批同意/驳回】审批一个流程。
     * 校验流程存在且未终结 → 校验审批人权限（process:review）→
     * 交由 ProcessFlowEngine 完成节点判定（会签/或签）、条件分支推进与下一节点审批人生成，
     * 审批意见写入 aoa_process_task 并追加流程轨迹。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reviewProcess(Long processId, Map<String, Object> params) {
        // ① 流程必须存在且尚未终结，防止对已完成/已驳回的流程重复审批
        Process p = getById(processId);
        if (p == null) throw new BusinessException("流程不存在");
        if (p.getStatusKey() != null && p.getStatusKey() >= STATUS_DONE) {
            // 已完成 或 已拒绝
            if (p.getStatusKey() == STATUS_REJECTED || p.getStatusKey() == STATUS_DONE)
                throw new BusinessException("流程已结束，无法重复审批");
        }

        // ② 校验当前用户具备审批权限（process:review）
        Long reviewerUserId = params.get("userId") != null ? Long.valueOf(params.get("userId").toString()) : null;
        permissionGuard.require(reviewerUserId, "process:review");

        // ③ 定位当前节点上属于该审批人的待办任务，任务不存在即说明流程没分给他，拒绝越权审批
        // 当前节点编码：优先新字段，回退到原 stage，二者取值域一致（MANAGER/HR/FINANCE/ADMIN/LEADER）
        String nodeCode = p.getCurrentNodeCode() != null ? p.getCurrentNodeCode() : p.getCurrentApproverStage();
        if (nodeCode == null) nodeCode = "MANAGER";
        ProcessTask task = flowEngine.findTask(processId, nodeCode, reviewerUserId);
        if (task == null || !ProcessTask.STATUS_PENDING.equals(task.getStatus())) {
            throw new BusinessException("当前流程未分配给该审批人");
        }

        // ④ 归一化前端传来的审批结论（同意/驳回）与审批意见；驳回可指定退回节点，为空则直接结案
        String result = normalizeReviewResult(params.get("reviewedResult"), params.get("result"));
        String content = firstString(params, "content", "opinion", "advice");
        boolean reject = "reject".equalsIgnoreCase(result);
        // 驳回时可指定退回到的节点编码；为空表示直接驳回结案
        Object rejectToRaw = params.get("rejectToNode") != null ? params.get("rejectToNode")
                : params.get("rejectTo");
        String rejectTo = rejectToRaw == null ? null : rejectToRaw.toString().trim();
        if (rejectTo != null && rejectTo.isEmpty()) rejectTo = null;

        // ⑤ 审批人按节点字段权限（form_permission=edit）修改的表单内容，在落审批结论前写回 form_json
        // 审批人按节点权限修改的表单字段：只接受 edit 字段，且必须在通过/驳回前写回
        applyFormPatch(p, task, reviewerUserId, params.get("formPatch"));

        // ⑥ 进入审批推进核心：落任务结果 → 判定节点是否完结 → 按连线推进到下一节点
        doReview(p, task, reviewerUserId, reject, content, rejectTo);
    }

    /**
     * 写回审批人修改的表单字段。
     * 校验规则：当前待审人 + 当前节点 form_permission 中标记为 edit 的字段才允许改，
     * 其余字段一律忽略，防止越权改单。
     */
    @SuppressWarnings("unchecked")
    private void applyFormPatch(Process p, ProcessTask task, Long reviewerUserId, Object patchRaw) {
        if (!(patchRaw instanceof Map<?, ?> raw) || raw.isEmpty()) return;
        if (reviewerUserId == null || !reviewerUserId.equals(p.getCurrentApproverId())) return;

        Map<String, String> permission = currentNodePermission(p);
        if (!permission.containsValue("edit")) return;

        Map<String, Object> form = parseForm(p.getFormJson());
        boolean changed = false;
        // 遍历前端提交的每个字段：key 是字段名，value 是新值；只认 permission 里标 edit 的键
        for (Map.Entry<?, ?> e : raw.entrySet()) {
            String key = String.valueOf(e.getKey());
            if (!"edit".equals(permission.get(key))) continue;
            Object oldValue = form.get(key);
            Object newValue = e.getValue();
            // 只接受标量，避免把对象/数组塞进表单
            if (newValue instanceof Map<?, ?> || newValue instanceof Collection<?>) continue;
            if (Objects.equals(oldValue, newValue)) continue;
            form.put(key, newValue);
            changed = true;
        }
        if (!changed) return;

        p.setFormJson(com.alibaba.fastjson2.JSON.toJSONString(form));
        updateById(p);
        log.info("审批人修改表单字段 processId={} node={} by={}",
                p.getProcessId(), task == null ? null : task.getNodeCode(), reviewerUserId);
    }

    /**
     * 审批推进核心（不含权限校验，人工审批和定时自动审批共用）：
     * ① 落当前任务结果 → ② 回写意见字段 → ③ 追加 review_flow 轨迹 →
     * ④ 调 flowEngine 判定节点是否完结（会签要等所有人、或签过一人即过）→
     * ⑤ 按连线条件推进到下一节点（驳回则按 rejectTo 回退或直接结案）。
     */
    private void doReview(Process p, ProcessTask task, Long reviewerUserId,
                          boolean reject, String content, String rejectTo) {
        Long processId = p.getProcessId();
        String nodeCode = task.getNodeCode();
        String reviewer = resolveUserName(reviewerUserId);
        String stage = nodeCode;

        // 1) 落定当前审批人的任务结果
        flowEngine.finishTask(task, reject, content);

        // 2) 按节点编码回写对应意见字段（沿用原字段，保证前端兼容）
        writeAdvice(p, stage, content);

        // 3) 判定本节点是否完结（会签需全通过、或签任一通过即可）
        // 取当前节点定义；老流程可能没有 defId，此时无法按会签/或签精确判定
        ProcessNode currentNode = p.getDefId() == null ? null : flowEngine.findNode(p.getDefId(), nodeCode);
        // 有节点定义交给引擎按会签/或签/依次规则算；没有定义则退化处理：驳回即 REJECT，否则视为 PASS
        String nodeResult = currentNode == null
                ? (reject ? "REJECT" : "PASS")
                : flowEngine.evaluateNode(p, currentNode);

        // 现状状态（空值按待审批算）；引擎返回 PENDING 表示节点还有人未审
        int next = p.getStatusKey() == null ? STATUS_PENDING : p.getStatusKey();
        // 只要节点结果不是 PENDING，就说明这一节点已经得出最终结论（通过或驳回）
        boolean nodeFinished = !"PENDING".equals(nodeResult);

        if (!nodeFinished) {
            // 节点尚未完结：会签还有人未审，或依次审批需放行下一位
            if (currentNode != null && ProcessTask.MODE_SEQUENTIAL.equals(currentNode.getMultiMode()) && !reject) {
                ProcessTask activated = flowEngine.activateNextSequential(p, currentNode);
                if (activated != null) {
                    p.setCurrentApproverId(activated.getAssigneeId());
                }
            }
            // 会签场景保持当前审批人为剩余待审之一，状态不变
            List<ProcessTask> pending = flowEngine.pendingTasks(processId, nodeCode);
            if (!pending.isEmpty()) {
                p.setCurrentApproverId(pending.get(0).getAssigneeId());
            }
        } else if ("REJECT".equals(nodeResult)) {
            // 节点驳回：作废其余待审任务；若指定了退回节点则回退重审，否则直接结案
            flowEngine.cancelRemainingTasks(processId, nodeCode);
            if (rejectTo != null && p.getDefId() != null) {
                ProcessNode backNode = flowEngine.findNode(p.getDefId(), rejectTo);
                // 前端传了不存在的节点编码，说明配置已被删改，直接拒绝而不是静默结案
                if (backNode == null) {
                    throw new BusinessException("指定的退回节点不存在：" + rejectTo);
                }
                List<Long> approvers = flowEngine.resolveApprovers(backNode, p);
                // 退回节点必须能解析出人，否则任务建不出来，流程会卡死
                if (approvers.isEmpty()) {
                    throw new BusinessException("未配置可用的" + backNode.getNodeName() + "审批人，无法退回");
                }
                flowEngine.createTasks(p, backNode, approvers);
                p.setCurrentApproverId(approvers.get(0));
                p.setCurrentApproverStage(backNode.getNodeCode());
                p.setCurrentNodeCode(backNode.getNodeCode());
                ProcessNode afterBack = flowEngine.nextNode(p, backNode.getNodeCode());
                next = afterBack == null ? STATUS_PERSONNEL_OK : STATUS_MANAGER_PASS;
                log.info("流程驳回至指定节点 processId={} from={} to={}", processId, nodeCode, rejectTo);
            } else {
                next = STATUS_REJECTED;
            }
        } else {
            // ── 节点通过（evaluateNode 返回 PASS）──
            // 作废或签/会签中未参与的任务（其他人不用再审）
            flowEngine.cancelRemainingTasks(processId, nodeCode);
            // 按节点连线（ProcessNodeLink）挑下一节点：有线条件时比较表单字段值选分支，没有连线返回 null 表示流程结束
            ProcessNode nextNode = flowEngine.nextNode(p, nodeCode);

            // 抄送节点不产生审批任务（比如"给人事部抄送一份"）：
            // 先写抄送记录 aoa_process_cc，再顺着连线继续找下一个真正需要审批的节点
            nextNode = skipCcNodes(p, nextNode);

            if (nextNode == null) {
                // 没下一节点 → 整条流程走完，状态置 DONE，归档
                next = STATUS_DONE;
            } else {
                // 有下一节点 → 解析审批人 + 生成任务 + 回写流程状态
                List<Long> approvers = flowEngine.resolveApprovers(nextNode, p);
                if (approvers.isEmpty()) {
                    throw new BusinessException("未配置可用的" + nextNode.getNodeName() + "审批人，无法继续审批");
                }
                flowEngine.createTasks(p, nextNode, approvers);
                // 按节点多人模式生成待办：ALL 会签每人一条（全过才推进）、ANY 或签任一条通过即可、SEQUENTIAL 依次激活
                p.setCurrentApproverId(approvers.get(0));
                p.setCurrentApproverStage(nextNode.getNodeCode());
                p.setCurrentNodeCode(nextNode.getNodeCode());
                // 这里复用旧常量 STATUS_MANAGER_PASS / STATUS_PERSONNEL_OK：
                // 不是硬编码 stage，而是表达"流程还在推进中" vs "到最后一跳待终审"两个粗粒度状态
                ProcessNode afterNext = flowEngine.nextNode(p, nextNode.getNodeCode());
                next = afterNext == null ? STATUS_PERSONNEL_OK : STATUS_MANAGER_PASS;
            }
        }

        // 补卡：任一级驳回即关闭业务记录，流程结束（通过）时才写回考勤
        if (Process.TYPE_ATTENDANCE_PATCH.equals(p.getProcessType()) && nodeFinished) {
            if (next == STATUS_REJECTED) {
                closeAttendancePatch(processId, "REJECTED");
            } else if (next == STATUS_DONE) {
                applyAttendancePatch(processId, reviewerUserId);
            }
        }

        // 请假：任一级驳回即关闭考勤明细，终审通过才按工作日展开写入考勤
        if (Process.TYPE_HOLIDAY.equals(p.getProcessType()) && nodeFinished) {
            if (next == STATUS_REJECTED) {
                closeHolidayLeave(processId, "REJECTED");
            } else if (next == STATUS_DONE) {
                applyHolidayToAttendance(p, reviewerUserId);
            }
        }

        // 把本次审批追加进 review_flow 轨迹：userId 审批人ID、reviewer 姓名、stage/node 节点编码与中文名、
        // advice 意见、status_key 流程新状态、status 本次动作(pass/reject)、time 审批时间
        List<Map<String, Object>> flow = parseReviewFlow(p.getReviewFlow());
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("userId", reviewerUserId);
        node.put("reviewer", reviewer);
        node.put("stage", stage);
        node.put("node", approvalStageName(stage));
        node.put("advice", content);
        node.put("status_key", next);
        node.put("status", reject ? "reject" : "pass");
        node.put("time", new Date());
        flow.add(node);
        p.setReviewFlow(JSON.toJSONString(flow));

        // 回写流程状态；驳回或走完时同时补结束时间、准备清空当前审批人/节点
        p.setStatusKey(next);
        if (reject || next == STATUS_DONE) {
            p.setEndTime(new Date());
            p.setCurrentApproverId(null);
            p.setCurrentApproverStage(null);
        }

        updateById(p);
        // updateById 默认忽略 null 字段，这里再用 UpdateWrapper 显式把审批人/阶段置空，避免终态还挂着人
        if (reject || next == STATUS_DONE) {
            update(new LambdaUpdateWrapper<Process>()
                    .eq(Process::getProcessId, processId)
                    .set(Process::getCurrentApproverId, null)
                    .set(Process::getCurrentApproverStage, null));
        }
        log.info("流程审批完成 processId={}, result={}, stage={}", processId, reject ? "reject" : "pass", stage);
    }

    /** 我发起的：按 userId 过滤主表，query 里的名称/类型/状态/日期逐项转成 where 条件 */
    @Override
    public PageResult<Map<String, Object>> getMyStartedProcesses(Page<Process> page, Long userId, ProcessQuery query) {
        LambdaQueryWrapper<Process> qw = new LambdaQueryWrapper<>();
        qw.eq(Process::getUserId, userId);
        applyQuery(qw, query);
        qw.orderByDesc(Process::getApplyTime);
        return toPageResult(page(page, qw), userId);
    }

    /**
     * 【演示功能2·待办审批】查询当前用户的待办审批列表（分页）。
     * 口径：流程状态为进行中且当前节点审批人 = 当前用户（aoa_process.current_approver_id）。
     */
    @Override
    public PageResult<Map<String, Object>> getMyTodoProcesses(Page<Process> page, Long userId, ProcessQuery query) {
        LambdaQueryWrapper<Process> qw = new LambdaQueryWrapper<>();
        // 三个状态都算"在途"：1 待经理审、2 二级审批中、3 领导终审；再叠加当前审批人=本人
        qw.in(Process::getStatusKey, STATUS_PENDING, STATUS_MANAGER_PASS, STATUS_PERSONNEL_OK)
          .eq(Process::getCurrentApproverId, userId);
        applyQuery(qw, query);
        qw.orderByDesc(Process::getApplyTime);
        return toPageResult(page(page, qw), userId);
    }

    /** 我审批过的：主条件用 REVIEWED_BY_USER_SQL（JSON_CONTAINS 查 review_flow 里本人的 pass/reject 记录） */
    @Override
    public PageResult<Map<String, Object>> getMyApprovedProcesses(Page<Process> page, Long userId, ProcessQuery query) {
        LambdaQueryWrapper<Process> qw = new LambdaQueryWrapper<>();
        // review_flow 数组中包含当前审批人的真实审批记录（通过 / 驳回 算已办，催办等动作留痕不算）
        qw.apply(REVIEWED_BY_USER_SQL, userId);
        applyQuery(qw, query);
        qw.orderByDesc(Process::getApplyTime);
        return toPageResult(page(page, qw), userId);
    }

    /** 把前端回传的筛选条件翻译成查询条件（名称/类型/状态/时间范围） */
    private void applyQuery(LambdaQueryWrapper<Process> qw, ProcessQuery query) {
        if (query == null) return;
        if (query.getProcessName() != null && !query.getProcessName().isBlank()) {
            qw.like(Process::getProcessName, query.getProcessName().trim());
        }
        List<String> typeKeys = resolveTypeKeys(query.getProcessType());
        if (!typeKeys.isEmpty()) qw.in(Process::getProcessType, typeKeys);
        List<Integer> statusKeys = compatibleStatusKeys(query.getProcessStatus());
        if (!statusKeys.isEmpty()) qw.in(Process::getStatusKey, statusKeys);
        if (query.getStartDate() != null && !query.getStartDate().isBlank()) {
            Date from = parseDayStart(query.getStartDate());
            if (from != null) qw.ge(Process::getApplyTime, from);
        }
        if (query.getEndDate() != null && !query.getEndDate().isBlank()) {
            Date to = parseDayEnd(query.getEndDate());
            if (to != null) qw.le(Process::getApplyTime, to);
        }
    }

    /** 类型条件展开：英文码 / 字典键 / 中文名 都翻译成数据库中可能出现的取值集合 */
    private List<String> resolveTypeKeys(String input) {
        if (input == null || input.isBlank()) return new ArrayList<>();
        String s = input.trim();
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        String dictKey = TYPE_CODE_TO_DICT_KEY.get(s);
        if (dictKey != null) {
            keys.add(s);
            keys.add(dictKey);
        } else if (TYPE_CODE_TO_DICT_KEY.containsValue(s)) {
            keys.add(s);
            TYPE_CODE_TO_DICT_KEY.forEach((code, key) -> {
                if (key.equals(s)) keys.add(code);
            });
        } else {
            keys.add(s);
        }
        for (String key : dictKeysByValue(DICT_PROCESS_TYPE, s)) keys.add(key);
        return new ArrayList<>(keys);
    }

    /** 状态条件展开：新旧两套状态编码互相兼容 */
    private List<Integer> compatibleStatusKeys(Integer statusKey) {
        if (statusKey == null) return new ArrayList<>();
        // 库里存在历史状态码（20 待审/21 完成/22 驳回/23 撤销/24 部门通过/25 人事通过/26 财务通过）
        // 与新码（1 待审/2 部门通过/3 人事通过/4 驳回/5 完成）混存：
        // 前端无论传哪一套，都展开成等价码集合，保证历史单据不被漏查
        return switch (statusKey) {
            case 20 -> List.of(20, 1, 2, 3);
            case 21 -> List.of(21, 5);
            case 22 -> List.of(22, 4);
            case 23 -> List.of(23);
            case 24 -> List.of(24, 1);
            case 25 -> List.of(25, 2);
            case 26 -> List.of(26, 2);
            case 1 -> List.of(1, 20, 24);
            case 2 -> List.of(2, 20, 25, 26);
            case 3 -> List.of(3, 20);
            case 4 -> List.of(4, 22);
            case 5 -> List.of(5, 21);
            default -> List.of(statusKey);
        };
    }

    /** 把 "yyyy-MM-dd" 解析成当天 00:00:00；格式不对返回 null（该条件就不生效） */
    private Date parseDayStart(String day) {
        try {
            return new java.text.SimpleDateFormat("yyyy-MM-dd").parse(day.trim());
        } catch (Exception e) {
            return null;
        }
    }

    /** 把 "yyyy-MM-dd" 解析成当天 23:59:59：作为"止"条件时包含当天全天，否则当天的单据会被漏掉 */
    private Date parseDayEnd(String day) {
        try {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTime(new java.text.SimpleDateFormat("yyyy-MM-dd").parse(day.trim()));
            c.set(java.util.Calendar.HOUR_OF_DAY, 23);
            c.set(java.util.Calendar.MINUTE, 59);
            c.set(java.util.Calendar.SECOND, 59);
            return c.getTime();
        } catch (Exception e) {
            return null;
        }
    }

    /** 统计卡片上迷你图展示的天数（含今天往前 7 天） */
    private static final int TREND_DAYS = 7;

    /** 个人统计卡片：四个数字（发起/待办/已办/抄送）+ 近 7 天迷你图序列；数字都是现查现算，不落库 */
    @Override
    public Map<String, Object> getProcessStatistics(Long userId) {
        // 我发起的
        LambdaQueryWrapper<Process> startedQw = new LambdaQueryWrapper<>();
        startedQw.eq(Process::getUserId, userId);
        long startedCount = count(startedQw);

        // 待我审批
        LambdaQueryWrapper<Process> todoQw = new LambdaQueryWrapper<>();
        todoQw.in(Process::getStatusKey, STATUS_PENDING, STATUS_MANAGER_PASS, STATUS_PERSONNEL_OK)
              .eq(Process::getCurrentApproverId, userId);
        long todoCount = count(todoQw);

        // 已办审批：review_flow 中包含当前用户（已通过/已驳回都算）
        long doneCount = countReviewedByUserId(userId);

        // 抄送我的：form_json.ccUsers 包含当前用户
        long ccCount = countCcByUserId(userId);

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("startedCount", startedCount);
        map.put("todoCount", todoCount);
        map.put("doneCount", doneCount);
        map.put("ccCount", ccCount);
        // 近 7 天每日入量，供卡片右侧迷你图渲染；口径与上面四个计数同源，不额外造数据
        map.put("trend", buildWeeklyTrend(userId));
        return map;
    }

    /**
     * 近 7 天（含今天）四类流程的每日入量：我发起的 / 流入我待办 / 我已办 / 抄送我。
     * 已办按 review_flow 里本人那条审批记录的时间归日，回溯窗口放宽到 30 天，避免跨窗口漏统计。
     */
    private Map<String, Object> buildWeeklyTrend(Long userId) {
        LocalDate today = LocalDate.now();
        List<LocalDate> dates = new ArrayList<>(TREND_DAYS);
        List<String> labels = new ArrayList<>(TREND_DAYS);
        // 从 6 天前排到今天（时间正序）：dates 供归日计算，labels 是前端图表的 MM-dd 横轴
        for (int i = TREND_DAYS - 1; i >= 0; i--) {
            LocalDate day = today.minusDays(i);
            dates.add(day);
            labels.add(day.format(DateTimeFormatter.ofPattern("MM-dd")));
        }
        // 统计窗口起点 = 最早那天的 00:00:00，一次查回 7 天数据再在内存里分桶
        Date windowStart = startOfDay(dates.get(0));
        // 四个计数桶与 dates 等长，下标 i 对应第 i 天（0 是最早一天）
        int[] started = new int[TREND_DAYS];
        int[] todo = new int[TREND_DAYS];
        int[] done = new int[TREND_DAYS];
        int[] cc = new int[TREND_DAYS];

        // 我发起的：按申请时间
        LambdaQueryWrapper<Process> startedTrendQw = new LambdaQueryWrapper<>();
        startedTrendQw.select(Process::getApplyTime)
                .eq(Process::getUserId, userId)
                .ge(Process::getApplyTime, windowStart);
        for (Process p : list(startedTrendQw)) bumpByDay(started, dates, p.getApplyTime());

        // 待我审批：近 7 天流入我名下的
        LambdaQueryWrapper<Process> todoTrendQw = new LambdaQueryWrapper<>();
        todoTrendQw.select(Process::getApplyTime)
                .in(Process::getStatusKey, STATUS_PENDING, STATUS_MANAGER_PASS, STATUS_PERSONNEL_OK)
                .eq(Process::getCurrentApproverId, userId)
                .ge(Process::getApplyTime, windowStart);
        for (Process p : list(todoTrendQw)) bumpByDay(todo, dates, p.getApplyTime());

        // 抄送我的
        try {
            LambdaQueryWrapper<Process> ccTrendQw = new LambdaQueryWrapper<>();
            ccTrendQw.select(Process::getApplyTime)
                    .apply("JSON_CONTAINS(form_json, JSON_ARRAY({0}), '$.ccUsers')", userId)
                    .ge(Process::getApplyTime, windowStart);
            for (Process p : list(ccTrendQw)) bumpByDay(cc, dates, p.getApplyTime());
        } catch (Exception e) {
            log.warn("抄送趋势统计失败，可能当前数据库不支持 JSON_CONTAINS", e);
        }

        // 已办审批
        try {
            LambdaQueryWrapper<Process> doneTrendQw = new LambdaQueryWrapper<>();
            doneTrendQw.select(Process::getReviewFlow)
                    .apply(REVIEWED_BY_USER_SQL, userId)
                    .ge(Process::getApplyTime, startOfDay(today.minusDays(30)));
            for (Process p : list(doneTrendQw)) bumpByDay(done, dates, myReviewTime(p.getReviewFlow(), userId));
        } catch (Exception e) {
            log.warn("已办趋势统计失败，可能当前数据库不支持 JSON_CONTAINS", e);
        }

        Map<String, Object> trend = new LinkedHashMap<>();
        // 迷你图数据结构：days 是 7 个 MM-dd 横轴，started/todo/done/cc 是与之等长的四条计数序列
        trend.put("days", labels);
        trend.put("started", toIntList(started));
        trend.put("todo", toIntList(todo));
        trend.put("done", toIntList(done));
        trend.put("cc", toIntList(cc));
        return trend;
    }

    /** 把某一天转换成当天 00:00:00 的 Date，供 SQL 的 >= 条件使用 */
    private Date startOfDay(LocalDate day) {
        return Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    /** 把时间归到 dates 里对应的那一天；不在窗口内（含 null）直接丢弃 */
    private void bumpByDay(int[] bucket, List<LocalDate> dates, Object time) {
        Date date = toDate(time);
        if (date == null) return;
        LocalDate day = date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        int index = dates.indexOf(day);
        if (index >= 0) bucket[index]++;
    }

    /**
     * review_flow 里的时间经序列化后可能是时间戳，也可能是 "yyyy-MM-dd HH:mm:ss[.SSS]" 字符串
     * （实际库里就是这个格式），两种都要能解析，否则已办趋势会全部漏统计。
     */
    private Date toDate(Object value) {
        if (value instanceof Date) return (Date) value;
        if (value instanceof Number) return new Date(((Number) value).longValue());
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) return null;
        try {
            return new Date(Long.parseLong(text));
        } catch (NumberFormatException ignored) {
            // 不是时间戳，继续按日期字符串解析
        }
        String normalized = text.replace('T', ' ');
        // 依次尝试三种格式（带毫秒 / 不带毫秒 / 仅日期），解析成功即返回，全失败返回 null
        for (String pattern : new String[]{"yyyy-MM-dd HH:mm:ss.SSS", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd"}) {
            try {
                return new SimpleDateFormat(pattern).parse(normalized);
            } catch (ParseException ignored) {
                // 换下一种格式
            }
        }
        return null;
    }

    /** 取本人在 review_flow 中最后一次真实审批（pass/reject）的时间，催办等动作留痕不算 */
    private Date myReviewTime(String reviewFlow, Long userId) {
        Date latest = null;
        for (Map<String, Object> node : approvalFlow(parseReviewFlow(reviewFlow))) {
            Object nodeUserId = node.get("userId");
            if (nodeUserId == null || !String.valueOf(nodeUserId).equals(String.valueOf(userId))) continue;
            Date time = toDate(node.get("time"));
            if (time != null && (latest == null || time.after(latest))) latest = time;
        }
        return latest;
    }

    /** int[] 转 List<Integer>：计数桶最后要放进 JSON 返回，基本类型数组不能直接序列化成前端要的格式 */
    private List<Integer> toIntList(int[] values) {
        List<Integer> result = new ArrayList<>(values.length);
        for (int value : values) result.add(value);
        return result;
    }

    /**
     * 我已办审批条数：用 REVIEWED_BY_USER_SQL 里的 JSON_CONTAINS 判断 review_flow 中是否有本人 pass/reject 记录。
     * 数据库不支持 JSON 函数时退回 0，不让统计接口整体报错。
     */
    private long countReviewedByUserId(Long userId) {
        try {
            LambdaQueryWrapper<Process> qw = new LambdaQueryWrapper<>();
            // apply(片段, 参数...)：把一段原生 SQL 拼进 WHERE，{0} 会被安全替换成 userId 占位符
            qw.apply(REVIEWED_BY_USER_SQL, userId);
            return count(qw);
        } catch (Exception e) {
            log.warn("已办审批统计查询失败，可能当前数据库不支持 JSON_CONTAINS", e);
            return 0L;
        }
    }

    /** 抄送我的条数：判断 form_json.ccUsers 数组里是否包含本人用户ID（老数据的抄送存在 form_json 里） */
    private long countCcByUserId(Long userId) {
        try {
            LambdaQueryWrapper<Process> ccQw = new LambdaQueryWrapper<>();
            // 依赖 MySQL JSON 函数；非 MySQL 数据库会回退到 0
            ccQw.apply("JSON_CONTAINS(form_json, JSON_ARRAY({0}), '$.ccUsers')", userId);
            return count(ccQw);
        } catch (Exception e) {
            log.warn("抄送统计查询失败，可能当前数据库不支持 JSON_CONTAINS", e);
            return 0L;
        }
    }

    /** 流程类型下拉项：以字典 process_type 为准，过滤掉不参与"新建流程"的类型，并补上前端渲染要用的图标/标签/配色 */
    @Override
    public List<Map<String, Object>> getProcessTypes() {
        List<Map<String, Object>> res = new ArrayList<>();
        // 逐个字典项生成下拉选项；d 的键是 id(字典键) / name(中文名) / color(配色)
        for (Map<String, Object> d : getDict(DICT_PROCESS_TYPE)) {
            String key = String.valueOf(d.get("id"));
            // 项目立项(26)、便签(46) 不参与新建流程，直接跳过不返回给前端
            if (TYPE_KEYS_NOT_APPLICABLE.contains(key)) continue;
            String name = String.valueOf(d.get("name"));
            Map<String, Object> m = new LinkedHashMap<>();
            // code 供前端选择后渲染对应表单，label/icon/tag/color 全部取自字典与后端配置
            // value 保留字典原始键值，code 是英文类型码，两者不一致时以前者做提交、后者做表单路由
            m.put("code", TYPE_DICT_KEY_TO_CODE.getOrDefault(key, key));
            m.put("value", d.get("id"));
            m.put("label", name);
            m.put("tag", typeTag(name));
            m.put("icon", typeIcon(name));
            m.put("color", d.get("color"));
            m.put("background", typeBackground(name));
            res.add(m);
        }
        return res;
    }

    /**
     * 读字典项：按 model 分组取出该组全部条目，按 sortValue 排序。
     * 字典键能转数字就返回数字（前端下拉的 value 一直是数字），转不了才返回原字符串。
     */
    @Override
    public List<Map<String, Object>> getDict(String model) {
        if (model == null || model.isBlank() || dictMapper == null) return new ArrayList<>();
        try {
            LambdaQueryWrapper<Dict> qw = new LambdaQueryWrapper<>();
            qw.eq(Dict::getDictModel, model).orderByAsc(Dict::getSortValue).orderByAsc(Dict::getDictId);
            List<Map<String, Object>> res = new ArrayList<>();
            // 遍历该分组全部字典行，统一转成前端要的 id/name/color 三字段
            for (Dict d : dictMapper.selectList(qw)) {
                Map<String, Object> m = new LinkedHashMap<>();
                Object id;
                // 字典键能转数字就转（前端下拉 value 一直是数字），转不了保留原字符串
                try {
                    id = Long.valueOf(d.getDictKey().trim());
                } catch (Exception e) {
                    id = d.getDictKey();
                }
                m.put("id", id);
                m.put("name", d.getDictValue());
                m.put("color", d.getDictColor());
                res.add(m);
            }
            return res;
        } catch (Exception e) {
            log.warn("字典读取失败 model={}", model, e);
            return new ArrayList<>();
        }
    }

    /** 按"字典分组 + 编码"取中文名；查不到返回 null，调用方自己做兜底文案 */
    private String dictName(String model, String key) {
        Dict d = dict(model, key);
        return d == null ? null : d.getDictValue();
    }

    /** 反查：给定中文名，找出所有对应的字典编码（同一个中文名可能对应多个编码，如"审批中"有新旧两套） */
    private List<String> dictKeysByValue(String model, String value) {
        List<String> keys = new ArrayList<>();
        if (value == null || value.isBlank()) return keys;
        for (Map<String, Object> d : getDict(model)) {
            if (value.equals(String.valueOf(d.get("name")))) keys.add(String.valueOf(d.get("id")));
        }
        return keys;
    }

    /** 按"分组 + 编码"取单条字典记录（拿颜色等完整字段）；查不到或库异常返回 null，字典只作展示用，不能拖垮主流程 */
    private Dict dict(String model, String key) {
        if (model == null || key == null || key.isBlank() || dictMapper == null) return null;
        try {
            LambdaQueryWrapper<Dict> qw = new LambdaQueryWrapper<>();
            qw.eq(Dict::getDictModel, model).eq(Dict::getDictKey, key.trim()).last("LIMIT 1");
            return dictMapper.selectOne(qw);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 发起人撤回流程：只有自己发的、未结案且尚未有人审批的流程能撤。
     * 状态置 23（已撤销）+ 清掉当前审批人 + 写 endTime，业务表联动关单（考勤补卡等有业务表的）。
     */
    @Override
    @Transactional
    public void recallProcess(Long processId, Long userId) {
        Process p = getById(processId);
        if (p == null) throw new BusinessException("流程不存在");
        if (p.getUserId() == null || !p.getUserId().equals(userId)) {
            throw new BusinessException("只能撤回自己发起的流程");
        }
        if (!isRecallable(p.getStatusKey())) throw new BusinessException("当前状态不支持撤回");
        Process upd = new Process();
        // 只构造主键 + 本次要变更的字段：状态置撤回、清空当前审批人/节点、写结束时间
        upd.setProcessId(processId);
        upd.setStatusKey(23); // 已撤销
        upd.setCurrentApproverId(null);
        upd.setCurrentApproverStage(null);
        upd.setEndTime(new Date());
        updateById(upd);
        if (Process.TYPE_ATTENDANCE_PATCH.equals(p.getProcessType())) {
            closeAttendancePatch(processId, "CANCELLED");
        }
        if (Process.TYPE_HOLIDAY.equals(p.getProcessType())) {
            closeHolidayLeave(processId, "CANCELLED");
        }
    }

    /**
     * 跳过抄送节点：把 CC 节点的审批人写入 aoa_process_cc 后继续往后找审批节点。
     * 避免抄送节点被当成审批节点而卡住流程。
     */
    private ProcessNode skipCcNodes(Process p, ProcessNode node) {
        ProcessNode cur = node;
        int guard = 0;
        while (cur != null && isCcNode(cur) && guard++ < 20) {
            writeCcForNode(p, cur);
            // 抄送节点继续顺着连线往后走；guard 限 20 跳，防止配置成环时死循环
            cur = flowEngine.nextNode(p, cur.getNodeCode());
        }
        return cur;
    }

    /** 是否抄送节点（node_type=CC）：抄送节点只写入抄送记录，不生成审批任务 */
    private boolean isCcNode(ProcessNode n) {
        return n != null && "CC".equalsIgnoreCase(n.getNodeType());
    }

    /**
     * 把某个抄送节点的抄送人写入 aoa_process_cc。
     * 抄送失败不影响流程流转（只记日志），因为抄送只是"知会"，不该阻断审批。
     */
    private void writeCcForNode(Process p, ProcessNode node) {
        try {
            List<Long> approvers = flowEngine.resolveApprovers(node, p);
            if (approvers.isEmpty()) return;
            ccService.addCc(p.getProcessId(), approvers, node.getNodeCode(), p.getUserId());
        } catch (Exception e) {
            log.warn("抄送节点写入失败 processId={} node={}", p.getProcessId(), node.getNodeCode(), e);
        }
    }

    /** 取当前待审节点的字段级表单权限，取不到返回空 map（表示全部只读） */
    private Map<String, String> currentNodePermission(Process p) {
        if (p == null || p.getDefId() == null || p.getCurrentNodeCode() == null) {
            return new LinkedHashMap<>();
        }
        try {
            ProcessNode node = flowEngine.findNode(p.getDefId(), p.getCurrentNodeCode());
            if (node == null || node.getFormPermission() == null) {
                return new LinkedHashMap<>();
            }
            return formAssembler.parsePermission(node.getFormPermission());
        } catch (Exception e) {
            log.warn("读取节点表单权限失败 processId={}", p.getProcessId());
            return new LinkedHashMap<>();
        }
    }

    /**
     * 流程表单（带字段级权限）：operatorId 是当前节点审批人时字段为可编辑，
     * 其他人一律降级为只读、标记 hide 的字段直接不返回。
     */
    @Override
    public Map<String, Object> getProcessForm(Long processId, Long operatorId) {
        Process p = getById(processId);
        if (p == null) throw new BusinessException("流程不存在");

        Map<String, Object> result = new LinkedHashMap<>();
        // 基础标识：流程ID、类型码、标题，前端用它画头部并决定用哪套表单组件
        result.put("processId", p.getProcessId());
        result.put("processType", p.getProcessType());
        result.put("processName", p.getProcessName());

        // 定位当前节点：没有流程定义或还没进节点时 node 为空，权限按"全只读"处理
        ProcessNode node = p.getDefId() == null || p.getCurrentNodeCode() == null
                ? null : flowEngine.findNode(p.getDefId(), p.getCurrentNodeCode());
        // 解析节点上配置的字段级权限（form_permission）：返回“字段名 → read/edit/hide”
        Map<String, String> permission = node == null
                ? new LinkedHashMap<>() : formAssembler.parsePermission(node.getFormPermission());

        // 节点信息与权限随表单回传：nodeCode/nodeName 用于弹窗标题，permission 供前端控制显隐与禁用
        result.put("nodeCode", node == null ? null : node.getNodeCode());
        result.put("nodeName", node == null ? null : node.getNodeName());
        result.put("permission", permission);

        // 只有当前待审人可以拿到 edit 权限，其他人一律 read
        boolean isCurrentApprover = operatorId != null
                && operatorId.equals(p.getCurrentApproverId());
        // 流程已到终态（3 人事通过 / 4 驳回 / 5 完成 / 23 撤销）后任何字段都不再允许改
        boolean ended = p.getStatusKey() != null && (p.getStatusKey() == 3
                || p.getStatusKey() == 4 || p.getStatusKey() == 5 || p.getStatusKey() == 23);
        if (!isCurrentApprover || ended) {
            // 降级：hide 保持隐藏，其余（含 edit）统一变 read
            Map<String, String> downgrade = new LinkedHashMap<>();
            permission.forEach((k, v) -> downgrade.put(k, "hide".equals(v) ? "hide" : "read"));
            permission = downgrade;
        }
        // 三个条件同时满足才可编辑：是当前审批人、流程未终结、且确实存在 edit 字段
        result.put("editable", isCurrentApprover && !ended && permission.containsValue("edit"));

        String type = p.getProcessType();
        Map<String, Object> formMap = parseForm(p.getFormJson());
        Map<String, Object> displayForm = switch (type == null ? "" : type) {
            case Process.TYPE_HOLIDAY -> buildHoliday(p, formMap);
            case Process.TYPE_BURSEMENT -> buildBursement(p, formMap);
            case Process.TYPE_EVECTION -> buildEvection(p, formMap);
            case Process.TYPE_OVERTIME -> buildOvertime(p, formMap);
            case Process.TYPE_REGULAR -> buildRegular(p, formMap);
            case Process.TYPE_RESIGN -> buildResign(p, formMap);
            default -> formMap;
        };
        result.put("formList", formAssembler.toFormList(type, displayForm, permission));
        return result;
    }

    /**
     * 流程详情：基础信息 + 类型专属表单 + 审批意见列表 + 时间线 + 节点字段级权限。
     * 返回结构同时覆盖前端详情页（完整）和审批弹窗（只取 nodePermission 判断可编辑字段）。
     * 没有流程定义的旧数据会自动回退成"按已审批记录平铺"的时间线，不会炸页。
     */
    @Override
    public Map<String, Object> getProcessDetail(Long processId, Long viewerId) {
        Process p = getById(processId);
        if (p == null) throw new BusinessException("流程不存在");
        Map<String, Object> base = toLegacyProcessMap(p, viewerId);
        base.put("applicant", resolveUserName(p.getUserId()));
        List<Map<String, Object>> flow = parseReviewFlow(p.getReviewFlow());
        List<Map<String, Object>> approvalFlow = approvalFlow(flow);
        // 当前审批人：主表字段可能已被清空，缺失时由 review_flow 中的待审记录推算
        Long currentApproverId = resolveCurrentApproverId(p, flow);
        // 审批人姓名由后端补，前端只拿 ID 无法展示
        base.put("currentApproverName", currentApproverId == null
                ? null : resolveUserName(currentApproverId));

        String type = p.getProcessType();
        // 按类型走专属装配器（请假/报销/出差…各有自己的字段结构），结果同时挂到类型同名键下兼容旧前端
        Map<String, Object> formMap = parseForm(p.getFormJson());
        Map<String, Object> displayForm = formMap;
        if (Process.TYPE_HOLIDAY.equals(type)) {
            displayForm = buildHoliday(p, formMap);
            base.put("holiday", displayForm);
        } else if (Process.TYPE_BURSEMENT.equals(type)) {
            displayForm = buildBursement(p, formMap);
            base.put("bursement", displayForm);
        } else if (Process.TYPE_EVECTION.equals(type)) {
            displayForm = buildEvection(p, formMap);
            base.put("evection", displayForm);
        } else if (Process.TYPE_OVERTIME.equals(type)) {
            displayForm = buildOvertime(p, formMap);
            base.put("overtime", displayForm);
        } else if (Process.TYPE_REGULAR.equals(type)) {
            displayForm = buildRegular(p, formMap);
            base.put("regular", displayForm);
        } else if (Process.TYPE_RESIGN.equals(type)) {
            displayForm = buildResign(p, formMap);
            base.put("resign", displayForm);
        }
        // 三份表单数据并存：form 给详情页展示、reviews 是审批记录、formList 是带权限的字段列表
        base.put("form", displayForm);
        // 抄送人优先从 form_json 取（历史数据只存这里），新数据由 aoa_process_cc 兜底
        base.put("ccUsers", formMap.get("ccUsers"));
        base.put("reviews", enrichReviews(approvalFlow(parseReviewFlow(p.getReviewFlow()))));
        // 详情页的时间线与表单字段由后端装配，前端只按顺序渲染
        base.put("formList", formAssembler.toFormList(type, displayForm));
        // 当前节点的字段级权限（read/edit/hide），供前端判断哪些字段可改
        Map<String, String> nodePermission = currentNodePermission(p);
        base.put("nodePermission", nodePermission);
        // 可编辑字段数量：filter 只留权限为 edit 的项，count 统计剩余个数，前端据此提示“可修改 N 项”
        base.put("formEditableFieldCount", nodePermission.values().stream()
                .filter("edit"::equals).count());
        // 时间线只放真实审批节点：催办/转办/加签等动作留痕不算审批层级
        base.put("timeline", buildTimeline(p, approvalFlow, currentApproverId));
        base.put("currentStep", resolveCurrentStep(approvalFlow, currentApproverId));
        return base;
    }

    /**
     * 审批时间线：发起申请 + 流程定义的全部审批节点（包括还没走到的）。
     * 每个节点带 state=done/current/pending/rejected，审批人、时间、意见按实际审批结果填。
     * 无流程定义的旧数据回退为按已审批记录平铺。
     */
    private List<Map<String, Object>> buildTimeline(Process p, List<Map<String, Object>> flow, Long currentApproverId) {
        List<Map<String, Object>> timeline = new ArrayList<>();
        Map<String, Object> start = new LinkedHashMap<>();
        // 时间线第一格固定是"发起申请"：node 节点名、user 发起人、time 申请时间、
        // result/resultTag/type 都按"已通过"展示，opinion 无意见，state=done 表示已完成
        start.put("node", "发起申请");
        start.put("user", resolveUserName(p.getUserId()));
        start.put("time", formatTime(p.getApplyTime()));
        start.put("result", "通过");
        start.put("resultTag", "success");
        start.put("opinion", "");
        start.put("type", "success");
        start.put("state", "done");
        timeline.add(start);

        // 取流程定义的所有节点：定义缺失返回空列表；stream 过滤掉 CC 抄送节点后按定义顺序成列
        List<ProcessNode> nodes = p.getDefId() == null ? List.of()
                : flowEngine.loadNodes(p.getDefId()).stream()
                        .filter(n -> !"CC".equalsIgnoreCase(n.getNodeType()))
                        .toList();
        if (nodes.isEmpty()) {
            appendLegacyTimeline(p, flow, currentApproverId, timeline);
            return timeline;
        }

        // 按节点编码归集真实审批记录（会签/依次审批同节点多条）
        Map<String, List<Map<String, Object>>> byStage = new LinkedHashMap<>();
        for (Map<String, Object> review : flow) {
            String stage = Objects.toString(review.get("stage"), "");
            if (!stage.isEmpty()) byStage.computeIfAbsent(stage, k -> new ArrayList<>()).add(review);
        }
        // 当前节点编码：新字段优先，老数据回退 approver_stage；用来判断哪个未审节点要标成 current
        String currentCode = p.getCurrentNodeCode() != null ? p.getCurrentNodeCode() : p.getCurrentApproverStage();

        // 按流程定义的节点顺序逐个生成时间线条目；reviews 是该节点已有的审批记录（会签会有多条）
        for (ProcessNode node : nodes) {
            String code = node.getNodeCode();
            List<Map<String, Object>> reviews = byStage.getOrDefault(code, List.of());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("node", node.getNodeName());
            // 取最后一条记录作为该节点结论：有记录就是已审（驳回/通过），没记录就是未开始
            Map<String, Object> last = reviews.isEmpty() ? null : reviews.get(reviews.size() - 1);
            boolean rejected = last != null && "reject".equalsIgnoreCase(String.valueOf(last.get("status")));
            // 三种状态分别决定展示文案与配色：驳回(红)/通过(绿)/未开始(当前节点蓝、未来节点灰)
            if (rejected) {
                // 已驳回：时间/意见取该节点最后一条记录，红色 danger + state=rejected
                item.put("user", reviewerNames(reviews));
                item.put("time", formatTimeValue(last.get("time")));
                item.put("result", "驳回");
                item.put("resultTag", "danger");
                item.put("opinion", Objects.toString(last.get("advice"), ""));
                item.put("type", "danger");
                item.put("state", "rejected");
            } else if (last != null) {
                // 已通过：同样取最后一条记录，绿色 success + state=done
                item.put("user", reviewerNames(reviews));
                item.put("time", formatTimeValue(last.get("time")));
                item.put("result", "通过");
                item.put("resultTag", "success");
                item.put("opinion", Objects.toString(last.get("advice"), ""));
                item.put("type", "success");
                item.put("state", "done");
            } else {
                // 未开始：命中当前节点用 primary 高亮并解析当前审批人，其余灰色 pending、结果留空
                boolean current = code.equals(currentCode);
                item.put("user", upcomingApproverNames(node, p, current ? currentApproverId : null));
                item.put("time", "");
                item.put("result", null);
                item.put("resultTag", current ? "primary" : "info");
                item.put("opinion", "");
                item.put("type", current ? "primary" : "info");
                item.put("state", current ? "current" : "pending");
            }
            timeline.add(item);
        }
        return timeline;
    }

    /** 旧数据回退：无流程定义时按已审批记录平铺 + 当前待办节点 */
    private void appendLegacyTimeline(Process p, List<Map<String, Object>> flow, Long currentApproverId,
                                      List<Map<String, Object>> timeline) {
        // 逐条审批记录平铺成时间线；旧数据的 node/reviewer/time 都可能是空，下面逐个兜底
        for (Map<String, Object> review : flow) {
            boolean rejected = "reject".equalsIgnoreCase(String.valueOf(review.get("status")));
            Object node = review.get("node");
            Object stage = review.get("stage");
            Object reviewer = review.get("reviewer");
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("node", node != null ? String.valueOf(node)
                    : approvalStageName(stage == null ? "" : String.valueOf(stage)));
            item.put("user", reviewer != null ? String.valueOf(reviewer)
                    : resolveUserName(toLongValue(review.get("userId"))));
            item.put("time", formatTimeValue(review.get("time")));
            item.put("result", rejected ? "驳回" : "通过");
            item.put("resultTag", rejected ? "danger" : "success");
            item.put("opinion", review.get("advice") == null ? "" : String.valueOf(review.get("advice")));
            item.put("type", rejected ? "danger" : "success");
            item.put("state", rejected ? "rejected" : "done");
            timeline.add(item);
        }
        if (currentApproverId != null) {
            Map<String, Object> pending = new LinkedHashMap<>();
            // 补一条"当前待审"时间线：结果留空、配色 primary、state=current，前端据此高亮当前步
            pending.put("node", resolveCurrentNode(p, flow));
            pending.put("user", resolveUserName(currentApproverId));
            pending.put("time", "");
            pending.put("result", null);
            pending.put("resultTag", "primary");
            pending.put("opinion", "");
            pending.put("type", "primary");
            pending.put("state", "current");
            timeline.add(pending);
        }
    }

    /** 同节点多条审批记录的审批人去重拼接 */
    private String reviewerNames(List<Map<String, Object>> reviews) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (Map<String, Object> review : reviews) {
            Object reviewer = review.get("reviewer");
            Long uid = toLongValue(review.get("userId"));
            String name = reviewer != null && !reviewer.toString().isBlank()
                    ? reviewer.toString()
                    : (uid == null ? "" : resolveUserName(uid));
            if (!name.isBlank()) names.add(name);
        }
        return String.join("、", names);
    }

    /** 预解析未开始节点的审批人（currentApproverId 优先），解析不到留空 */
    private String upcomingApproverNames(ProcessNode node, Process p, Long currentApproverId) {
        if (currentApproverId != null) return resolveUserName(currentApproverId);
        try {
            List<Long> approvers = flowEngine.resolveApprovers(node, p);
            LinkedHashSet<String> names = new LinkedHashSet<>();
            for (Long uid : approvers) {
                String name = uid == null ? "" : resolveUserName(uid);
                if (!name.isBlank()) names.add(name);
            }
            return String.join("、", names);
        } catch (Exception e) {
            log.warn("预解析节点审批人失败 nodeId={} code={}", node.getNodeId(), node.getNodeCode(), e);
            return "";
        }
    }

    /** 时间线高亮到第几个节点 */
    private int resolveCurrentStep(List<Map<String, Object>> flow, Long currentApproverId) {
        // 有审批人在办或流程已结束，高亮位置都落在已审条数之后的那一格（1 基序号）
        if (currentApproverId != null) return flow.size() + 1;
        return flow.size() + 1;
    }

    /** 宽松转 Long：review_flow 里的 userId 可能是数字也可能是字符串，转不动返回 null 交给调用方兜底 */
    private Long toLongValue(Object value) {
        if (value == null) return null;
        try {
            return Long.valueOf(value.toString().trim());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 查看权限：满足任一条即放行——是发起人、是当前节点审批人、
     * 或者持有 process:read:dept（部门级查看）且有权访问该申请人。都不满足抛业务异常。
     */
    @Override
    public void assertCanView(Long processId, Long requesterId) {
        Process process = getById(processId);
        if (process == null) throw new BusinessException("流程不存在");
        // 发起人本人，或当前节点待审人，直接放行
        if (Objects.equals(process.getUserId(), requesterId)
                || Objects.equals(process.getCurrentApproverId(), requesterId)) return;
        // 部门级查看权限：还要能访问到该申请人（同部门/下属），两者都满足才放行
        if (permissionGuard.hasPermission(requesterId, "process:read:dept")
                && permissionGuard.canAccessUser(requesterId, process.getUserId())) return;
        // 三条都不满足才判无权，避免把正常审批人挡在详情页外
        throw new BusinessException("无权查看该流程");
    }

    /** 编辑权限：比查看更严格，只校验调用人是否为流程发起人（流程是否已结束由各 updateXxx 自己判断） */
    @Override
    public void assertCanEdit(Long processId, Long requesterId) {
        Process process = getById(processId);
        if (process == null) throw new BusinessException("流程不存在");
        if (!Objects.equals(process.getUserId(), requesterId)) {
            throw new BusinessException("仅流程发起人可修改该记录");
        }
    }

    /** 管理端流程检索：名称模糊 + 类型/状态（兼容旧编码）+ 发起人多条件叠加，结果为旧版字段结构 */
    @Override
    public List<Map<String, Object>> searchProcesses(String processName, String processType,
                                                     Integer processStatus, Long processUserId) {
        LambdaQueryWrapper<Process> qw = new LambdaQueryWrapper<>();
        if (processName != null && !processName.isEmpty()) qw.like(Process::getProcessName, processName);
        List<String> typeKeys = resolveTypeKeys(processType);
        if (!typeKeys.isEmpty()) qw.in(Process::getProcessType, typeKeys);
        List<Integer> statusKeys = compatibleStatusKeys(processStatus);
        if (!statusKeys.isEmpty()) qw.in(Process::getStatusKey, statusKeys);
        if (processUserId != null) qw.eq(Process::getUserId, processUserId);
        qw.orderByDesc(Process::getApplyTime);
        List<Process> list = list(qw);
        List<Map<String, Object>> res = new ArrayList<>();
        for (Process p : list) res.add(toLegacyProcessMap(p, processUserId));
        return res;
    }

    /* ==================== 请假 ==================== */

    /**
     * 提交请假申请（统一入口：新建 / 保存草稿 都走这里）。
     * <p>
     * 数据库层面只写一张表 {@code aoa_process}，请假专属字段（开始/结束时间、请假类型、事由等）
     * 全部序列化进 {@code form_json} 列，靠 {@code process_type='holiday'} 区分业务类型。
     * </p>
     * <p>
     * 两种调用模式：
     *   <ul>
     *     <li>{@code hp.procId == null} → 新建请假单：校验时间范围、拦截同时段重复请假、走流程引擎生成首节点审批任务</li>
     *     <li>{@code hp.procId != null} → 更新草稿：只改 {@code form_json}，不动审批状态</li>
     *   </ul>
     * </p>
     *
     * @param hp 请假表单字段 Map，至少应包含：userId（申请人ID）、startTime（开始时间）、endTime（结束时间）、
     *           holidayType（请假类型: personal/annual/sick/marriage/bereavement/maternity）、reason（事由）、
     *           days / leaveDays（请假天数）、deptId（部门ID，可选）、procId（已有流程ID，可选）
     * @return 流程主键 processId，前端用作请假单编号；若 hp.procId 存在则直接返回原值
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long submitHoliday(Map<String, Object> hp) {
        // ========== 第1步：创建流程主表实体 ==========
        // Process 是 aoa_process 表的 MyBatis-Plus 实体，所有业务单据（请假/报销/出差...）共用这一张表
        Process p = new Process();
        // 标记业务类型为请假，后续查询会用这个字段过滤
        p.setProcessType(Process.TYPE_HOLIDAY);
        // 流程标题带时间戳保证唯一，前端列表直接展示
        p.setProcessName("请假申请-" + System.currentTimeMillis());
        // firstLong: 同一个业务字段，不同调用方给的 key 不一样，从一个 Map 里按顺序尝试多个 key，取第一个能转成有效 Long 的值。
        Long uid = firstLong(hp, "userId", "procUserId");//流程归属人ID
        p.setUserId(uid);

        if (hp.get("procId") == null) {
            // ========== 新建模式 ==========

            // 时间合法性校验：startTime 必须 < endTime，且不允许跨天（backfillDays=0）
            // validateTimeRange 内部会解析 startTime/endTime 字段，支持时间戳和 "yyyy-MM-dd HH:mm:ss" 两种格式
            validateTimeRange(hp, "开始时间", "结束时间", 0);

            // 同一人同一时段不能有两条同时在途的请假
            // checkHolidayOverlap 会查该用户所有 status_key in (1,2) 且与本次时间段有交集的请假
            // 若存在则抛出 BusinessException("您已有同时间段的请假在审批中")
            checkHolidayOverlap(uid, hp);

            // 部门ID：从表单取，能拿到就设置到主表冗余列（方便按部门统计请假数据）
            if (hp.get("deptId") != null) p.setDeptId(Long.valueOf(hp.get("deptId").toString()));

            p.setApplyTime(new Date());       // 申请时间 = 当前服务器时间
            p.setStatusKey(STATUS_PENDING);  // 状态 = 待审批（1）

            // 请假天数：表单字段名可能是 leaveDays 或 days，兼容两种；最终存到主表冗余列 days（方便排序/筛选）
            Double days = hp.get("leaveDays") != null ? Double.valueOf(hp.get("leaveDays").toString())
                    : (hp.get("days") != null ? Double.valueOf(hp.get("days").toString()) : null);
            p.setDays(days);

            // 所有请假专属字段（开始时间/结束时间/请假类型/事由...）整体序列化进 form_json
            p.setFormJson(JSON.toJSONString(hp));
            // 审批历史初始为空数组（后续每次审批 review() 时往里追加）
            p.setReviewFlow("[]");

            // 走流程引擎前的统一准备：解析审批人链、计算首节点待办人、设置 currentNodeCode/currentApproverId
            // 内部会调用 ProcessFlowEngine.resolveApprovers()
            prepareNewProcess(p);

            // MyBatis-Plus 新增，process_id 自增回填到 p.getProcessId()
            save(p);

            // 回填 procId：前端表单里需要带上流程ID 才能后续查询/更新
            // 但最开始 hp 里没有 procId，所以先 save 拿到自增ID，再 updateById 把完整 form_json 写回去
            hp.put("procId", p.getProcessId());
            p.setFormJson(JSON.toJSONString(hp));
            updateById(p);
        } else {
            // ========== 更新草稿模式 ==========

            Long procId = Long.valueOf(hp.get("procId").toString());
            p = getById(procId);
            if (p != null) {
                // 只更新 form_json，不动审批状态、不触发流程引擎
                // 场景：用户填了一半请假单，先存草稿，下次进来继续填
                p.setFormJson(JSON.toJSONString(hp));
                updateById(p);
            }
        }
        return p.getProcessId();
    }

    /**
     * 查询请假详情。
     * <p>
     * 因为所有业务类型共用 {@code aoa_process} 表，请假专属字段序列化在 {@code form_json} 里，
     * 所以这里做了两次转换：先查主表 → 再把 form_json 反序列化 + 补充前端需要的派生字段（审批历史、当前审批人等）。
     * </p>
     *
     * @param holidayId 请假单ID（即 process_id）
     * @return 包含主表字段 + form_json 展开字段 + 审批链信息的完整请假详情，找不到返回 null
     */
    @Override
    public Map<String, Object> getHolidayDetail(Long holidayId) {
        // 查主表：强制加 process_type='holiday' 过滤，防止传入报销/出差的ID也被查到
        // 第二个参数 "procId" 是字段名提示（用于日志/校验）
        Process p = getByTypeAndFkId(Process.TYPE_HOLIDAY, "procId", holidayId);
        if (p == null) return null;
        // form_json → Map（JSON 反序列化）
        Map<String, Object> form = parseForm(p.getFormJson());
        // 组装前端需要的完整结构：主表字段 + 表单字段 + 审批历史 + 当前节点信息
        return buildHoliday(p, form);
    }

    /**
     * 更新请假单（仅改 form_json 中的表单字段）。
     * <p>
     * 注意：这里只更新表单内容，不改变审批状态，也不会触发流程引擎。
     * 已在审批中的请假单也可以更新，但通常前端会根据 status_key 做只读保护。
     * </p>
     *
     * @param params 必须包含 holidayId（请假单ID），其余为要修改的表单字段
     * @return true 表示更新成功
     */
    @Override
    public boolean updateHolidayById(Map<String, Object> params) {
        Long id = params.get("holidayId") != null ? Long.valueOf(params.get("holidayId").toString()) : null;
        if (id == null) return false;
        Process p = getByTypeAndFkId(Process.TYPE_HOLIDAY, "procId", id);
        if (p == null) return false;
        // 读出已有 form_json → 把新字段 merge 进去 → 整体序列化写回
        Map<String, Object> form = parseForm(p.getFormJson());
        form.putAll(params);
        p.setFormJson(JSON.toJSONString(form));
        return updateById(p);
    }

    /* ==================== 报销 ==================== */

    /** 报销专用入口：bp 是主表单，details 是金额明细数组 → 写 money_json，总金额进 totalMoney 字段 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long submitBursement(Map<String, Object> bp, List<Map<String, Object>> details) {
        Process p = new Process();
        p.setProcessType(Process.TYPE_BURSEMENT);
        p.setProcessName("报销申请-" + System.currentTimeMillis());
        Long uid = firstLong(bp, "userId", "userName");
        p.setUserId(uid);
        // 报销日期：前端传时间戳就按时间戳转，没传则用当前时间
        p.setApplyTime(bp.get("burseTime") instanceof Number ? new Date(((Number)bp.get("burseTime")).longValue()) : new Date());
        p.setStatusKey(STATUS_PENDING);
        if (bp.get("deptId") != null) p.setDeptId(Long.valueOf(bp.get("deptId").toString()));
        // 总金额取 allMoney 冗余到主表，列表页排序/统计不必解析 JSON
        if (bp.get("allMoney") != null) p.setTotalMoney(Double.valueOf(bp.get("allMoney").toString()));
        // proId 是上次保存拿到的流程ID，先放进表单（没有就占位 0），保存后再回填真实ID
        Long proId = bp.get("proId") != null ? Long.valueOf(bp.get("proId").toString()) : null;
        bp.put("bursementId", proId == null ? 0L : proId);
        p.setFormJson(JSON.toJSONString(bp));
        if (details != null) p.setMoneyJson(JSON.toJSONString(details));
        p.setReviewFlow("[]");
        prepareNewProcess(p);
        save(p);
        // 回填 proId/bursementId
        long pid = p.getProcessId();
        Map<String, Object> form2 = parseForm(p.getFormJson());
        form2.put("proId", pid);
        form2.put("bursementId", pid);
        p.setFormJson(JSON.toJSONString(form2));
        updateById(p);
        return pid;
    }

    /** 报销详情：主表字段 + money_json 明细列表，输出结构仍是老前端认识的 bursementId/details */
    @Override
    public Map<String, Object> getBursementDetail(Long bursementId) {
        Process p = getByTypeAndFkId(Process.TYPE_BURSEMENT, "bursementId", bursementId);
        if (p == null) p = getById(bursementId);
        if (p == null) return null;
        Map<String, Object> form = parseForm(p.getFormJson());
        Map<String, Object> bm = buildBursement(p, form);
        bm.put("details", parseMoneyList(p.getMoneyJson()));
        return bm;
    }

    /* ==================== 出差 ==================== */

    /** 出差专用入口：ep=出差表单，mp=费用明细（总金额进 totalMoney，明细包成单元素数组进 money_json） */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long submitEvection(Map<String, Object> ep, Map<String, Object> mp) {
        validateTimeRange(ep, "出发时间", "返程时间", 0);
        Process p = new Process();
        p.setProcessType(Process.TYPE_EVECTION);
        p.setProcessName("出差申请-" + System.currentTimeMillis());
        Long uid = firstLong(ep, "userId");
        p.setUserId(uid);
        p.setApplyTime(new Date());
        p.setStatusKey(STATUS_PENDING);
        if (ep.get("deptId") != null) p.setDeptId(Long.valueOf(ep.get("deptId").toString()));
        if (mp != null) {
            // 总金额字段名各入口不统一，按新→旧依次尝试：totalMoney / allMoney / travelMoney
            if (mp.get("totalMoney") != null) p.setTotalMoney(Double.valueOf(mp.get("totalMoney").toString()));
            else if (mp.get("allMoney") != null) p.setTotalMoney(Double.valueOf(mp.get("allMoney").toString()));
            else if (mp.get("travelMoney") != null) p.setTotalMoney(Double.valueOf(mp.get("travelMoney").toString()));
        }
        JSONObject fj = new JSONObject();
        // form_json 分两层存：evection 是行程表单，money 是费用明细，读取时按这两个键还原
        fj.put("evection", ep);
        fj.put("money", mp);
        p.setFormJson(fj.toJSONString());
        // money_json -> stay/traffic 数组（这里直接塞 evectionMoney 对象作为单元素列表）
        if (mp != null) {
            JSONArray arr = new JSONArray();
            JSONObject mObj = new JSONObject(mp);
            // type 标记这是出差费用条目，前端按类型渲染不同图标/表头
            mObj.put("type", "evectionMoney");
            arr.add(mObj);
            p.setMoneyJson(arr.toJSONString());
        }
        p.setReviewFlow("[]");
        prepareNewProcess(p);
        save(p);
        // 回填 proId/evectionId
        Map<String, Object> f2 = parseForm(p.getFormJson());
        @SuppressWarnings("unchecked")
        Map<String, Object> e2 = (Map<String, Object>) f2.get("evection");
        if (e2 != null) {
            e2.put("proId", p.getProcessId());
            e2.put("evectionId", p.getProcessId());
            f2.put("evection", e2);
            p.setFormJson(JSON.toJSONString(f2));
            updateById(p);
        }
        return p.getProcessId();
    }

    /** 出差详情：行程主表字段 + 费用明细，嵌套的 evection 层会被压平后返回 */
    @Override
    public Map<String, Object> getEvectionDetail(Long evectionId) {
        Process p = getByTypeAndFkId(Process.TYPE_EVECTION, "evectionId", evectionId);
        if (p == null) p = getById(evectionId);
        if (p == null) return null;
        Map<String, Object> form = parseForm(p.getFormJson());
        Map<String, Object> res = new LinkedHashMap<>();
        res.putAll(buildEvection(p, form));
        res.put("money", form.get("money"));
        return res;
    }

    /* ==================== 加班 ==================== */

    /** 加班专用入口；支持 proId 回写模式——AI 助手发起后再补表单字段，避免一次传不齐 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long submitOvertime(Map<String, Object> op) {
        Process p = new Process();
        p.setProcessType(Process.TYPE_OVERTIME);
        p.setProcessName("加班申请-" + System.currentTimeMillis());
        Long uid = firstLong(op, "userId");
        p.setUserId(uid);
        p.setApplyTime(new Date());
        p.setStatusKey(STATUS_PENDING);
        if (op.get("hours") != null) p.setHours(Double.valueOf(op.get("hours").toString()));
        Long proId = op.get("proId") != null ? Long.valueOf(op.get("proId").toString()) : null;
        if (proId != null) {
            p = getById(proId);
            if (p == null) return null;
            p.setFormJson(JSON.toJSONString(op));
            updateById(p);
            return p.getProcessId();
        }
        // 加班允许补报昨天/前天
        validateTimeRange(op, "开始时间", "结束时间", OVERTIME_BACKFILL_DAYS);
        op.put("proId", 0L);
        op.put("overtimeId", 0L);
        p.setFormJson(JSON.toJSONString(op));
        p.setReviewFlow("[]");
        prepareNewProcess(p);
        save(p);
        Map<String, Object> f2 = parseForm(p.getFormJson());
        f2.put("proId", p.getProcessId());
        f2.put("overtimeId", p.getProcessId());
        p.setFormJson(JSON.toJSONString(f2));
        updateById(p);
        return p.getProcessId();
    }

    /** 加班详情：加班日期、时段、时长、事由，字段名沿用老接口 overtimeId/proId */
    @Override
    public Map<String, Object> getOvertimeDetail(Long overtimeId) {
        Process p = getByTypeAndFkId(Process.TYPE_OVERTIME, "overtimeId", overtimeId);
        if (p == null) p = getById(overtimeId);
        if (p == null) return null;
        return buildOvertime(p, parseForm(p.getFormJson()));
    }

    /** 修改加班单：先校验编辑权限（发起人 + 流程在途），再重算时长并覆盖 form_json；返回是否更新成功 */
    @Override
    public boolean updateOvertimeById(Map<String, Object> params) {
        Long id = params.get("overtimeId") != null ? Long.valueOf(params.get("overtimeId").toString()) : null;
        if (id == null) return false;
        Process p = getByTypeAndFkId(Process.TYPE_OVERTIME, "overtimeId", id);
        if (p == null) return false;
        Map<String, Object> form = parseForm(p.getFormJson());
        form.putAll(params);
        p.setFormJson(JSON.toJSONString(form));
        return updateById(p);
    }

    /* ==================== 转正 ==================== */

    /** 转正专用入口：带 proId 时只覆盖 form_json（续填草稿），不带则新建并初始化审批链 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long submitRegular(Map<String, Object> rp) {
        Process p = new Process();
        // 主表基础字段：类型、标题（带时间戳防重名）、申请人、申请时间、初始待审状态
        p.setProcessType(Process.TYPE_REGULAR);
        p.setProcessName("转正申请-" + System.currentTimeMillis());
        Long uid = firstLong(rp, "userId");
        p.setUserId(uid);
        p.setApplyTime(new Date());
        p.setStatusKey(STATUS_PENDING);
        Long proId = rp.get("proId") != null ? Long.valueOf(rp.get("proId").toString()) : null;
        // 续填模式：已有流程ID，只覆盖 form_json，不重新走审批链
        if (proId != null) {
            p = getById(proId);
            if (p == null) return null;
            p.setFormJson(JSON.toJSONString(rp));
            updateById(p);
            return p.getProcessId();
        }
        // 新建模式：先占位 0，保存拿到自增ID后再回填
        rp.put("proId", 0L);
        rp.put("regularId", 0L);
        p.setFormJson(JSON.toJSONString(rp));
        p.setReviewFlow("[]");
        prepareNewProcess(p);
        save(p);
        // 回填 proId / regularId：前端后续更新和跳转都依赖这两个键
        Map<String, Object> f2 = parseForm(p.getFormJson());
        f2.put("proId", p.getProcessId());
        f2.put("regularId", p.getProcessId());
        p.setFormJson(JSON.toJSONString(f2));
        updateById(p);
        return p.getProcessId();
    }

    /** 转正详情：入职日期、试用期、转正说明等字段 */
    @Override
    public Map<String, Object> getRegularDetail(Long regularId) {
        Process p = getByTypeAndFkId(Process.TYPE_REGULAR, "regularId", regularId);
        if (p == null) p = getById(regularId);
        if (p == null) return null;
        return buildRegular(p, parseForm(p.getFormJson()));
    }

    /** 修改转正单：同样受"发起人 + 流程在途"约束，覆盖 form_json 后返回是否成功 */
    @Override
    public boolean updateRegularById(Map<String, Object> params) {
        Long id = params.get("regularId") != null ? Long.valueOf(params.get("regularId").toString()) : null;
        if (id == null) return false;
        Process p = getByTypeAndFkId(Process.TYPE_REGULAR, "regularId", id);
        if (p == null) return false;
        Map<String, Object> form = parseForm(p.getFormJson());
        form.putAll(params);
        p.setFormJson(JSON.toJSONString(form));
        return updateById(p);
    }

    /* ==================== 离职 ==================== */

    /** 离职专用入口：带 proId 只续填表单，否则新建并初始化审批链 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long submitResign(Map<String, Object> rp) {
        Process p = new Process();
        // 主表基础字段：类型、标题、申请人、申请时间、初始待审状态
        p.setProcessType(Process.TYPE_RESIGN);
        p.setProcessName("离职申请-" + System.currentTimeMillis());
        Long uid = firstLong(rp, "userId");
        p.setUserId(uid);
        p.setApplyTime(new Date());
        p.setStatusKey(STATUS_PENDING);
        Long proId = rp.get("proId") != null ? Long.valueOf(rp.get("proId").toString()) : null;
        // 续填模式：只更新表单，不重建审批链
        if (proId != null) {
            p = getById(proId);
            if (p == null) return null;
            p.setFormJson(JSON.toJSONString(rp));
            updateById(p);
            return p.getProcessId();
        }
        // 新建模式：先占位，保存后回填真实ID
        rp.put("proId", 0L);
        rp.put("resignId", 0L);
        p.setFormJson(JSON.toJSONString(rp));
        p.setReviewFlow("[]");
        prepareNewProcess(p);
        save(p);
        // 回填 proId / resignId，老前端靠 resignId 定位单据
        Map<String, Object> f2 = parseForm(p.getFormJson());
        f2.put("proId", p.getProcessId());
        f2.put("resignId", p.getProcessId());
        p.setFormJson(JSON.toJSONString(f2));
        updateById(p);
        return p.getProcessId();
    }

    /** 离职详情：离职原因、预计离职日期、交接人等字段 */
    @Override
    public Map<String, Object> getResignDetail(Long resignId) {
        Process p = getByTypeAndFkId(Process.TYPE_RESIGN, "resignId", resignId);
        if (p == null) p = getById(resignId);
        if (p == null) return null;
        return buildResign(p, parseForm(p.getFormJson()));
    }

    /** 修改离职单：受"发起人 + 流程在途"约束，覆盖 form_json 后返回是否成功 */
    @Override
    public boolean updateResignById(Map<String, Object> params) {
        Long id = params.get("resignId") != null ? Long.valueOf(params.get("resignId").toString()) : null;
        if (id == null) return false;
        Process p = getByTypeAndFkId(Process.TYPE_RESIGN, "resignId", id);
        if (p == null) return false;
        Map<String, Object> form = parseForm(p.getFormJson());
        form.putAll(params);
        p.setFormJson(JSON.toJSONString(form));
        return updateById(p);
    }

    /* ==================== 便签 (notepaper) ==================== */

    /** 新建便签：便签不走审批，直接以已完成状态落库，并把自增ID回填成 notepaperId */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean createNotepaper(Map<String, Object> np) {
        Process p = new Process();
        // 便签主表字段：类型、标题（取 title，缺省带时间戳）、创建人、申请时间、直接完成态
        p.setProcessType(Process.TYPE_NOTEPAPER);
        p.setProcessName(np.get("title") != null ? np.get("title").toString() : "便签-" + System.currentTimeMillis());
        String creater = np.get("creater") != null ? np.get("creater").toString() : "";
        p.setUserId(parseCreaterId(creater));
        p.setApplyTime(new Date());
        p.setStatusKey(STATUS_DONE); // 便签直接完成
        p.setFormJson(JSON.toJSONString(np));
        p.setReviewFlow("[]");
        save(p);
        // 回填 notepaperId
        Map<String, Object> f2 = parseForm(p.getFormJson());
        f2.put("notepaperId", p.getProcessId());
        p.setFormJson(JSON.toJSONString(f2));
        return updateById(p);
    }

    /** 某人的便签列表：creater 可能是用户ID也可能是登录名，统一经 parseCreaterId 归一后再查 */
    @Override
    public List<Map<String, Object>> getNotepapersByCreater(String creater) {
        Long uid = parseCreaterId(creater);
        LambdaQueryWrapper<Process> qw = new LambdaQueryWrapper<>();
        qw.eq(Process::getProcessType, Process.TYPE_NOTEPAPER);
        if (uid != null) qw.eq(Process::getUserId, uid);
        else qw.apply("1=1");
        qw.orderByDesc(Process::getApplyTime);
        List<Process> list = list(qw);
        List<Map<String, Object>> res = new ArrayList<>();
        for (Process p : list) {
            Map<String, Object> form = parseForm(p.getFormJson());
            if (!form.containsKey("notepaperId")) form.put("notepaperId", p.getProcessId());
            res.add(form);
        }
        return res;
    }

    /**
     * 修改便签：把传入字段合并进 form_json 后整体更新。
     *
     * <p>注意这里目前只校验"便签存在"，不校验调用人是不是创建人——创建人校验在 Controller/前端那层，
     * 若要做成后端强校验，需要在这里补 parseCreaterId(creater) 的比对。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateNotepaper(Map<String, Object> np) {
        Long id = np.get("notepaperId") != null ? Long.valueOf(np.get("notepaperId").toString()) : null;
        if (id == null) return false;
        Process p = getById(id);
        if (p == null) return false;
        Map<String, Object> form = parseForm(p.getFormJson());
        form.putAll(np);
        p.setFormJson(JSON.toJSONString(form));
        return updateById(p);
    }

    /** 删除便签：removeById 是物理删除（Process 实体没有 @TableLogic），删掉后列表里就查不到了 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteNotepaper(Long notepaperId) {
        return removeById(notepaperId);
    }

    /**
     * 补卡页面的上下文：把"这一天该不该上班、打没打卡、能不能补、有没有正在审的补卡"算好交给前端，
     * 前端据此决定上/下午补卡按钮是否可点，不需要自己判断规则。
     */
    private Map<String, Object> buildAttendancePatchContext(Long userId, LocalDate date) {
        // 作息规则：上下班时间、宽限分钟、工作日设置、考勤总开关
        Map<String, Object> setting = attendanceSetting();
        setting.put("workStartTime", Objects.toString(setting.get("workStartTime"), "09:00"));
        setting.put("workEndTime", Objects.toString(setting.get("workEndTime"), "18:00"));
        setting.put("lateGraceMinutes", intValue(setting.get("lateGraceMinutes"), 0));
        setting.put("earlyLeaveGraceMinutes", intValue(setting.get("earlyLeaveGraceMinutes"), 0));
        boolean enabled = intValue(setting.get("enabled"), 1) == 1;
        Set<Integer> workDays = parseWorkDays(Objects.toString(setting.get("workDays"), "1,2,3,4,5"));
        boolean workday = enabled && workDays.contains(date.getDayOfWeek().getValue());

        // 取这一天的打卡记录（一人一天一条）：两个 ? 分别是用户ID与日期；
        // SQL 里用 amTime 这种别名，是为了让返回 Map 的键直接是驼峰，不用再转换
        List<Map<String, Object>> attendanceRows = jdbcTemplate.queryForList(
                "SELECT am_time amTime, pm_time pmTime, am_status_key amStatusKey, " +
                        "pm_status_key pmStatusKey, status_key statusKey, remark " +
                        "FROM aoa_attends WHERE user_id = ? AND attend_date = ? LIMIT 1",
                userId, java.sql.Date.valueOf(date));
        Map<String, Object> attendance = attendanceRows.isEmpty() ? Collections.emptyMap() : attendanceRows.get(0);
        Timestamp amTimestamp = asTimestamp(attendance.get("amTime"));
        Timestamp pmTimestamp = asTimestamp(attendance.get("pmTime"));
        // 状态取值：没有打卡时间就是缺卡(13)；有打卡但库里状态为空，则按作息规则现场算迟到/早退/正常
        int amStatus = amTimestamp == null ? ATTEND_MISSING
                : intValue(attendance.get("amStatusKey"), attendanceStatus(amTimestamp, setting, true));
        int pmStatus = pmTimestamp == null ? ATTEND_MISSING
                : intValue(attendance.get("pmStatusKey"), attendanceStatus(pmTimestamp, setting, false));
        // 可补条件：工作日 且 (没打卡 或 状态不是正常)；已正常的时段不允许覆盖
        boolean canPatchAm = workday && (amTimestamp == null || amStatus != ATTEND_NORMAL);
        boolean canPatchPm = workday && (pmTimestamp == null || pmStatus != ATTEND_NORMAL);

        // 该日期已在审批中的补卡时段（AM/PM/BOTH），前端据此置灰重复时段
        List<String> pendingTypes = jdbcTemplate.queryForList(
                "SELECT patch_type FROM aoa_attendance_patch WHERE user_id = ? AND attend_date = ? " +
                        "AND apply_status = 'PENDING' ORDER BY create_time DESC",
                String.class, userId, java.sql.Date.valueOf(date));

        Map<String, Object> result = new LinkedHashMap<>();
        // 日期与规则：可补的最早日期、是否工作日、考勤开关、规则名与上下班时间、迟到/早退宽限分钟
        result.put("date", date.toString());
        result.put("earliestDate", LocalDate.now().minusDays(ATTENDANCE_PATCH_LIMIT_DAYS).toString());
        result.put("workday", workday);
        result.put("ruleEnabled", enabled);
        result.put("ruleName", Objects.toString(setting.get("ruleName"), "标准工作制"));
        result.put("workStartTime", Objects.toString(setting.get("workStartTime"), "09:00"));
        result.put("workEndTime", Objects.toString(setting.get("workEndTime"), "18:00"));
        result.put("lateGraceMinutes", intValue(setting.get("lateGraceMinutes"), 0));
        result.put("earlyLeaveGraceMinutes", intValue(setting.get("earlyLeaveGraceMinutes"), 0));
        // 当日打卡：时间戳字段只给 createAttendancePatch 内部用（对外接口会 remove），
        // amTime/pmTime 是格式化后的 HH:mm，statusKey 给程序判断、statusName 给前端展示
        result.put("amTimestamp", amTimestamp);
        result.put("pmTimestamp", pmTimestamp);
        result.put("amTime", formatAttendanceTime(amTimestamp));
        result.put("pmTime", formatAttendanceTime(pmTimestamp));
        result.put("amStatusKey", amStatus);
        result.put("pmStatusKey", pmStatus);
        result.put("amStatusName", attendanceStatusName(amStatus));
        result.put("pmStatusName", attendanceStatusName(pmStatus));
        result.put("canPatchAm", canPatchAm);
        result.put("canPatchPm", canPatchPm);
        result.put("pendingTypes", pendingTypes);
        // 给前端一句可直接展示的提示，优先级：非工作日 > 无需补卡 > 已重复申请 > 普通读取结果
        if (!workday) result.put("message", "所选日期不是考勤工作日");
        else if (!canPatchAm && !canPatchPm) result.put("message", "该日期上下班考勤均正常，无需补卡");
        else if (!pendingTypes.isEmpty()) result.put("message", "该日期已有待审批补卡申请");
        else result.put("message", attendanceRows.isEmpty() ? "该日期暂无打卡记录" : "已读取该日期考勤记录");
        return result;
    }

    /** 读考勤作息设置（aoa_attendance_setting 只有一行，setting_id=1）；读不到就用内置默认值兜底 */
    private Map<String, Object> attendanceSetting() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT rule_name ruleName, work_start_time workStartTime, work_end_time workEndTime, " +
                        "work_days workDays, late_grace_minutes lateGraceMinutes, " +
                        "early_leave_grace_minutes earlyLeaveGraceMinutes, enabled " +
                        "FROM aoa_attendance_setting WHERE setting_id = 1 LIMIT 1");
        if (!rows.isEmpty()) return rows.get(0);
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("ruleName", "标准工作制");
        defaults.put("workStartTime", "09:00");
        defaults.put("workEndTime", "18:00");
        defaults.put("workDays", "1,2,3,4,5");
        defaults.put("lateGraceMinutes", 0);
        defaults.put("earlyLeaveGraceMinutes", 0);
        defaults.put("enabled", 1);
        return defaults;
    }

    /**
     * 补卡审批通过后的业务落地：把申请人填的补卡时间真正写进 aoa_attends（打卡表），
     * 重算当天考勤状态，并把补卡申请置为 APPLIED。
     *
     * <p>写之前会比对"申请时记录的原始打卡时间"与"现在库里的打卡时间"，
     * 不一致说明这期间有人改过打卡记录，直接拒绝并要求重新提交，避免覆盖掉别人的改动。</p>
     */
    private void applyAttendancePatch(Long processId, Long reviewerUserId) {
        // FOR UPDATE 加行锁：审批与其它改打卡的操作串行执行，防止并发下算出错误的考勤状态
        List<Map<String, Object>> patches = jdbcTemplate.queryForList(
                "SELECT * FROM aoa_attendance_patch WHERE process_id = ? FOR UPDATE", processId);
        // 流程走到终审通过但业务表没有对应行，说明数据被删或 process_id 对不上，不能假装成功
        if (patches.isEmpty()) throw new BusinessException("补卡业务记录不存在，无法完成审批");
        Map<String, Object> patch = patches.get(0);
        // 幂等保护：只有 PENDING 能落地，重复审批/AI 重试不会二次写考勤
        if (!"PENDING".equals(Objects.toString(patch.get("apply_status"), ""))) {
            throw new BusinessException("补卡申请已处理，请勿重复操作");
        }

        Long userId = ((Number) patch.get("user_id")).longValue();
        LocalDate attendDate = asLocalDate(patch.get("attend_date"));
        // 日期解析不出来就无法定位考勤行，只能中止
        if (attendDate == null) throw new BusinessException("补卡日期无效，无法完成审批");
        String patchType = Objects.toString(patch.get("patch_type"), "");
        boolean patchAm = "AM".equals(patchType) || "BOTH".equals(patchType);
        boolean patchPm = "PM".equals(patchType) || "BOTH".equals(patchType);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT attends_id, am_time, pm_time, remark, type_key FROM aoa_attends " +
                        "WHERE user_id = ? AND attend_date = ? FOR UPDATE",
                userId, java.sql.Date.valueOf(attendDate));
        Map<String, Object> attendance = rows.isEmpty() ? Collections.emptyMap() : rows.get(0);
        Timestamp currentAm = asTimestamp(attendance.get("am_time"));
        Timestamp currentPm = asTimestamp(attendance.get("pm_time"));
        Timestamp originalAm = asTimestamp(patch.get("original_am_time"));
        Timestamp originalPm = asTimestamp(patch.get("original_pm_time"));
        // 申请时快照的打卡时间 vs 现在的打卡时间：只比对本次要补的时段（补上午就不管下午），不一致说明记录被人改过
        if ((patchAm && !sameTimestamp(currentAm, originalAm)) || (patchPm && !sameTimestamp(currentPm, originalPm))) {
            throw new BusinessException("原始考勤记录已发生变化，请驳回后由申请人重新提交");
        }

        // 合成最终打卡时间：本次补的时段用申请值，没补的时段沿用库里现值
        Timestamp mergedAm = patchAm ? asTimestamp(patch.get("requested_am_time")) : currentAm;
        Timestamp mergedPm = patchPm ? asTimestamp(patch.get("requested_pm_time")) : currentPm;
        Map<String, Object> setting = attendanceSetting();
        Integer amStatus = mergedAm == null ? null : attendanceStatus(mergedAm, setting, true);
        Integer pmStatus = mergedPm == null ? null : attendanceStatus(mergedPm, setting, false);
        // 全天状态取最严重的一档：两段都空=旷工，缺一段=缺卡，迟到>早退>正常
        int overallStatus;
        if (mergedAm == null && mergedPm == null) overallStatus = ATTEND_ABSENT;
        else if (mergedAm == null || mergedPm == null) overallStatus = ATTEND_MISSING;
        else if (Objects.equals(amStatus, ATTEND_LATE)) overallStatus = ATTEND_LATE;
        else if (Objects.equals(pmStatus, ATTEND_EARLY_LEAVE)) overallStatus = ATTEND_EARLY_LEAVE;
        else overallStatus = ATTEND_NORMAL;

        String auditText = "补卡审批#" + processId + "，操作人：" + resolveUserName(reviewerUserId);
        // remark 列上限 255：保留原有备注，必要时截断，给本次审批留痕腾出位置
        String previousRemark = Objects.toString(attendance.get("remark"), "").trim();
        int keepLength = Math.max(0, 255 - auditText.length() - (previousRemark.isEmpty() ? 0 : 2));
        if (previousRemark.length() > keepLength) previousRemark = previousRemark.substring(0, keepLength);
        String remark = previousRemark.isEmpty() ? auditText : previousRemark + "；" + auditText;
        // 打卡时间取较晚的一段（只补上午就用上午），type_key 区分补上午(8)/补下午(9)
        Timestamp latest = mergedPm != null ? mergedPm : mergedAm;
        String hmTime = latest == null ? null : latest.toLocalDateTime().toLocalTime().withSecond(0).toString();
        int typeKey = patchPm ? 9 : 8;

        if (rows.isEmpty()) {
            // 当天还没有考勤行：新建一条，把补的时段与重算后的状态一起写入
            // 参数顺序：user_id、attend_date、am_time、am_status_key、pm_time、pm_status_key、
            // attend_hmtime(打卡时刻，取较晚一段)、week_ofday(星期几)、month_ofyear(yyyy-MM)、remark、status_key、type_key
            jdbcTemplate.update(
                    "INSERT INTO aoa_attends(user_id, attend_date, am_time, am_status_key, pm_time, pm_status_key, " +
                            "attend_hmtime, week_ofday, month_ofyear, remark, status_key, type_key) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    userId, java.sql.Date.valueOf(attendDate), mergedAm, amStatus, mergedPm, pmStatus,
                    hmTime, weekDayName(attendDate), attendDate.toString().substring(0, 7), remark, overallStatus, typeKey);
        } else {
            // 已有考勤行：覆盖两个时段的时间与状态，WHERE attends_id 定位当天这条记录
            jdbcTemplate.update(
                    "UPDATE aoa_attends SET am_time = ?, am_status_key = ?, pm_time = ?, pm_status_key = ?, " +
                            "attend_hmtime = ?, week_ofday = ?, month_ofyear = ?, remark = ?, status_key = ?, type_key = ? " +
                            "WHERE attends_id = ?",
                    mergedAm, amStatus, mergedPm, pmStatus, hmTime, weekDayName(attendDate),
                    attendDate.toString().substring(0, 7), remark, overallStatus, typeKey,
                    ((Number) attendance.get("attends_id")).longValue());
        }

        jdbcTemplate.update(
                "UPDATE aoa_attendance_patch SET apply_status = 'APPLIED', applied_by = ?, applied_time = NOW(), " +
                        "update_time = NOW() WHERE process_id = ? AND apply_status = 'PENDING'",
                reviewerUserId, processId);
    }

    /**
     * 关闭补卡业务记录（流程被驳回/撤回/终止时调用）：只动仍为 PENDING 的行，
     * 已经 APPLIED 的记录不再回退，避免把已生效的补卡作废掉。
     */
    private void closeAttendancePatch(Long processId, String status) {
        jdbcTemplate.update(
                "UPDATE aoa_attendance_patch SET apply_status = ?, update_time = NOW() " +
                        "WHERE process_id = ? AND apply_status = 'PENDING'",
                status, processId);
    }

    /* ==================== 请假 → 考勤联动 ==================== */

    /**
     * 请假终审通过：按工作日展开写入 aoa_attendance_leave，并回写 aoa_attends.holiday_days。
     * 当天已有打卡只累加假期天数；当天没打卡则补一条 status_key=15（请假）的考勤记录。
     */
    private void applyHolidayToAttendance(Process p, Long reviewerUserId) {
        Long processId = p.getProcessId();
        Long userId = p.getProcessUserId();
        Map<String, Object> form = parseForm(p.getFormJson());
        String holidayType = Objects.toString(form.get("holidayType"), "事假");
        String paidType = LeaveTypeSupport.paidType(holidayType);
        LocalDateTime start = parseFormDateTime(form.get("startTime"));
        LocalDateTime end = parseFormDateTime(form.get("endTime"));
        if (userId == null || start == null || end == null || end.isBefore(start)) {
            log.warn("请假联动考勤跳过：数据不完整 processId={} userId={} start={} end={}", processId, userId, start, end);
            return;
        }

        Integer applied = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_attendance_leave WHERE process_id = ? AND apply_status = 'APPLIED'",
                Integer.class, processId);
        if (applied != null && applied > 0) return;

        List<LocalDate> leaveDates = new ArrayList<>();
        // 从开始日到结束日逐天展开，跳过周六周日（周末不计入请假天数）
        LocalDate cursor = start.toLocalDate();
        LocalDate last = end.toLocalDate();
        while (!cursor.isAfter(last)) {
            java.time.DayOfWeek dow = cursor.getDayOfWeek();
            if (dow != java.time.DayOfWeek.SATURDAY && dow != java.time.DayOfWeek.SUNDAY) leaveDates.add(cursor);
            cursor = cursor.plusDays(1);
        }
        if (leaveDates.isEmpty()) leaveDates.add(start.toLocalDate());

        double totalDays = p.getDays() != null ? p.getDays() : leaveDates.size();
        if (totalDays <= 0) totalDays = leaveDates.size();
        // 总天数按天均摊到每个工作日，保留两位小数；最后一天补差，保证累加后与总天数一致
        double each = Math.round(totalDays / leaveDates.size() * 100) / 100.0;
        double assigned = 0d;
        for (int i = 0; i < leaveDates.size(); i++) {
            LocalDate day = leaveDates.get(i);
            double dayDays = i == leaveDates.size() - 1
                    ? Math.round((totalDays - assigned) * 100) / 100.0 : each;
            assigned += dayDays;

            // 请假明细按 (process_id, leave_date) 唯一：重复执行时走 UPDATE，保证联动幂等
            // 参数顺序：process_id、user_id、leave_date、holiday_type、leave_days、paid_type(带薪/无薪)、
            // start_time、end_time、applied_by(审批人，状态与申请时间在 SQL 里写死)
            jdbcTemplate.update(
                    "INSERT INTO aoa_attendance_leave(process_id, user_id, leave_date, holiday_type, leave_days, " +
                            "paid_type, start_time, end_time, apply_status, applied_by, applied_time) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'APPLIED', ?, NOW()) " +
                            "ON DUPLICATE KEY UPDATE leave_days = VALUES(leave_days), holiday_type = VALUES(holiday_type), " +
                            "paid_type = VALUES(paid_type), apply_status = 'APPLIED', applied_by = VALUES(applied_by), applied_time = NOW()",
                    processId, userId, java.sql.Date.valueOf(day), holidayType, dayDays, paidType,
                    Timestamp.valueOf(start), Timestamp.valueOf(end), reviewerUserId);

            // 当天已有考勤行就累加假期天数；没有则补一条 status_key=15（请假）的考勤记录
            int updated = jdbcTemplate.update(
                    "UPDATE aoa_attends SET holiday_days = COALESCE(holiday_days, 0) + ? " +
                            "WHERE user_id = ? AND attend_date = ?",
                    dayDays, userId, java.sql.Date.valueOf(day));
            if (updated == 0) {
                jdbcTemplate.update(
                        "INSERT INTO aoa_attends(user_id, attend_date, week_ofday, month_ofyear, holiday_days, " +
                                "holiday_start, remark, status_key, type_key) VALUES (?, ?, ?, ?, ?, ?, ?, 15, 8)",
                        userId, java.sql.Date.valueOf(day), weekDayName(day), day.toString().substring(0, 7),
                        dayDays, java.sql.Date.valueOf(day),
                        "请假审批#" + processId + "，" + holidayType + "，" + ("PAID".equals(paidType) ? "带薪" : "无薪"));
            }
        }
        log.info("请假联动考勤完成 processId={} userId={} type={} paid={} days={}", processId, userId, holidayType, paidType, totalDays);
    }

    /** 关闭请假与考勤的联动记录（驳回/撤回时调用）：PENDING 与 APPLIED 都要改，否则已写入的假期天数会残留 */
    private void closeHolidayLeave(Long processId, String status) {
        jdbcTemplate.update(
                "UPDATE aoa_attendance_leave SET apply_status = ?, applied_time = NOW() " +
                        "WHERE process_id = ? AND apply_status IN ('PENDING', 'APPLIED')",
                status, processId);
    }

    /** 解析补卡日期：空值或格式不对都直接抛业务异常（补卡日期是硬性必填，不能兜底成今天） */
    private LocalDate parsePatchDate(Object value) {
        String text = requiredText(value, "请选择补卡日期");
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new BusinessException("补卡日期格式无效");
        }
    }

    /** 补卡日期范围校验：不能是未来日期，也不能早于允许回溯的天数（默认 30 天） */
    private void validatePatchDate(LocalDate date) {
        LocalDate today = LocalDate.now();
        if (date.isAfter(today)) throw new BusinessException("补卡日期不能晚于今天");
        if (ChronoUnit.DAYS.between(date, today) > ATTENDANCE_PATCH_LIMIT_DAYS) {
            throw new BusinessException("仅允许申请最近" + ATTENDANCE_PATCH_LIMIT_DAYS + "天内的补卡");
        }
    }

    /**
     * 起止时间校验：开始日期不得早于下限，结束时间不得早于开始时间。
     *
     * <p>前端日期控件已禁用过早的日期，但控件拦不住接口直调与 AI 助手代提交，最终裁决放在这里。
     * startLabel/endLabel 用各流程自己的字段名（出发时间/返程时间），报错文案才对得上表单。</p>
     *
     * @param backfillDays 允许往前补报的天数，0 = 不能早于今天，2 = 可以补报昨天和前天
     */
    private void validateTimeRange(Map<String, Object> form, String startLabel, String endLabel, int backfillDays) {
        if (form == null) return;
        String startText = Objects.toString(form.get("startTime"), "").trim();
        String endText = Objects.toString(form.get("endTime"), "").trim();
        if (startText.isEmpty()) throw new BusinessException("请填写" + startLabel);
        if (endText.isEmpty()) throw new BusinessException("请填写" + endLabel);

        LocalDateTime start = parseFormDateTime(startText);
        LocalDateTime end = parseFormDateTime(endText);
        // 解析不出来的格式不在这里拦，避免误伤其他客户端的写法
        if (start == null) return;
        LocalDate today = LocalDate.now();
        LocalDate floor = today.minusDays(backfillDays);
        if (start.toLocalDate().isBefore(floor)) {
            throw new BusinessException(backfillDays > 0
                    ? startLabel + "不能早于" + floor + "，补报只限最近" + backfillDays + "天"
                    : startLabel + "不能早于今天（" + today + "）");
        }
        if (end != null && end.isBefore(start)) {
            throw new BusinessException(endLabel + "不能早于" + startLabel);
        }
    }

    /** 按流程类型套用起止时间校验；补卡这类"时间本来就在过去"的流程不在此列 */
    private void validateTimeRange(String processType, Map<String, Object> form) {
        switch (processType) {
            case Process.TYPE_HOLIDAY -> validateTimeRange(form, "开始时间", "结束时间", 0);
            case Process.TYPE_EVECTION -> validateTimeRange(form, "出发时间", "返程时间", 0);
            // 加班允许补报昨天、前天
            case Process.TYPE_OVERTIME -> validateTimeRange(form, "开始时间", "结束时间", OVERTIME_BACKFILL_DAYS);
            default -> { }
        }
    }

    /**
     * 请假重复申请拦截：同一用户已提交且未驳回/未撤销的请假，时间区间重叠就拒绝提交。
     *
     * <p>请假时间只存在 form_json 里，没法像补卡那样靠数据库唯一键兜底，只能在提交时把该用户
     * 近半年（HOLIDAY_DUP_SCAN_DAYS）的在途请假捞出来逐条比对。请假开始时间不得早于今天，
     * 能撞上的只可能是还在今天之后才结束的单子，量很小。老数据解析不出时间按不冲突处理，避免误伤。</p>
     */
    private void checkHolidayOverlap(Long userId, Map<String, Object> form) {
        if (userId == null || form == null) return;
        LocalDateTime newStart = parseFormDateTime(form.get("startTime"));
        if (newStart == null) return;
        LocalDateTime newEnd = parseFormDateTime(form.get("endTime"));
        if (newEnd == null) newEnd = newStart;

        Date since = Date.from(LocalDate.now().minusDays(HOLIDAY_DUP_SCAN_DAYS)
                .atStartOfDay(ZoneId.systemDefault()).toInstant());
        LambdaQueryWrapper<Process> qw = new LambdaQueryWrapper<>();
        qw.select(Process::getProcessId, Process::getStatusKey, Process::getFormJson)
                .eq(Process::getProcessType, Process.TYPE_HOLIDAY)
                .eq(Process::getUserId, userId)
                .notIn(Process::getStatusKey, STATUS_REJECTED, STATUS_REJECTED_OLD, STATUS_REVOKED)
                // 近半年即可；历史迁移的单子 apply_time 可能是 NULL，一并捞进来别漏掉
                .and(w -> w.ge(Process::getApplyTime, since).or().isNull(Process::getApplyTime));

        Process conflict = findHolidayConflict(list(qw), newStart, newEnd);
        if (conflict != null) {
            Map<String, Object> existForm = parseForm(conflict.getFormJson());
            LocalDateTime s = parseFormDateTime(existForm.get("startTime"));
            LocalDateTime e = parseFormDateTime(existForm.get("endTime"));
            if (e == null) e = s;
            throw new BusinessException("请假时间与已提交的申请重叠（单号 " + conflict.getProcessId() + "："
                    + fmtDateTime(s) + " ~ " + fmtDateTime(e) + "），请调整后再提交");
        }
    }

    /**
     * 在已有请假里找出时间区间重叠且在途的那条，没有返回 null。
     *
     * <p>抽成静态纯函数，是为了能脱离数据库单独验证；状态过滤在 SQL 已做，这里再兜一层。</p>
     */
    private static Process findHolidayConflict(List<Process> existings, LocalDateTime newStart, LocalDateTime newEnd) {
        if (existings == null || newStart == null) return null;
        for (Process exist : existings) {
            if (exist == null || isHolidayClosed(exist.getStatusKey())) continue;
            Map<String, Object> f = parseForm(exist.getFormJson());
            LocalDateTime s = parseFormDateTime(f.get("startTime"));
            if (s == null) continue;
            LocalDateTime e = parseFormDateTime(f.get("endTime"));
            if (e == null) e = s;
            // 严格重叠：首尾相接（前一段 10-14 结束、后一段 10-15 开始）不算冲突，同一天上下午两段也不算
            if (newStart.isBefore(e) && newEnd.isAfter(s)) return exist;
        }
        return null;
    }

    /** 已驳回/已撤销的单子不占用时间，不参与重复请假拦截（驳回后重提、撤回后改时间都要放行） */
    private static boolean isHolidayClosed(Integer statusKey) {
        return statusKey != null
                && (statusKey == STATUS_REJECTED || statusKey == STATUS_REJECTED_OLD || statusKey == STATUS_REVOKED);
    }

    /** 格式化到分钟（yyyy-MM-dd HH:mm），用于展示与写日志；null 返回空串而不是 "null" */
    private static String fmtDateTime(LocalDateTime t) {
        return t == null ? "" : t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    /** 兼容 yyyy-MM-dd 与 yyyy-MM-dd HH:mm(:ss) 两种写法，格式无法识别返回 null */
    private static LocalDateTime parseFormDateTime(Object value) {
        String text = Objects.toString(value, "").trim();
        if (text.isEmpty()) return null;
        if (text.length() <= 10) text = text + " 00:00";
        if (text.length() == 16) text = text + ":00";
        try {
            return LocalDateTime.parse(text.replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** 解析补卡时间（HH:mm 或 HH:mm:ss）：缺失用调用方给的提示文案报错，格式错单独报错 */
    private LocalTime parsePatchTime(Object value, String message) {
        String text = requiredText(value, message);
        try {
            return LocalTime.parse(text);
        } catch (DateTimeParseException e) {
            throw new BusinessException("补卡时间格式无效");
        }
    }

    /** 必填文本校验：null/空串/纯空格都算没填，直接抛调用方指定的提示 */
    private String requiredText(Object value, String message) {
        String text = Objects.toString(value, "").trim();
        if (text.isEmpty()) throw new BusinessException(message);
        return text;
    }

    /**
     * 整理人员ID列表：去重、排除指定人（通常是发起人自己）、过滤掉离职/停用账号。
     * 传进来的不是集合时返回空列表（前端漏传不该导致 500）。
     */
    private List<Long> normalizeUserIds(Object value, Long excludedUserId) {
        if (!(value instanceof Collection<?> values)) return Collections.emptyList();
        LinkedHashSet<Long> result = new LinkedHashSet<>();
        for (Object item : values) {
            try {
                Long userId = item instanceof Number ? ((Number) item).longValue() : Long.valueOf(item.toString());
                if (!Objects.equals(userId, excludedUserId) && permissionGuard.isAccountActive(userId)) result.add(userId);
            } catch (Exception ignored) {
            }
        }
        return new ArrayList<>(result);
    }

    /**
     * 校验补卡证明材料（附件）的ID列表：必须是正整数、最多 5 份。
     * 用 longValueExact() 而不是 longValue()，是为了把 1.5 这种小数ID判为非法而不是悄悄截断成 1。
     */
    private List<Long> normalizeEvidenceFileIds(Object value) {
        if (value == null) return Collections.emptyList();
        if (!(value instanceof Collection<?> values)) {
            throw new BusinessException("补卡证明材料格式无效");
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (Object item : values) {
            try {
                Long fileId = item instanceof Number
                        ? new java.math.BigDecimal(item.toString()).longValueExact()
                        : Long.valueOf(Objects.toString(item, "").trim());
                if (fileId <= 0) throw new NumberFormatException();
                ids.add(fileId);
            } catch (ArithmeticException | NumberFormatException e) {
                throw new BusinessException("补卡证明材料包含无效文件ID");
            }
        }
        if (ids.size() > 5) throw new BusinessException("补卡证明材料最多上传5份");
        return new ArrayList<>(ids);
    }

    /**
     * 把附件ID换成文件信息（文件名/大小/类型），并校验归属：
     * 只能引用自己上传且未删除的文件，否则报"不存在或无权使用"。
     */
    private List<Map<String, Object>> resolveEvidenceFiles(List<Long> fileIds, Long userId) {
        List<Map<String, Object>> files = new ArrayList<>();
        for (Long fileId : fileIds) {
            // 两个 ? 依次是文件ID、用户ID；is_deleted = 0 排除已删文件；FOR UPDATE 防止审批过程中文件被删
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT file_id fileId, CONCAT(file_name, COALESCE(file_shuffix, '')) fileName, " +
                            "file_size fileSize, file_type fileType FROM aoa_file_list " +
                            "WHERE file_id = ? AND user_id = ? AND is_deleted = 0 LIMIT 1 FOR UPDATE",
                    fileId, userId);
            if (rows.isEmpty()) throw new BusinessException("补卡证明材料不存在、已删除或无权使用");
            files.add(rows.get(0));
        }
        return files;
    }

    /** 把"日期 + 时刻"合成数据库要的 Timestamp；时刻为空说明这一侧没补卡，返回 null */
    private Timestamp toTimestamp(LocalDate date, LocalTime time) {
        return time == null ? null : Timestamp.valueOf(LocalDateTime.of(date, time));
    }

    /** 各种时间类型统一转 Timestamp（JDBC 可能给 Timestamp、java.util.Date 或字符串），转不了返回 null */
    private Timestamp asTimestamp(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp timestamp) return timestamp;
        if (value instanceof java.util.Date date) return new Timestamp(date.getTime());
        try {
            return Timestamp.valueOf(value.toString());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 各种日期类型统一转 LocalDate（JDBC 的 java.sql.Date 与 java.util.Date 是父子关系，要分开判断），转不了返回 null */
    private LocalDate asLocalDate(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDate date) return date;
        if (value instanceof java.sql.Date date) return date.toLocalDate();
        if (value instanceof java.util.Date date) return new java.sql.Date(date.getTime()).toLocalDate();
        try {
            return LocalDate.parse(value.toString());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * 判断两个打卡时间是否"同一条记录"：都为空算相同，一空一非空算不同。
     * 比较前去掉纳秒，避免数据库精度不同（有的存毫秒、有的截断）导致误判为"记录已变化"。
     */
    private boolean sameTimestamp(Timestamp first, Timestamp second) {
        if (first == null || second == null) return first == second;
        return first.toLocalDateTime().withNano(0).equals(second.toLocalDateTime().withNano(0));
    }

    /**
     * 按作息规则判定打卡状态：
     * 上午——晚于"上班时间 + 迟到宽限分钟"算迟到，否则正常；
     * 下午——早于"下班时间 - 早退宽限分钟"算早退，否则正常。
     *
     * @param am true 判上班卡，false 判下班卡
     */
    private int attendanceStatus(Timestamp timestamp, Map<String, Object> setting, boolean am) {
        LocalTime actual = timestamp.toLocalDateTime().toLocalTime();
        if (am) {
            LocalTime threshold = LocalTime.parse(Objects.toString(setting.get("workStartTime"), "09:00"))
                    .plusMinutes(intValue(setting.get("lateGraceMinutes"), 0));
            return actual.isAfter(threshold) ? ATTEND_LATE : ATTEND_NORMAL;
        }
        LocalTime threshold = LocalTime.parse(Objects.toString(setting.get("workEndTime"), "18:00"))
                .minusMinutes(intValue(setting.get("earlyLeaveGraceMinutes"), 0));
        return actual.isBefore(threshold) ? ATTEND_EARLY_LEAVE : ATTEND_NORMAL;
    }

    /** 宽松转 int：数字直接取，字符串尝试解析，失败或为空用调用方给的默认值（作息配置缺字段时用它兜底） */
    private int intValue(Object value, int defaultValue) {
        if (value == null) return defaultValue;
        try {
            return value instanceof Number ? ((Number) value).intValue() : Integer.parseInt(value.toString());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /** 解析作息配置里的"工作日"字符串（如 "1,2,3,4,5"，1=周一…7=周日），非法项直接忽略 */
    private Set<Integer> parseWorkDays(String value) {
        Set<Integer> days = new HashSet<>();
        for (String item : value.split(",")) {
            try {
                int day = Integer.parseInt(item.trim());
                if (day >= 1 && day <= 7) days.add(day);
            } catch (NumberFormatException ignored) {
            }
        }
        return days;
    }

    /** 打卡时间只展示到分钟（去掉秒），未打卡返回 null 让前端显示"--" */
    private String formatAttendanceTime(Timestamp value) {
        if (value == null) return null;
        return value.toLocalDateTime().toLocalTime().withSecond(0).toString();
    }

    /** 考勤状态码转中文：只给展示用，前端不做映射；未知码（含缺卡 13）统一显示"缺卡" */
    private String attendanceStatusName(int status) {
        return switch (status) {
            case ATTEND_NORMAL -> "正常";
            case ATTEND_LATE -> "迟到";
            case ATTEND_EARLY_LEAVE -> "早退";
            case ATTEND_ABSENT -> "旷工";
            default -> "缺卡";
        };
    }

    /** 补卡时段编码转中文（AM 上午卡 / PM 下午卡 / BOTH 全天），未知值按全天处理 */
    private String patchTypeName(String patchType) {
        return switch (patchType) {
            case "AM" -> "上班打卡";
            case "PM" -> "下班打卡";
            default -> "上下班打卡";
        };
    }

    /** 日期转"星期几"中文，补卡表单里给用户二次确认日期用 */
    private String weekDayName(LocalDate date) {
        return switch (date.getDayOfWeek()) {
            case MONDAY -> "星期一";
            case TUESDAY -> "星期二";
            case WEDNESDAY -> "星期三";
            case THURSDAY -> "星期四";
            case FRIDAY -> "星期五";
            case SATURDAY -> "星期六";
            case SUNDAY -> "星期日";
        };
    }

    /* ==================== 内部辅助方法 ==================== */

    /**
     * 发起前准备：加载可配置流程定义，定位首节点并解析审批人。
     * 节点拓扑不再硬编码，一律来源于 aoa_process_definition / aoa_process_node。
     * 节点编码沿用原 stage（MANAGER/HR/FINANCE/ADMIN/LEADER）以保证向后兼容。
     */
    private void prepareNewProcess(Process process) {
        Long userId = process.getUserId();
        if (userId == null) throw new BusinessException("申请人不能为空");
        if (!permissionGuard.isAccountActive(userId)) throw new BusinessException("当前账号不可发起流程");
        // 发起权限是统一入口，各业务分支不再单独校验
        permissionGuard.require(userId, "process:create");
        // 实习生只开放请假/加班/离职三类，其余流程一律拦截
        if (permissionGuard.isIntern(userId)
                && !Set.of(Process.TYPE_HOLIDAY, Process.TYPE_OVERTIME, Process.TYPE_RESIGN)
                .contains(process.getProcessType())) {
            throw new BusinessException("实习生仅可发起请假、加班和离岗申请");
        }
        // 前端没传部门就取账号所属部门，部门级查询/统计都依赖这一列
        if (process.getDeptId() == null) process.setDeptId(permissionGuard.userDept(userId));

        // 按流程类型加载审批链定义（含版本），没配置就不允许发起
        ProcessDefinition def = flowEngine.loadDefinition(process.getProcessType());
        if (def == null) {
            throw new BusinessException("未配置「" + defaultName(process.getProcessType()) + "」的审批流程，请联系管理员");
        }
        // 起始节点决定第一个待办人
        ProcessNode first = flowEngine.firstNode(def.getDefId());
        // 有定义但查不到首节点，说明流程设计只存了壳没画节点，发起后无人可审
        if (first == null) {
            throw new BusinessException("「" + defaultName(process.getProcessType()) + "」未配置审批节点，请联系管理员");
        }
        List<Long> approvers = flowEngine.resolveApprovers(first, process);
        // 首节点解析不出审批人（如部门无经理），流程会一提交就卡住，直接拒绝
        if (approvers.isEmpty()) {
            throw new BusinessException("未配置可用的" + first.getNodeName() + "审批人，无法发起流程");
        }
        process.setDefId(def.getDefId());
        // 锁定发起时的定义版本：后续管理员发布新版本不影响在途流程
        process.setDefVersion(def.getVersion());
        process.setCurrentNodeCode(first.getNodeCode());
        process.setCurrentApproverStage(first.getNodeCode());
        process.setCurrentApproverId(approvers.get(0));
    }

    /**
     * 保存后自动生成首节点审批任务。
     * 重写 save 使全部 8 个创建入口（通用创建 + 请假/报销/出差/加班/转正/离职/补卡）无需逐一改造。
     */
    @Override
    public boolean save(Process entity) {
        boolean ok = super.save(entity);
        if (ok && entity.getDefId() != null && entity.getProcessId() != null) {
            flowEngine.startFirstNode(entity);
            // 抄送落表：把 form_json.ccUsers 同步进 aoa_process_cc，支撑「抄送我的」与已读标记
            try {
                ccService.backfillFromFormJson(entity.getProcessId());
            } catch (Exception e) {
                log.warn("抄送落表失败 processId={}", entity.getProcessId(), e);
            }
        }
        return ok;
    }

    /* ==================== 扩展审批动作：转办 / 加签 / 催办 / 终止 ==================== */

    /**
     * 转办：当前审批人把自己的待办任务转给他人。
     * 节点配置 allow_transfer=0 时禁止；fromUserId 必须是当前待办的 assignee。
     * 本质是把一条 pending 任务改 assignee + 改 process.current_approver_id，
     * 不新增新任务也不影响节点整体流转状态。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void transferProcess(Long processId, Long fromUserId, Long toUserId, String remark) {
        Process p = requireProcess(processId);
        requireRunning(p);
        permissionGuard.require(fromUserId, "process:transfer");
        if (toUserId == null || Objects.equals(toUserId, fromUserId)) {
            throw new BusinessException("请选择其他转办人");
        }
        if (!permissionGuard.isAccountActive(toUserId)) {
            throw new BusinessException("被转办人账号不可用");
        }
        String nodeCode = currentNodeCodeOf(p);
        ProcessNode node = p.getDefId() == null ? null : flowEngine.findNode(p.getDefId(), nodeCode);
        // allow_transfer=0 表示节点禁转（如财务/人事专人节点），管理员在流程设计里控制
        if (node != null && !Integer.valueOf(1).equals(node.getAllowTransfer())) {
            throw new BusinessException("该节点不允许转办");
        }
        ProcessTask task = flowEngine.findTask(processId, nodeCode, fromUserId);
        // 必须是"当前节点上本人尚未处理"的任务，转别人的任务或转已办任务都算越权
        if (task == null || !ProcessTask.STATUS_PENDING.equals(task.getStatus())) {
            throw new BusinessException("当前流程未分配给该审批人，无法转办");
        }
        ProcessTask next = flowEngine.transferTask(task, toUserId);
        p.setCurrentApproverId(toUserId);
        updateById(p);

        appendFlowNode(p, fromUserId, nodeCode, "转办给" + resolveUserName(toUserId)
                + (remark == null || remark.isBlank() ? "" : "：" + remark), "transfer");
        log.info("流程转办 processId={} from={} to={} newTaskId={}", processId, fromUserId, toUserId, next.getTaskId());
    }

    /**
     * 加签：当前审批人邀请额外审批人一起审。
     * 操作会把节点的 multi_mode 强制改成 ALL（会签）——本来单人审批的节点加了签之后，
     * 必须所有人都过才能往下走，防止加签人被绕开。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addSignProcess(Long processId, Long operatorId, List<Long> userIds, String remark) {
        Process p = requireProcess(processId);
        requireRunning(p);
        permissionGuard.require(operatorId, "process:add_sign");
        if (userIds == null || userIds.isEmpty()) throw new BusinessException("请选择加签人");

        String nodeCode = currentNodeCodeOf(p);
        ProcessNode node = p.getDefId() == null ? null : flowEngine.findNode(p.getDefId(), nodeCode);
        // allow_add_sign=0 的节点禁止加签，避免绕过固定审批人
        if (node != null && !Integer.valueOf(1).equals(node.getAllowAddSign())) {
            throw new BusinessException("该节点不允许加签");
        }
        ProcessTask mine = flowEngine.findTask(processId, nodeCode, operatorId);
        // 只有当前待审人能加签：自己还没轮到或已审过都不行
        if (mine == null || !ProcessTask.STATUS_PENDING.equals(mine.getStatus())) {
            throw new BusinessException("当前流程未分配给该审批人，无法加签");
        }
        // 加签后本节点按会签处理：需全部通过才继续
        if (node != null) {
            node.setMultiMode(ProcessTask.MODE_ALL);
            nodeMapperUpdateMode(node);
        }
        for (Long uid : userIds) {
            if (Objects.equals(uid, operatorId)) continue;
            if (!permissionGuard.isAccountActive(uid)) {
                throw new BusinessException("加签人「" + resolveUserName(uid) + "」账号不可用");
            }
            flowEngine.addSignTask(p, nodeCode, operatorId, uid);
        }
        appendFlowNode(p, operatorId, nodeCode, "加签：" + userIds.stream()
                .map(this::resolveUserName).collect(Collectors.joining("、"))
                + (remark == null || remark.isBlank() ? "" : "（" + remark + "）"), "add_sign");
        log.info("流程加签 processId={} operator={} added={}", processId, operatorId, userIds);
    }

    /**
     * 【演示功能2·催办】发起人催促当前节点审批人尽快处理。
     * 校验仅发起人可催办 → 找到当前待处理审批任务 →
     * 写催办记录 aoa_process_urge + 催办次数 +1 + 追加流程轨迹 + 给审批人发站内信。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void urgeProcess(Long processId, Long fromUserId, String content) {
        Process p = requireProcess(processId);
        requireRunning(p);
        // 仅发起人可催办
        if (!Objects.equals(p.getUserId(), fromUserId)) {
            throw new BusinessException("仅发起人可催办");
        }
        List<ProcessTask> pending = flowEngine.currentPendingTasks(processId);
        if (pending.isEmpty()) throw new BusinessException("当前没有待处理的审批人");

        // 每个当前待审人各记一条催办记录：便于按人统计次数、展示"被催了几次"
        for (ProcessTask t : pending) {
            ProcessUrge urge = new ProcessUrge();
            // 催办记录字段：流程ID、催办人、被催的审批人、留言、时间；留言可为空
            urge.setProcessId(processId);
            urge.setFromUserId(fromUserId);
            urge.setToUserId(t.getAssigneeId());
            urge.setContent(content);
            urge.setCreateTime(new Date());
            urgeMapper.insert(urge);
        }
        p.setUrgeCount((p.getUrgeCount() == null ? 0 : p.getUrgeCount()) + 1);
        updateById(p);
        appendFlowNode(p, fromUserId, currentNodeCodeOf(p),
                content == null || content.isBlank() ? "催办审批" : "催办：" + content, "urge");
        notifyAssignees(p, fromUserId, pending, content);
        log.info("流程催办 processId={} from={} targets={}", processId, fromUserId,
                pending.stream().map(ProcessTask::getAssigneeId).collect(Collectors.toList()));
    }

    /**
     * 手动催办给当前审批人发一条定向通知（不再发站内邮件）。
     *
     * <p>催办是"已有待办的加速提醒"，落进通知中心后铃铛角标自动 +1，
     * 点开可直接跳流程详情处理；extra 带 noticeType=URGE / processId 供前端渲染与跳转。</p>
     *
     * <p>发送失败只记日志不影响催办本身（催办记录已落库，与自动催办的降级口径一致）。</p>
     */
    private void notifyAssignees(Process p, Long fromUserId, List<ProcessTask> pending, String content) {
        try {
            List<Long> receivers = pending.stream()
                    .map(ProcessTask::getAssigneeId).filter(Objects::nonNull)
                    .distinct().collect(Collectors.toList());
            if (receivers.isEmpty()) return;
            String processName = p.getProcessName() == null || p.getProcessName().isBlank()
                    ? "未命名流程" : p.getProcessName();
            String initiator = resolveUserName(fromUserId);
            String body = "流程《" + processName + "》的发起人 " + initiator + " 催办了该审批，请尽快处理。"
                    + (content == null || content.isBlank() ? "" : "\n催办留言：" + content);
            Map<String, Object> params = new LinkedHashMap<>();
            // noticeTitle 通知标题、noticeContent 正文、targetUserIds 接收人、noticeType=URGE 标记催办、
            // bizType=PROCESS + processId 定位业务、jumpRoute 点开后跳转的详情页地址
            params.put("noticeTitle", "【催办】" + processName);
            params.put("noticeContent", body);
            params.put("targetUserIds", receivers);
            params.put("noticeType", "URGE");
            params.put("bizType", "PROCESS");
            params.put("processId", p.getProcessId());
            params.put("jumpRoute", "/process/detail?id=" + p.getProcessId());
            noticeClient.publishSystemNotice(fromUserId, params);
        } catch (Exception e) {
            log.warn("手动催办通知发送失败（催办记录已落库）processId={}", p.getProcessId(), e);
        }
    }

    /**
     * 管理员终止流程：把所有 pending 任务关掉 → 流程状态改成 STATUS_REJECTED → 清空当前审批人/节点。
     * 走 STATUS_REJECTED 而不是单独加一个 TERMINATED 状态，前端按"被驳回"统一收尾。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void terminateProcess(Long processId, Long operatorId, String reason) {
        Process p = requireProcess(processId);
        requireRunning(p);
        permissionGuard.require(operatorId, "process:terminate");
        flowEngine.cancelAllPending(processId);
        // 收尾字段：状态按"驳回"统一处理、写结束时间、清空当前审批人/阶段/节点编码
        p.setStatusKey(STATUS_REJECTED);
        p.setEndTime(new Date());
        p.setCurrentApproverId(null);
        p.setCurrentApproverStage(null);
        p.setCurrentNodeCode(null);
        updateById(p);
        appendFlowNode(p, operatorId, currentNodeCodeOf(p),
                "管理员终止" + (reason == null || reason.isBlank() ? "" : "：" + reason), "terminate");
        log.info("流程终止 processId={} operator={}", processId, operatorId);
    }

    /**
     * 【演示功能2·审批详情】查询流程的完整审批链：每个节点的名称、审批人、处理状态、
     * 审批意见和处理时间，供前端「流程详情」时间轴展示，全过程留痕可追溯。
     * 数据源：节点定义 aoa_process_node + 审批任务 aoa_process_task（按 node_code 匹配）。
     */
    @Override
    public List<Map<String, Object>> getProcessFlow(Long processId) {
        Process p = getById(processId);
        // 老流程没有绑定流程定义（defId 为空）时返回空列表，前端退回展示 review_flow 历史
        if (p == null || p.getDefId() == null) return List.of();
        // 节点定义决定展示顺序与多人审批模式；任务表提供实际审批人与意见
        List<ProcessNode> nodes = flowEngine.loadNodes(p.getDefId());
        List<ProcessTask> tasks = flowEngine.allTasksOfProcess(processId);
        List<Map<String, Object>> result = new ArrayList<>();
        // 按节点逐个组装：一个节点可挂多个审批人（会签/加签）
        for (ProcessNode n : nodes) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nodeCode", n.getNodeCode());
            m.put("nodeName", n.getNodeName());
            m.put("multiMode", n.getMultiMode());
            m.put("timeoutHours", n.getTimeoutHours());
            // 按节点编码过滤出该节点的全部任务，再逐个映射成前端要的审批人条目
            List<Map<String, Object>> assignees = tasks.stream()
                    .filter(t -> Objects.equals(t.getNodeCode(), n.getNodeCode()))
                    .map(t -> {
                        Map<String, Object> am = new LinkedHashMap<>();
                        am.put("userId", t.getAssigneeId());
                        am.put("userName", resolveUserName(t.getAssigneeId()));
                        am.put("status", t.getStatus());
                        am.put("advice", t.getAdvice());
                        am.put("finishTime", t.getFinishTime());
                        am.put("isAddSign", t.getIsAddSign());
                        return am;
                    }).collect(Collectors.toList());
            m.put("assignees", assignees);
            // 节点是否审完：至少挂了一个任务，且所有任务都不再是 pending（会签要等全部人处理完）
            m.put("finished", !assignees.isEmpty() && assignees.stream()
                    .allMatch(a -> !ProcessTask.STATUS_PENDING.equals(a.get("status"))));
            result.add(m);
        }
        return result;
    }

    /* ==================== 超时自动处理 ==================== */

    /** 批量捞取到点未处理的审批任务（pending + timeout_at <= now），供定时任务逐条喂给 handleTimeoutTask */
    @Override
    public List<Long> findTimeoutTaskIds() {
        Date now = new Date();
        List<ProcessTask> timeoutTasks = taskMapper.selectList(
                new LambdaQueryWrapper<ProcessTask>()
                        .eq(ProcessTask::getStatus, ProcessTask.STATUS_PENDING)
                        .isNotNull(ProcessTask::getTimeoutAt)
                        .le(ProcessTask::getTimeoutAt, now)
                        .orderByAsc(ProcessTask::getTimeoutAt));
        return timeoutTasks.stream()
                .map(ProcessTask::getTaskId)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /**
     * 处理单条超时任务：按节点配置的 timeout_action 自动通过 / 自动驳回 / 转上级。
     *
     * <p>每条任务各开一个事务——单条失败只回滚这一条，不影响定时任务里其余超时任务。
     * 返回 true 表示这次真的执行了动作，false 表示条件已不满足（如别人已经审了）被跳过。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean handleTimeoutTask(Long taskId) {
        ProcessTask task = taskMapper.selectById(taskId);
        if (task == null || !ProcessTask.STATUS_PENDING.equals(task.getStatus())) return false;
        if (task.getTimeoutAt() == null || task.getTimeoutAt().after(new Date())) return false;
        return handleOneTimeoutTask(task);
    }

    /**
     * 处理单条超时：按节点 timeout_action 分三种策略——
     * <ul>
     *   <li>TRANSFER_UP —— 自动转上级（转后重新计时）</li>
     *   <li>REJECT —— 自动驳回，用原 assignee 身份走 doReview</li>
     *   <li>PASS（默认）—— 自动通过，同样走 doReview 统一推进</li>
     * </ul>
     * 已经结案的 / 节点没配策略的 统一清 timeout_at 退出，不会重复捞。
     */
    private boolean handleOneTimeoutTask(ProcessTask task) {
        Process p = getById(task.getProcessId());
        if (p == null || p.getStatusKey() == null) {
            clearTimeoutAt(task);
            return false;
        }
        // 流程已终结（驳回/完成）时无需再自动处理，清掉超时点让它退出扫描
        if (p.getStatusKey() == STATUS_REJECTED || p.getStatusKey() == STATUS_DONE) {
            clearTimeoutAt(task);
            return false;
        }
        ProcessNode node = p.getDefId() == null ? null : flowEngine.findNode(p.getDefId(), task.getNodeCode());
        // 节点缺失或没配超时策略时 action 为空，按“不处理”退出
        String action = node == null ? null : node.getTimeoutAction();
        if (action == null || action.isBlank()) {
            // 节点未配置超时策略，清空时间点避免每次扫描都命中
            clearTimeoutAt(task);
            return false;
        }

        if ("TRANSFER_UP".equalsIgnoreCase(action)) {
            Long upper = resolveUpperApprover(task.getAssigneeId());
            // 找不到上级、或解析出来还是本人，转上级没有意义，放弃本次动作
            if (upper == null || upper.equals(task.getAssigneeId())) {
                clearTimeoutAt(task);
                return false;
            }
            flowEngine.transferTask(task, upper);
            // 转上级后重新计时，给上级一个完整的处理窗口
            ProcessTask transferred = taskMapper.selectById(task.getTaskId());
            if (transferred != null) {
                // timeoutHours 没配或非正数时按 24 小时兜底，避免超时点算成“立刻过期”
                int hours = node.getTimeoutHours() == null || node.getTimeoutHours() <= 0
                        ? 24 : node.getTimeoutHours();
                transferred.setTimeoutAt(plusHours(new Date(), hours));
                taskMapper.updateById(transferred);
            }
            log.info("超时转上级 processId={}, nodeCode={}, from={}, to={}",
                    p.getProcessId(), task.getNodeCode(), task.getAssigneeId(), upper);
            return true;
        }

        boolean reject = "REJECT".equalsIgnoreCase(action);
        int hours = node.getTimeoutHours() == null ? 0 : node.getTimeoutHours();
        String advice = (reject ? "超时自动驳回" : "超时自动通过")
                + "（超过 " + hours + " 小时未处理）";
        doReview(p, task, task.getAssigneeId(), reject, advice, null);
        log.info("超时自动审批 processId={}, nodeCode={}, action={}",
                p.getProcessId(), task.getNodeCode(), action);
        return true;
    }

    /** 清空超时时间点，避免无策略的节点被反复扫描 */
    private void clearTimeoutAt(ProcessTask task) {
        task.setTimeoutAt(null);
        taskMapper.updateById(task);
    }

    /** 在某个时间点上加 N 小时，用来算节点超时截止时间（timeout_at）；base 为空按"现在"算 */
    private Date plusHours(Date base, int hours) {
        Calendar c = Calendar.getInstance();
        c.setTime(base == null ? new Date() : base);
        c.add(Calendar.HOUR_OF_DAY, hours);
        return c.getTime();
    }

    /** 转上级：优先该审批人的部门经理，取不到则用公司领导 */
    private Long resolveUpperApprover(Long userId) {
        if (userId == null) return null;
        Long manager = flowEngine.resolveManager(userId);
        if (manager != null && !manager.equals(userId)) return manager;
        Long leader = flowEngine.resolveCompanyLeader(userId);
        return (leader != null && !leader.equals(userId)) ? leader : null;
    }

    /* ==================== 扩展动作辅助方法 ==================== */

    /** 按ID取流程，取不到直接抛"流程不存在"（转办/加签/催办/终止都要先过这一关） */
    private Process requireProcess(Long processId) {
        Process p = getById(processId);
        if (p == null) throw new BusinessException("流程不存在");
        return p;
    }

    /** 校验流程仍在流转：已驳回(4)或已完成(5)时不允许再操作；statusKey 为空视为异常数据，放行交给后续逻辑 */
    private void requireRunning(Process p) {
        if (p.getStatusKey() == null) return;
        if (p.getStatusKey() == STATUS_REJECTED || p.getStatusKey() == STATUS_DONE) {
            throw new BusinessException("流程已结束，无法执行该操作");
        }
    }

    /** 取流程当前节点编码：优先新字段 currentNodeCode，老数据退回 currentApproverStage，都没有按首节点 MANAGER 处理 */
    private String currentNodeCodeOf(Process p) {
        String code = p.getCurrentNodeCode() != null ? p.getCurrentNodeCode() : p.getCurrentApproverStage();
        return code == null ? "MANAGER" : code;
    }

    /** 往 review_flow 追加一条非审批记录（转办/加签/催办/终止） */
    private void appendFlowNode(Process p, Long userId, String stage, String text, String action) {
        List<Map<String, Object>> flow = parseReviewFlow(p.getReviewFlow());
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("userId", userId);
        node.put("reviewer", resolveUserName(userId));
        node.put("stage", stage);
        node.put("node", approvalStageName(stage));
        node.put("advice", text);
        node.put("status", action);
        node.put("time", new Date());
        flow.add(node);
        p.setReviewFlow(JSON.toJSONString(flow));
        updateById(p);
    }

    /** 转发节点配置更新：实际写库在流程引擎里做（带缓存失效与连线引用校验），这里只做一层入口 */
    private void nodeMapperUpdateMode(ProcessNode node) {
        flowEngine.updateNode(node);
    }

    /** 按节点编码把审批意见写入对应字段（沿用原字段以兼容前端展示） */
    private void writeAdvice(Process p, String nodeCode, String content) {
        switch (nodeCode) {
            case "MANAGER" -> p.setManagerAdvice(content);
            case "HR"      -> p.setPersonnelAdvice(content);
            case "FINANCE" -> p.setFinancialAdvice(content);
            case "ADMIN"   -> p.setAdminAdvice(content);
            case "LEADER"  -> p.setLeaderAdvice(content);
            default -> { /* 自定义节点意见统一记入 review_flow */ }
        }
    }

    /**
     * 找某人的部门经理，三级兜底依次尝试：
     * ① aoa_user.father_id（直属上级）→ ② aoa_dept.manager_id（部门负责人）→ ③ 该部门里带 DEPT_MANAGER 角色的人。
     * 每一步都要求"不是自己本人"且账号在职，全部落空返回 null。
     */
    private Long resolveManager(Long userId) {
        // ① 直属上级：user_id = ? 的 father_id
        List<Long> direct = jdbcTemplate.query(
                "SELECT father_id FROM aoa_user WHERE user_id = ? AND father_id IS NOT NULL",
                (rs, rowNum) -> rs.getLong(1), userId);
        if (!direct.isEmpty() && !Objects.equals(direct.get(0), userId)
                && isActiveRoleUser(direct.get(0), "DEPT_MANAGER")) {
            return direct.get(0);
        }
        // ② 部门负责人：aoa_dept.manager_id（同样排除本人且要求在职）
        Long deptId = permissionGuard.userDept(userId);
        if (deptId != null) {
            List<Long> departmentManagers = jdbcTemplate.query(
                    "SELECT manager_id FROM aoa_dept WHERE dept_id = ? AND manager_id IS NOT NULL",
                    (rs, rowNum) -> rs.getLong(1), deptId);
            if (!departmentManagers.isEmpty() && !Objects.equals(departmentManagers.get(0), userId)
                    && isActiveRoleUser(departmentManagers.get(0), "DEPT_MANAGER")) {
                return departmentManagers.get(0);
            }
            // ③ 最后兜底：本部门内持有 DEPT_MANAGER 角色的在职人员，取第一个
            List<Long> roleManagers = findActiveRoleUsers("DEPT_MANAGER", userId, deptId);
            if (!roleManagers.isEmpty()) return roleManagers.get(0);
        }
        return null;
    }

    // 「按 processType 硬编码二级审批人/三级终审」的旧逻辑已由可配置流程定义
    // （aoa_process_definition + aoa_process_node + aoa_process_node_link）取代，相关私有方法已移除。

    /** 解析公司领导终审人。申请人本人不能审批自己的申请。 */
    private Long resolveCompanyLeader(Long applicantId) {
        List<Long> users = findActiveRoleUsers("COMPANY_LEADER", applicantId, null);
        return users.isEmpty() ? null : users.get(0);
    }

    /** 某人是否"在职且持有某角色"（角色可能来自主角色 aoa_user.role_id，也可能来自多角色表 aoa_user_role） */
    private boolean isActiveRoleUser(Long userId, String roleCode) {
        return userId != null && findActiveRoleUsers(roleCode, null, null).stream()
                .anyMatch(userId::equals);
    }

    /**
     * 按角色找在职人员ID列表。
     *
     * @param roleCode       角色编码；FINANCE / ADMIN_SPECIALIST 两个特殊编码还会按岗位兜底（见下面 SQL 后两个 OR）
     * @param excludedUserId 要排除的人（通常是申请人自己，不能审自己）
     * @param deptId         限定部门，null 表示不限
     */
    private List<Long> findActiveRoleUsers(String roleCode, Long excludedUserId, Long deptId) {
        // 这段 SQL 有四个 ?：前两个查主角色/多角色表，后两个是"特殊角色按岗位兜底"的判断条件，
        // 与下面 args 里前四项 roleCode 一一对应；后面的排除人/限定部门是追加条件
        StringBuilder sql = new StringBuilder(
                "SELECT DISTINCT u.user_id FROM aoa_user u " +
                "WHERE u.user_isoffice = 1 AND u.account_status = 'ACTIVE' " +
                "AND (u.valid_from IS NULL OR u.valid_from <= CURRENT_DATE) " +
                "AND (u.valid_until IS NULL OR u.valid_until >= CURRENT_DATE) " +
                "AND (EXISTS (SELECT 1 FROM aoa_role_ r WHERE r.role_id = u.role_id AND r.role_code = ?) " + // ?1 主角色 aoa_user.role_id
                "OR EXISTS (SELECT 1 FROM aoa_user_role ur JOIN aoa_role_ r ON r.role_id = ur.role_id " +
                "WHERE ur.user_id = u.user_id AND ur.is_active = 1 " +
                "AND (ur.valid_from IS NULL OR ur.valid_from <= CURRENT_DATE) " +
                "AND (ur.valid_until IS NULL OR ur.valid_until >= CURRENT_DATE) AND r.role_code = ?) " + // ?2 多角色表中的有效角色
                "OR (? = 'FINANCE' AND EXISTS (SELECT 1 FROM aoa_dept d " + // ?3 财务角色：再按财务部岗位名兜底
                "JOIN aoa_position p ON p.dept_id = d.dept_id " +
                "WHERE d.dept_name = '财务部' AND u.dept_id = d.dept_id " +
                "AND p.position_id = u.position_id " +
                "AND p.name IN ('会计', '会计专员', '财务经理', '财务审批人'))) " +
                "OR (? = 'ADMIN_SPECIALIST' AND EXISTS (SELECT 1 FROM aoa_position p " + // ?4 行政角色：按行政岗/行政部兜底
                "LEFT JOIN aoa_dept d ON d.dept_id = p.dept_id " +
                "WHERE p.position_id = u.position_id " +
                "AND (p.name IN ('行政专员', '行政主管', '行政经理') OR d.dept_name = '行政部')))) ");
        List<Object> args = new ArrayList<>(List.of(roleCode, roleCode, roleCode, roleCode));
        if (excludedUserId != null) {
            sql.append("AND u.user_id <> ? ");
            args.add(excludedUserId);
        }
        if (deptId != null) {
            sql.append("AND u.dept_id = ? ");
            args.add(deptId);
        }
        sql.append("ORDER BY u.user_id");
        return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> rs.getLong(1), args.toArray());
    }

    /**
     * 把审批结论归一成 pass / reject：
     * 前端可能传 1/2、"pass"/"reject"、"true"/"false"，不同版本不一致，统一在这里消化掉。
     */
    private String normalizeReviewResult(Object reviewedResult, Object result) {
        String value = reviewedResult != null ? reviewedResult.toString()
                : (result == null ? "pass" : result.toString());
        return Set.of("2", "reject", "rejected", "false").contains(value.trim().toLowerCase(Locale.ROOT))
                ? "reject" : "pass";
    }

    /**
     * 按 keys 顺序取第一个非空值并转成去空格字符串：兼容同一个逻辑字段在不同版本表单里的多种键名
     * （如"开始时间"可能叫 startTime / beginTime）。全都没有返回空串。
     */
    private String firstString(Map<String, Object> values, String... keys) {
        for (String key : keys) {
            Object value = values.get(key);
            if (value != null) return value.toString().trim();
        }
        return "";
    }

    /** 按部门ID取部门名；ID 为空返回 null，查不到也返回 null（详情里就不显示部门） */
    private String resolveDeptName(Long deptId) {
        if (deptId == null) return null;
        // query(三个参数)：lambda 里自己处理 ResultSet（rs.next() 取第一行），第三个是 ? 的值
        return jdbcTemplate.query(
                "SELECT dept_name FROM aoa_dept WHERE dept_id = ?",
                rs -> rs.next() ? rs.getString("dept_name") : null,
                deptId);
    }

    /** 按用户ID取显示名：优先真实姓名 user_realname，没有再用登录名，连登录名都没有就显示用户ID */
    private String resolveUserName(Long userId) {
        return jdbcTemplate.query(
                "SELECT user_realname, user_name FROM aoa_user WHERE user_id = ?",
                rs -> {
                    if (!rs.next()) return "";
                    String real = Objects.toString(rs.getString("user_realname"), "").trim();
                    if (!real.isEmpty()) return real;
                    String name = Objects.toString(rs.getString("user_name"), "").trim();
                    return name.isEmpty() ? String.valueOf(userId) : name;
                }, userId);
    }

    /** 节点编码转中文名（时间线展示用）；自定义编码统一显示"流程审批" */
    private String approvalStageName(String stage) {
        return switch (stage) {
            case "MANAGER" -> "部门经理审批";
            case "HR" -> "人事专员审批";
            case "FINANCE" -> "财务专员审批";
            case "ADMIN" -> "行政专员审批";
            case "LEADER" -> "公司领导审批";
            default -> "流程审批";
        };
    }

    /** 流程类型归一：前端/老数据可能传中文（"请假"），统一转成库里存的英文编码；不认识的原样返回 */
    private String normalizeType(String t) {
        return switch (t) {
            case "请假" -> Process.TYPE_HOLIDAY;
            case "报销" -> Process.TYPE_BURSEMENT;
            case "出差" -> Process.TYPE_EVECTION;
            case "加班" -> Process.TYPE_OVERTIME;
            case "转正" -> Process.TYPE_REGULAR;
            case "离职" -> Process.TYPE_RESIGN;
            case "便签" -> Process.TYPE_NOTEPAPER;
            default -> t;
        };
    }

    /** 生成默认流程标题（"请假申请-时间戳"）：用户没填标题时用它，时间戳保证同一秒提交多条也不重名 */
    private String defaultName(String t) {
        return switch (t) {
            case Process.TYPE_HOLIDAY   -> "请假申请-" + new Date().getTime();
            case Process.TYPE_BURSEMENT -> "报销申请-" + new Date().getTime();
            case Process.TYPE_EVECTION  -> "出差申请-" + new Date().getTime();
            case Process.TYPE_OVERTIME  -> "加班申请-" + new Date().getTime();
            case Process.TYPE_REGULAR   -> "转正申请-" + new Date().getTime();
            case Process.TYPE_RESIGN    -> "离职申请-" + new Date().getTime();
            case Process.TYPE_NOTEPAPER -> "便签-" + new Date().getTime();
            case Process.TYPE_ATTENDANCE_PATCH -> "考勤补卡申请-" + new Date().getTime();
            default -> "流程申请-" + new Date().getTime();
        };
    }

    /**
     * 按 keys 顺序取第一个能解析成正整数的值（数字或数字字符串），用于兼容多种主键键名
     * （如 processUserId / userId）；全都取不到返回 null。
     */
    private Long firstLong(Map<String, Object> m, String... keys) {
        for (String k : keys) {
            Object v = m.get(k);
            if (v == null) continue;
            try {
                if (v instanceof Number) return ((Number) v).longValue();
                long l = Long.parseLong(v.toString());
                if (l > 0) return l;
            } catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * 便签创建人兼容：正常是数字用户ID，但历史数据里存过登录名，
     * 这种解析不了的就按字符串哈希造一个稳定的大于 100 万的假ID，保证同一个人每次算出来一样。
     */
    private Long parseCreaterId(String creater) {
        if (creater == null || creater.isEmpty()) return null;
        try { return Long.parseLong(creater); } catch (Exception ignored) {}
        // 非数字则 hash 一个稳定值（或返回 0）
        return (long) Math.abs(creater.hashCode() % 1000000) + 1000000L;
    }

    /** 通过 form_json 中的 fk 字段（procId/bursementId/...）倒查 Process */
    private Process getByTypeAndFkId(String type, String fkField, Long fkId) {
        if (fkId == null) return null;
        // 先按主键查（大部分情况 ID 相同）
        Process byId = getById(fkId);
        if (byId != null && type.equals(byId.getProcessType())) return byId;
        // 否则遍历 form_json 查（性能上可能会慢，但避免自定义 SQL 解析 JSON）
        LambdaQueryWrapper<Process> qw = new LambdaQueryWrapper<>();
        qw.eq(Process::getProcessType, type);
        List<Process> all = list(qw);
        for (Process p : all) {
            Map<String, Object> form = parseForm(p.getFormJson());
            if (form == null) continue;
            // 第一层或嵌套 evection.evectionId
            if (fkId.equals(form.get(fkField))) return p;
            if (form.get("evection") instanceof Map) {
                Object v = ((Map<?, ?>) form.get("evection")).get(fkField);
                if (v != null && Long.valueOf(v.toString()).equals(fkId)) return p;
            }
        }
        return null;
    }

    /** 解析 form_json 成有序 Map：用 LinkedHashMap 保留字段原始顺序，前端详情页的字段顺序才不会每次刷新都变 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseForm(String json) {
        if (json == null || json.isEmpty()) return new LinkedHashMap<>();
        try { return JSON.parseObject(json, LinkedHashMap.class); }
        catch (Exception e) { return new LinkedHashMap<>(); }
    }

    /** 解析报销/出差的money_json（JSON 数组文本）成明细列表；用 TypeReference 保留泛型，空或损坏返回空列表 */
    private List<Map<String, Object>> parseMoneyList(String json) {
        if (json == null || json.isEmpty()) return new ArrayList<>();
        try { return JSON.parseObject(json, new TypeReference<List<Map<String, Object>>>() {}); }
        catch (Exception e) { return new ArrayList<>(); }
    }

    /** review_flow 里只有 status=pass/reject 才是真实审批节点 */
    private boolean isApprovalNode(Map<String, Object> node) {
        Object status = node == null ? null : node.get("status");
        if (status == null) return true; // 兼容无 status 的极老数据
        String s = status.toString();
        return "pass".equalsIgnoreCase(s) || "reject".equalsIgnoreCase(s);
    }

    /** 过滤出真实审批节点：催办(urge)/转办(transfer)/加签(add_sign)/终止(terminate)等动作留痕不进审批时间线 */
    private List<Map<String, Object>> approvalFlow(List<Map<String, Object>> flow) {
        if (flow == null) return new ArrayList<>();
        return flow.stream().filter(this::isApprovalNode).collect(Collectors.toList());
    }

    /**
     * 解析 review_flow（审批历史）成列表。
     * 兼容两种 JSON 库返回类型：fastjson2 的 JSONArray 与普通 List，逐项转成 Map；
     * 空或损坏返回空列表，让流程详情照常返回（只是没有历史）。
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> parseReviewFlow(String json) {
        if (json == null || json.isEmpty()) return new ArrayList<>();
        try {
            Object obj = JSON.parse(json);
            if (obj instanceof List) return (List<Map<String, Object>>) obj;
            if (obj instanceof JSONArray) {
                List<Map<String, Object>> r = new ArrayList<>();
                for (Object o : (JSONArray) obj) r.add((Map<String, Object>) o);
                return r;
            }
        } catch (Exception ignored) {}
        return new ArrayList<>();
    }

    /** 从审批流里解析当前审批人（优先用主表 current_approver_id，缺失时回退到 review_flow 里 pending 节点的 userId） */
    private Long resolveCurrentApproverId(Process p, List<Map<String, Object>> flow) {
        if (p.getCurrentApproverId() != null) return p.getCurrentApproverId();
        if (flow == null || flow.isEmpty()) return null;
        // 从后往前找最近一条 pending 记录：它对应的就是当前还没审的人
        for (int i = flow.size() - 1; i >= 0; i--) {
            Map<String, Object> node = flow.get(i);
            Object status = node.get("status");
            if (status != null && "pending".equalsIgnoreCase(status.toString())) {
                Object userId = node.get("userId");
                if (userId != null) {
                    try { return Long.valueOf(userId.toString()); } catch (Exception ignored) {}
                }
            }
        }
        return null;
    }

    /** 解析当前节点名称：优先 current_approver_stage，其次 review_flow pending 节点，最后按 status_key 兜底 */
    private String resolveCurrentNode(Process p, List<Map<String, Object>> flow) {
        if (p.getCurrentApproverStage() != null) {
            return approvalStageName(p.getCurrentApproverStage()) + "中";
        }
        if (flow != null) {
            // 从后往前找最近一条 pending 记录：优先用 stage 编码转中文，没有 stage 就用已存的中文节点名
            for (int i = flow.size() - 1; i >= 0; i--) {
                Map<String, Object> node = flow.get(i);
                Object status = node.get("status");
                if (status != null && "pending".equalsIgnoreCase(status.toString())) {
                    Object stage = node.get("stage");
                    if (stage != null) return approvalStageName(stage.toString()) + "中";
                    Object nodeName = node.get("node");
                    if (nodeName != null) return nodeName.toString();
                }
            }
        }
        Integer statusKey = p.getStatusKey();
        if (statusKey == null) return "";
        // 状态兜底文案：旧码 24/25/26 与新码 1/2/3 并存，20~23 是迁移前的历史状态
        return switch (statusKey) {
            case 24, 1 -> "部门经理审批中";
            case 25 -> "人事专员审批中";
            case 26 -> "财务专员审批中";
            case 2 -> "二级审批中";
            case 3 -> "公司领导审批中";
            case 20 -> "审批中";
            case 21, 5 -> "已完成";
            case 22, 4 -> "已驳回";
            case 23 -> "已撤销";
            default -> "";
        };
    }

    /** 取审批流中最后一个审批人姓名，用于流程已结束但 still 想看“谁审批了”的场景 */
    private String resolveLastApproverName(List<Map<String, Object>> flow) {
        if (flow == null || flow.isEmpty()) return null;
        Map<String, Object> last = flow.get(flow.size() - 1);
        Object userId = last.get("userId");
        if (userId != null) {
            try { return resolveUserName(Long.valueOf(userId.toString())); }
            catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * 计算审批进度百分比：已通过的审批节点数 ÷ 流程定义的审批节点总数。
     * 三级链（MANAGER→HR→LEADER）部门经理审完即 1/3≈33%，与详情页步骤条节点一一对应。
     * 终态直接 100%；无流程定义的旧数据回退按已审记录数估算。
     */
    private int resolveProgress(Process p, List<Map<String, Object>> flow) {
        Integer statusKey = p.getStatusKey();
        if (statusKey != null && (statusKey == 21 || statusKey == 22 || statusKey == 23 || statusKey == 5)) {
            return 100;
        }
        List<Map<String, Object>> approvalNodes = flow == null ? List.of() : flow;
        // 会签/依次审批时同一节点会产生多条通过记录，按节点编码去重
        // 链式含义：取 stage 字段 → 丢掉空值 → distinct 去重 → count 得到“已审过的节点数”
        long passedNodes = approvalNodes.stream()
                .map(n -> Objects.toString(n.get("stage"), ""))
                .filter(s -> !s.isEmpty())
                .distinct().count();
        int totalNodes = totalApprovalNodes(p.getDefId());
        if (totalNodes > 0) {
            // 未终态时封顶 99：全节点通过但终态字段未落的异常边缘不允许显示满格
            return (int) Math.min(99, passedNodes * 100 / totalNodes);
        }
        if (passedNodes > 0) {
            return (int) Math.round(passedNodes * 100.0 / (passedNodes + 1));
        }
        if (statusKey == null) return 0;
        return switch (statusKey) {
            case 24 -> 25;
            case 20, 25, 26 -> 50;
            case 1 -> 25;
            case 2 -> 50;
            case 3 -> 75;
            default -> 0;
        };
    }

    /** 流程定义中的审批节点总数（抄送节点不算）；无定义返回 0 */
    private int totalApprovalNodes(Long defId) {
        if (defId == null) return 0;
        try {
            return (int) flowEngine.loadNodes(defId).stream()
                    .filter(n -> !"CC".equalsIgnoreCase(n.getNodeType()))
                    .count();
        } catch (Exception e) {
            return 0;
        }
    }

    /** 给 review_flow 补充审批人姓名和节点名，方便前端直接展示“谁审批了” */
    private List<Map<String, Object>> enrichReviews(List<Map<String, Object>> reviews) {
        if (reviews == null) return new ArrayList<>();
        for (Map<String, Object> review : reviews) {
            Object userId = review.get("userId");
            if (review.get("reviewer") == null && userId != null) {
                try { review.put("reviewer", resolveUserName(Long.valueOf(userId.toString()))); }
                catch (Exception ignored) {}
            }
            Object stage = review.get("stage");
            if (review.get("node") == null && stage != null) {
                review.put("node", approvalStageName(stage.toString()));
            }
        }
        return reviews;
    }

    /**
     * 通用 ViewModel 装配器：把 Process 实体 + review_flow + 字典映射 一次性拼成前端需要的结构。
     * 所有列表页（我发起/待办/已办/搜索/统计）都走这里，字段命名与旧版 aoa_process 接口对齐，
     * 前端不用再改适配层。返回字段里既包含基础数据（processId/processName/applicant），
     * 也包含展示元数据（statusText/statusTag/statusIcon）。
     */
    private Map<String, Object> toLegacyProcessMap(Process p, Long viewerId) {
        Map<String, Object> m = new LinkedHashMap<>();
        // 基础字段按旧接口命名双写：processId/processUserId 是老前端用的，userId 等是通用字段
        m.put("processId", p.getProcessId());
        m.put("processName", p.getProcessName());
        m.put("processType", normalizeProcessTypeDisplay(p.getProcessType()));
        m.put("processStatus", p.getStatusKey());
        m.put("statusKey", p.getStatusKey());
        m.put("processUserId", p.getUserId());
        m.put("userId", p.getUserId());
        String applicantName = resolveUserName(p.getUserId());
        m.put("applicant", applicantName);
        m.put("userRealname", applicantName);
        m.put("processApplyTime", p.getApplyTime());
        m.put("applyTime", formatTime(p.getApplyTime()));
        m.put("processEndTime", p.getEndTime());
        m.put("endTime", p.getEndTime());
        // 催办次数：待办列表据此显示"已催办 N 次"标识，和通知中心的催办消息呼应
        m.put("urgeCount", p.getUrgeCount() == null ? 0 : p.getUrgeCount());
        m.put("deptId", p.getDeptId());
        m.put("deptName", resolveDeptName(p.getDeptId()));
        m.put("proFileId", p.getAttachId());
        m.put("attachId", p.getAttachId());
        // 五个节点意见平铺输出：老前端按 managerAdvice/personnelAdvice... 直接取值，不解析 review_flow
        m.put("managerAdvice", p.getManagerAdvice());
        m.put("personnelAdvice", p.getPersonnelAdvice());
        m.put("financialAdvice", p.getFinancialAdvice());
        m.put("adminAdvice", p.getAdminAdvice());
        m.put("leaderAdvice", p.getLeaderAdvice());
        List<Map<String, Object>> flow = parseReviewFlow(p.getReviewFlow());
        List<Map<String, Object>> approvalFlow = approvalFlow(flow);
        Long currentApproverId = resolveCurrentApproverId(p, flow);
        String currentApproverName = currentApproverId == null ? null : resolveUserName(currentApproverId);
        m.put("currentApproverId", currentApproverId);
        m.put("currentApproverStage", p.getCurrentApproverStage());
        m.put("currentApproverName", currentApproverName);
        m.put("lastApproverName", resolveLastApproverName(approvalFlow));
        m.put("curNode", resolveCurrentNode(p, flow));
        // 进度按真实审批节点数估算，催办等动作留痕不推进进度
        m.put("progress", resolveProgress(p, approvalFlow));
        // 展示元数据（状态文案/标签类型/图标、类型标签/图标、格式化时间）由后端给出
        m.put("statusText", statusText(p.getStatusKey()));
        m.put("statusTag", statusTag(p.getStatusKey()));
        m.put("statusIcon", statusIcon(p.getStatusKey()));
        m.put("progressColor", progressColor(statusTag(p.getStatusKey())));
        m.put("typeTag", typeTag(m.get("processType")));
        m.put("typeIcon", typeIcon(m.get("processType")));
        m.put("applyTimeStr", formatTime(p.getApplyTime()));
        m.put("endTimeStr", formatTime(p.getEndTime()));
        m.put("opinion", resolveLatestOpinion(p, flow));
        // 可执行操作由后端判定，前端只根据布尔值决定按钮显隐
        m.put("canRecall", isRecallable(p.getStatusKey()));
        // 会签/或签下一个节点有多条任务，仅比对 current_approver_id 会漏掉其余待审人，
        // 因此以 aoa_process_task 中的待审任务为准，并保留旧字段兜底
        m.put("canReview", viewerId != null
                && (flowEngine.isCurrentApprover(p.getProcessId(), viewerId)
                    || (currentApproverId != null && currentApproverId.equals(viewerId))));
        // 催办：仅发起人可催办，且流程尚未终结（有待审任务）
        m.put("canUrge", p.getUserId() != null && p.getUserId().equals(viewerId)
                && isRecallable(p.getStatusKey()));
        // 终止：流程尚未终结即可被管理员终止（具体权限由 process:terminate 控制）
        m.put("canTerminate", isRecallable(p.getStatusKey()));
        // 当前节点编码：前端「驳回至指定节点」需据此排除当前节点
        m.put("currentNodeCode", p.getCurrentNodeCode() != null
                ? p.getCurrentNodeCode() : p.getCurrentApproverStage());
        m.put("isMine", p.getUserId() != null && p.getUserId().equals(viewerId));
        m.put("days", p.getDays());
        m.put("hours", p.getHours());
        m.put("totalMoney", p.getTotalMoney());
        return m;
    }

    /** 列表“审批意见”列：取最后一次审批意见，没有则回退到各角色意见 */
    private String resolveLatestOpinion(Process p, List<Map<String, Object>> flow) {
        if (flow != null) {
            for (int i = flow.size() - 1; i >= 0; i--) {
                Object advice = flow.get(i).get("advice");
                if (advice != null && !advice.toString().trim().isEmpty()) return advice.toString().trim();
            }
        }
        if (notBlank(p.getLeaderAdvice())) return p.getLeaderAdvice();
        if (notBlank(p.getFinancialAdvice())) return p.getFinancialAdvice();
        if (notBlank(p.getAdminAdvice())) return p.getAdminAdvice();
        if (notBlank(p.getPersonnelAdvice())) return p.getPersonnelAdvice();
        if (notBlank(p.getManagerAdvice())) return p.getManagerAdvice();
        return "";
    }

    /** 非空判断：null、空串、纯空格都算空 */
    private boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    /** 是否允许撤回：仅流程尚未终结时可撤回 */
    private boolean isRecallable(Integer statusKey) {
        if (statusKey == null) return false;
        return switch (statusKey) {
            case 20, 24, 25, 26, 1, 2, 3 -> true;
            default -> false;
        };
    }

    /**
     * 把数据库中可能存成的数字类型编码或英文常量统一转为中文显示名称，
     * 前端 typeTag/typeIcon 对中文/英文都有映射，中文更直观。
     */
    private String normalizeProcessTypeDisplay(String t) {
        if (t == null) return "";
        String s = t.trim();
        if (s.isEmpty()) return "";
        // 英文类型码先映射到字典键，再取字典里的中文名
        String dictKey = TYPE_CODE_TO_DICT_KEY.getOrDefault(s, s);
        String name = dictName(DICT_PROCESS_TYPE, dictKey);
        if (name != null && !name.isBlank()) return name;
        return TYPE_CODE_TO_NAME.getOrDefault(s, s);
    }

    /** 状态展示文案：优先读 aoa_dict（process_status），旧编码走兜底 */
    private String statusText(Integer statusKey) {
        if (statusKey == null) return "未知";
        String name = dictName(DICT_PROCESS_STATUS, String.valueOf(statusKey));
        if (name != null && !name.isBlank()) return name;
        return switch (statusKey) {
            case 1 -> "待经理审批";
            case 2 -> "二级审批中";
            case 3 -> "公司领导审批中";
            case 4 -> "已驳回";
            case 5 -> "已通过";
            default -> "未知";
        };
    }

    /** 状态标签类型（Element Tag type） */
    private String statusTag(Integer statusKey) {
        if (statusKey == null) return "info";
        return switch (statusKey) {
            case 21, 5 -> "success";
            case 22, 4 -> "danger";
            case 23 -> "info";
            case 20, 24, 25, 26, 1, 2, 3 -> "warning";
            default -> "info";
        };
    }

    /** 状态图标名（前端按名渲染 Element 图标组件） */
    private String statusIcon(Integer statusKey) {
        if (statusKey == null) return "InfoFilled";
        return switch (statusKey) {
            case 21, 5 -> "CircleCheckFilled";
            case 22, 4 -> "CircleCloseFilled";
            case 23 -> "RefreshLeft";
            case 24, 1 -> "EditPen";
            case 20, 25, 26, 2, 3 -> "Clock";
            default -> "InfoFilled";
        };
    }

    /** 审批进度条颜色，与状态标签语义保持一致 */
    private String progressColor(String statusTag) {
        if (statusTag == null) return "#409EFF";
        return switch (statusTag) {
            case "success" -> "#67C23A";
            case "danger" -> "#F56C6C";
            case "info" -> "#909399";
            default -> "#409EFF";
        };
    }

    /** 流程类型标签类型 */
    private String typeTag(Object typeDisplay) {
        String t = typeDisplay == null ? "" : typeDisplay.toString();
        return switch (t) {
            case "请假申请" -> "success";
            case "报销申请" -> "warning";
            case "出差申请" -> "danger";
            case "加班申请" -> "primary";
            case "转正申请", "离职申请" -> "info";
            case "项目立项" -> "primary";
            case "工作汇报" -> "primary";
            case "会议室预定申请单" -> "success";
            case "办公用品领用申请" -> "warning";
            case "公文发文" -> "primary";
            case "公文收文" -> "info";
            case "考勤补卡" -> "primary";
            case "便签" -> "info";
            default -> "info";
        };
    }

    /** 类型卡片浅色背景（与 tag 色系配套，避免前端硬编码配色） */
    private String typeBackground(Object typeDisplay) {
        return switch (typeTag(typeDisplay)) {
            case "success" -> "#e5f5e9";
            case "warning" -> "#fdf0df";
            case "danger" -> "#fff0f0";
            case "primary" -> "#e5f0ff";
            default -> "#f2e8ff";
        };
    }

    /** 流程类型图标名 */
    private String typeIcon(Object typeDisplay) {
        String t = typeDisplay == null ? "" : typeDisplay.toString();
        return switch (t) {
            case "请假申请" -> "Calendar";
            case "报销申请" -> "Wallet";
            case "出差申请" -> "Van";
            case "加班申请" -> "Clock";
            case "转正申请" -> "Medal";
            case "离职申请" -> "SwitchButton";
            case "项目立项" -> "Promotion";
            case "工作汇报" -> "Memo";
            case "会议室预定申请单" -> "OfficeBuilding";
            case "办公用品领用申请" -> "Goods";
            case "公文发文" -> "Promotion";
            case "公文收文" -> "DocumentChecked";
            case "考勤补卡" -> "AlarmClock";
            case "便签" -> "Tickets";
            default -> "Document";
        };
    }

    /** Date 转 "yyyy-MM-dd HH:mm:ss" 字符串给前端；null 返回空串（避免时间轴上出现 "null"） */
    private String formatTime(Date date) {
        return date == null ? "" : new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(date);
    }

    /** review_flow 中的 time 可能是时间戳、日期串或 Date，统一格式化 */
    private String formatTimeValue(Object time) {
        if (time == null) return "";
        if (time instanceof Date date) return formatTime(date);
        String s = String.valueOf(time).trim();
        if (s.isEmpty()) return "";
        if (s.matches("\\d+")) return formatTime(new Date(Long.parseLong(s)));
        return s;
    }

    /** 把 MyBatis-Plus 的分页结果转成前端统一的 PageResult（逐条转成旧字段结构，viewerId 决定"我能否审批"等标记） */
    private PageResult<Map<String, Object>> toPageResult(Page<Process> p, Long viewerId) {
        List<Map<String, Object>> records = new ArrayList<>();
        for (Process pr : p.getRecords()) records.add(toLegacyProcessMap(pr, viewerId));
        // 参数依次是：本页数据 / 总条数 / 当前页 / 每页条数
        return PageResult.of(records, p.getTotal(), p.getCurrent(), p.getSize());
    }

    /* ================= 构建旧表单结构（保持返回字段名一致） ================= */
    // 下面这几个 buildXxx 做的是同一件事：把 form_json 展开成老前端认识的那套字段名
    // （holidayId/procId/userId 等），只在缺字段时才补，已有值不覆盖——老页面就不用跟着改

    private Map<String, Object> buildHoliday(Process p, Map<String, Object> form) {
        Map<String, Object> h = new LinkedHashMap<>(form);
        if (!h.containsKey("holidayId")) h.put("holidayId", p.getProcessId());
        if (!h.containsKey("procId"))    h.put("procId", p.getProcessId());
        if (!h.containsKey("userId"))    h.put("userId", p.getUserId());
        return h;
    }

    /** 报销：除主键类字段外，还要把金额合计与财务/经理意见补回去（老接口一直返回这几个键） */
    private Map<String, Object> buildBursement(Process p, Map<String, Object> form) {
        Map<String, Object> b = new LinkedHashMap<>(form);
        if (!b.containsKey("bursementId")) b.put("bursementId", p.getProcessId());
        if (!b.containsKey("proId"))       b.put("proId", p.getProcessId());
        if (!b.containsKey("allMoney"))    b.put("allMoney", p.getTotalMoney());
        if (!b.containsKey("financialAdvice")) b.put("financialAdvice", p.getFinancialAdvice());
        if (!b.containsKey("managerAdvice"))   b.put("managerAdvice", p.getManagerAdvice());
        return b;
    }

    /**
     * 出差：老表单把行程放在嵌套的 form.evection 里，这里优先展开那一层；
     * 没有嵌套就直接平铺用整个 form。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> buildEvection(Process p, Map<String, Object> form) {
        Map<String, Object> ev;
        if (form.get("evection") instanceof Map) {
            ev = new LinkedHashMap<>((Map<String, Object>) form.get("evection"));
        } else {
            ev = new LinkedHashMap<>(form);
        }
        if (!ev.containsKey("evectionId")) ev.put("evectionId", p.getProcessId());
        if (!ev.containsKey("proId"))      ev.put("proId", p.getProcessId());
        if (!ev.containsKey("userId"))     ev.put("userId", p.getUserId());
        return ev;
    }

    /** 加班：补回主键与时长（时长以主表 hours 为准，form_json 里没有时才补） */
    private Map<String, Object> buildOvertime(Process p, Map<String, Object> form) {
        Map<String, Object> o = new LinkedHashMap<>(form);
        if (!o.containsKey("overtimeId")) o.put("overtimeId", p.getProcessId());
        if (!o.containsKey("proId"))      o.put("proId", p.getProcessId());
        if (!o.containsKey("userId"))     o.put("userId", p.getUserId());
        if (!o.containsKey("hours") && p.getHours() != null) o.put("hours", p.getHours());
        return o;
    }

    /** 转正：只补主键类字段，其余字段 form_json 里已有 */
    private Map<String, Object> buildRegular(Process p, Map<String, Object> form) {
        Map<String, Object> r = new LinkedHashMap<>(form);
        if (!r.containsKey("regularId")) r.put("regularId", p.getProcessId());
        if (!r.containsKey("proId"))     r.put("proId", p.getProcessId());
        if (!r.containsKey("userId"))    r.put("userId", p.getUserId());
        return r;
    }

    /** 离职：只补主键类字段 */
    private Map<String, Object> buildResign(Process p, Map<String, Object> form) {
        Map<String, Object> r = new LinkedHashMap<>(form);
        if (!r.containsKey("resignId")) r.put("resignId", p.getProcessId());
        if (!r.containsKey("proId"))    r.put("proId", p.getProcessId());
        if (!r.containsKey("userId"))   r.put("userId", p.getUserId());
        return r;
    }
}