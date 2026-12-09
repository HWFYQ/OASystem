package com.oacloud.process.service.impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.process.entity.ProcessDefinition;
import com.oacloud.process.entity.ProcessNode;
import com.oacloud.process.entity.ProcessNodeLink;
import com.oacloud.process.mapper.ProcessDefinitionMapper;
import com.oacloud.process.mapper.ProcessNodeLinkMapper;
import com.oacloud.process.mapper.ProcessNodeMapper;
import com.oacloud.process.service.ProcessDefinitionService;
import com.oacloud.process.support.ConditionEvaluator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 流程定义服务实现
 *
 * ProcessDefinition 是「审批链配置」：一个 processType 对应一条审批链，带版本号。
 * 版本隔离：发布新版本后新发起的流程用新版本，在途流程仍按原 defId 走旧版本。
 *
 * 所有校验与业务判定都在后端完成：
 *   - 类型唯一性、节点编码唯一性
 *   - 删除节点后重排顺序 + 清理悬空连线
 *   - 排序后重建默认线性连线（保留带条件表达式的分支）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessDefinitionServiceImpl implements ProcessDefinitionService {

    /** 流程定义表（aoa_process_definition）操作 */
    private final ProcessDefinitionMapper definitionMapper;
    /** 节点表（aoa_process_node）操作 */
    private final ProcessNodeMapper nodeMapper;
    /** 连线表（aoa_process_node_link）操作 */
    private final ProcessNodeLinkMapper linkMapper;
    /** 少量统计/下拉查询（在途流程数、角色选项、用户名）直接用 SQL */
    private final JdbcTemplate jdbcTemplate;
    /** 条件表达式引擎：新增/修改连线时用它校验 conditionExpr 的语法是否合法 */
    private final ConditionEvaluator conditionEvaluator;

    // 下面四组是"取值域白名单"：请求里传了白名单以外的值一律报错，避免脏值落库后流程引擎解析不了
    /** 审批人解析策略：直属部门经理 / 按角色 / 指定人 / 公司领导 */
    private static final Set<String> STRATEGIES =
            Set.of("DEPT_MANAGER", "ROLE", "SPECIFIC", "COMPANY_LEADER");
    /** 多人审批方式：单人 / 会签(全过) / 或签(任一过) / 依次审批 */
    private static final Set<String> MULTI_MODES =
            Set.of("SINGLE", "ALL", "ANY", "SEQUENTIAL");
    /** 节点类型：APPROVE 需要审批人处理；CC 只抄送不阻断流转 */
    private static final Set<String> NODE_TYPES = Set.of("APPROVE", "CC");
    /** 超时动作：自动通过 / 自动驳回 / 转上级 */
    private static final Set<String> TIMEOUT_ACTIONS =
            Set.of("PASS", "REJECT", "TRANSFER_UP");

    // ==================== 定义 ====================

    /**
     * 流程定义列表（设计器/管理页的表格数据）。
     * 一次性查出全部节点再按 defId 分组，避免在循环里对每个定义都查一次库（N+1 问题）。
     * nodeSummary 拼成「节点1 → 节点2（抄送）」的串，让列表页不点进去也能看清审批链路。
     */
    @Override
    public List<Map<String, Object>> listDefinitions() {
        List<ProcessDefinition> defs = definitionMapper.selectList(
                new LambdaQueryWrapper<ProcessDefinition>()
                        .orderByAsc(ProcessDefinition::getDefId));

        List<ProcessNode> allNodes = nodeMapper.selectList(null);
        Map<Long, List<ProcessNode>> nodesByDef = allNodes.stream()
                .collect(Collectors.groupingBy(ProcessNode::getDefId));

        // 逐条定义组装成前端表格行；节点按 sortOrder 升序，保证打印出来的链路顺序稳定
        return defs.stream().map(d -> {
            List<ProcessNode> nodes = nodesByDef.getOrDefault(d.getDefId(), List.of())
                    .stream()
                    // sortOrder 可能为空（历史数据），空值按 0 参与比较，避免拆箱 NPE
                    .sorted(Comparator.comparingInt(n -> n.getSortOrder() == null ? 0 : n.getSortOrder()))
                    .collect(Collectors.toList());
            // LinkedHashMap 保持插入顺序，前端表格列序不会漂移
            Map<String, Object> m = new LinkedHashMap<>();
            // 定义主体字段原样平铺给前端
            m.put("defId", d.getDefId());
            m.put("processType", d.getProcessType());
            m.put("defName", d.getDefName());
            m.put("version", d.getVersion());
            m.put("status", d.getStatus());
            m.put("publishedTime", d.getPublishedTime());
            m.put("remark", d.getRemark());
            m.put("updateTime", d.getUpdateTime());
            // 统计项：节点总数、该版本上仍在途的流程数
            m.put("nodeCount", nodes.size());
            m.put("runningCount", countRunning(d.getDefId()));
            // 节点摘要：节点名按顺序用 → 连接；isCc 为真的抄送节点额外加「（抄送）」后缀
            m.put("nodeSummary", nodes.stream()
                    .map(n -> n.getNodeName() + (isCc(n) ? "（抄送）" : ""))
                    .collect(Collectors.joining(" → ")));
            return m;
        }).collect(Collectors.toList());
    }

    /** 单个定义详情：定义基本信息 + 节点 + 连线，设计器打开编辑时一次性拿全 */
    @Override
    public Map<String, Object> getDefinition(Long defId) {
        ProcessDefinition d = requireDefinition(defId);
        // 详情同样用 LinkedHashMap，保持字段顺序
        Map<String, Object> m = new LinkedHashMap<>();
        // 定义基本信息
        m.put("defId", d.getDefId());
        m.put("processType", d.getProcessType());
        m.put("defName", d.getDefName());
        m.put("version", d.getVersion());
        m.put("status", d.getStatus());
        m.put("publishedTime", d.getPublishedTime());
        // status=2 表示历史版本，前端据此把设计器切到只读
        m.put("isHistory", Integer.valueOf(2).equals(d.getStatus()));
        // 还在跑的老流程数：告诉管理员这个版本能否直接废弃
        m.put("runningCount", countRunning(defId));
        m.put("remark", d.getRemark());
        // 节点 + 连线一起下发，设计器打开时一次拿全，不用二次请求
        m.put("nodes", listNodes(defId));
        m.put("links", listLinks(defId));
        return m;
    }

    /**
     * 新建流程定义：processType 全局唯一（它是流程的稳定标识，发起时靠它选模板）。
     * 创建后立刻塞一个「部门经理审批」首节点，避免空流程被发起后无节点可走而卡死。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createDefinition(Map<String, Object> params) {
        String processType = str(params.get("processType"));
        if (processType == null || processType.isBlank()) {
            throw new BusinessException("流程类型不能为空");
        }
        processType = processType.trim();
        // 全局查重：同 processType 只能有一份「当前版本」，新版本走 publishNewVersion 复制
        Long cnt = definitionMapper.selectCount(
                new LambdaQueryWrapper<ProcessDefinition>()
                        .eq(ProcessDefinition::getProcessType, processType));
        if (cnt != null && cnt > 0) {
            throw new BusinessException("流程类型【" + processType + "】已存在，请勿重复创建");
        }
        String defName = str(params.get("defName"));
        if (defName == null || defName.isBlank()) {
            throw new BusinessException("流程名称不能为空");
        }
        // 组装定义实体：版本固定从 v1 起，status 不传时默认 1（启用）
        ProcessDefinition d = new ProcessDefinition();
        d.setProcessType(processType);
        d.setDefName(defName.trim());
        d.setVersion(1);
        d.setStatus(params.get("status") == null ? 1 : intVal(params.get("status"), 1));
        d.setRemark(str(params.get("remark")));
        Date now = new Date();
        d.setCreateTime(now);
        d.setUpdateTime(now);
        definitionMapper.insert(d);

        // 默认给一个「部门经理审批」首节点，避免创建后无节点导致流程卡死
        ProcessNode first = new ProcessNode();
        // 首节点整体配置：审批类型 APPROVE + 部门经理定位 + 单人审批 + 允许转办/加签，sortOrder=1 排最前
        // 节点编码固定 MANAGER；DEPT_MANAGER 表示运行时按「发起人所在部门经理」定位审批人
        first.setDefId(d.getDefId());
        first.setNodeCode("MANAGER");
        first.setNodeName("部门经理审批");
        first.setNodeType("APPROVE");
        first.setApproverStrategy("DEPT_MANAGER");
        first.setMultiMode("SINGLE");
        first.setAllowTransfer(1);
        first.setAllowAddSign(1);
        first.setSortOrder(1);
        nodeMapper.insert(first);
        return d.getDefId();
    }

    /** 修改定义基础信息（名称/备注/启停）；历史版本只读，防止改动影响在途流程 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateDefinition(Long defId, Map<String, Object> params) {
        ProcessDefinition d = requireDefinition(defId);
        if (Integer.valueOf(2).equals(d.getStatus())) {
            throw new BusinessException("这是历史版本，不允许修改。请对当前启用版本操作，或发布新版本后再改。");
        }
        String defName = str(params.get("defName"));
        if (defName != null && !defName.isBlank()) d.setDefName(defName.trim());
        // 备注与启停状态都是「传了才改」，未传的字段保持原值
        if (params.containsKey("remark")) d.setRemark(str(params.get("remark")));
        if (params.containsKey("status")) d.setStatus(intVal(params.get("status"), d.getStatus()));
        d.setUpdateTime(new Date());
        definitionMapper.updateById(d);
    }

    /**
     * 发布新版本（版本隔离的核心）：复制定义/节点/连线三份数据 → 原版本标为历史。
     * 在途流程仍然持有原 defId 引用旧版本，新发起的走新版本，互不干扰。
     * parentDefId 串起版本链，方便前端展示"v1 → v2 → v3"的演进。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long publishNewVersion(Long defId) {
        ProcessDefinition cur = requireDefinition(defId);
        if (Integer.valueOf(2).equals(cur.getStatus())) {
            throw new BusinessException("历史版本不能再次发布，请从当前启用版本操作");
        }
        if (nodeMapper.selectCount(
                new LambdaQueryWrapper<ProcessNode>().eq(ProcessNode::getDefId, defId)) == 0) {
            throw new BusinessException("该流程没有任何审批节点，无法发布新版本");
        }
        // 下一版本号 = 当前版本 + 1；同一 processType 下不允许版本号重复
        int nextVersion = (cur.getVersion() == null ? 1 : cur.getVersion()) + 1;
        // 同 processType + 目标版本号 查重，防止并发重复发布出两个同版本
        Long exists = definitionMapper.selectCount(
                new LambdaQueryWrapper<ProcessDefinition>()
                        .eq(ProcessDefinition::getProcessType, cur.getProcessType())
                        .eq(ProcessDefinition::getVersion, nextVersion));
        if (exists != null && exists > 0) {
            throw new BusinessException("版本 v" + nextVersion + " 已存在，请勿重复发布");
        }

        // 1) 复制定义行
        // 新版本继承名称/备注/启停状态，parentDefId 指向旧版本，串成版本链
        ProcessDefinition next = new ProcessDefinition();
        next.setProcessType(cur.getProcessType());
        next.setDefName(cur.getDefName());
        next.setVersion(nextVersion);
        next.setStatus(cur.getStatus() == null ? 1 : cur.getStatus());
        next.setRemark(cur.getRemark());
        Date now = new Date();
        next.setCreateTime(now);
        next.setUpdateTime(now);
        next.setPublishedTime(now);
        next.setParentDefId(cur.getDefId());
        definitionMapper.insert(next);

        // 2) 复制节点
        List<ProcessNode> nodes = nodeMapper.selectList(
                new LambdaQueryWrapper<ProcessNode>()
                        .eq(ProcessNode::getDefId, defId)
                        .orderByAsc(ProcessNode::getSortOrder));
        for (ProcessNode n : nodes) {
            // 逐字段深拷贝节点配置：审批人策略/角色/指定人、会签方式、表单权限、超时策略、转办与加签开关
            ProcessNode c = new ProcessNode();
            c.setDefId(next.getDefId());
            c.setNodeCode(n.getNodeCode());
            c.setNodeName(n.getNodeName());
            c.setNodeType(n.getNodeType());
            c.setApproverStrategy(n.getApproverStrategy());
            c.setApproverRole(n.getApproverRole());
            c.setApproverUserIds(n.getApproverUserIds());
            c.setMultiMode(n.getMultiMode());
            c.setFormPermission(n.getFormPermission());
            c.setTimeoutHours(n.getTimeoutHours());
            c.setTimeoutAction(n.getTimeoutAction());
            c.setAllowTransfer(n.getAllowTransfer());
            c.setAllowAddSign(n.getAllowAddSign());
            c.setSortOrder(n.getSortOrder());
            nodeMapper.insert(c);
        }

        // 3) 复制连线
        List<ProcessNodeLink> links = linkMapper.selectList(
                new LambdaQueryWrapper<ProcessNodeLink>()
                        .eq(ProcessNodeLink::getDefId, defId)
                        .orderByAsc(ProcessNodeLink::getSortOrder));
        for (ProcessNodeLink l : links) {
            // 逐字段深拷贝连线：起止节点编码 + 条件表达式（条件分支靠它判断走哪条）+ 是否默认分支
            ProcessNodeLink c = new ProcessNodeLink();
            c.setDefId(next.getDefId());
            c.setSourceNodeCode(l.getSourceNodeCode());
            c.setTargetNodeCode(l.getTargetNodeCode());
            c.setConditionExpr(l.getConditionExpr());
            c.setIsDefault(l.getIsDefault());
            c.setSortOrder(l.getSortOrder());
            linkMapper.insert(c);
        }

        // 4) 原版本转为历史：在途流程仍按 def_id 引用它，行为不受影响
        cur.setStatus(2);
        cur.setUpdateTime(now);
        definitionMapper.updateById(cur);

        log.info("流程定义发布新版本 type={} v{} -> v{} ({} -> {})",
                cur.getProcessType(), cur.getVersion(), nextVersion, cur.getDefId(), next.getDefId());
        return next.getDefId();
    }

    /** 同类型流程的版本链（按版本倒序）；每条都带 runningCount，让管理员知道哪些版本还有在途流程 */
    @Override
    public List<Map<String, Object>> listVersions(String processType) {
        if (processType == null || processType.isBlank()) {
            throw new BusinessException("流程类型不能为空");
        }
        // 按版本号倒序取该类型的全部版本，最新版本排最前
        List<ProcessDefinition> defs = definitionMapper.selectList(
                new LambdaQueryWrapper<ProcessDefinition>()
                        .eq(ProcessDefinition::getProcessType, processType.trim())
                        .orderByDesc(ProcessDefinition::getVersion));
        // 每个版本组装一行：基本信息 + 父版本 + 节点数 + 在途流程数
        return defs.stream().map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("defId", d.getDefId());
            m.put("processType", d.getProcessType());
            m.put("defName", d.getDefName());
            m.put("version", d.getVersion());
            m.put("status", d.getStatus());
            m.put("publishedTime", d.getPublishedTime());
            // 版本链：指向发布前的上一版本
            m.put("parentDefId", d.getParentDefId());
            // 该版本的节点数，版本数量有限，逐条计数可以接受
            m.put("nodeCount", nodeMapper.selectCount(
                    new LambdaQueryWrapper<ProcessNode>().eq(ProcessNode::getDefId, d.getDefId())));
            // 在途流程数：大于 0 说明还有老流程跑在这个版本上，不能直接清理
            m.put("runningCount", countRunning(d.getDefId()));
            return m;
        }).collect(Collectors.toList());
    }

    /** 该定义版本上在途（未结束）的流程数 */
    private long countRunning(Long defId) {
        if (defId == null) return 0L;
        try {
            // status_key IN (1,2) 表示流程实例「审批中 / 退回中」，即尚未结束；? 绑定 defId
            Long c = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM aoa_process WHERE def_id = ? AND status_key IN (1,2)",
                    Long.class, defId);
            return c == null ? 0L : c;
        } catch (Exception e) {
            // 统计失败不影响列表展示，按 0 条在途处理
            log.warn("统计在途流程失败 defId={}", defId);
            return 0L;
        }
    }

    /** 启停流程：启用前必须至少有一个节点；历史版本不支持启停 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long defId, Integer status) {
        ProcessDefinition d = requireDefinition(defId);
        // 历史版本只读：连启停都不允许，只能操作当前启用版本
        if (Integer.valueOf(2).equals(d.getStatus())) {
            throw new BusinessException("历史版本不支持启停操作");
        }
        // status 只接受 0（停用）/ 1（启用），其他值直接拒绝
        if (status == null || (status != 0 && status != 1)) {
            throw new BusinessException("状态值不合法");
        }
        // 启用前必须至少有一个节点，否则发起后无审批节点可走，流程会卡死
        if (status == 1 && nodeMapper.selectCount(
                new LambdaQueryWrapper<ProcessNode>().eq(ProcessNode::getDefId, defId)) == 0) {
            throw new BusinessException("该流程没有任何审批节点，请先添加节点再启用");
        }
        d.setStatus(status);
        d.setUpdateTime(new Date());
        definitionMapper.updateById(d);
    }

    // ==================== 节点 ====================

    /**
     * 节点列表：SPECIFIC 策略的节点要把存的 user_id 反查成姓名，前端设计器才能直接看到
     * "张三、李四" 而不是 "1001,1002"。一次批量查用户，避免 N+1。
     * approverUserIds / formPermission 这两个 JSON 串字段也在这里解析好下发。
     */
    @Override
    public List<Map<String, Object>> listNodes(Long defId) {
        requireDefinition(defId);
        List<ProcessNode> nodes = nodeMapper.selectList(
                new LambdaQueryWrapper<ProcessNode>()
                        .eq(ProcessNode::getDefId, defId)
                        .orderByAsc(ProcessNode::getSortOrder)
                        .orderByAsc(ProcessNode::getNodeId));

        // SPECIFIC 策略下把用户ID解析为姓名，前端直接展示
        Set<Long> userIds = nodes.stream()
                // 只挑「指定人」策略的节点，其他策略没有 userIds
                .filter(n -> "SPECIFIC".equals(n.getApproverStrategy()))
                // approverUserIds 存的是 JSON 数组串，先转 Long 列表再摊平
                .map(ProcessNode::getApproverUserIds)
                .filter(Objects::nonNull)
                .flatMap(json -> parseLongList(json).stream())
                // 去重，避免同一人重复查询
                .collect(Collectors.toSet());
        // 一次批量查姓名，避免每个节点都查一次库
        Map<Long, String> userNameMap = loadUserNames(userIds);

        return nodes.stream().map(n -> {
            Map<String, Object> m = new LinkedHashMap<>();
            // 节点基础配置：编码/名称/类型(审批或抄送)/审批人策略与角色/多人方式/超时/转办加签/顺序
            m.put("nodeId", n.getNodeId());
            m.put("defId", n.getDefId());
            m.put("nodeCode", n.getNodeCode());
            m.put("nodeName", n.getNodeName());
            m.put("nodeType", n.getNodeType());
            m.put("approverStrategy", n.getApproverStrategy());
            m.put("approverRole", n.getApproverRole());
            m.put("multiMode", n.getMultiMode());
            m.put("timeoutHours", n.getTimeoutHours());
            m.put("timeoutAction", n.getTimeoutAction());
            m.put("allowTransfer", n.getAllowTransfer());
            m.put("allowAddSign", n.getAllowAddSign());
            m.put("sortOrder", n.getSortOrder());
            // JSON 字段解析成对象，前端 el-select / 表单直接用
            // 指定人的用户ID列表
            m.put("approverUserIds", parseLongList(n.getApproverUserIds()));
            // 指定人的姓名列表：ID 查姓名，查不到时用「用户+ID」占位，前端不会显示空白
            m.put("approverUserNames", parseLongList(n.getApproverUserIds()).stream()
                    .map(id -> userNameMap.getOrDefault(id, "用户" + id))
                    .collect(Collectors.toList()));
            // 表单字段权限，如 {"amount":"hide"} 表示金额字段对该节点隐藏
            m.put("formPermission", parseMap(n.getFormPermission()));
            return m;
        }).collect(Collectors.toList());
    }

    /**
     * 新增节点：sortOrder 接在当前最大之后；同时自动建一条指向上一节点的默认连线，
     * 这样设计器添加节点后流程就能走通，不需要用户手动连。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createNode(Long defId, Map<String, Object> params) {
        requireEditable(defId);
        String nodeCode = normalizeCode(params.get("nodeCode"));
        if (nodeCode == null) throw new BusinessException("节点编码不能为空");
        checkCodeUnique(defId, nodeCode, null);

        // 先取现有节点：既用来定新节点序号，也用来找出「当前最后一个节点」补连线
        List<ProcessNode> exists = nodeMapper.selectList(
                new LambdaQueryWrapper<ProcessNode>().eq(ProcessNode::getDefId, defId));
        ProcessNode n = applyNode(new ProcessNode(), defId, params);
        n.setNodeCode(nodeCode);
        // 序号接在末尾（节点数 + 1），保证新节点排在现有节点的最后
        n.setSortOrder(exists.size() + 1);
        nodeMapper.insert(n);

        // 新节点默认接在上一个节点之后
        if (!exists.isEmpty()) {
            // 按 sortOrder 取最大值作为前驱节点，空值按 0 参与比较
            ProcessNode last = exists.stream()
                    .max(Comparator.comparingInt(x -> x.getSortOrder() == null ? 0 : x.getSortOrder()))
                    .orElse(null);
            // 前驱编码与自己不同才连线，避免自环
            if (last != null && !last.getNodeCode().equals(nodeCode)) {
                // isDefault=1 表示无条件默认分支，保证流程能一路串下去
                ProcessNodeLink link = new ProcessNodeLink();
                link.setDefId(defId);
                link.setSourceNodeCode(last.getNodeCode());
                link.setTargetNodeCode(nodeCode);
                link.setIsDefault(1);
                link.setSortOrder(exists.size());
                linkMapper.insert(link);
            }
        }
        return n.getNodeId();
    }

    /** 修改节点；节点编码变更时要同步 renumberLinkCodes，否则连线上 source/target 引用的旧编码会变成悬空引用 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateNode(Long defId, Long nodeId, Map<String, Object> params) {
        requireEditable(defId);
        ProcessNode n = nodeMapper.selectById(nodeId);
        if (n == null || !defId.equals(n.getDefId())) {
            throw new BusinessException("节点不存在");
        }
        // 记录改动前的编码快照，用来判断这次是否改了编码
        NodeSnapshot before = snapshot(n);
        applyNode(n, defId, params);
        // 只有请求里显式传了 nodeCode 才处理编码变更
        if (params.containsKey("nodeCode")) {
            String code = normalizeCode(params.get("nodeCode"));
            if (code == null) throw new BusinessException("节点编码不能为空");
            if (!code.equals(before.nodeCode)) {
                checkCodeUnique(defId, code, nodeId);
                // 编码变更需同步连线上的引用，否则链路断裂
                renameLinkCodes(defId, before.nodeCode, code);
            }
            n.setNodeCode(code);
        }
        nodeMapper.updateById(n);
    }

    /** 删除节点 → 清理悬空连线（source 或 target 都指向它）→ 重排 sortOrder 保证连续 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteNode(Long defId, Long nodeId) {
        requireEditable(defId);
        ProcessNode n = nodeMapper.selectById(nodeId);
        if (n == null || !defId.equals(n.getDefId())) {
            throw new BusinessException("节点不存在");
        }
        // 先删节点本身，再清理所有指向它的连线
        nodeMapper.deleteById(nodeId);
        // 清理悬空连线（source 或 target 指向被删节点）
        // and(...) 会把「起点=该节点 OR 终点=该节点」包成括号分组，避免 OR 串到 defId 条件上
        linkMapper.delete(new LambdaQueryWrapper<ProcessNodeLink>()
                .eq(ProcessNodeLink::getDefId, defId)
                .and(w -> w.eq(ProcessNodeLink::getSourceNodeCode, n.getNodeCode())
                        .or().eq(ProcessNodeLink::getTargetNodeCode, n.getNodeCode())));
        reorder(defId);
    }

    /**
     * 拖拽排序节点：前端把排好序的 nodeCodes 顺序传过来，这里逐条写 sortOrder。
     * 最后删掉所有默认线性连线（isDefault=1）再按新顺序重建，
     * 这样不会留下"旧顺序"的悬空连线；带条件表达式的分支连线不受影响（isDefault=0）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void sortNodes(Long defId, List<String> nodeCodes) {
        requireEditable(defId);
        if (nodeCodes == null || nodeCodes.isEmpty()) return;
        List<ProcessNode> nodes = nodeMapper.selectList(
                new LambdaQueryWrapper<ProcessNode>().eq(ProcessNode::getDefId, defId));
        // nodeCode → 节点实体索引；编码理论上唯一，重复时保留第一个作为兜底
        Map<String, ProcessNode> byCode = nodes.stream()
                .collect(Collectors.toMap(ProcessNode::getNodeCode, x -> x, (a, b) -> a));
        // 按前端传来的顺序从 1 开始重排 sortOrder
        int order = 1;
        for (String code : nodeCodes) {
            ProcessNode n = byCode.get(code);
            // 前端传了库里已不存在的编码，直接跳过而不是报错
            if (n == null) continue;
            n.setSortOrder(order++);
            nodeMapper.updateById(n);
        }
        // 重建默认线性连线（保留带条件表达式的分支连线）
        linkMapper.delete(new LambdaQueryWrapper<ProcessNodeLink>()
                .eq(ProcessNodeLink::getDefId, defId)
                .eq(ProcessNodeLink::getIsDefault, 1));
        // 按刚写回内存的 sortOrder 排序即可，无需再查一次库；空值按 0 比较
        List<ProcessNode> sorted = nodes.stream()
                .sorted(Comparator.comparingInt(x -> x.getSortOrder() == null ? 0 : x.getSortOrder()))
                .collect(Collectors.toList());
        int idx = 1;
        // 相邻两个节点连一条默认连线：第 i 个 → 第 i+1 个
        for (int i = 0; i + 1 < sorted.size(); i++) {
            ProcessNodeLink link = new ProcessNodeLink();
            link.setDefId(defId);
            link.setSourceNodeCode(sorted.get(i).getNodeCode());
            link.setTargetNodeCode(sorted.get(i + 1).getNodeCode());
            link.setIsDefault(1);
            link.setSortOrder(idx++);
            linkMapper.insert(link);
        }
    }

    // ==================== 连线 ====================

    /** 连线列表：顺带把 nodeCode → nodeName 的映射拼好，前端流程图直接显示"部门经理 → 总经理" */
    @Override
    public List<Map<String, Object>> listLinks(Long defId) {
        requireDefinition(defId);
        List<ProcessNode> nodes = nodeMapper.selectList(
                new LambdaQueryWrapper<ProcessNode>().eq(ProcessNode::getDefId, defId));
        // 先建 nodeCode → nodeName 映射，稍后给连线补上两端显示名；重复编码保留第一个
        Map<String, String> nameByCode = nodes.stream()
                .collect(Collectors.toMap(ProcessNode::getNodeCode, ProcessNode::getNodeName, (a, b) -> a));

        // 按 sortOrder、linkId 升序，保证多条分支连线的展示顺序稳定
        return linkMapper.selectList(new LambdaQueryWrapper<ProcessNodeLink>()
                        .eq(ProcessNodeLink::getDefId, defId)
                        .orderByAsc(ProcessNodeLink::getSortOrder)
                        .orderByAsc(ProcessNodeLink::getLinkId))
                .stream().map(l -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("linkId", l.getLinkId());
                    m.put("defId", l.getDefId());
                    // 连线以节点编码存储，前端渲染时再配合名称使用
                    m.put("sourceNodeCode", l.getSourceNodeCode());
                    m.put("targetNodeCode", l.getTargetNodeCode());
                    // 名称映射查不到时退回编码，保证字段不为空
                    m.put("sourceNodeName", nameByCode.getOrDefault(l.getSourceNodeCode(), l.getSourceNodeCode()));
                    m.put("targetNodeName", nameByCode.getOrDefault(l.getTargetNodeCode(), l.getTargetNodeCode()));
                    // 条件表达式（如 amount > 1000）：为空表示默认分支
                    m.put("conditionExpr", l.getConditionExpr());
                    m.put("isDefault", l.getIsDefault());
                    m.put("sortOrder", l.getSortOrder());
                    return m;
                }).collect(Collectors.toList());
    }

    /** 新增连线：applyLink 会做两端节点存在性校验和条件表达式语法校验，防止生成运行时走不通的连线 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createLink(Long defId, Map<String, Object> params) {
        requireEditable(defId);
        ProcessNodeLink l = applyLink(new ProcessNodeLink(), defId, params);
        linkMapper.insert(l);
        return l.getLinkId();
    }

    /** 修改连线；同样会触发 applyLink 里的两端节点存在性和条件表达式校验 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateLink(Long defId, Long linkId, Map<String, Object> params) {
        requireEditable(defId);
        ProcessNodeLink l = linkMapper.selectById(linkId);
        if (l == null || !defId.equals(l.getDefId())) {
            throw new BusinessException("连线不存在");
        }
        applyLink(l, defId, params);
        linkMapper.updateById(l);
    }

    /** 删除连线；只是删记录，不会触发重排——因为多条连线共用同一 sortOrder，删一个不该影响其他 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteLink(Long defId, Long linkId) {
        requireEditable(defId);
        ProcessNodeLink l = linkMapper.selectById(linkId);
        if (l == null || !defId.equals(l.getDefId())) {
            throw new BusinessException("连线不存在");
        }
        linkMapper.deleteById(linkId);
    }

    // ==================== 选项 ====================

    /** 角色下拉项：节点审批人策略为 ROLE 时设计器用它选角色，空 code 的角色不会被流程引擎识别所以过滤掉 */
    @Override
    public List<Map<String, Object>> roleOptions() {
        try {
            // SQL 说明：从 aoa_role_ 取角色，用 AS 起别名转成 roleId/roleCode/roleName 驼峰字段；
            // role_code 为 NULL 或空串的角色流程引擎解析不到，直接过滤
            return jdbcTemplate.queryForList(
                    "SELECT role_id AS roleId, role_code AS roleCode, role_name AS roleName "
                            + "FROM aoa_role_ WHERE role_code IS NOT NULL AND role_code <> '' "
                            + "ORDER BY role_id");
        } catch (Exception e) {
            // 角色表异常不影响设计器打开，降级成空下拉
            log.warn("加载角色选项失败", e);
            return List.of();
        }
    }

    // ==================== 内部方法 ====================

    /** 取定义：defId 为空或不存在统一报同一句，不泄露"这个 ID 是否存在" */
    private ProcessDefinition requireDefinition(Long defId) {
        if (defId == null) throw new BusinessException("流程定义ID不能为空");
        ProcessDefinition d = definitionMapper.selectById(defId);
        if (d == null) throw new BusinessException("流程定义不存在");
        return d;
    }

    /** 写操作专用：历史版本只读，避免改动影响在途流程 */
    private ProcessDefinition requireEditable(Long defId) {
        ProcessDefinition d = requireDefinition(defId);
        if (Integer.valueOf(2).equals(d.getStatus())) {
            throw new BusinessException("这是历史版本，不允许修改。请对当前启用版本操作，或发布新版本后再改。");
        }
        return d;
    }

    /**
     * 把请求参数写进节点实体 + 取值域校验：
     * - 审批人策略切换时会把不再适用的字段（如 ROLE 切 SPECIFIC）清空，避免脏数据
     * - 抄送节点强制 SINGLE / 无超时（抄送不参与审批流转，超时没有意义）
     * - 超时动作与超时时长绑定：只配动作不配时长永远不触发
     */
    private ProcessNode applyNode(ProcessNode n, Long defId, Map<String, Object> params) {
        n.setDefId(defId);
        // 以下各字段都是「请求里带了才覆盖」，未带则保留实体原值（新增时即默认值）
        if (params.containsKey("nodeName")) {
            String name = str(params.get("nodeName"));
            if (name == null || name.isBlank()) throw new BusinessException("节点名称不能为空");
            n.setNodeName(name.trim());
        }
        // 节点类型：APPROVE 审批 / CC 抄送
        if (params.containsKey("nodeType")) {
            String type = str(params.get("nodeType"));
            if (type == null || !NODE_TYPES.contains(type)) {
                throw new BusinessException("节点类型不合法，可选 APPROVE / CC");
            }
            n.setNodeType(type);
        }
        // 审批人定位方式：DEPT_MANAGER 部门经理 / ROLE 按角色 / SPECIFIC 指定人 / COMPANY_LEADER 公司领导
        if (params.containsKey("approverStrategy")) {
            String s = str(params.get("approverStrategy"));
            if (s == null || !STRATEGIES.contains(s)) {
                throw new BusinessException("审批人策略不合法，可选 DEPT_MANAGER / ROLE / SPECIFIC / COMPANY_LEADER");
            }
            n.setApproverStrategy(s);
            // 策略切换时清理不再适用的取值，避免脏数据影响解析：
            // 改成非 ROLE 就清掉角色编码；改成非 SPECIFIC 就清掉指定人 ID 列表
            if (!"ROLE".equals(s)) n.setApproverRole(null);
            if (!"SPECIFIC".equals(s)) n.setApproverUserIds(null);
        }
        // 按角色定位审批人时存角色编码（仅 ROLE 策略有意义）
        if (params.containsKey("approverRole")) {
            n.setApproverRole(str(params.get("approverRole")));
        }
        // 指定人策略：把用户ID列表序列化成 JSON 数组存库；空列表视为未指定，落 NULL
        if (params.containsKey("approverUserIds")) {
            List<Long> ids = toLongList(params.get("approverUserIds"));
            if (ids.isEmpty()) {
                n.setApproverUserIds(null);
            } else {
                n.setApproverUserIds(JSON.toJSONString(ids));
            }
        }
        // 多人审批方式：SINGLE 单人 / ALL 会签(全员通过) / ANY 或签(任一人通过) / SEQUENTIAL 依次审批
        if (params.containsKey("multiMode")) {
            String m = str(params.get("multiMode"));
            if (m == null || !MULTI_MODES.contains(m)) {
                throw new BusinessException("多人审批方式不合法，可选 SINGLE / ALL / ANY / SEQUENTIAL");
            }
            n.setMultiMode(m);
        }
        // 超时时长（小时）：空值或空串表示不设超时
        if (params.containsKey("timeoutHours")) {
            Object v = params.get("timeoutHours");
            n.setTimeoutHours(v == null || "".equals(v) ? null : intVal(v, 0));
        }
        // 超时后的动作：PASS 自动通过 / REJECT 自动驳回 / TRANSFER_UP 转上级
        if (params.containsKey("timeoutAction")) {
            String a = str(params.get("timeoutAction"));
            if (a != null && !a.isBlank() && !TIMEOUT_ACTIONS.contains(a)) {
                throw new BusinessException("超时动作不合法，可选 PASS / REJECT / TRANSFER_UP");
            }
            n.setTimeoutAction(a == null || a.isBlank() ? null : a);
            // 配置了超时动作就必须有超时时长，否则策略永远不触发
            if (n.getTimeoutAction() != null && n.getTimeoutHours() == null) {
                throw new BusinessException("配置超时动作时必须同时设置超时小时数");
            }
        }
        // 是否允许转办（交给别人处理）/ 1=允许 0=不允许
        if (params.containsKey("allowTransfer")) {
            n.setAllowTransfer(intVal(params.get("allowTransfer"), 1));
        }
        // 是否允许加签（临时增加审批人）
        if (params.containsKey("allowAddSign")) {
            n.setAllowAddSign(intVal(params.get("allowAddSign"), 1));
        }
        // 表单字段权限：空 Map 等价于不限制，存 NULL 而不是 "{}"
        if (params.containsKey("formPermission")) {
            Object v = params.get("formPermission");
            n.setFormPermission(v == null || (v instanceof Map && ((Map<?, ?>) v).isEmpty())
                    ? null : JSON.toJSONString(v));
        }
        // 抄送节点不参与审批流转，多人方式固定单人
        if (isCc(n)) {
            n.setMultiMode("SINGLE");
            n.setTimeoutHours(null);
            n.setTimeoutAction(null);
        }
        // 兜底默认值：审批节点、单人审批、允许转办、允许加签
        if (n.getNodeType() == null) n.setNodeType("APPROVE");
        if (n.getMultiMode() == null) n.setMultiMode("SINGLE");
        if (n.getAllowTransfer() == null) n.setAllowTransfer(1);
        if (n.getAllowAddSign() == null) n.setAllowAddSign(1);
        return n;
    }

    /**
     * 把请求参数写进连线实体 + 校验：
     * - 两端节点必须真实存在（否则运行时走到不存在的节点会 NullPointerException）
     * - 条件表达式交给 ConditionEvaluator 语法校验
     * - 默认分支（isDefault=1）不允许带条件：否则"默认"与"条件分支"语义冲突
     */
    private ProcessNodeLink applyLink(ProcessNodeLink l, Long defId, Map<String, Object> params) {
        l.setDefId(defId);
        // 起止节点：请求里传了就归一化（去空格+转大写），没传则沿用实体原值（修改场景）
        String src = params.containsKey("sourceNodeCode") ? normalizeCode(params.get("sourceNodeCode")) : l.getSourceNodeCode();
        String tgt = params.containsKey("targetNodeCode") ? normalizeCode(params.get("targetNodeCode")) : l.getTargetNodeCode();
        // 校验 1：起点和终点都不能为空
        if (src == null || tgt == null) throw new BusinessException("连线的起止节点不能为空");
        // 校验 2：不允许自己连自己（自环）
        if (src.equals(tgt)) throw new BusinessException("连线的起止节点不能相同");
        // 两端节点必须真实存在，否则运行时会走到不存在的节点
        // 先把该定义下所有节点编码收成集合，后面两次 contains 都是 O(1)
        Set<String> codes = nodeMapper.selectList(
                        new LambdaQueryWrapper<ProcessNode>().eq(ProcessNode::getDefId, defId))
                .stream().map(ProcessNode::getNodeCode).collect(Collectors.toSet());
        // 校验 3：起点必须在本定义的节点集合里
        if (!codes.contains(src)) throw new BusinessException("起始节点【" + src + "】不存在");
        // 校验 4：终点同样必须存在
        if (!codes.contains(tgt)) throw new BusinessException("目标节点【" + tgt + "】不存在");
        l.setSourceNodeCode(src);
        l.setTargetNodeCode(tgt);
        // 条件表达式：先 trim，为空的串统一存 NULL（表示无条件/默认分支）
        if (params.containsKey("conditionExpr")) {
            String c = str(params.get("conditionExpr"));
            c = c == null || c.isBlank() ? null : c.trim();
            if (c != null) {
                // 交给条件表达式引擎做语法校验，返回非空即表示有错，直接拒绝保存
                String err = conditionEvaluator.validate(c);
                if (err != null) {
                    throw new BusinessException("条件表达式不合法：" + err + "（当前值：" + c + "）");
                }
            }
            l.setConditionExpr(c);
        }
        // isDefault=1 表示兜底分支：所有条件分支都不命中时走它
        if (params.containsKey("isDefault")) {
            l.setIsDefault(intVal(params.get("isDefault"), 0));
        }
        // 同一源节点的多条分支按 sortOrder 决定判断先后
        if (params.containsKey("sortOrder")) {
            l.setSortOrder(intVal(params.get("sortOrder"), 1));
        }
        // 兜底：未指定默认分支标记时按「条件分支」处理(0)，未指定顺序时排第 1
        if (l.getIsDefault() == null) l.setIsDefault(0);
        if (l.getSortOrder() == null) l.setSortOrder(1);
        // 默认分支不允许带条件，二者语义互斥
        if (Integer.valueOf(1).equals(l.getIsDefault())) l.setConditionExpr(null);
        return l;
    }

    /** 节点编码重命名时批量改连线引用：sourceNodeCode / targetNodeCode 两处都要改，缺一处就会出现悬空连线 */
    private void renameLinkCodes(Long defId, String oldCode, String newCode) {
        // 第 1 条 UPDATE：把「以旧编码为起点」的连线改成新编码
        linkMapper.update(null, new LambdaUpdateWrapper<ProcessNodeLink>()
                .eq(ProcessNodeLink::getDefId, defId)
                .eq(ProcessNodeLink::getSourceNodeCode, oldCode)
                .set(ProcessNodeLink::getSourceNodeCode, newCode));
        // 第 2 条 UPDATE：把「以旧编码为终点」的连线改成新编码（条件不同，无法合并成一条）
        linkMapper.update(null, new LambdaUpdateWrapper<ProcessNodeLink>()
                .eq(ProcessNodeLink::getDefId, defId)
                .eq(ProcessNodeLink::getTargetNodeCode, oldCode)
                .set(ProcessNodeLink::getTargetNodeCode, newCode));
    }

    /** 删除节点后把 sort_order 压缩成连续 1..n，否则新节点 append 会产生 sort_order 空洞 */
    private void reorder(Long defId) {
        List<ProcessNode> nodes = nodeMapper.selectList(
                new LambdaQueryWrapper<ProcessNode>()
                        .eq(ProcessNode::getDefId, defId)
                        .orderByAsc(ProcessNode::getSortOrder)
                        .orderByAsc(ProcessNode::getNodeId));
        // 期望序号从 1 开始递增；只有实际值与期望不一致才写库，减少无谓更新
        int i = 1;
        for (ProcessNode n : nodes) {
            if (n.getSortOrder() == null || n.getSortOrder() != i) {
                n.setSortOrder(i);
                nodeMapper.updateById(n);
            }
            i++;
        }
    }

    /** 节点编码唯一性校验；update 场景要 excludeNodeId 排除自己，否则会把合法 update 当成重复 */
    private void checkCodeUnique(Long defId, String code, Long excludeNodeId) {
        // 在同一流程定义下按编码查重；excludeNodeId 用于 update 时排除自己那条记录
        LambdaQueryWrapper<ProcessNode> w = new LambdaQueryWrapper<ProcessNode>()
                .eq(ProcessNode::getDefId, defId)
                .eq(ProcessNode::getNodeCode, code);
        // 排除自己不参与比较，否则改自己名字也会被判定为重复
        if (excludeNodeId != null) w.ne(ProcessNode::getNodeId, excludeNodeId);
        Long cnt = nodeMapper.selectCount(w);
        // 排除自身后仍能查到，说明编码已被同定义下另一个节点占用
        if (cnt != null && cnt > 0) {
            throw new BusinessException("节点编码【" + code + "】在该流程中已存在");
        }
    }

    /** 是否抄送节点：抄送节点不生成审批任务、不阻断流转，所以多人方式/超时配置对它无意义 */
    private boolean isCc(ProcessNode n) {
        return "CC".equals(n.getNodeType());
    }

    /** 统一把节点编码归一化：trim → 大写；运行时靠它做字典匹配，大小写不同会直接找不到节点 */
    private String normalizeCode(Object v) {
        String s = str(v);
        return s == null ? null : s.trim().toUpperCase(Locale.ROOT);
    }

    /** 任意值转去空格字符串；null 原样返回 null，调用方据此区分"没传"和"传了空串" */
    private String str(Object v) {
        return v == null ? null : String.valueOf(v).trim();
    }

    /** 转 Integer：null 用调用方给的默认值，解析失败也用默认值（配置类字段不该因为脏数据报错） */
    private Integer intVal(Object v, Integer def) {
        if (v == null) return def;
        // 已经是数字类型直接取整型值（前端可能传 1 或 1.0）
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (Exception e) {
            return def;
        }
    }

    /** 把库里存的 JSON 数组文本（如 "[1001,1002]"）解析成 Long 列表；空或损坏时返回空列表 */
    private List<Long> parseLongList(String json) {
        // 字段为空说明没配指定人，直接返回空列表
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            return JSON.parseArray(json, Long.class);
        } catch (Exception e) {
            // JSON 损坏（历史脏数据）时按「没有指定人」处理，前端不报错
            return new ArrayList<>();
        }
    }

    /** 把库里存的 JSON 对象文本（如 {"amount":"hide"} 的字段权限）解析成 Map；空或损坏时返回空 Map */
    private Map<String, Object> parseMap(String json) {
        // 没配权限时返回空 Map，前端按「不限制」处理
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            return JSON.parseObject(json, Map.class);
        } catch (Exception e) {
            // 解析失败同样降级为空 Map，不影响节点列表整体返回
            return new LinkedHashMap<>();
        }
    }

    /**
     * 把前端传来的"指定审批人"统一成 Long 列表，兼容三种形态：
     * 集合 [1,2] / 单个值 1 / JSON 数组字符串 "[1,2]"；非法元素直接跳过。
     */
    @SuppressWarnings("unchecked")
    private List<Long> toLongList(Object v) {
        List<Long> out = new ArrayList<>();
        if (v == null) return out;
        // 形态一：前端直接传数组/集合 [1,2]，逐个转 Long
        if (v instanceof Collection<?> c) {
            for (Object o : c) {
                if (o == null) continue;
                // 单个元素非法（如存了姓名）就跳过，不影响整批
                try {
                    out.add(Long.valueOf(String.valueOf(o).trim()));
                } catch (Exception ignored) { }
            }
        // 形态二：传的是 JSON 数组字符串 "[1,2]"，整段解析
        } else if (v instanceof String s && !s.isBlank()) {
            // 不是合法 JSON 数组就当没传，返回空列表
            try {
                out.addAll(JSON.parseArray(s, Long.class));
            } catch (Exception ignored) { }
        }
        return out;
    }

    /** 按用户ID批量取姓名，供前端展示「指定人」节点 */
    private Map<Long, String> loadUserNames(Set<Long> ids) {
        // 没有指定人节点时直接返回空映射，省一次查库
        if (ids.isEmpty()) return Map.of();
        // 按 ids 个数动态生成 "?,?,?" 占位符，实际值走参数数组绑定，避免拼接注入
        String placeholder = ids.stream().map(x -> "?").collect(Collectors.joining(","));
        try {
            // SQL 说明：COALESCE 优先取真实姓名 user_real_name，空了退回登录名 user_name；
            // IN (?,?,...) 里每个 ? 依次对应 ids.toArray() 中的一个用户ID
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT user_id AS userId, COALESCE(user_real_name, user_name) AS name "
                            + "FROM aoa_user WHERE user_id IN (" + placeholder + ")",
                    ids.toArray());
            // 行结果转成 userId → 姓名 的映射
            Map<Long, String> m = new HashMap<>();
            for (Map<String, Object> r : rows) {
                Object id = r.get("userId");
                Object name = r.get("name");
                // 用户ID为空的行跳过；姓名为空存 null，由调用方用「用户+ID」兜底
                if (id != null) m.put(Long.valueOf(String.valueOf(id)), name == null ? null : String.valueOf(name));
            }
            return m;
        } catch (Exception e) {
            // 用户表查询异常不影响节点列表展示，降级为空映射
            log.warn("加载用户姓名失败", e);
            return Map.of();
        }
    }

    /** 节点改动前的快照：目前只记编码，用来判断"这次改动是否改了编码"，改了就要同步连线引用 */
    private record NodeSnapshot(String nodeCode) { }

    /** 取节点当前编码的快照，供 updateNode 与改动后的值比对 */
    private NodeSnapshot snapshot(ProcessNode n) {
        return new NodeSnapshot(n.getNodeCode());
    }
}