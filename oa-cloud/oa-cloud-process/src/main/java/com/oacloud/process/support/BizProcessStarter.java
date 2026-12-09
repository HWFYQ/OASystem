package com.oacloud.process.support;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.process.entity.Process;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 业务单据发起审批的桥接组件。
 *
 * <p>业务模块（如工程项目管理）只需把单据类型（已注册在 aoa_biz_form_meta）和业务字段传进来，
 * 由本组件完成：取流程定义 → 落 aoa_process → 启动首节点 → 回写单据与关联关系。
 * 这样新增一种业务单据不需要改流程服务的任何硬编码分支。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BizProcessStarter {

    /** 直接查库：单据类型登记表、流程定义、用户部门、单据回写都是单表操作，没必要再包一层 Mapper */
    private final JdbcTemplate jdbcTemplate;
    /** 流程引擎：拿到首节点审批人并把流程推起来（创建首条审批任务） */
    private final ProcessFlowEngine flowEngine;

    /**
     * 按业务单据发起一条审批流程。
     *
     * <p>入参：bizType 单据类型（必须在 aoa_biz_form_meta 注册过）、bizId 单据ID、userId 发起人、
     * 可选 projectId 所属项目、title 流程标题、amount 金额、formData 单据业务字段（会被合并进 form_json）。</p>
     *
     * @return 新流程的关键信息：processId / defId / processType / bizId / bizType / statusKey(2=审批中)
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> start(Map<String, Object> params) {
        String bizType = str(params.get("bizType"));
        Long bizId = lng(params.get("bizId"));
        Long userId = lng(params.get("userId"));
        Long projectId = lng(params.get("projectId"));
        // 三个必填项缺一个就没法建立"单据 ↔ 流程"的关系，直接拒绝
        if (bizType == null || bizId == null || userId == null) {
            throw new BusinessException("bizType/bizId/userId 不能为空");
        }

        // ① 查单据类型登记：? 是 bizType；status = 1 表示该类型启用中。
        // queryForMap 要求恰好一行，查不到会抛异常（业务上应保证登记表里有这个类型）
        Map<String, Object> meta = jdbcTemplate.queryForMap(
                "SELECT * FROM aoa_biz_form_meta WHERE biz_type = ? AND status = 1", bizType);
        String processType = str(meta.get("process_type"));
        // ② 取该业务类型当前生效的流程定义（同类型可能有多个版本，只取 status=1 且 def_id 最小的那个）
        Long defId = jdbcTemplate.queryForObject(
                "SELECT def_id FROM aoa_process_definition WHERE process_type = ? AND status = 1 ORDER BY def_id LIMIT 1",
                Long.class, processType);
        if (defId == null) throw new BusinessException("未找到流程定义：" + processType);

        // ③ 组装 form_json：先放单据标识，再把调用方传来的业务字段平铺进去（同名以业务字段为准）
        JSONObject form = new JSONObject();
        form.put("bizType", bizType);
        form.put("bizId", bizId);
        if (projectId != null) form.put("projectId", projectId);
        Object formData = params.get("formData");
        // 只认 Map 结构（前端 JSON 反序列化后的对象也是 Map），整块平铺进 form_json
        if (formData instanceof Map<?, ?> fm) {
            fm.forEach((k, v) -> form.put(String.valueOf(k), v));
        }

        // ④ 发起人部门：流程按部门经理审批时要用，? 是 userId
        Long deptId = jdbcTemplate.queryForObject("SELECT dept_id FROM aoa_user WHERE user_id = ?", Long.class, userId);
        // 标题没传就用登记表里的单据名称（如"办公用品领用申请"）
        String title = params.get("title") == null ? str(meta.get("biz_name")) : str(params.get("title"));
        // 金额没传按 0 处理；用 BigDecimal 中转一下，避免前端传 "1200.00" 这种字符串直接转 double 丢精度
        BigDecimal amount = params.get("amount") == null ? BigDecimal.ZERO
                : new BigDecimal(String.valueOf(params.get("amount")));

        // ⑤ 落流程主表：VALUES 里的 2 是写死的 status_key（2=审批中），
        // ? 依次对应 process_type、process_name、user_id、dept_id、def_id、total_money、form_json
        jdbcTemplate.update("""
                INSERT INTO aoa_process (process_type, process_name, user_id, dept_id, status_key, def_id,
                                         apply_time, total_money, form_json, urge_count)
                VALUES (?,?,?,?,2,?,NOW(),?,?,0)
                """, processType, title, userId, deptId, defId, amount.doubleValue(), form.toJSONString());
        // MYBATIS 的 keyProperty 用不上（这里是裸 JDBC），改用 MySQL 的 LAST_INSERT_ID() 取刚插入的主键
        Long processId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        // ⑥ 把刚插入的流程整理成实体（引擎只认实体），再交给引擎解析首节点审批人并生成第一条待办
        // 下面 setter 回填的字段必须与 ⑤ 里 INSERT 的值一致，否则引擎算审批人时读到的是空值
        Process process = new Process();
        process.setProcessId(processId);
        process.setProcessType(processType);
        process.setProcessName(title);
        process.setUserId(userId);
        process.setDeptId(deptId);
        process.setDefId(defId);
        process.setStatusKey(2);
        process.setFormJson(form.toJSONString());
        process.setApplyTime(new Date());
        process.setTotalMoney(amount.doubleValue());
        flowEngine.startFirstNode(process);

        // ⑦ 回写业务单据：把流程ID挂到单据上，状态改为审批中（? 是 processId、bizId）
        jdbcTemplate.update("UPDATE aoa_biz_form SET process_id = ?, status = 'APPROVING' WHERE biz_id = ?", processId, bizId);
        // 关联表按"单据 + 流程"去重，重复发起不会插出两条 ACTIVE 关系
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_biz_process_link WHERE biz_id = ? AND process_id = ?", Integer.class, bizId, processId);
        if (exists == null || exists == 0) {
            // 没关联才插；status 直接写 'ACTIVE' 表示这条"单据↔流程"关系生效中
            jdbcTemplate.update("INSERT INTO aoa_biz_process_link (biz_type, biz_id, process_id, status) VALUES (?,?,?,'ACTIVE')",
                    bizType, bizId, processId);
        }

        log.info("业务单据发起审批 bizType={} bizId={} processId={} defId={}", bizType, bizId, processId, defId);
        // 返回体用 LinkedHashMap 保证字段顺序稳定，前端可以直接按顺序渲染
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("processId", processId);
        res.put("defId", defId);
        res.put("processType", processType);
        res.put("bizId", bizId);
        res.put("bizType", bizType);
        res.put("statusKey", 2);
        return res;
    }

    /** 任意值转字符串，null 保持 null（调用方用 null 判断"没传"，不能变成空串） */
    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    /** 任意值转 Long：null 或空白返回 null；非数字字符串会抛 NumberFormatException（属于调用方传错参数） */
    private Long lng(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        return Long.valueOf(String.valueOf(o));
    }
}
