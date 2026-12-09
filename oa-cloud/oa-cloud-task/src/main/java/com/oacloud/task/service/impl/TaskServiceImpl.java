package com.oacloud.task.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.task.entity.Dict;
import com.oacloud.task.entity.Task;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.task.entity.TaskRel;
import com.oacloud.task.mapper.DictMapper;
import com.oacloud.task.mapper.TaskMapper;
import com.oacloud.task.mapper.TaskRelMapper;
import com.oacloud.task.service.TaskService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 任务服务实现 - 精简表 aoa_task + aoa_rel
 *
 * <p>任务模块的业务核心：CRUD、我发布/我接收、任务看板、状态流转、处理日志。
 * 接收人存 aoa_rel（TASK_USER），日志与进度存主表 extra JSON，展示字段（名称/颜色/逾期/分组）全部在这里组装。</p>
 */
// @Slf4j：Lombok 生成 log 日志对象
@Slf4j
// @Service：注册为业务 Bean，实现 TaskService 接口供 Controller 注入
@Service
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
// 继承 ServiceImpl<TaskMapper, Task>：获得 MyBatis-Plus 通用 CRUD 能力（save/getById/list/selectPage 等）
public class TaskServiceImpl extends ServiceImpl<TaskMapper, Task> implements TaskService {

    /** 任务主表 Mapper */
    private final TaskMapper taskMapper;

    /** 通用关系表 Mapper（任务-接收人） */
    private final TaskRelMapper taskRelMapper;

    /** 权限守卫：发布任务前校验账号状态与 task:create 权限 */
    private final PermissionGuard permissionGuard;

    /** 字典 Mapper：状态/类型名称与颜色都从字典表读取 */
    private final DictMapper dictMapper;

    /** 附件信息(文件名/大小)在 aoa_file_list，与任务同库，直接读取避免跨服务调用 */
    private final JdbcTemplate jdbcTemplate;

    /**
     * 新建时直接选「已完成」也要落完成时间，
     * 否则这类任务会一直算「完成时间未知」，按期完成率永远缺一块。
     */
    @Override
    public boolean save(Task entity) {
        if (entity.getTaskFinishTime() == null && STATUS_DONE.equals(entity.getStatusId())) {
            entity.setTaskFinishTime(new Date());
        }
        return super.save(entity);
    }

    @Override
    public Task getById(Long id) {
        return super.getById(id);
    }

    /* ============ 分页 ============ */

    /**
     * 分页查询任务列表（仅查主表，展示字段在 toLegacyMap 中补齐）。
     */
    @Override
    public IPage<Map<String, Object>> getTaskPage(Long current, Long size, String title, Long userId, Integer statusId, Integer typeId) {
        // LambdaQueryWrapper：以方法引用方式指定查询列，编译期即可检查字段名，避免手写列名出错
        LambdaQueryWrapper<Task> qw = new LambdaQueryWrapper<>();
        if (title != null && !title.isEmpty()) qw.like(Task::getTaskTitle, title);
        // 状态/类型已统一为字典真实编码：task_status=30-35, task_type=301-305
        if (statusId != null) qw.eq(Task::getStatusKey, statusId);
        if (typeId != null) qw.eq(Task::getTypeKey, typeId);
        if (userId != null) qw.eq(Task::getTaskUserId, userId);
        // 最新发布的排前面
        qw.orderByDesc(Task::getTaskPublishTime);
        // selectPage：分页插件自动追加 LIMIT 与 COUNT 查询
        Page<Task> page = taskMapper.selectPage(new Page<>(current, size), qw);
        // IPage 泛型从 Task 换成 Map（记录经 toLegacyMap 组装后返回）
        Page<Map<String, Object>> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        List<Map<String, Object>> records = new ArrayList<>();
        for (Task t : page.getRecords()) records.add(toLegacyMap(t));
        result.setRecords(records);
        return result;
    }

    @Override
    public Map<String, Object> getDetail(Long id) {
        Task t = getById(id);
        if (t == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("taskId", t.getTaskId());
        m.put("taskTitle", t.getTaskTitle());
        m.put("taskDescribe", t.getTaskDescribe());
        m.put("taskPublishTime", t.getTaskPublishTime());
        m.put("publishTime", t.getTaskPublishTime());
        m.put("taskEndTime", t.getTaskEndTime());
        m.put("endTime", t.getTaskEndTime());
        m.put("taskFinishTime", t.getTaskFinishTime());
        m.put("taskTicheng", t.getTaskTicheng());
        m.put("taskIsCancel", t.getTaskIsCancel());
        m.put("taskUserId", t.getTaskUserId());
        m.put("publisherId", t.getTaskUserId());
        String publisherName = t.getTaskUserId() == null ? null : taskMapper.selectPublisherName(t.getTaskUserId());
        m.put("publisherName", publisherName == null || publisherName.isBlank() ? "未知" : publisherName);
        m.put("typeId", t.getTypeId());
        m.put("statusId", t.getStatusId());
        m.put("tick", t.getTick());
        List<Long> receiverIds = getReceiverIds(id);
        m.put("receiverIds", receiverIds);
        m.put("receiverCount", receiverIds.size());
        // faultId 从 extra 取
        try {
            JSONObject ex = JSON.parseObject(t.getExtra());
            if (ex != null && ex.get("faultId") != null) m.put("faultId", ex.getLong("faultId"));
            else m.put("faultId", null);
        } catch (Exception e) { m.put("faultId", null); }
        m.put("comments", getTaskLoggers(id));
        return m;
    }

    /**
     * 查看权限断言：仅任务发布人或接收人可查看详情。
     */
    @Override
    public void assertCanView(Long taskId, Long requesterId) {
        Task task = getById(taskId);
        if (task == null) throw new BusinessException("任务不存在");
        // 发布人或接收人之一即放行，否则抛权限异常
        if (Objects.equals(task.getTaskUserId(), requesterId) || isReceiver(taskId, requesterId)) return;
        throw new BusinessException("无权查看该任务");
    }

    /**
     * 管理权限断言：仅任务发布人可修改/删除任务。
     */
    @Override
    public void assertCanManage(Long taskId, Long requesterId) {
        Task task = getById(taskId);
        if (task == null) throw new BusinessException("任务不存在");
        if (!Objects.equals(task.getTaskUserId(), requesterId)) throw new BusinessException("仅任务发布人可执行此操作");
    }

    /**
     * 新增任务：权限校验 → 落主表 → 批量写接收人关系，整个方法在同一事务内完成。
     */
    @Override
    // @Transactional(rollbackFor = Exception.class)：声明事务；rollbackFor 指定所有异常都回滚
    //   （默认只回滚 RuntimeException，把受检异常也纳入回滚，保证主表与关系表要么都成功要么都失败）
    @Transactional(rollbackFor = Exception.class)
    public boolean addTask(Task task, List<Long> receiverIds) {
        // 发布任务前先校验账号可用性与功能权限
        if (!permissionGuard.isAccountActive(task.getTaskUserId())) throw new BusinessException("当前账号不可发布任务");
        permissionGuard.require(task.getTaskUserId(), "task:create");
        // 缺省值兜底：发布时间=当前、未取消
        if (task.getTaskPublishTime() == null) task.setTaskPublishTime(new Date());
        if (task.getTaskIsCancel() == null) task.setTaskIsCancel(false);
        // 把 faultId 放到 extra
        try {
            JSONObject ex = JSON.parseObject(task.getExtra());
            if (ex == null) ex = new JSONObject();
            // 无就保持原样
            task.setExtra(ex.toJSONString());
        } catch (Exception e) { task.setExtra("{}"); }
        int rows = taskMapper.insert(task);
        if (rows <= 0) return false;
        // 业务要求：任务发布人选人全公司可见，不再按数据范围校验接收人
        if (receiverIds != null) {
            LocalDateTime now = LocalDateTime.now();
            Integer defaultStatus = task.getStatusId();
            // 逐个接收人写 aoa_rel 关系记录，初始状态与任务主状态一致
            for (Long uid : receiverIds) {
                TaskRel r = new TaskRel();
                r.setRelType(TaskRel.TYPE_TASK_USER);
                r.setSourceId(task.getTaskId());
                r.setTargetId(uid);
                r.setReadFlag(0);
                r.setStarFlag(0);
                r.setTrashFlag(0);
                r.setStatusKey(defaultStatus);
                r.setCreateTime(now);
                taskRelMapper.insert(r);
            }
        }
        return true;
    }

    /**
     * 更新任务：主表增量更新 + 完成时间维护 + 接收人列表全量同步（差集删除、并集新增）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateTask(Task task, List<Long> receiverIds) {
        if (task == null || task.getTaskId() == null) return false;
        // 编辑入参不含发布人，取库中原发布人做数据范围校验
        Task origin = getById(task.getTaskId());
        Long publisherId = origin != null ? origin.getTaskUserId() : task.getTaskUserId();
        int rows = taskMapper.updateById(task);
        // 编辑弹窗里也能改状态：完成时间按"库里的旧值 + 新状态"单独维护，
        // 不塞进 updateById（它跳过 null，撤销完成时清不掉时间）
        if (rows > 0 && task.getStatusId() != null) {
            Date oldFinish = origin == null ? null : origin.getTaskFinishTime();
            fixFinishTime(task.getTaskId(), resolveFinishTime(oldFinish, task.getStatusId()));
        }
        if (rows <= 0 || receiverIds == null) return rows > 0;

        Set<Long> expected = receiverIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        // 查出现有接收人关系，与期望集合做差集比较
        LambdaQueryWrapper<TaskRel> query = new LambdaQueryWrapper<>();
        query.eq(TaskRel::getRelType, TaskRel.TYPE_TASK_USER).eq(TaskRel::getSourceId, task.getTaskId());
        List<TaskRel> existing = taskRelMapper.selectList(query);
        Set<Long> existingIds = existing.stream().map(TaskRel::getTargetId).collect(Collectors.toSet());
        // 同步策略一：现有接收人不在新列表中的 → 删除关系
        for (TaskRel relation : existing) {
            if (!expected.contains(relation.getTargetId())) taskRelMapper.deleteById(relation.getRelId());
        }
        // 与字典 aoa_dict 真实编码保持一致：task_status=30(未开始)
        Integer defaultStatus = task.getStatusId() != null ? task.getStatusId() : 30;
        LocalDateTime now = LocalDateTime.now();
        // 同步策略二：新列表中还没有关系的接收人 → 新增关系（已存在的跳过）
        for (Long receiverId : expected) {
            if (existingIds.contains(receiverId)) continue;
            TaskRel relation = new TaskRel();
            relation.setRelType(TaskRel.TYPE_TASK_USER);
            relation.setSourceId(task.getTaskId());
            relation.setTargetId(receiverId);
            relation.setReadFlag(0);
            relation.setStarFlag(0);
            relation.setTrashFlag(0);
            relation.setStatusKey(defaultStatus);
            relation.setCreateTime(now);
            taskRelMapper.insert(relation);
        }
        return true;
    }

    /**
     * 删除任务：先级联删除接收人关系，再删任务主表，同一事务保证一致性。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean removeById(Long id) {
        // 级联删除接收人
        LambdaQueryWrapper<TaskRel> qw = new LambdaQueryWrapper<>();
        qw.eq(TaskRel::getRelType, TaskRel.TYPE_TASK_USER).eq(TaskRel::getSourceId, id);
        taskRelMapper.delete(qw);
        return taskMapper.deleteById(id) > 0;
    }

    /* ============ 我发布 / 我接收 ============ */

    /**
     * 我发布的任务：按发布人过滤并按发布时间倒序。
     */
    @Override
    public List<Map<String, Object>> getMyPublishedTasks(Long userId) {
        LambdaQueryWrapper<Task> qw = new LambdaQueryWrapper<>();
        qw.eq(Task::getTaskUserId, userId).orderByDesc(Task::getTaskPublishTime);
        List<Task> list = list(qw);
        List<Map<String, Object>> res = new ArrayList<>();
        for (Task t : list) res.add(toLegacyMap(t));
        return res;
    }

    /**
     * 我接收的任务：先取全量再按 tab 分组过滤（progress/done/overdue）。
     */
    @Override
    public List<Map<String, Object>> getMyReceivedTasks(Long userId, String tab) {
        List<Map<String, Object>> all = getMyReceivedAll(userId);
        // tab 为空返回全部，否则按分组字段过滤
        if (tab == null || tab.isBlank()) return all;
        String target = tab.trim();
        List<Map<String, Object>> res = new ArrayList<>();
        for (Map<String, Object> m : all) {
            if (target.equals(String.valueOf(m.get("group")))) res.add(m);
        }
        return res;
    }

    /**
     * 我接收任务的各页签数量统计：{progress, done, overdue, total}。
     */
    @Override
    public Map<String, Object> getMyReceivedTabCounts(Long userId) {
        List<Map<String, Object>> all = getMyReceivedAll(userId);
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("progress", 0);
        counts.put("done", 0);
        counts.put("overdue", 0);
        for (Map<String, Object> m : all) {
            String group = String.valueOf(m.get("group"));
            if (counts.containsKey(group)) counts.put(group, ((Number) counts.get(group)).intValue() + 1);
        }
        counts.put("total", all.size());
        return counts;
    }

    /**
     * 查询任务字典项（model = task_status / task_type），按排序值升序返回。
     */
    @Override
    public List<Map<String, Object>> getDict(String model) {
        if (model == null || model.isBlank() || dictMapper == null) return new ArrayList<>();
        try {
            LambdaQueryWrapper<Dict> qw = new LambdaQueryWrapper<>();
            qw.eq(Dict::getDictModel, model).orderByAsc(Dict::getSortValue).orderByAsc(Dict::getDictId);
            List<Map<String, Object>> res = new ArrayList<>();
            for (Dict d : dictMapper.selectList(qw)) {
                Map<String, Object> m = new LinkedHashMap<>();
                Object id;
                // dictKey 能转数字就转成 Long（前端按数值比较），转不了保持原字符串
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
            return new ArrayList<>();
        }
    }

    /* ============ 任务看板 ============ */

    /**
     * 任务看板左侧树：先统计可见任务再组装两棵子树
     * （"我的任务"：全部/我发布的/我接收的/已逾期；"按类型"：字典各类型及计数）。
     */
    @Override
    public List<Map<String, Object>> getBoardTree(Long userId) {
        List<Task> tasks = listMyVisibleTasks(userId);
        Set<Long> receivedIds = receiverTaskIds(userId);
        // 一次性遍历完成各维度计数，避免重复查询
        int publishedCount = 0;
        int receivedCount = 0;
        int overdueCount = 0;
        Map<Integer, Integer> typeCounts = new HashMap<>();
        for (Task t : tasks) {
            if (Objects.equals(t.getTaskUserId(), userId)) publishedCount++;
            if (receivedIds.contains(t.getTaskId())) receivedCount++;
            if (isOverdue(t)) overdueCount++;
            // merge：类型计数累加
            if (t.getTypeKey() != null) typeCounts.merge(t.getTypeKey(), 1, Integer::sum);
        }

        List<Map<String, Object>> tree = new ArrayList<>();
        Map<String, Object> mine = new LinkedHashMap<>();
        mine.put("key", "my");
        mine.put("label", "我的任务");
        mine.put("icon", "User");
        mine.put("count", tasks.size());
        List<Map<String, Object>> mineChildren = new ArrayList<>();
        mineChildren.add(boardTreeNode("all", "全部任务", "Files", tasks.size(), false));
        mineChildren.add(boardTreeNode("published", "我发布的", "Promotion", publishedCount, false));
        mineChildren.add(boardTreeNode("received", "我接收的", "Download", receivedCount, false));
        mineChildren.add(boardTreeNode("overdue", "已逾期", "WarningFilled", overdueCount, true));
        mine.put("children", mineChildren);
        tree.add(mine);

        Map<String, Object> byType = new LinkedHashMap<>();
        byType.put("key", "type");
        byType.put("label", "按类型");
        byType.put("icon", "Collection");
        byType.put("count", tasks.size());
        List<Map<String, Object>> typeChildren = new ArrayList<>();
        for (Map<String, Object> d : getDict("task_type")) {
            Integer id = d.get("id") instanceof Number n ? n.intValue() : toInt(d.get("id"));
            if (id == null) continue;
            Map<String, Object> child = boardTreeNode("type:" + id, String.valueOf(d.get("name")),
                    "Document", typeCounts.getOrDefault(id, 0), false);
            child.put("color", d.get("color"));
            child.put("typeId", id);
            typeChildren.add(child);
        }
        byType.put("children", typeChildren);
        tree.add(byType);
        return tree;
    }

    /**
     * 任务看板数据：按状态字典分列的卡片 + 顶部统计（total/done/doing/overdue）。
     */
    @Override
    public Map<String, Object> getBoard(Long userId, String view, Integer typeId) {
        // 视图缺省为 all
        String v = view == null || view.isBlank() ? "all" : view.trim();
        List<Task> tasks = listMyVisibleTasks(userId);
        Set<Long> receivedIds = receiverTaskIds(userId);

        // 按视图与类型过滤任务（switch 表达式按视图判定是否保留）
        List<Task> filtered = new ArrayList<>();
        for (Task t : tasks) {
            boolean keep = switch (v) {
                case "published" -> Objects.equals(t.getTaskUserId(), userId);
                case "received" -> receivedIds.contains(t.getTaskId());
                case "overdue" -> isOverdue(t);
                default -> true;
            };
            if (keep && typeId != null && !typeId.equals(t.getTypeKey())) keep = false;
            if (keep) filtered.add(t);
        }

        // 批量取接收人与姓名，避免逐卡片查询
        List<Long> taskIds = filtered.stream().map(Task::getTaskId).toList();
        Map<Long, List<Long>> receivers = receiverMap(taskIds);
        // 「我接收的」视图与子菜单接收任务页保持同一口径：状态以接收人个人状态优先
        Map<Long, Integer> myStatusMap = "received".equals(v) ? myRelStatusMap(userId) : Map.of();
        Set<Long> userIds = new LinkedHashSet<>();
        for (Task t : filtered) {
            if (t.getTaskUserId() != null) userIds.add(t.getTaskUserId());
            for (Long rid : receivers.getOrDefault(t.getTaskId(), List.of())) userIds.add(rid);
        }
        Map<Long, String> names = userNames(userIds);

        // 列 = 状态字典顺序（未开始/进行中/已完成/已暂停/已取消/已逾期）
        Map<Integer, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        List<Map<String, Object>> columns = new ArrayList<>();
        for (Map<String, Object> d : getDict("task_status")) {
            Integer id = d.get("id") instanceof Number n ? n.intValue() : toInt(d.get("id"));
            if (id == null) continue;
            grouped.put(id, new ArrayList<>());
            Map<String, Object> col = new LinkedHashMap<>();
            col.put("id", id);
            col.put("name", d.get("name"));
            col.put("color", d.get("color"));
            columns.add(col);
        }

        int done = 0;
        int doing = 0;
        int overdue = 0;
        for (Task t : filtered) {
            // received 视图：接收人个人状态覆盖任务主状态（与接收任务页展示一致）
            Integer relStatus = myStatusMap.get(t.getTaskId());
            Integer statusId = relStatus != null ? relStatus
                    : (t.getStatusId() == null ? 30 : t.getStatusId());
            grouped.computeIfAbsent(statusId, k -> new ArrayList<>())
                    .add(toBoardCard(t, statusId, receivers.getOrDefault(t.getTaskId(), List.of()), names));
            if (statusId == 32) done++;
            if (statusId == 31) doing++;
            if (isOverdue(t)) overdue++;
        }
        // 字典之外的未知状态补一列，避免卡片丢失
        for (Map.Entry<Integer, List<Map<String, Object>>> entry : grouped.entrySet()) {
            boolean exists = columns.stream().anyMatch(c -> Objects.equals(c.get("id"), entry.getKey()));
            if (!exists) {
                Map<String, Object> col = new LinkedHashMap<>();
                col.put("id", entry.getKey());
                col.put("name", "状态" + entry.getKey());
                col.put("color", "#909399");
                columns.add(col);
            }
        }
        for (Map<String, Object> col : columns) {
            List<Map<String, Object>> cards = grouped.getOrDefault((Integer) col.get("id"), List.of());
            col.put("count", cards.size());
            col.put("cards", cards);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("columns", columns);
        result.put("total", filtered.size());
        result.put("done", done);
        result.put("doing", doing);
        result.put("overdue", overdue);
        result.put("view", v);
        result.put("typeId", typeId);
        return result;
    }

    /** 构造看板树节点：key/label/icon/计数/是否告警色 */
    private Map<String, Object> boardTreeNode(String key, String label, String icon, int count, boolean danger) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("key", key);
        node.put("label", label);
        node.put("icon", icon);
        node.put("count", count);
        node.put("danger", danger);
        return node;
    }

    /** 单个看板卡片：标题/类型/发布人/接收人/截止/逾期/进度/优先级，全部由后端组装 */
    private Map<String, Object> toBoardCard(Task t, Integer statusId, List<Long> receiverIds, Map<Long, String> names) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("taskId", t.getTaskId());
        card.put("taskTitle", t.getTaskTitle());
        card.put("taskDescribe", t.getTaskDescribe());
        String typeKey = t.getTypeKey() == null ? null : String.valueOf(t.getTypeKey());
        card.put("typeId", t.getTypeKey());
        card.put("typeName", dictValue("task_type", typeKey, "未分类"));
        card.put("typeColor", dictColor("task_type", typeKey));
        card.put("statusId", statusId);
        card.put("publisherId", t.getTaskUserId());
        card.put("publisherName", names.getOrDefault(t.getTaskUserId(), "未知"));
        List<String> receiverNames = new ArrayList<>();
        for (Long rid : receiverIds) receiverNames.add(names.getOrDefault(rid, "用户" + rid));
        card.put("receiverIds", receiverIds);
        card.put("receiverNames", receiverNames);
        card.put("receiverText", receiverNames.isEmpty() ? "未分派" : String.join("、", receiverNames));
        card.put("endTime", formatBoardDate(t.getTaskEndTime()));
        card.put("publishTime", formatBoardDate(t.getTaskPublishTime()));
        card.put("overdue", isOverdue(t));
        card.put("progress", completePercent(t));
        card.put("priority", extraText(t, "priority"));
        card.put("score", t.getTaskTicheng());
        return card;
    }

    /** 当前用户可见任务：我发布的 + 我作为接收人的 */
    private List<Task> listMyVisibleTasks(Long userId) {
        if (userId == null) return new ArrayList<>();
        LambdaQueryWrapper<Task> qw = new LambdaQueryWrapper<>();
        // and(w -> ...)：括号包住 OR 条件（发布人=我 OR 任务ID在接收关系子查询里），
        // inSql 用子查询替代两次查询后再合并
        qw.and(w -> w.eq(Task::getTaskUserId, userId)
                .or().inSql(Task::getTaskId,
                        "SELECT source_id FROM aoa_rel WHERE rel_type = 'TASK_USER' AND target_id = " + userId));
        qw.orderByDesc(Task::getTaskPublishTime);
        return list(qw);
    }

    /** 我作为接收人的任务ID集合 */
    private Set<Long> receiverTaskIds(Long userId) {
        Set<Long> ids = new LinkedHashSet<>();
        if (userId == null) return ids;
        LambdaQueryWrapper<TaskRel> qw = new LambdaQueryWrapper<>();
        qw.eq(TaskRel::getRelType, TaskRel.TYPE_TASK_USER).eq(TaskRel::getTargetId, userId);
        for (TaskRel r : taskRelMapper.selectList(qw)) {
            if (r.getSourceId() != null) ids.add(r.getSourceId());
        }
        return ids;
    }

    /** 任务ID -> 我作为接收人的个人状态（接收任务页「状态以个人状态优先」的同款口径） */
    private Map<Long, Integer> myRelStatusMap(Long userId) {
        Map<Long, Integer> map = new HashMap<>();
        if (userId == null) return map;
        LambdaQueryWrapper<TaskRel> qw = new LambdaQueryWrapper<>();
        qw.eq(TaskRel::getRelType, TaskRel.TYPE_TASK_USER).eq(TaskRel::getTargetId, userId);
        for (TaskRel r : taskRelMapper.selectList(qw)) {
            if (r.getSourceId() != null && r.getStatusKey() != null) map.put(r.getSourceId(), r.getStatusKey());
        }
        return map;
    }

    /** 任务ID -> 接收人ID列表 */
    private Map<Long, List<Long>> receiverMap(List<Long> taskIds) {
        Map<Long, List<Long>> map = new HashMap<>();
        if (taskIds == null || taskIds.isEmpty()) return map;
        LambdaQueryWrapper<TaskRel> qw = new LambdaQueryWrapper<>();
        qw.eq(TaskRel::getRelType, TaskRel.TYPE_TASK_USER).in(TaskRel::getSourceId, taskIds);
        for (TaskRel r : taskRelMapper.selectList(qw)) {
            if (r.getSourceId() == null || r.getTargetId() == null) continue;
            map.computeIfAbsent(r.getSourceId(), k -> new ArrayList<>()).add(r.getTargetId());
        }
        return map;
    }

    /** 批量取用户姓名（真实姓名优先，其次账号名） */
    private Map<Long, String> userNames(java.util.Collection<Long> userIds) {
        Map<Long, String> names = new HashMap<>();
        if (userIds == null || userIds.isEmpty()) return names;
        String placeholders = userIds.stream().map(id -> "?").collect(Collectors.joining(","));
        try {
            jdbcTemplate.query(
                    "SELECT user_id, COALESCE(NULLIF(TRIM(user_realname), ''), user_name) AS name "
                            + "FROM aoa_user WHERE user_id IN (" + placeholders + ")",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                            names.put(rs.getLong("user_id"), rs.getString("name")),
                    userIds.toArray());
        } catch (Exception e) {
            log.warn("看板批量取用户姓名失败", e);
        }
        return names;
    }

    /** extra JSON 中的文本字段（如 priority） */
    private String extraText(Task t, String key) {
        try {
            JSONObject ex = JSON.parseObject(t.getExtra());
            return ex == null ? null : ex.getString(key);
        } catch (Exception e) {
            return null;
        }
    }

    private String formatBoardDate(Date date) {
        if (date == null) return null;
        return new java.text.SimpleDateFormat("yyyy-MM-dd").format(date);
    }

    private List<Map<String, Object>> getMyReceivedAll(Long userId) {
        // 先查我是接收人的 rel
        LambdaQueryWrapper<TaskRel> rqw = new LambdaQueryWrapper<>();
        rqw.eq(TaskRel::getRelType, TaskRel.TYPE_TASK_USER).eq(TaskRel::getTargetId, userId);
        List<TaskRel> rels = taskRelMapper.selectList(rqw);
        if (rels.isEmpty()) return new ArrayList<>();
        List<Long> ids = rels.stream().map(TaskRel::getSourceId).distinct().collect(Collectors.toList());
        Map<Long, TaskRel> relMap = new HashMap<>();
        for (TaskRel r : rels) relMap.put(r.getSourceId(), r);
        List<Task> tasks = taskMapper.selectBatchIds(ids);
        List<Map<String, Object>> res = new ArrayList<>();
        for (Task t : tasks) {
            Map<String, Object> m = toLegacyMap(t);
            TaskRel r = relMap.get(t.getTaskId());
            if (r != null) {
                // 我的独立状态：优先级高于任务主状态
                m.put("userStatusId", r.getStatusKey());
                m.put("taskUserRelStatusId", r.getStatusKey());
                if (r.getStatusKey() != null) applyStatus(m, r.getStatusKey());
            }
            res.add(m);
        }
        res.sort((a, b) -> {
            Date a1 = a.get("taskPublishTime") instanceof Date ? (Date)a.get("taskPublishTime") : null;
            Date b1 = b.get("taskPublishTime") instanceof Date ? (Date)b.get("taskPublishTime") : null;
            if (a1 == null && b1 == null) return 0;
            if (a1 == null) return 1;
            if (b1 == null) return -1;
            return b1.compareTo(a1);
        });
        return res;
    }

    /* ============ 状态 ============ */

    /** aoa_dict task_status：32=已完成 */
    private static final Integer STATUS_DONE = 32;

    /**
     * 状态变更后的完成时间。
     *
     * <p>进入已完成写当前时间；<b>已经是已完成就保留原时间</b>——重复点一次"完成"不该把时间
     * 刷成现在，否则逾期一周才做完的任务会被洗成"按期完成"。离开已完成后一律置空，
     * 撤销完成的任务不该再带着完成时间。</p>
     */
    private static Date resolveFinishTime(Date current, Integer newStatus) {
        if (STATUS_DONE.equals(newStatus)) return current == null ? new Date() : current;
        return null;
    }

    /** 显式写完成时间：updateById 默认跳过 null 字段，撤销完成时清不掉 */
    private void fixFinishTime(Long taskId, Date finish) {
        jdbcTemplate.update("UPDATE aoa_task SET task_finish_time = ? WHERE task_id = ?", finish, taskId);
    }

    /**
     * 修改任务主状态：权限校验后用 UpdateWrapper 显式 set（含完成时间维护）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateTaskStatus(Long id, Integer statusId, Long userId) {
        Task t = getById(id);
        if (t == null) return false;
        // 权限：发布人或接收人之一才能改状态
        if (!Objects.equals(t.getTaskUserId(), userId) && !isReceiver(id, userId)) {
            throw new BusinessException("仅任务发布人或接收人可更新状态");
        }
        // 用 wrapper 显式 set：updateById 会跳过 null 字段，撤销完成时完成时间清不掉
        LambdaUpdateWrapper<Task> uw = new LambdaUpdateWrapper<Task>()
                .eq(Task::getTaskId, id)
                .set(Task::getStatusKey, statusId)
                .set(Task::getTaskFinishTime, resolveFinishTime(t.getTaskFinishTime(), statusId));
        return taskMapper.update(null, uw) > 0;
    }

    /**
     * 更新接收人个人状态（aoa_rel.status_key），保证"我接收的任务"页签与主状态口径一致。
     */
    @Override
    public boolean updateUserTaskStatus(Long taskId, Long userId, Integer statusId) {
        LambdaQueryWrapper<TaskRel> qw = new LambdaQueryWrapper<>();
        qw.eq(TaskRel::getRelType, TaskRel.TYPE_TASK_USER)
          .eq(TaskRel::getSourceId, taskId)
          .eq(TaskRel::getTargetId, userId);
        TaskRel r = taskRelMapper.selectOne(qw);
        if (r == null) return false;
        r.setStatusKey(statusId);
        return taskRelMapper.updateById(r) > 0;
    }

    /* ============ 评论 / 日志 (extra JSON 数组) ============ */

    /**
     * 添加处理日志：日志节点追加进 extra.comments，同时把状态/进度/附件同步到任务节点。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addComment(Long taskId, Long userId, String loggerTitle, String taskDescribe,
                              Integer statusId, List<Long> attachIds, Integer progress) {
        Task t = getById(taskId);
        if (t == null) return false;
        assertCanView(taskId, userId);

        // 1. 组装日志节点（loggerId 用毫秒时间戳保证唯一，兼容新旧两套字段名）
        JSONObject cmt = new JSONObject();
        cmt.put("loggerId", System.currentTimeMillis());
        cmt.put("loggerTitle", loggerTitle);
        cmt.put("taskDescribe", taskDescribe);
        cmt.put("loggerContent", taskDescribe);
        cmt.put("statusId", statusId);
        cmt.put("status_key", statusId);
        cmt.put("loggerUserId", userId);
        cmt.put("userId", userId);
        cmt.put("createTime", new Date());
        cmt.put("time", new Date());
        if (attachIds != null && !attachIds.isEmpty()) {
            cmt.put("attachIds", attachIds);
        }

        // 2. 合并进 extra.comments，保留 extra 里其它 key（faultId / progress 等）
        JSONObject root;
        try {
            Object p = JSON.parse(t.getExtra());
            root = p instanceof JSONObject ? (JSONObject) p : new JSONObject();
        } catch (Exception e) {
            root = new JSONObject();
        }
        Object exists = root.get("comments");
        JSONArray arr = exists instanceof JSONArray ? (JSONArray) exists : new JSONArray();
        arr.add(cmt);
        root.put("comments", arr);

        // 3. 同步任务节点：进度写入 extra.progress（钳制在 0~100 之间）
        if (progress != null) {
            root.put("progress", Math.max(0, Math.min(100, progress)));
        }
        t.setExtra(root.toJSONString());

        // 4. 同步任务节点：状态写入任务主表
        if (statusId != null) {
            t.setStatusId(statusId);
        }

        // 5. 附件汇总到任务主表 attach_ids（去重，保留历史附件）
        if (attachIds != null && !attachIds.isEmpty()) {
            Set<Long> all = new LinkedHashSet<>();
            try {
                Object old = JSON.parse(t.getAttachIds());
                if (old instanceof JSONArray oldArr) {
                    for (Object o : oldArr) {
                        if (o != null) all.add(Long.valueOf(o.toString()));
                    }
                }
            } catch (Exception ignored) { /* 旧值非法则从空集合重新开始 */ }
            all.addAll(attachIds);
            t.setAttachIds(JSON.toJSONString(all));
        }

        boolean ok = taskMapper.updateById(t) > 0;
        // 评论里带状态变更也是一条改状态路径，完成时间同样要跟着走
        if (ok && statusId != null) {
            Date oldFinish = t.getTaskFinishTime();
            fixFinishTime(taskId, resolveFinishTime(oldFinish, statusId));
            // 同步接收人自己的任务状态，保证「我收到的任务」页签与任务主状态一致
            updateUserTaskStatus(taskId, userId, statusId);
        }
        return ok;
    }

    /**
     * 获取任务处理日志列表：解析 extra 中的 comments 数组，
     * 兼容"对象{comments:[...]}"与"裸数组"两种历史格式，展示字段（作者名/状态名/附件）后端补齐。
     */
    @Override
    public List<Map<String, Object>> getTaskLoggers(Long taskId) {
        Task t = getById(taskId);
        List<Map<String, Object>> res = new ArrayList<>();
        if (t == null || t.getExtra() == null || t.getExtra().isEmpty()) return res;
        try {
            Object p = JSON.parse(t.getExtra());
            JSONArray arr = null;
            if (p instanceof JSONObject) {
                Object c = ((JSONObject) p).get("comments");
                if (c instanceof JSONArray) arr = (JSONArray) c;
            } else if (p instanceof JSONArray) {
                arr = (JSONArray) p;
            }
            if (arr != null) {
                for (int i = 0; i < arr.size(); i++) {
                    Object o = arr.get(i);
                    if (o instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> m = new LinkedHashMap<>((Map<String, Object>) o);
                        if (!m.containsKey("loggerId")) m.put("loggerId", (long)(i + 1));
                        // 日志展示字段（作者名、状态名与颜色、内容）由后端补齐
                        Object loggerUserId = m.get("loggerUserId") != null ? m.get("loggerUserId") : m.get("userId");
                        m.put("creatorName", loggerName(loggerUserId));
                        if (m.get("taskDescribe") != null && m.get("loggerContent") == null) {
                            m.put("loggerContent", m.get("taskDescribe"));
                        }
                        Integer commentStatus = toInt(m.get("statusId") != null ? m.get("statusId") : m.get("status_key"));
                        if (commentStatus != null) {
                            m.put("statusId", commentStatus);
                            m.put("statusName", dictValue("task_status", String.valueOf(commentStatus), "未知"));
                            m.put("statusColor", dictColor("task_status", String.valueOf(commentStatus)));
                            m.put("statusType", statusTagType(commentStatus));
                        }
                        // 附件：把 ID 列表补齐成 {fileId, fileName, fileSize}，前端可直接展示与下载
                        List<Long> logAttachIds = toLongIdList(m.get("attachIds"));
                        if (!logAttachIds.isEmpty()) {
                            m.put("attachIds", logAttachIds);
                            m.put("attachments", fileAttachments(logAttachIds));
                        }
                        res.add(m);
                    }
                }
            }
        } catch (Exception ignored) {}
        return res;
    }

    /* ============ 辅助 ============ */

    /** 判断用户是否为任务接收人（aoa_rel 存在 TASK_USER 关系即成立） */
    private boolean isReceiver(Long taskId, Long userId) {
        if (taskId == null || userId == null) return false;
        LambdaQueryWrapper<TaskRel> query = new LambdaQueryWrapper<>();
        query.eq(TaskRel::getRelType, TaskRel.TYPE_TASK_USER)
                .eq(TaskRel::getSourceId, taskId)
                .eq(TaskRel::getTargetId, userId);
        return taskRelMapper.selectCount(query) > 0;
    }

    /**
     * 实体 -> 前端兼容 Map：同时输出新旧两套字段名（如 taskDesc/taskDescribe、id/taskId），
     * 并补齐展示字段（状态/类型名称与颜色、是否逾期、进度、接收人数、页签分组）。
     */
    private Map<String, Object> toLegacyMap(Task t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("taskId", t.getTaskId());
        m.put("id", t.getTaskId());
        m.put("taskTitle", t.getTaskTitle());
        m.put("taskDescribe", t.getTaskDescribe());
        m.put("taskDesc", t.getTaskDescribe());
        m.put("taskPublishTime", t.getTaskPublishTime());
        m.put("publishTime", t.getTaskPublishTime());
        m.put("taskEndTime", t.getTaskEndTime());
        m.put("endTime", t.getTaskEndTime());
        m.put("taskFinishTime", t.getTaskFinishTime());
        m.put("taskTicheng", t.getTaskTicheng());
        m.put("taskIsCancel", t.getTaskIsCancel());
        m.put("taskUserId", t.getTaskUserId());
        m.put("publisherId", t.getTaskUserId());
        String publisherName = t.getTaskUserId() == null ? null : taskMapper.selectPublisherName(t.getTaskUserId());
        m.put("publisherName", publisherName == null || publisherName.isBlank() ? "未知" : publisherName);
        m.put("typeId", t.getTypeId());
        m.put("statusId", t.getStatusId());
        m.put("tick", t.getTick());
        m.put("attachIds", t.getAttachIds());
        // faultId 从 extra 取
        try {
            JSONObject ex = JSON.parseObject(t.getExtra());
            if (ex != null && ex.get("faultId") != null) m.put("faultId", ex.getLong("faultId"));
            else m.put("faultId", null);
        } catch (Exception e) { m.put("faultId", null); }
        // 以下展示字段（状态/类型名称与颜色、是否逾期、进度、接收人数、页签分组）全部由后端组装
        m.put("score", t.getTaskTicheng() == null ? null : t.getTaskTicheng());
        m.put("receiverCount", getReceiverIds(t.getTaskId()).size());
        m.put("typeName", dictValue("task_type", t.getTypeKey() == null ? null : String.valueOf(t.getTypeKey()), "未分类"));
        applyStatus(m, t);
        m.put("isOverdue", isOverdue(t));
        m.put("completePercent", completePercent(t));
        m.put("group", resolveGroup(t));
        return m;
    }

    /** 状态相关展示字段（名称/颜色/标签类型） */
    private void applyStatus(Map<String, Object> m, Task t) {
        Integer statusId = t.getStatusId();
        m.put("statusId", statusId);
        String statusKey = t.getStatusKey() == null ? null : String.valueOf(t.getStatusKey());
        m.put("statusName", dictValue("task_status", statusKey, "未知"));
        m.put("statusColor", dictColor("task_status", statusKey));
        m.put("statusType", statusTagType(statusId));
    }

    /** 接收人的个人状态覆盖展示字段 */
    private void applyStatus(Map<String, Object> m, Integer statusKey) {
        if (statusKey == null) return;
        m.put("statusId", statusKey);
        m.put("statusName", dictValue("task_status", String.valueOf(statusKey), "未知"));
        m.put("statusColor", dictColor("task_status", String.valueOf(statusKey)));
        m.put("statusType", statusTagType(statusKey));
    }

    /** 页签分组：进行中 / 已完成 / 已逾期 */
    /** 页签分组：32=已完成 -> done；35=已逾期或实际逾期 -> overdue；其余 -> 进行中 */
    private String resolveGroup(Task t) {
        Integer statusId = t.getStatusId();
        if (statusId != null && statusId == 32) return "done";
        if (statusId != null && statusId == 35) return "overdue";
        if (isOverdue(t)) return "overdue";
        return "progress";
    }

    /**
     * 逾期判定：已完成(32)/已暂停(34)不判逾期，其余状态且截止时间已过即逾期。
     */
    private boolean isOverdue(Task t) {
        Integer statusId = t.getStatusId();
        if (statusId != null && (statusId == 32 || statusId == 34)) return false;
        return t.getTaskEndTime() != null && t.getTaskEndTime().before(new Date());
    }

    /** 进度：优先取 extra.progress，其次按状态推导，推导不出返回 null */
    private Integer completePercent(Task t) {
        try {
            JSONObject ex = JSON.parseObject(t.getExtra());
            if (ex != null && ex.get("progress") != null) return ex.getIntValue("progress");
        } catch (Exception ignored) { /* 无进度数据则按状态推导 */ }
        Integer statusId = t.getStatusId();
        if (statusId == null) return null;
        if (statusId == 32) return 100;
        if (statusId == 30) return 0;
        return null;
    }

    /** Element 标签类型（展示用），按状态字典编码 30-35 映射 */
    private String statusTagType(Integer statusId) {
        if (statusId == null) return "info";
        return switch (statusId) {
            case 30, 34 -> "info";
            case 31 -> "primary";
            case 32 -> "success";
            case 33 -> "warning";
            case 35 -> "danger";
            default -> "info";
        };
    }

    /** 日志作者名：从 aoa_user 读取，读不到按ID兜底 */
    private String loggerName(Object userId) {
        Long id = userId == null ? null : toLong(userId.toString());
        if (id == null) return "未知";
        try {
            String name = taskMapper.selectPublisherName(id);
            if (name != null && !name.isBlank()) return name;
        } catch (Exception ignored) { /* 用户表不可用时兜底 */ }
        return "用户" + id;
    }

    private Long toLong(String value) {
        try {
            return Long.valueOf(value.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private Integer toInt(Object value) {
        if (value == null) return null;
        try {
            return Integer.valueOf(value.toString().trim());
        } catch (Exception e) {
            return null;
        }
    }

    /** 字典值查询：取不到时返回兜底文案 */
    private String dictValue(String model, String key, String fallback) {
        String value = key == null ? null : dictName(model, key);
        return value == null ? fallback : value;
    }

    /** 字典中文名（dictValue 列） */
    private String dictName(String model, String key) {
        Dict d = dict(model, key);
        return d == null ? null : d.getDictValue();
    }

    /** 字典显示颜色（dictColor 列） */
    private String dictColor(String model, String key) {
        Dict d = dict(model, key);
        return d == null ? null : d.getDictColor();
    }

    /** 按 model + key 查单条字典，异常或查不到返回 null */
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

    /** 把 JSON 里的附件ID（数字数组或单个字符串）统一转成长整型列表 */
    private List<Long> toLongIdList(Object value) {
        List<Long> ids = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object o : list) {
                if (o == null) continue;
                try { ids.add(Long.valueOf(o.toString())); }
                catch (NumberFormatException ignored) { /* 跳过非法ID */ }
            }
        } else if (value != null) {
            try { ids.add(Long.valueOf(value.toString())); }
            catch (NumberFormatException ignored) { /* 跳过非法ID */ }
        }
        return ids;
    }

    /** 批量查询附件名称与大小（aoa_file_list 与任务同库，直接读取避免跨服务调用） */
    private List<Map<String, Object>> fileAttachments(List<Long> ids) {
        if (ids == null || ids.isEmpty() || jdbcTemplate == null) return List.of();
        String placeholders = String.join(",", ids.stream().map(i -> "?").toList());
        try {
            return jdbcTemplate.query(
                    "SELECT file_id, file_name, file_size, file_shuffix FROM aoa_file_list " +
                            "WHERE (is_deleted = 0 OR is_deleted IS NULL) AND file_id IN (" + placeholders + ")",
                    (rs, rowNum) -> {
                        Map<String, Object> f = new LinkedHashMap<>();
                        f.put("fileId", rs.getLong("file_id"));
                        f.put("fileName", rs.getString("file_name"));
                        f.put("fileSize", rs.getString("file_size"));
                        f.put("suffix", rs.getString("file_shuffix"));
                        return f;
                    }, ids.toArray());
        } catch (Exception e) {
            log.warn("查询任务附件信息失败", e);
            return List.of();
        }
    }

    /** 查询任务全部接收人ID列表 */
    private List<Long> getReceiverIds(Long taskId) {
        LambdaQueryWrapper<TaskRel> query = new LambdaQueryWrapper<>();
        query.eq(TaskRel::getRelType, TaskRel.TYPE_TASK_USER).eq(TaskRel::getSourceId, taskId);
        return taskRelMapper.selectList(query).stream()
                .map(TaskRel::getTargetId)
                .filter(Objects::nonNull)
                .toList();
    }

}
