-- =====================================================================
-- 研发需求管理 P4：闭环看板与需求健康度的数据准备
-- 闭环看板要把"需求 → 任务 → 用例 → 缺陷"串起来，
-- 而现有数据里任务/用例几乎都没挂到需求上，串不起来就只能看到一片 0。
-- 本脚本只补关联，不改业务含义，幂等可重复执行。
-- =====================================================================
USE oasys;

-- ---------------------------------------------------------------- 1) 用例挂到需求
-- 按用例内容对应到它真正在验的需求，不是随便分配
UPDATE rdm_test_case c
JOIN rdm_requirement r ON r.req_code = CASE c.case_id
        WHEN 1  THEN 'REQ-2026-006'   -- 验证码正确时登录成功 → 单点登录对接
        WHEN 2  THEN 'REQ-2026-006'   -- 验证码错误时拒绝登录并刷新
        WHEN 3  THEN 'REQ-2026-001'   -- 创建待办并指派处理人 → 统一待办中心
        WHEN 4  THEN 'REQ-2026-002'   -- 发起审批流转到直属上级 → 流程引擎性能优化
        WHEN 5  THEN 'REQ-2026-003'   -- PDF 在线预览 → 文档在线预览（这条执行结果是 BLOCKED）
        WHEN 6  THEN 'REQ-2026-005'   -- 万行数据导出不超时 → 数据看板自定义
        WHEN 7  THEN 'REQ-2026-004'   -- 站内信实时推送 → 消息推送通道整合
    END
    AND r.project_id = c.project_id
SET c.requirement_id = r.requirement_id
WHERE c.requirement_id IS NULL
  AND c.case_id IN (1, 2, 3, 4, 5, 6, 7);

-- ---------------------------------------------------------------- 2) 给在途需求补任务
-- 只给 DEV 状态的需求补：闭环看板要回答的就是"在途的东西卡在哪"
INSERT INTO rdm_project_task (project_id, requirement_id, task_type, task_name, priority, status, progress,
        owner_id, plan_start, plan_end, actual_end, create_by)
SELECT v.project_id, v.req_id, 'TASK', v.name, v.priority, v.status,
       CASE v.status WHEN 'DONE' THEN 100 WHEN 'IN_PROGRESS' THEN 50 ELSE 0 END,
       (SELECT r.owner_id FROM rdm_requirement r WHERE r.requirement_id = v.req_id),
       (SELECT r.plan_finish FROM rdm_requirement r WHERE r.requirement_id = v.req_id) - INTERVAL 20 DAY,
       (SELECT r.plan_finish FROM rdm_requirement r WHERE r.requirement_id = v.req_id),
       CASE v.status WHEN 'DONE' THEN (SELECT r.plan_finish FROM rdm_requirement r WHERE r.requirement_id = v.req_id) - INTERVAL 5 DAY END,
       15
FROM (
    SELECT 1 AS project_id, 16 AS req_id, '推送通道抽象层开发'   AS name, 'HIGH'   AS priority, 'DONE'        AS status
    UNION ALL SELECT 1, 16, '第三方通道对接联调',   'HIGH',   'IN_PROGRESS'
    UNION ALL SELECT 1, 16, '推送失败重试与补偿',   'MEDIUM', 'NOT_STARTED'
    UNION ALL SELECT 2, 19, '扫码登录服务端接口',   'HIGH',   'IN_PROGRESS'
    UNION ALL SELECT 2, 19, '扫码状态轮询前端改造', 'MEDIUM', 'NOT_STARTED'
    UNION ALL SELECT 3, 22, '检索引擎索引构建',     'HIGH',   'DONE'
    UNION ALL SELECT 3, 22, '检索接口开发与联调',   'HIGH',   'IN_PROGRESS'
    UNION ALL SELECT 3, 23, '问答接口与模型联调',   'HIGH',   'NOT_STARTED'
) v
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t
                  WHERE t.task_name = v.name AND t.requirement_id = v.req_id);
