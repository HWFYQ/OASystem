package com.oacloud.process.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.process.entity.Process;
import com.oacloud.process.entity.ProcessCc;
import com.oacloud.process.mapper.ProcessCcMapper;
import com.oacloud.process.mapper.ProcessMapper;
import com.oacloud.process.service.ProcessCcService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 流程抄送服务实现。
 *
 * 数据来源：aoa_process_cc（发起流程时由 ProcessServiceImpl 双写）。
 * 兼容旧数据：form_json.ccUsers 里已有的抄送人通过 backfillFromFormJson 补齐。
 *
 * <p>抄送表只存 process_id，流程名称/状态/申请人都要去 aoa_process 取，
 * 所以列表接口是"先在流程表里筛出命中的流程ID → 再对抄送记录分页"，
 * 这样才能保证分页总数与筛选条件一致（先分页再过滤会导致每页条数不对）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessCcServiceImpl implements ProcessCcService {

    /** 抄送记录表操作（分页、按条件查、增改） */
    private final ProcessCcMapper ccMapper;
    /** 流程主表操作：抄送行里只有流程ID，名称和状态要回查主表 */
    private final ProcessMapper processMapper;
    /** 少量联表查询（按名称/状态筛流程ID、批量取用户名）直接用 SQL，少写一层 Mapper */
    private final JdbcTemplate jdbcTemplate;
    /** 校验被抄送人账号是否有效（离职/停用账号不再抄送） */
    private final PermissionGuard permissionGuard;

    /**
     * 抄送我的分页列表。
     *
     * @param userId      被抄送人（当前登录人）
     * @param isRead      是否已读 0/1，传其它值视为不过滤
     * @param statusKey   流程状态过滤
     * @param processName 流程名称关键字（模糊）
     * @param current     第几页，<=0 时按第 1 页
     * @param size        每页条数，<=0 按 10，最大 100（防止前端传巨大值把库拖慢）
     */
    @Override
    public Map<String, Object> listMine(Long userId, Integer isRead, Integer statusKey,
                                        String processName, long current, long size) {
        if (userId == null) throw new BusinessException("用户未登录");
        // 分页参数兜底：页码小于 1 按第 1 页；每页默认 10 条、上限 100 条
        long page = current <= 0 ? 1 : current;
        long limit = size <= 0 ? 10 : Math.min(size, 100);
        // 名称关键字去空格，空串按「不筛选」处理
        String keyword = processName == null || processName.isBlank() ? null : processName.trim();

        // 名称与状态在 aoa_process 上，抄送表只有 process_id。
        // 先筛出命中的 process_id 再对抄送记录分页，保证分页总量正确。
        List<Long> hitProcessIds = null;
        if (keyword != null || statusKey != null) {
            hitProcessIds = queryProcessIds(keyword, statusKey);
            // 没有任何流程命中时直接返回空页，省掉后面两次查询；unread 仍要返回，顶栏红点还要用
            if (hitProcessIds.isEmpty()) {
                // 空页结构与正常返回保持一致，前端不用做两套解析
                Map<String, Object> empty = new LinkedHashMap<>();
                empty.put("list", List.of());
                empty.put("total", 0L);
                empty.put("current", page);
                empty.put("size", limit);
                // 未读数不受筛选条件影响，顶栏红点始终按全局统计
                empty.put("unread", countUnread(userId));
                return empty;
            }
        }

        // 只查自己的抄送记录，按抄送ID倒序（最近抄送的在前）；in(字段, 集合) 等价于 SQL 的 process_id IN (...)
        LambdaQueryWrapper<ProcessCc> qw = new LambdaQueryWrapper<ProcessCc>()
                .eq(ProcessCc::getUserId, userId)
                .orderByDesc(ProcessCc::getCcId);
        // isRead 只认 0/1，其他值视为不按已读状态过滤
        if (isRead != null && (isRead == 0 || isRead == 1)) {
            qw.eq(ProcessCc::getIsRead, isRead);
        }
        // 有关键字/状态筛选时，用预筛出的 process_id 集合做 IN 过滤
        if (hitProcessIds != null) {
            qw.in(ProcessCc::getProcessId, hitProcessIds);
        }

        // selectPage 由分页插件翻译成 LIMIT，返回的 IPage 里同时带当页数据和总条数
        IPage<ProcessCc> p = ccMapper.selectPage(new Page<>(page, limit), qw);
        // 当前页的抄送记录
        List<ProcessCc> records = p.getRecords();

        // 批量查流程，避免 N+1
        // 抽出当页涉及的流程ID：去 null、去重，下面一次 IN 查回
        Set<Long> processIds = records.stream().map(ProcessCc::getProcessId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Process> processMap = new HashMap<>();
        if (!processIds.isEmpty()) {
            // selectBatchIds 生成一条 WHERE process_id IN (...) 的查询，一次取回当页所有流程
            processMapper.selectBatchIds(processIds)
                    .forEach(pr -> processMap.put(pr.getProcessId(), pr));
        }

        // 申请人姓名
        // 从流程里抽发起人ID（去 null、去重），一次批量查姓名
        Set<Long> userIds = processMap.values().stream()
                .map(Process::getUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> userNameMap = loadUserNames(userIds);

        // 逐条拼成前端展示用的「抄送卡片」
        List<Map<String, Object>> list = new ArrayList<>();
        for (ProcessCc cc : records) {
            Process pr = processMap.get(cc.getProcessId());
            // 流程被物理删除时抄送行成了孤儿，跳过不展示
            if (pr == null) continue;

            // 前端要的是"抄送卡片"：抄送本身的信息 + 所属流程的名称/类型/申请人/状态，一次拼好
            Map<String, Object> m = new LinkedHashMap<>();
            // 抄送记录自身字段
            m.put("ccId", cc.getCcId());
            m.put("processId", cc.getProcessId());
            // 流程侧字段：名称/类型/申请人/状态/申请时间，申请人ID查不到姓名时给空串
            m.put("processName", pr.getProcessName());
            m.put("processType", pr.getProcessType());
            m.put("applicant", userNameMap.getOrDefault(pr.getUserId(), ""));
            m.put("applicantId", pr.getUserId());
            m.put("statusKey", pr.getStatusKey());
            m.put("applyTime", pr.getApplyTime());
            // nodeCode 表示从哪个节点起抄送；已读标记 / 已读时间 / 抄送时间
            m.put("nodeCode", cc.getNodeCode());
            m.put("isRead", cc.getIsRead());
            m.put("readTime", cc.getReadTime());
            m.put("ccTime", cc.getCreateTime());
            list.add(m);
        }

        // 统一返回结构：当页数据 + 总条数 + 分页参数 + 本人未读总数
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", p.getTotal());
        result.put("current", page);
        result.put("size", limit);
        result.put("unread", countUnread(userId));
        return result;
    }

    /** 未读抄送条数（顶栏红点用）：只数 is_read = 0 的行 */
    @Override
    public long countUnread(Long userId) {
        if (userId == null) return 0L;
        // 直接 count 本人 is_read=0 的行；count 结果为 null 时按 0 处理
        Long c = ccMapper.selectCount(new LambdaQueryWrapper<ProcessCc>()
                .eq(ProcessCc::getUserId, userId)
                .eq(ProcessCc::getIsRead, 0));
        return c == null ? 0L : c;
    }

    /**
     * 标记单条抄送已读：只能标记自己的；已经是已读的直接返回，不重复写库。
     * 加了 @Transactional，读-改-写之间不会出现半更新状态。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markRead(Long ccId, Long userId) {
        if (ccId == null) throw new BusinessException("抄送ID不能为空");
        ProcessCc cc = ccMapper.selectById(ccId);
        if (cc == null) throw new BusinessException("抄送记录不存在");
        // 越权保护：userId 不为空时必须与记录归属一致，否则别人可以改你的已读状态
        if (userId != null && !userId.equals(cc.getUserId())) {
            throw new BusinessException("只能标记自己的抄送");
        }
        // 已经是已读就不重复写库，避免把 readTime 刷新成当前时间
        if (Integer.valueOf(1).equals(cc.getIsRead())) return;
        // 写回已读标记 + 已读时间
        cc.setIsRead(1);
        cc.setReadTime(new Date());
        ccMapper.updateById(cc);
    }

    /** 一键全部已读：查出本人所有未读逐条更新，返回更新条数（0 表示本来就没有未读） */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int markAllRead(Long userId) {
        if (userId == null) throw new BusinessException("用户未登录");
        // 先查出本人全部未读记录（is_read=0），下面逐条置为已读
        List<ProcessCc> unread = ccMapper.selectList(new LambdaQueryWrapper<ProcessCc>()
                .eq(ProcessCc::getUserId, userId)
                .eq(ProcessCc::getIsRead, 0));
        if (unread.isEmpty()) return 0;
        // 同一次批量操作用同一个时间，前端显示"刚刚全部已读"时时间一致
        Date now = new Date();
        for (ProcessCc cc : unread) {
            cc.setIsRead(1);
            cc.setReadTime(now);
            ccMapper.updateById(cc);
        }
        return unread.size();
    }

    /**
     * 补抄送：流程在途时追加抄送人。
     *
     * @param processId  流程ID
     * @param userIds    待追加的人（会去重、去掉发起人本人、去掉无效账号）
     * @param nodeCode   从哪个节点起抄送，null 表示全程抄送
     * @param operatorId 操作人（Service 层未做权限判断，靠 Controller 的可见性校验保证只有相关人能调）
     * @return 真正新增的条数（已在名单里的不重复插入）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int addCc(Long processId, List<Long> userIds, String nodeCode, Long operatorId) {
        if (processId == null) throw new BusinessException("流程ID不能为空");
        Process pr = processMapper.selectById(processId);
        if (pr == null) throw new BusinessException("流程不存在");
        // 3 已通过 / 4 已驳回 / 5 已完成 / 23 已撤销（旧编码）都算结束，结束后再抄送没有意义
        if (pr.getStatusKey() != null && (pr.getStatusKey() == 3 || pr.getStatusKey() == 4
                || pr.getStatusKey() == 5 || pr.getStatusKey() == 23)) {
            throw new BusinessException("流程已结束，不能再添加抄送人");
        }
        // 去重 + 排除发起人（自己抄送自己没意义）+ 排除停用账号
        List<Long> targets = normalize(userIds, pr.getUserId());
        if (targets.isEmpty()) throw new BusinessException("没有可抄送的人员");

        // 统计真正新增的条数：已存在的重复人不计入，前端据此提示「新增 N 人」
        int added = 0;
        Date now = new Date();
        for (Long uid : targets) {
            // 幂等：同一流程同一人只插一行，重复补抄送不会产生多条记录
            Long exists = ccMapper.selectCount(new LambdaQueryWrapper<ProcessCc>()
                    .eq(ProcessCc::getProcessId, processId)
                    .eq(ProcessCc::getUserId, uid));
            if (exists != null && exists > 0) continue;
            // 新增一行抄送：默认未读，抄送时间统一取本次操作时间；nodeCode 为空表示全程抄送
            ProcessCc cc = new ProcessCc();
            cc.setProcessId(processId);
            cc.setUserId(uid);
            cc.setNodeCode(nodeCode);
            cc.setIsRead(0);
            cc.setCreateTime(now);
            ccMapper.insert(cc);
            added++;
        }
        return added;
    }

    /**
     * 历史数据补齐：老流程的抄送人只存在 form_json.ccUsers 里，这里把它同步进 aoa_process_cc。
     * 幂等（已存在的跳过），可以重复调用。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int backfillFromFormJson(Long processId) {
        Process pr = processMapper.selectById(processId);
        // 流程不存在或表单内容为空，就没有可补的历史抄送人
        if (pr == null || pr.getFormJson() == null || pr.getFormJson().isBlank()) {
            return 0;
        }
        // 从 form_json 的 ccUsers 字段里解析历史抄送人ID
        List<Long> ids = parseCcUserIds(pr.getFormJson());
        // 表单里没配抄送人，直接返回 0
        if (ids.isEmpty()) return 0;

        // 统计真正补进去的条数（已存在的重复人不计入）
        int added = 0;
        // 补写的历史数据用"申请时间"当抄送时间，避免排序时全都挤在补数据那一刻
        Date base = pr.getApplyTime() == null ? new Date() : pr.getApplyTime();
        for (Long uid : ids) {
            // 幂等：同一流程同一人已有抄送记录就跳过，重复补数据不会产生多行
            Long exists = ccMapper.selectCount(new LambdaQueryWrapper<ProcessCc>()
                    .eq(ProcessCc::getProcessId, processId)
                    .eq(ProcessCc::getUserId, uid));
            if (exists != null && exists > 0) continue;
            // 历史数据没有节点信息，node_code 存 null 表示全程抄送
            ProcessCc cc = new ProcessCc();
            cc.setProcessId(processId);
            cc.setUserId(uid);
            cc.setNodeCode(null);
            cc.setIsRead(0);
            cc.setCreateTime(base);
            ccMapper.insert(cc);
            added++;
        }
        return added;
    }

    /* ==================== 工具 ==================== */

    /** 按流程名称关键字与状态筛出 process_id 列表（最多 2000 条，防止抄送记录过多时 IN 列表爆炸） */
    private List<Long> queryProcessIds(String keyword, Integer statusKey) {
        try {
            // 用 WHERE 1=1 打底，后面按需追加 AND 片段，拼接时不用判断首个条件
            StringBuilder sql = new StringBuilder("SELECT process_id FROM aoa_process WHERE 1=1");
            // args 与 SQL 里的 ? 一一对应，按追加顺序排列
            List<Object> args = new ArrayList<>();
            if (keyword != null) {
                sql.append(" AND process_name LIKE ?");
                // 前后加 % 才是模糊匹配；注意不要把用户输入直接拼进 SQL，否则会有注入风险
                args.add("%" + keyword + "%");
            }
            if (statusKey != null) {
                sql.append(" AND status_key = ?");
                // 状态值同样走 ? 占位，按追加顺序与 SQL 里的 ? 对齐
                args.add(statusKey);
            }
            // 固定按流程ID倒序 + 最多 2000 条，防止抄送记录过多时 IN 列表过长
            sql.append(" ORDER BY process_id DESC LIMIT 2000");
            // 第二个参数 Long.class 指定每行的返回类型，直接得到 List<Long>
            return jdbcTemplate.queryForList(sql.toString(), Long.class, args.toArray());
        } catch (Exception e) {
            // 查库异常时退化为"没有命中"，列表返回空而不是整个接口报错
            log.warn("按关键字查询流程失败", e);
            return List.of();
        }
    }

    /** 去重 + 排除发起人自己 + 校验账号有效 */
    private List<Long> normalize(List<Long> raw, Long excludeUserId) {
        // 入参为空直接返回空列表，调用方按「没有可抄送人」处理
        if (raw == null || raw.isEmpty()) return List.of();
        // LinkedHashSet 既去重又保留传入顺序（抄送顺序会显示在详情里）
        Set<Long> set = new LinkedHashSet<>();
        // 逐个过滤：非法ID、发起人本人、已停用账号都丢弃
        for (Object o : raw) {
            Long id = toLong(o);
            if (id == null || id <= 0) continue;
            if (excludeUserId != null && excludeUserId.equals(id)) continue;
            // 账号已离职/停用则不再抄送
            if (!permissionGuard.isAccountActive(id)) continue;
            set.add(id);
        }
        return new ArrayList<>(set);
    }

    /** 从 form_json 里解析 ccUsers，兼容 ID 数组、对象数组（取 id 字段）与逗号分隔字符串三种历史写法 */
    private List<Long> parseCcUserIds(String formJson) {
        List<Long> ids = new ArrayList<>();
        try {
            com.alibaba.fastjson2.JSONObject obj = com.alibaba.fastjson2.JSON.parseObject(formJson);
            if (obj == null) return ids;
            // 抄送人存在表单 JSON 的 ccUsers 字段；没有该字段说明老流程没配过抄送
            Object cc = obj.get("ccUsers");
            if (cc == null) return ids;
            List<?> arr;
            // 三种形态归一：已是数组直接用；是字符串就按中英文逗号/分号拆；单个值包成单元素列表
            if (cc instanceof List<?> l) arr = l;
            else if (cc instanceof String s && !s.isBlank()) arr = List.of(s.split("[,，;；]"));
            else arr = List.of(cc);
            // 兼容旧数据里的两种元素写法：对象 {id:..} 或裸ID
            for (Object item : arr) {
                // 元素可能是 {id:2,name:"张三"} 也可能是裸值 2，统一取 id 再转 Long
                Long id = toLong(item instanceof Map<?, ?> m ? m.get("id") : item);
                if (id != null && id > 0) ids.add(id);
            }
        } catch (Exception e) {
            // JSON 损坏不影响主流程：当作没有历史抄送人
            log.warn("解析 form_json.ccUsers 失败 processJson 长度={}", formJson.length());
        }
        return ids;
    }

    /** 宽松转 Long：数字直接取，字符串尝试解析；失败给 null（统计/补数据时跳过这一条） */
    private Long toLong(Object v) {
        if (v == null) return null;
        // 已经是数字类型直接取 long 值
        if (v instanceof Number n) return n.longValue();
        try {
            String s = String.valueOf(v).trim();
            // 空串视为无效值
            return s.isEmpty() ? null : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null; // 历史数据里存过姓名，无法解析时跳过
        }
    }

    /** 批量查用户显示名：优先真实姓名 user_realname，没有再用登录名 user_name */
    private Map<Long, String> loadUserNames(Set<Long> userIds) {
        Map<Long, String> map = new HashMap<>();
        // 没有用户ID就不查库，直接返回空映射
        if (userIds == null || userIds.isEmpty()) return map;
        try {
            // 按人数动态拼 ?,?,?... 占位符——参数仍然走预编译绑定，不是字符串拼接值
            String placeholders = userIds.stream().map(x -> "?").collect(Collectors.joining(","));
            // query 的第二个参数是 RowCallbackHandler（逐行处理），第三个是占位符对应的值
            jdbcTemplate.query(
                    "SELECT user_id, user_realname, user_name FROM aoa_user WHERE user_id IN ("
                            + placeholders + ")",
                    rs -> {
                        while (rs.next()) {
                            String real = Objects.toString(rs.getString("user_realname"), "").trim();
                            String name = Objects.toString(rs.getString("user_name"), "").trim();
                            // 真实姓名优先，为空时退回登录名
                            map.put(rs.getLong("user_id"), real.isEmpty() ? name : real);
                        }
                        return null;
                    }, userIds.toArray());
        } catch (Exception e) {
            // 用户表异常时返回空映射，页面申请人列显示空字符串，不影响列表本身
            log.warn("批量查询用户名失败", e);
        }
        return map;
    }
}
