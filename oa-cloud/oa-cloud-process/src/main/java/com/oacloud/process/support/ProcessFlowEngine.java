package com.oacloud.process.support;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.oacloud.api.mail.MailClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.process.entity.Process;
import com.oacloud.process.entity.ProcessDefinition;
import com.oacloud.process.entity.ProcessNode;
import com.oacloud.process.entity.ProcessNodeLink;
import com.oacloud.process.entity.ProcessTask;
import com.oacloud.process.mapper.ProcessDefinitionMapper;
import com.oacloud.process.mapper.ProcessNodeLinkMapper;
import com.oacloud.process.mapper.ProcessNodeMapper;
import com.oacloud.process.mapper.ProcessTaskMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 可配置审批流程引擎
 *
 * 职责：
 *  1. 加载流程定义与节点（替代原硬编码 switch(processType)）
 *  2. 按策略解析审批人（部门主管 / 角色 / 指定人 / 公司领导）
 *  3. 生成审批任务（单人一条，会签/或签多条）
 *  4. 判定节点完成（ALL 会签 / ANY 或签 / SEQUENTIAL 依次）
 *  5. 依据连线与条件表达式推进到下一节点
 *
 * 向后兼容：节点编码沿用原 stage（MANAGER / HR / FINANCE / ADMIN / LEADER），
 * 默认流程定义完全复刻原硬编码审批链，因此升级后行为不变。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProcessFlowEngine {

    private final ProcessDefinitionMapper definitionMapper; // 流程定义（审批链版本）表 aoa_process_definition
    private final ProcessNodeMapper nodeMapper;             // 流程节点表 aoa_process_node（每版审批链上的各个审批节点）
    private final ProcessNodeLinkMapper linkMapper;         // 节点连线表 aoa_process_node_link（含条件表达式与默认分支）
    private final ProcessTaskMapper taskMapper;             // 审批任务表 aoa_process_task（每人每次待审一条记录）
    private final JdbcTemplate jdbcTemplate;                // 裸 SQL：用户/部门/角色/项目等跨模块表用它查，不再包 Mapper
    private final PermissionGuard permissionGuard;          // 权限守卫：这里只用它按用户ID反查所属部门
    private final ConditionEvaluator conditionEvaluator;    // 连线条件表达式求值器（金额>5000 这类判断交给它）
    private final MailClient mailClient;                    // 邮件/站内信客户端，任务生成后通知审批人

    /** 生成审批任务时是否下发站内信（默认开启，邮件服务不可用时不影响审批流转） */
    @Value("${oa.process.task.notify:true}")
    private boolean taskNotifyEnabled; // 配置项 oa.process.task.notify：true 发站内信，false 静默建任务

    /* ==================== 1. 定义与节点加载 ==================== */

    /** 按流程类型加载启用的流程定义 */
    public ProcessDefinition loadDefinition(String processType) {
        // 查询 aoa_process_definition：条件 process_type = 入参 且 status = 1（启用），按 version 倒序
        List<ProcessDefinition> defs = definitionMapper.selectList(
                new LambdaQueryWrapper<ProcessDefinition>()
                        .eq(ProcessDefinition::getProcessType, processType) // 条件：流程类型（如 LEAVE / EXPENSE）
                        .eq(ProcessDefinition::getStatus, 1)          // status = 1 即启用中的定义
                        .orderByDesc(ProcessDefinition::getVersion)); // 版本号倒序，第一条就是最新版
        // 三元的两个分支：没有启用定义 → null（调用方决定报错还是降级）；有则取最新版
        return defs.isEmpty() ? null : defs.get(0);
    }

    /** 加载某定义的全部节点（按 sort_order） */
    public List<ProcessNode> loadNodes(Long defId) {
        // 查询 aoa_process_node：条件 def_id = defId，按 sort_order 升序 = 审批链从前到后的顺序
        return nodeMapper.selectList(
                new LambdaQueryWrapper<ProcessNode>()
                        .eq(ProcessNode::getDefId, defId) // 条件：所属流程定义ID（版本）
                        .orderByAsc(ProcessNode::getSortOrder)); // sort_order 升序 = 审批链上从前到后
    }

    /** 按定义ID + 节点编码查单个节点（审批人定位、任务生成、条件推进都要调） */
    public ProcessNode findNode(Long defId, String nodeCode) {
        // 查询 aoa_process_node：def_id + node_code 两个条件唯一确定一个节点（selectOne 要求最多一行）
        return nodeMapper.selectOne(
                new LambdaQueryWrapper<ProcessNode>()
                        .eq(ProcessNode::getDefId, defId)       // 条件：流程定义ID
                        .eq(ProcessNode::getNodeCode, nodeCode)); // 条件：节点编码（如 MANAGER / HR）
    }

    /** 首节点 = sort_order 最小的审批节点 */
    public ProcessNode firstNode(Long defId) {
        List<ProcessNode> nodes = loadNodes(defId);
        // loadNodes 已按 sort_order 升序，第一个元素就是首节点；没有节点时返回 null
        return nodes.isEmpty() ? null : nodes.get(0);
    }

    /* ==================== 2. 审批人解析 ==================== */

    /**
     * 按节点策略解析审批人列表。
     * 返回空列表表示未找到可用审批人。
     */
    public List<Long> resolveApprovers(ProcessNode node, Process process) {
        Long applicantId = process.getUserId();
        List<Long> pool; // 多候选人策略（ROLE / SPECIFIC）先把结果放这里，最后统一按 multi_mode 处理
        // 每个 case 是一种审批人定位策略；下面常见的 xxx == null ? List.of() : List.of(xxx) 里，
        // true 分支 = 没找到人 → 返回不可变空列表（绝不给 null），false 分支 = 包成单元素列表
        switch (node.getApproverStrategy()) {
            /* ── DEPT_MANAGER：取申请人所在部门的直属上级，找不到回退到角色 DEPT_MANAGER，
               最终兜底给公司领导审批（防止部门经理角色缺失导致流程卡死） */
            case "DEPT_MANAGER": {
                Long manager = resolveManager(applicantId);
                return manager == null ? List.of() : List.of(manager); // 解析不到部门经理 → 空列表（上层报错）；解析到 → 单元素列表
            }
            /* ── PROJECT_MANAGER：仅在 PMS/研发项目类单据上用，
               从表单快照里的 projectId 去 pm_project_member 表里查 PROJECT_MANAGER 角色的成员 */
            case "PROJECT_MANAGER": {
                Long pm = resolveProjectManager(process);
                return pm == null ? List.of() : List.of(pm); // 没有项目经理 → 空列表；有 → 单元素列表
            }
            /* ── COMPANY_LEADER：先扫全公司所有带公司领导角色的人，
               再用 pickCompanyLeader 排除申请人自己并按岗位等级挑职级最高的那位 */
            case "COMPANY_LEADER": {
                List<Long> leaders = findActiveRoleUsers("COMPANY_LEADER", applicantId, null);
                Long leader = pickCompanyLeader(applicantId, leaders);
                return leader == null ? List.of() : List.of(leader); // 选不出公司领导 → 空列表（无人可审）；选出 → 单元素列表
            }
            /* ── ROLE（按角色动态定位）：最灵活的策略，比如"人事"角色对应 PERSONNEL 或 HR_SPECIALIST，
               系统会自动找持有该角色的活跃账号；角色名配错返回空列表让流程引擎抛异常 */
            case "ROLE": {
                String role = node.getApproverRole();
                if (role == null || role.isBlank()) return List.of();
                pool = findActiveRoleUsers(role, applicantId, null);
                break;
            }
            /* ── PROJECT_ROLE：研发项目级角色，支持 PRODUCT_OWNER / TECH_LEAD / PROJECT_MANAGER，
               找不到时会按既定顺序回退（TECH_LEAD 回退链：项目成员 → 总工 → 项目经理 → 研发总监） */
            case "PROJECT_ROLE": {
                Long uid = resolveProjectRole(node.getApproverRole(), process);
                return uid == null ? List.of() : List.of(uid); // 项目角色一条回退链都没找到人 → 空列表；找到 → 单元素列表
            }
            /* ── SPECIFIC（指定人）：把 aoa_process_node.approver_user_ids 里存的 user_id 列表直接解析出来，
               管理员在审批链配置页面勾选的那几个用户就是这里拿的 */
            case "SPECIFIC": {
                pool = parseUserIds(node.getApproverUserIds());
                break;
            }
            default:
                // 策略值不在上述枚举内（配错）：返回空列表表示"无人可审"，由 startFirstNode 抛业务异常兜底
                return List.of();
        }
        if (pool.isEmpty()) return pool; // ROLE / SPECIFIC 没解析出任何人，直接返回空，不再做单人收敛
        // 节点的 multi_mode 决定"几条任务"：SINGLE 单人一条；ALL 会签每人一条、全体通过才算过；
        // ANY 或签每人一条、一人通过即算过；SEQUENTIAL 依次审批、同一时刻只有一条待审。
        // SINGLE 语义是「单人审批」：无论策略解析出多少候选人都必须收敛成唯一一人，
        // 否则 createTasks 会给候选人各建一条待审任务，节点实际退化为会签（人人都要审）。
        String mode = node.getMultiMode() == null ? ProcessTask.MODE_SINGLE : node.getMultiMode();
        if (ProcessTask.MODE_SINGLE.equals(mode) && pool.size() > 1) { // 只有候选人多于 1 人时才需要收敛成唯一一人
            // 方法约定返回 List<Long>，这里把收敛出来的唯一审批人包成单元素列表交给 createTasks
            return List.of(pickSingleApprover(process, pool));
        }
        return pool; // 非 SINGLE 模式（ALL/ANY/SEQUENTIAL）保留全部候选人，由 createTasks 各建一条任务
    }

    /**
     * 启动首节点：解析审批人并生成任务。
     * 由 ProcessServiceImpl.save() 在流程落库后调用。
     */
    public void startFirstNode(Process process) {
        ProcessNode first = firstNode(process.getDefId());
        if (first == null) return; // 定义里一个节点都没有：视为无需审批，直接结束

        List<Long> approvers = resolveApprovers(first, process);
        if (approvers.isEmpty()) {
            throw new BusinessException("未配置可用的" + first.getNodeName() + "审批人，无法发起流程");
        }
        createTasks(process, first, approvers); // 每个审批人一条 PENDING 任务（会签/或签多条，依次只建第一条）
        // 回写当前节点与当前审批人：「我待办」与统计按 current_approver_id 过滤，
        // 引擎路径若只建任务不回写，待办列表会查不到（历史硬编码路径是在 save 时赋值的）。
        try {
            // 四个 ? 依次是：current_node_code、current_approver_stage、current_approver_id、process_id
            jdbcTemplate.update(
                    "UPDATE aoa_process SET current_node_code = ?, current_approver_stage = ?, current_approver_id = ? WHERE process_id = ?",
                    first.getNodeCode(), first.getNodeCode(), approvers.get(0), process.getProcessId());
            process.setCurrentNodeCode(first.getNodeCode());
            process.setCurrentApproverStage(first.getNodeCode());
            process.setCurrentApproverId(approvers.get(0));
        } catch (Exception e) {
            log.warn("回写流程当前审批人失败 processId={} : {}", process.getProcessId(), e.getMessage());
        }
        log.info("流程启动 processId={} node={} approvers={}",
                process.getProcessId(), first.getNodeCode(), approvers);
    }

    /**
     * 解析项目经理。
     * 项目挂在项目小组上，项目经理由 pm_project_member 动态指定（小组是常设容器，不设固定组长）。
     */
    private Long resolveProjectManager(Process process) {
        Long projectId = extractProjectId(process);
        if (projectId == null) return null;
        try {
            // ? = projectId；status = 1 表示在册成员，ORDER BY member_id LIMIT 1 只取一位项目经理
            return jdbcTemplate.queryForObject(
                    "SELECT user_id FROM pm_project_member WHERE project_id = ? " +
                            "AND role_code = 'PROJECT_MANAGER' AND status = 1 ORDER BY member_id LIMIT 1",
                    Long.class, projectId);
        } catch (Exception e) {
            log.warn("解析项目经理失败 processId={} projectId={}", process.getProcessId(), projectId);
            return null;
        }
    }

    /**
     * 解析项目级角色审批人（PRODUCT_OWNER / TECH_LEAD / PROJECT_MANAGER）。
     *
     * <p>PRODUCT_OWNER 取 rdm_project.product_owner_id；TECH_LEAD 依次回退：
     * 项目成员 TECH_LEAD → CHIEF_ENGINEER（总工）→ 项目经理 manager_user_id → 研发总监角色。</p>
     *
     * <p>PROJECT_MANAGER（产出物审批用）依次回退：项目成员 PROJECT_MANAGER → 项目表
     * manager_user_id → CHIEF_ENGINEER → 研发总监角色。
     * 注意研发项目的成员在 <b>rdm_project_member</b>，不是 pm_project_member
     * （后者是工程项目管理模块的表，研发项目不在里面），两者不要混用。</p>
     */
    private Long resolveProjectRole(String role, Process process) {
        if (role == null || role.isBlank()) return null;
        Long projectId = extractProjectId(process);
        if (projectId == null) return null;
        try {
            // 下面每条 SQL 的 ? 都是 projectId；queryLong 查不到时返回 null，正好用来逐级回退
            if ("PRODUCT_OWNER".equals(role)) {
                // ① 项目主表登记的负责人；② 没维护时退回成员表里 role_code=PRODUCT_OWNER 的在册成员（member_id 最小者）
                Long owner = queryLong("SELECT product_owner_id FROM rdm_project WHERE project_id = ?", projectId);
                if (owner != null) return owner;
                return queryLong("SELECT user_id FROM rdm_project_member WHERE project_id = ? " +
                        "AND role_code = 'PRODUCT_OWNER' AND status = 1 ORDER BY member_id LIMIT 1", projectId);
            }
            if ("TECH_LEAD".equals(role)) {
                // 逐级回退，前一级查到人就不再往下走：成员表 TECH_LEAD → 成员表总工 → 项目表 manager_user_id → 全公司研发总监
                Long tech = queryLong("SELECT user_id FROM rdm_project_member WHERE project_id = ? " +
                        "AND role_code = 'TECH_LEAD' AND status = 1 ORDER BY member_id LIMIT 1", projectId);
                if (tech != null) return tech;
                Long chief = queryLong("SELECT user_id FROM rdm_project_member WHERE project_id = ? " +
                        "AND role_code = 'CHIEF_ENGINEER' AND status = 1 ORDER BY member_id LIMIT 1", projectId);
                if (chief != null) return chief;
                Long manager = queryLong("SELECT manager_user_id FROM rdm_project WHERE project_id = ?", projectId);
                if (manager != null) return manager;
                List<Long> directors = findActiveRoleUsers("RD_DIRECTOR", process.getUserId(), null);
                return directors.isEmpty() ? null : directors.get(0);
            }
            if ("PROJECT_MANAGER".equals(role)) {
                // 逐级回退：成员表 PROJECT_MANAGER → 项目表 manager_user_id → 成员表总工 → 全公司研发总监
                Long pm = queryLong("SELECT user_id FROM rdm_project_member WHERE project_id = ? " +
                        "AND role_code = 'PROJECT_MANAGER' AND status = 1 ORDER BY member_id LIMIT 1", projectId);
                if (pm != null) return pm;
                Long manager = queryLong("SELECT manager_user_id FROM rdm_project WHERE project_id = ?", projectId);
                if (manager != null) return manager;
                Long chief = queryLong("SELECT user_id FROM rdm_project_member WHERE project_id = ? " +
                        "AND role_code = 'CHIEF_ENGINEER' AND status = 1 ORDER BY member_id LIMIT 1", projectId);
                if (chief != null) return chief;
                List<Long> directors = findActiveRoleUsers("RD_DIRECTOR", process.getUserId(), null);
                return directors.isEmpty() ? null : directors.get(0);
            }
        } catch (Exception e) {
            log.warn("解析项目角色审批人失败 processId={} role={} : {}", process.getProcessId(), role, e.getMessage());
        }
        return null;
    }

    /** 查询单个 BIGINT，无结果返回 null */
    private Long queryLong(String sql, Object... args) {
        try {
            return jdbcTemplate.queryForObject(sql, Long.class, args);
        } catch (Exception e) {
            return null; // 查不到（空结果）或类型异常都按 null 处理，让调用方继续走下一级回退
        }
    }

    /** 优先取表单快照中的 projectId，其次回查单据总线 aoa_biz_form */
    private Long extractProjectId(Process process) {
        try {
            String fj = process.getFormJson();
            if (fj != null && !fj.isBlank()) {
                com.alibaba.fastjson2.JSONObject o = com.alibaba.fastjson2.JSON.parseObject(fj);
                if (o.get("projectId") != null) return o.getLong("projectId");
            }
        } catch (Exception ignored) {
            // form_json 不是合法 JSON 时忽略，继续走下面的单据总线回查
        }
        try {
            // 回查单据总线：JOIN 业务单据表，按 link_id 倒序取最新一条关联的 project_id；? = processId
            return jdbcTemplate.queryForObject(
                    "SELECT f.project_id FROM aoa_biz_process_link l JOIN aoa_biz_form f ON f.biz_id = l.biz_id " +
                            "WHERE l.process_id = ? ORDER BY l.link_id DESC LIMIT 1", Long.class, process.getProcessId());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 解析 SPECIFIC 策略里存的 user_id 列表。
     * 来源是 ProcessNode.approverUserIds（JSON 数组字符串，例如 "[101,102,103]"）；
     * 管理员在审批链配置页面"指定审批人"里勾选的那些用户就是这里取出来的。
     */
    private List<Long> parseUserIds(String json) {
        if (json == null || json.isBlank()) return List.of(); // 节点没配指定人 → 空列表，由上层判为"无人可审"
        try {
            return JSON.parseArray(json, Long.class);
        } catch (Exception e) {
            log.warn("解析指定审批人失败 json={}", json);
            return List.of();
        }
    }

    /**
     * 单人节点（multi_mode=SINGLE）从候选池中挑唯一审批人。
     *
     * <p>挑选顺序：</p>
     * <ol>
     *   <li>排除申请人本人（自己不能审自己）；</li>
     *   <li>排除本流程已经拿过任务的人，避免同一份申请被同一个人重复审批——例如人事专员请假，
     *       一级已经由其部门经理（人事经理）审批，二级人事节点应落到另一个人事专员手上；</li>
     *   <li>若候选池被 2 排空（该角色只有一人），回退到完整候选池：此时同一个人确实需要审批两次，
     *       系统会为他生成第二条任务、下发第二封站内信、写入第二条审批记录；</li>
     *   <li>余下候选人按「职位层级由低到高」（专员优先于经理/副经理）、user_id 升序取第一个。</li>
     * </ol>
     */
    private Long pickSingleApprover(Process process, List<Long> pool) {
        List<Long> distinct = pool.stream().distinct().toList();
        List<Long> candidates = new ArrayList<>(distinct); // 拷贝成可变列表，下面要 remove
        Long applicantId = process.getUserId();
        if (applicantId != null) candidates.remove(applicantId);      // 自己不能审自己
        if (candidates.isEmpty()) candidates = new ArrayList<>(distinct); // 只有申请人一人时只能回退原池

        List<Long> target = preferNotInvolved(process, candidates); // 优先排除本流程已审过的人
        Map<Long, Integer> levels = positionLevels(target);         // user_id → 职位层级（越小职级越高）
        return target.stream()
                .min(Comparator
                        // 职位层级数值越小职级越高，这里按负值升序 = 专员（5）优先于副经理（4）、经理（3）
                        .comparingInt((Long id) -> -levels.getOrDefault(id, 0))
                        .thenComparingLong(id -> id))
                .orElse(target.isEmpty() ? null : target.get(0));
    }

    /** 过滤掉本流程已经拿过审批任务的人；全被过滤掉时原样返回，保证不至于无人可审 */
    private List<Long> preferNotInvolved(Process process, List<Long> candidates) {
        Long processId = process.getProcessId();
        if (processId == null || candidates.size() <= 1) return candidates;
        // 一次取出本流程所有任务的审批人放进 Set，后续判断"是否审过"就是 O(1)
        Set<Long> involved = taskMapper.selectList(
                        new LambdaQueryWrapper<ProcessTask>()
                                .eq(ProcessTask::getProcessId, processId))
                .stream()
                .map(ProcessTask::getAssigneeId)   // 任务 → 审批人ID
                .filter(Objects::nonNull)          // 历史脏数据可能为空
                .collect(Collectors.toCollection(HashSet::new));
        List<Long> fresh = candidates.stream().filter(id -> !involved.contains(id)).toList();
        // 三元：还有人没审过就用过滤结果；全审过了（fresh 为空）就回退原候选池，宁可重复也不能无人可审
        return fresh.isEmpty() ? candidates : new ArrayList<>(fresh);
    }

    /**
     * 公司领导终审人挑选（申请人本人回避 + 职级顺延）。
     *
     * <p>职级取自 aoa_position.level，数值越小职级越高（总经理 1 &gt; 副总经理 2）：</p>
     * <ul>
     *   <li>申请人职级低于候选领导们（普通员工、部门经理）→ 交给职级最高的公司领导；</li>
     *   <li>申请人本身就是最高领导（总经理请假）→ 顺延给下一职级的公司领导（副总经理）；</li>
     *   <li>副总经理请假 → 交给总经理。</li>
     * </ul>
     */
    private Long pickCompanyLeader(Long applicantId, List<Long> rawCandidates) {
        List<Long> distinct = rawCandidates.stream().distinct().toList();
        List<Long> pool = distinct.stream().filter(id -> !Objects.equals(id, applicantId)).toList();
        if (pool.isEmpty()) pool = distinct; // 剔除申请人后没人了，只能退回原候选池
        if (pool.isEmpty()) return null;

        // 申请人的职级也要查出来，才能判断"谁是比申请人低一档的上级"
        List<Long> withApplicant = new ArrayList<>(pool);
        if (applicantId != null) withApplicant.add(applicantId);
        Map<Long, Integer> levels = positionLevels(withApplicant);
        Integer applicantLevelValue = applicantId == null ? null : levels.get(applicantId);
        // 申请人无职位/职级未知时不做职级顺延，直接走「职级最高」兜底
        int applicantLevel = applicantLevelValue == null || applicantLevelValue <= 0
                ? Integer.MAX_VALUE : applicantLevelValue;

        if (applicantLevel != Integer.MAX_VALUE) {
            // 比申请人低一档的公司领导（如总经理请假 → 副总经理）
            List<Long> nextRank = pool.stream()
                    .filter(id -> levels.getOrDefault(id, 0) > applicantLevel)
                    .min(Comparator.comparingInt((Long id) -> levels.getOrDefault(id, 0))
                            .thenComparingLong(id -> id))
                    .map(List::of)
                    .orElse(List.of());
            if (!nextRank.isEmpty()) return nextRank.get(0);
        }
        // 其余情况交给职级最高的公司领导（无职位者排最后）
        return pool.stream()
                .min(Comparator.comparingInt((Long id) -> {
                            int lv = levels.getOrDefault(id, 0);
                            return lv <= 0 ? Integer.MAX_VALUE : lv;
                        })
                        .thenComparingLong(id -> id))
                .orElse(null);
    }

    /** 批量取用户职位层级；无职位或未查到时记作 0（排序时按最低处理） */
    private Map<Long, Integer> positionLevels(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) return Map.of(); // Map.of() 是空不可变 Map，比 new HashMap 更省
        // 按人数拼出 "?,?,?" 占位符，一次 IN 查询取完，避免逐个用户查库
        String placeholders = userIds.stream().map(id -> "?").collect(Collectors.joining(","));
        // LEFT JOIN 职位表：没配职位的人也要出现在结果里（level 为 null，下面按 0 处理）
        String sql = "SELECT u.user_id, p.`level` FROM aoa_user u " +
                "LEFT JOIN aoa_position p ON p.position_id = u.position_id " +
                "WHERE u.user_id IN (" + placeholders + ")";
        Map<Long, Integer> levels = new HashMap<>();
        jdbcTemplate.query(sql, rs -> {
            Object lv = rs.getObject("level");
            // 键 = user_id，值 = 职位 level；level 为 null（无职位）记 0，排序时当作最低
            levels.put(rs.getLong("user_id"), lv == null ? 0 : rs.getInt("level"));
        }, userIds.toArray());
        return levels;
    }

    /**
     * 部门经理解析：四级 fallback 链（逐级尝试，全都找不到才返回 null）。
     * ① 申请人的直属上级 father_id（最精确）
     * ② 所在部门 aoa_dept.manager_id（部门档案里登记的经理）
     * ③ 部门内持有 DEPT_MANAGER 角色的用户（兜底角色定位）
     * ④ 全公司 COMPANY_LEADER（跨部门或平级部门无法判定时上收至公司领导，流程不会卡死）
     *
     * <p>每一步都有"申请人回避"校验，防止自己审批自己的申请。</p>
     */
    public Long resolveManager(Long userId) {
        // ① 直属上级 father_id（最直接的汇报关系）
        List<Long> direct = jdbcTemplate.query(
                "SELECT father_id FROM aoa_user WHERE user_id = ? AND father_id IS NOT NULL",
                (rs, rowNum) -> rs.getLong(1), userId); // ? = userId；只取第 1 列 father_id
        if (!direct.isEmpty() && !Objects.equals(direct.get(0), userId)
                && isActiveRoleUser(direct.get(0), "DEPT_MANAGER")) { // 排除本人 + 必须是真部门经理角色，防止 father_id 填的是别的上级
            return direct.get(0);
        }
        // ② 部门档案里登记的 manager_id（有些部门经理不直接挂 father_id）
        Long deptId = permissionGuard.userDept(userId);
        if (deptId != null) { // 查不到部门（外部账号/脏数据）就没法往下判断，返回 null 交给上层兜底
            List<Long> departmentManagers = jdbcTemplate.query(
                    "SELECT manager_id FROM aoa_dept WHERE dept_id = ? AND manager_id IS NOT NULL",
                    (rs, rowNum) -> rs.getLong(1), deptId); // ? = deptId
            if (!departmentManagers.isEmpty() && !Objects.equals(departmentManagers.get(0), userId)
                    && isActiveRoleUser(departmentManagers.get(0), "DEPT_MANAGER")) { // 同样排除本人并校验角色
                return departmentManagers.get(0);
            }
            // ③ 本部门内的 DEPT_MANAGER 角色持有者
            List<Long> roleManagers = findActiveRoleUsers("DEPT_MANAGER", userId, deptId);
            if (!roleManagers.isEmpty()) return roleManagers.get(0);
            // ④ 本部门没有部门经理（如总经办/平级部门）：兜底上升给公司领导终审，避免流程无人审批卡死
            List<Long> leaders = findActiveRoleUsers("COMPANY_LEADER", userId, null);
            return pickCompanyLeader(userId, leaders);
        }
        return null;
    }

    /** 公司领导终审人，申请人本人不能审批自己的申请 */
    public Long resolveCompanyLeader(Long applicantId) {
        // 先捞出全公司在岗且持 COMPANY_LEADER 的人（已排除申请人），再由 pickCompanyLeader 按职级选
        List<Long> users = findActiveRoleUsers("COMPANY_LEADER", applicantId, null);
        return pickCompanyLeader(applicantId, users);
    }

    /** 判断某个用户是否持有指定角色（resolveManager 里每一步都要校验"是否真的是 DEPT_MANAGER"防止脏数据） */
    private boolean isActiveRoleUser(Long userId, String roleCode) {
        return userId != null && findActiveRoleUsers(roleCode, null, null).stream() // userId 为空直接 false，避免空值命中
                .anyMatch(userId::equals);
    }

    /**
     * 查询在岗且持有指定角色的用户。
     * FINANCE 额外认可财务部会计/财务类岗位，ADMIN_SPECIALIST 额外认可行政类岗位。
     */
    public List<Long> findActiveRoleUsers(String roleCode, Long excludedUserId, Long deptId) {
        // 命中条件（任一条满足即算），所以整段 OR 在一起：
        //   ① 用户主角色 aoa_user.role_id 指向 roleCode            → 第 1 个 ?
        //   ② 多角色表 aoa_user_role 里兼任了 roleCode              → 第 2 个 ?
        //   ③ roleCode='FINANCE' 时，财务部会计类岗位也算           → 第 3 个 ?（拿角色名当开关）
        //   ④ roleCode='ADMIN_SPECIALIST' 时，行政类岗位也算        → 第 4 个 ?（同上）
        // 开头的 user_isoffice/account_status/valid_from/valid_until 是"在岗 + 账号有效 + 任职未过期"过滤。
        StringBuilder sql = new StringBuilder(
                "SELECT DISTINCT u.user_id FROM aoa_user u " +
                "WHERE u.user_isoffice = 1 AND u.account_status = 'ACTIVE' " +
                "AND (u.valid_from IS NULL OR u.valid_from <= CURRENT_DATE) " +
                "AND (u.valid_until IS NULL OR u.valid_until >= CURRENT_DATE) " +
                "AND (EXISTS (SELECT 1 FROM aoa_role_ r WHERE r.role_id = u.role_id AND r.role_code = ?) " +
                "OR EXISTS (SELECT 1 FROM aoa_user_role ur JOIN aoa_role_ r ON r.role_id = ur.role_id " +
                "WHERE ur.user_id = u.user_id AND ur.is_active = 1 " +
                "AND (ur.valid_from IS NULL OR ur.valid_from <= CURRENT_DATE) " +
                "AND (ur.valid_until IS NULL OR ur.valid_until >= CURRENT_DATE) AND r.role_code = ?) " +
                "OR (? = 'FINANCE' AND EXISTS (SELECT 1 FROM aoa_dept d " +
                "JOIN aoa_position p ON p.dept_id = d.dept_id " +
                "WHERE d.dept_name = '财务部' AND u.dept_id = d.dept_id " +
                "AND p.position_id = u.position_id " +
                "AND p.name IN ('会计', '会计专员', '财务经理', '财务审批人'))) " +
                "OR (? = 'ADMIN_SPECIALIST' AND EXISTS (SELECT 1 FROM aoa_position p " +
                "LEFT JOIN aoa_dept d ON d.dept_id = p.dept_id " +
                "WHERE p.position_id = u.position_id " +
                "AND (p.name IN ('行政专员', '行政主管', '行政经理') OR d.dept_name = '行政部')))) ");
        // 四个 ? 绑定同一个 roleCode：前两个是真正的角色匹配，后两个在 SQL 里做"角色名 = 常量"开关判断
        List<Object> args = new ArrayList<>(List.of(roleCode, roleCode, roleCode, roleCode));
        if (excludedUserId != null) {
            sql.append("AND u.user_id <> ? "); // ? = 要排除的人（一般是申请人，避免自己审自己）
            args.add(excludedUserId);
        }
        if (deptId != null) {
            sql.append("AND u.dept_id = ? "); // ? = 限定部门，resolveManager 用它只在本部门内找经理
            args.add(deptId);
        }
        sql.append("ORDER BY u.user_id"); // 顺序稳定，调用方取 get(0) 才不会随机
        // 只取第 1 列（user_id）；args 的添加顺序必须与 SQL 里 ? 出现的顺序完全一致，否则参数会错位
        return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> rs.getLong(1), args.toArray());
    }

    /* ==================== 3. 任务生成 ==================== */

    /**
     * 为节点生成审批任务。
     * SINGLE/ALL/ANY 一次全建；SEQUENTIAL 只建第一条，后续逐个放行。
     */
    public List<ProcessTask> createTasks(Process process, ProcessNode node, List<Long> approvers) {
        if (approvers == null || approvers.isEmpty()) return List.of();
        List<ProcessTask> tasks = new ArrayList<>();
        boolean sequential = ProcessTask.MODE_SEQUENTIAL.equals(node.getMultiMode()); // 依次审批要特殊对待
        int seq = 1;
        // 逐个审批人建任务：一条任务 = 某个人在某个节点的一次待审；收集到 tasks 里最后统一发站内信
        for (Long approver : approvers) {
            ProcessTask task = new ProcessTask();
            // 任务基础信息：所属流程、节点编码与名称、审批人、多签模式、序号、状态、是否加签、创建时间、超时时间
            task.setProcessId(process.getProcessId());
            task.setNodeCode(node.getNodeCode());
            task.setNodeName(node.getNodeName());
            task.setAssigneeId(approver);                                              // 这条任务归谁审
            task.setMultiMode(node.getMultiMode() == null ? ProcessTask.MODE_SINGLE : node.getMultiMode());
            task.setSeq(seq++);        // 顺序号从 1 递增：会签展示顺序、依次审批的放行顺序都靠它
            task.setStatus(ProcessTask.STATUS_PENDING); // 新建即待审
            task.setIsAddSign(0);      // 0 = 引擎正常生成（加签产生的任务才是 1）
            task.setCreateTime(new Date());
            if (node.getTimeoutHours() != null && node.getTimeoutHours() > 0) {
                // 节点配置了超时小时数才写截止时间，供超时提醒/催办使用
                task.setTimeoutAt(plusHours(new Date(), node.getTimeoutHours()));
            }
            taskMapper.insert(task);
            tasks.add(task);
            if (sequential) break; // 依次审批：先只激活第一个
        }
        notifyAssignees(process, tasks);
        return tasks;
    }

    /**
     * 每个审批任务下发一条站内信。
     * 一条任务 = 一条通知：同一份申请里同一个人被指派两次（例如部门经理同时也是人事审批人），
     * 就会收到两封站内信、产生两条任务，对应审批结束后写入两条审批记录。
     * 邮件服务不可用不影响审批流转，仅记录日志。
     */
    private void notifyAssignees(Process process, List<ProcessTask> tasks) {
        // 三个提前退出条件：功能开关关闭、没有任务、任务列表为空，都不必发信
        if (!taskNotifyEnabled || tasks == null || tasks.isEmpty()) return;
        String processName = process.getProcessName() == null ? "流程待审批" : process.getProcessName(); // 缺省标题，防 null
        String applicant = userName(process.getUserId());
        // 逐条任务单独发：一条任务一个收件人；单条发失败只记 warn，不影响其他任务和流转
        for (ProcessTask t : tasks) {
            try {
                // 站内信参数键说明：inMailTitle=标题、inMailContent=正文、
                // inMailPushUserId=推送人（申请人）、reciverIds=收件人ID字符串列表（字段名拼写沿用邮件服务）
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("inMailTitle", "【待审批】" + processName);
                params.put("inMailContent", String.format(
                        "您有一条待审批事项：%s%n节点：%s%n申请人：%s%n请在流程中心「待我审批」中处理。",
                        processName, t.getNodeName(), applicant));
                params.put("inMailPushUserId", process.getUserId());
                params.put("reciverIds", List.of(String.valueOf(t.getAssigneeId()))); // 收件人只放本条任务的审批人
                mailClient.sendMail(params);
            } catch (Exception e) {
                log.warn("待审批站内信发送失败（任务已生成）processId={} node={} assignee={} reason={}",
                        process.getProcessId(), t.getNodeCode(), t.getAssigneeId(), e.getMessage());
            }
        }
    }

    /** 取用户展示名：优先真实姓名，为空时退回登录名，都查不到返回"未知用户"。 */
    private String userName(Long userId) {
        if (userId == null) return "系统"; // 申请人为空（系统发起）时显示"系统"
        // IFNULL(NULLIF(realname,''), user_name)：真实姓名非空就用它，是空串则退回登录名；? = userId
        List<String> names = jdbcTemplate.query(
                "SELECT IFNULL(NULLIF(u.user_realname,''), u.user_name) FROM aoa_user u WHERE u.user_id = ?",
                (rs, rowNum) -> rs.getString(1), userId);
        // 三元：查到就用第一行；查不到（用户已删除等）显示"未知用户"
        return names.isEmpty() ? "未知用户" : names.get(0);
    }

    /**
     * 依次审批（SEQUENTIAL）放行下一人。
     * 只在当前节点已无 PENDING 任务时才激活，避免上一位还没审就把下一位叫起来；
     * 被激活的任务是把之前建好但标记为 CANCELLED 的那条改回 PENDING，而不是新建任务。
     */
    public ProcessTask activateNextSequential(Process process, ProcessNode node) {
        // 本节点还有待审任务说明前一位没处理完，不能放行
        List<ProcessTask> done = pendingTasks(process.getProcessId(), node.getNodeCode());
        if (!done.isEmpty()) return null;
        // 按 seq 升序取本节点全部任务，目标是找第一条当初被置为 CANCELLED 的"排队中"任务
        List<ProcessTask> all = taskMapper.selectList(
                new LambdaQueryWrapper<ProcessTask>()
                        .eq(ProcessTask::getProcessId, process.getProcessId()) // 条件：本流程
                        .eq(ProcessTask::getNodeCode, node.getNodeCode())      // 条件：本节点
                        .orderByAsc(ProcessTask::getSeq)); // seq 升序 = 配置时的审批先后
        // 找到第一条排队中的（CANCELLED）就改回 PENDING 并返回：一次只放行一个人
        for (ProcessTask t : all) {
            if (ProcessTask.STATUS_CANCELLED.equals(t.getStatus())) {
                t.setStatus(ProcessTask.STATUS_PENDING);
                t.setCreateTime(new Date());
                taskMapper.updateById(t);
                return t;
            }
        }
        return null;
    }

    /** 查某流程某节点下所有待审任务（用于会签/或签判断是否还有人在处理） */
    public List<ProcessTask> pendingTasks(Long processId, String nodeCode) {
        // 查询 aoa_process_task：process_id + node_code 两个条件，再限定 status = PENDING（还在等人处理）
        return taskMapper.selectList(
                new LambdaQueryWrapper<ProcessTask>()
                        .eq(ProcessTask::getProcessId, processId) // 条件：所属流程
                        .eq(ProcessTask::getNodeCode, nodeCode)   // 条件：当前节点编码
                        .eq(ProcessTask::getStatus, ProcessTask.STATUS_PENDING));
    }

    /** 查某流程某节点下的全部任务（含已通过/驳回/作废，按 seq 排序），节点完成判定要用 */
    public List<ProcessTask> allTasks(Long processId, String nodeCode) {
        // 查询 aoa_process_task:同一流程同一节点的所有任务（不限状态），按 seq 升序还原审批先后
        return taskMapper.selectList(
                new LambdaQueryWrapper<ProcessTask>()
                        .eq(ProcessTask::getProcessId, processId) // 条件：所属流程
                        .eq(ProcessTask::getNodeCode, nodeCode)   // 条件：节点编码
                        .orderByAsc(ProcessTask::getSeq));        // 排序：seq 升序（1 是第一个审批人）
    }

    /* ==================== 4. 节点完成判定 ==================== */

    /**
     * 判定当前节点是否已完结。
     * @return "PASS" 通过 / "REJECT" 驳回 / "PENDING" 仍在处理中
     */
    public String evaluateNode(Process process, ProcessNode node) {
        List<ProcessTask> tasks = allTasks(process.getProcessId(), node.getNodeCode());
        if (tasks.isEmpty()) return "PASS"; // 一条任务都没有（理论上不会发生）按通过处理，避免流程卡死

        String mode = node.getMultiMode() == null ? ProcessTask.MODE_SINGLE : node.getMultiMode(); // 未配置默认单人
        // 三类计数：已通过 / 已驳回 / 待审（下面按不同模式给出结论）
        long passed  = tasks.stream().filter(t -> ProcessTask.STATUS_PASSED.equals(t.getStatus())).count();
        long rejected = tasks.stream().filter(t -> ProcessTask.STATUS_REJECTED.equals(t.getStatus())).count();
        long pending = tasks.stream().filter(t -> ProcessTask.STATUS_PENDING.equals(t.getStatus())).count();

        switch (mode) {
            case ProcessTask.MODE_ANY:
                // 或签：任一通过即通过；全部驳回才驳回
                if (passed > 0) return "PASS";
                if (pending == 0 && rejected > 0) return "REJECT";
                return "PENDING";
            case ProcessTask.MODE_ALL:
            case ProcessTask.MODE_SEQUENTIAL:
                // 会签 / 依次：任一驳回即驳回；全部通过才通过
                if (rejected > 0) return "REJECT";
                if (pending == 0 && passed == tasks.size()) return "PASS";
                return "PENDING";
            default:
                // SINGLE：单人语义，任意一人通过即视为该节点通过（正常解析结果只有一条任务）
                if (rejected > 0) return "REJECT";
                if (passed > 0) return "PASS";
                return "PENDING";
        }
    }

    /** 落定某条任务的结果（通过 / 驳回） */
    public void finishTask(ProcessTask task, boolean reject, String advice) {
        // reject 的两个分支：true → 状态 REJECTED、result="reject"；false → PASSED、"pass"
        task.setStatus(reject ? ProcessTask.STATUS_REJECTED : ProcessTask.STATUS_PASSED);
        task.setResult(reject ? "reject" : "pass");
        task.setAdvice(advice);
        task.setFinishTime(new Date());
        taskMapper.updateById(task);
    }

    /** 或签/会签已出结果后，把同节点剩下的待审任务统一作废，避免他人继续审批 */
    public void cancelRemainingTasks(Long processId, String nodeCode) {
        List<ProcessTask> pending = pendingTasks(processId, nodeCode);
        // 逐条改成 CANCELLED 并记完成时间，「待我审批」里就不会再出现这些任务
        for (ProcessTask t : pending) {
            t.setStatus(ProcessTask.STATUS_CANCELLED);
            t.setFinishTime(new Date());
            taskMapper.updateById(t);
        }
    }

    /* ==================== 5. 节点推进与条件分支 ==================== */

    /**
     * 按当前节点找出下一节点（流程推进的核心）。
     * 连线按 sort_order 排序后依次检查：带条件且成立的第一条优先命中；
     * 条件不成立时记住默认分支（is_default=1）作兜底；都不命中就取第一条连线，
     * 一条连线都没有说明当前节点就是终点，返回 null 让调用方结束流程。
     */
    public ProcessNode nextNode(Process process, String currentNodeCode) {
        if (process.getDefId() == null) return null; // 流程没挂定义，无链可走
        // 查询 aoa_process_node_link：本定义下"以当前节点为起点"的所有出边，按 sort_order 升序（分支优先级）
        List<ProcessNodeLink> links = linkMapper.selectList(
                new LambdaQueryWrapper<ProcessNodeLink>()
                        .eq(ProcessNodeLink::getDefId, process.getDefId())              // 条件：所属流程定义
                        .eq(ProcessNodeLink::getSourceNodeCode, currentNodeCode)       // 条件：起点节点 = 当前节点
                        .orderByAsc(ProcessNodeLink::getSortOrder)); // sort_order 升序 = 配置时定的分支优先级
        if (links.isEmpty()) return null; // 没有出边说明当前节点就是终点，调用方据此结束流程

        // 遍历连线分两类：带条件表达式（如 total_money > 5000）的条件分支、无条件但标了 is_default 的默认分支
        ProcessNodeLink chosen = null;
        for (ProcessNodeLink link : links) {
            if (link.getConditionExpr() != null && !link.getConditionExpr().isBlank()) {
                if (matches(process, link.getConditionExpr())) {
                    chosen = link; // 条件成立立刻采用（sort_order 小的先检查，先命中先走）
                    break;
                }
            } else if (chosen == null && Integer.valueOf(1).equals(link.getIsDefault())) {
                chosen = link; // 默认分支只记录不跳出，后面若出现条件成立的连线仍可覆盖它
            }
        }
        // 全部条件分支都不成立时退到第一条连线，保证流程不会因为条件写错而中断
        if (chosen == null) chosen = links.get(0);
        return findNode(process.getDefId(), chosen.getTargetNodeCode());
    }

    /**
     * 条件求值：支持单个比较、&amp;&amp; / || 复合、括号分组与 ! 取反。
     * 取值来源：流程主表字段（total_money / days / hours / dept_id / user_id /
     * process_type / status_key / def_id）以及 form_json 中的同名 key。
     * 支持运算符：&gt; &gt;= &lt; &lt;= == !=  =
     * 语法错误或取不到值时返回 false（保守处理，走默认分支）。
     *
     * @see ConditionEvaluator
     */
    public boolean matches(Process process, String expr) {
        return conditionEvaluator.eval(process, expr);
    }

    /* ==================== 6. 工具 ==================== */

    /** 日期加小时，用于计算任务的超时时间点（节点配置了 timeoutHours 才调用） */
    private Date plusHours(Date base, int hours) {
        Calendar c = Calendar.getInstance();
        c.setTime(base);
        c.add(Calendar.HOUR_OF_DAY, hours);
        return c.getTime();
    }

    /** 组装节点视图，供前端展示审批链预览 */
    public List<Map<String, Object>> describeFlow(Long defId) {
        List<ProcessNode> nodes = loadNodes(defId);
        List<Map<String, Object>> result = new ArrayList<>();
        // 按节点顺序逐个转成 Map，List 顺序即审批链展示顺序（loadNodes 已按 sort_order 排好）
        for (ProcessNode n : nodes) {
            // 每个节点只输出前端预览需要的 5 个字段：编码、名称、审批人策略、多签模式、超时小时
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nodeCode", n.getNodeCode());          // 节点编码，如 MANAGER / HR / FINANCE
            m.put("nodeName", n.getNodeName());          // 节点显示名
            m.put("strategy", n.getApproverStrategy());  // 审批人解析策略
            m.put("multiMode", n.getMultiMode());        // SINGLE/ALL(会签)/ANY(或签)/SEQUENTIAL(依次)
            m.put("timeoutHours", n.getTimeoutHours());  // 超时小时数，未配置为 null
            result.add(m);
        }
        return result;
    }

    /** 取某流程当前所有待审任务 */
    public List<ProcessTask> currentPendingTasks(Long processId) {
        // 查询 aoa_process_task：只按 process_id 过滤 + status = PENDING，不区分节点（"待我审批"列表用）
        return taskMapper.selectList(
                new LambdaQueryWrapper<ProcessTask>()
                        .eq(ProcessTask::getProcessId, processId) // 条件：所属流程
                        .eq(ProcessTask::getStatus, ProcessTask.STATUS_PENDING)); // 只算 PENDING，通过/驳回/作废都不算待办
    }

    /** 判断用户是否为该流程当前审批人之一（兼容会签/或签多任务） */
    public boolean isCurrentApprover(Long processId, Long userId) {
        return currentPendingTasks(processId).stream()
                .anyMatch(t -> Objects.equals(t.getAssigneeId(), userId)); // 只要有一条待审任务的审批人是他就算
    }

    /** 取用户在某流程某节点的任务 */
    public ProcessTask findTask(Long processId, String nodeCode, Long userId) {
        // 查询 aoa_process_task：process_id + node_code + assignee_id 三个条件，按 task_id 倒序取最新一条
        List<ProcessTask> list = taskMapper.selectList(
                new LambdaQueryWrapper<ProcessTask>()
                        .eq(ProcessTask::getProcessId, processId) // 条件：所属流程
                        .eq(ProcessTask::getNodeCode, nodeCode)   // 条件：节点编码
                        .eq(ProcessTask::getAssigneeId, userId)   // 条件：任务审批人
                        .orderByDesc(ProcessTask::getTaskId)); // 同一人多条时按 task_id 倒序取最新一条（加签/转办会新增）
        // 三元的两个分支：有任务取最新一条；没有则返回 null 让调用方报"无权限/任务不存在"
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * 加签：在当前节点额外插入一条审批任务。
     * seq 固定 999 保证排在原有审批人之后；isAddSign=1 标记这是加签产生的任务，
     * 加签后该节点实际上变成会签（多人都要通过），因此 multiMode 沿用节点配置。
     */
    public ProcessTask addSignTask(Process process, String nodeCode, Long addedBy, Long assigneeId) {
        ProcessNode node = findNode(process.getDefId(), nodeCode);
        ProcessTask task = new ProcessTask();
        // 字段与 createTasks 一致：所属流程、节点、审批人、多签模式、序号、状态、加签标记与加签人
        task.setProcessId(process.getProcessId());
        task.setNodeCode(nodeCode);
        task.setNodeName(node == null ? nodeCode : node.getNodeName());
        task.setAssigneeId(assigneeId);
        task.setMultiMode(node == null ? ProcessTask.MODE_ALL : node.getMultiMode()); // 加签后节点实际按会签算，缺省 ALL
        task.setSeq(999);
        task.setStatus(ProcessTask.STATUS_PENDING);
        task.setIsAddSign(1); // 1 = 加签任务，活动记录里可据此区分
        task.setAddedBy(addedBy); // 谁加的签，便于追溯
        task.setCreateTime(new Date());
        taskMapper.insert(task);
        notifyAssignees(process, List.of(task));
        return task;
    }

    /**
     * 转办：把某人的待审任务交给另一个人。
     * 做法不是改原任务的 assignee，而是把原任务置为 TRANSFERRED 并新建一条 PENDING 任务，
     * 这样审批记录里能保留"谁转给了谁"的完整轨迹。
     */
    public ProcessTask transferTask(ProcessTask task, Long toUserId) {
        task.setStatus(ProcessTask.STATUS_TRANSFERRED); // 原任务标成"已转办"，留在历史里保留轨迹
        task.setFinishTime(new Date());
        taskMapper.updateById(task);

        ProcessTask next = new ProcessTask();
        // 新任务沿用原任务的流程/节点/多签模式/序号/加签标记与超时时间，只把审批人换成被转办人
        next.setProcessId(task.getProcessId());
        next.setNodeCode(task.getNodeCode());
        next.setNodeName(task.getNodeName());
        next.setAssigneeId(toUserId);
        next.setMultiMode(task.getMultiMode());
        next.setSeq(task.getSeq());
        next.setStatus(ProcessTask.STATUS_PENDING);
        next.setIsAddSign(task.getIsAddSign());
        next.setAddedBy(task.getAddedBy());
        next.setCreateTime(new Date());
        next.setTimeoutAt(task.getTimeoutAt());
        taskMapper.insert(next);
        notifyAssignees(loadProcessBasic(task.getProcessId()), List.of(next));
        return next;
    }

    /** 只取发站内信需要的三个字段，避免为通知拉整表实体 */
    private Process loadProcessBasic(Long processId) {
        if (processId == null) return new Process(); // 没 ID 就返回空实体，后面发信会退化成"系统/未知用户"
        // ? = processId；只 select process_id / user_id / process_name 三列，够发站内信用
        List<Process> list = jdbcTemplate.query(
                "SELECT process_id, user_id, process_name FROM aoa_process WHERE process_id = ?",
                (rs, rowNum) -> { // 行映射：逐列塞进 Process 实体
                    Process p = new Process();
                    p.setProcessId(rs.getLong("process_id"));
                    p.setUserId(rs.getLong("user_id"));
                    p.setProcessName(rs.getString("process_name"));
                    return p;
                }, processId);
        // 三元：查到就用第一条；查不到（流程被删）也给空实体，不让通知环节 NPE
        return list.isEmpty() ? new Process() : list.get(0);
    }

    /** 撤回/终止时作废全部待审任务 */
    public void cancelAllPending(Long processId) {
        List<ProcessTask> pending = currentPendingTasks(processId);
        // 撤回/终止时把该流程所有待审任务逐条置为 CANCELLED，避免审批人还能继续点通过
        for (ProcessTask t : pending) {
            t.setStatus(ProcessTask.STATUS_CANCELLED);
            t.setFinishTime(new Date());
            taskMapper.updateById(t);
        }
    }

    /** 已完成流程的全部审批人，用于抄送与通知 */
    public List<Long> finishedApproverIds(Long processId) {
        // 查该流程跨节点的全部任务，提取审批人ID后去重（抄送名单不能重复发）
        return taskMapper.selectList(
                        new LambdaQueryWrapper<ProcessTask>()
                                .eq(ProcessTask::getProcessId, processId)) // 条件：所属流程（不限节点/状态）
                .stream()
                .map(ProcessTask::getAssigneeId) // 任务 → 审批人ID
                .filter(Objects::nonNull)        // 过滤脏数据中的空审批人
                .distinct()                      // 同一个人审过多个节点只留一次，用于抄送去重
                .collect(Collectors.toList());
    }

    /** 更新节点定义（加签后切换为会签模式） */
    public void updateNode(ProcessNode node) {
        nodeMapper.updateById(node);
    }

    /** 取某流程的全部任务（跨节点） */
    public List<ProcessTask> allTasksOfProcess(Long processId) {
        // 查询 aoa_process_task：只按 process_id 过滤（不分节点），按 task_id 升序排列成时间线
        return taskMapper.selectList(
                new LambdaQueryWrapper<ProcessTask>()
                        .eq(ProcessTask::getProcessId, processId) // 条件：所属流程
                        .orderByAsc(ProcessTask::getTaskId)); // task_id 升序 = 任务产生的先后顺序（时间线展示用）
    }

    /** 空列表常量，避免 null */
    public List<Long> emptyApprovers() {
        return Collections.emptyList();
    }
}