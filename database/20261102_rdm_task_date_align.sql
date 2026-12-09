-- 任务计划日期对齐所属生命周期阶段窗口（2026-11-02）
-- 规则：仅调整 plan_start / plan_end 超出阶段 [plan_start, plan_end] 窗口的任务；
--      以该阶段全部任务的原日期跨度 [minStart, maxEnd] 线性映射到阶段窗口，
--      保持任务间相对先后与并行关系，不会把多条任务挤到同一天。
USE oasys;

UPDATE rdm_project_task t
JOIN (
    SELECT t2.stage_id,
           MIN(t2.plan_start) AS min_s,
           MAX(t2.plan_end)   AS max_e,
           s.plan_start       AS win_s,
           s.plan_end         AS win_e
    FROM rdm_project_task t2
    JOIN rdm_stage s ON s.stage_id = t2.stage_id
    WHERE t2.stage_id IS NOT NULL
      AND t2.plan_start IS NOT NULL AND t2.plan_end IS NOT NULL
    GROUP BY t2.stage_id, s.plan_start, s.plan_end
) m ON m.stage_id = t.stage_id
SET t.plan_start = DATE_ADD(m.win_s, INTERVAL
        ROUND(TIMESTAMPDIFF(DAY, m.min_s, t.plan_start)
              * GREATEST(DATEDIFF(m.win_e, m.win_s), 1)
              / GREATEST(DATEDIFF(m.max_e, m.min_s), 1)) DAY),
    t.plan_end   = DATE_ADD(m.win_s, INTERVAL
        ROUND(TIMESTAMPDIFF(DAY, m.min_s, t.plan_end)
              * GREATEST(DATEDIFF(m.win_e, m.win_s), 1)
              / GREATEST(DATEDIFF(m.max_e, m.min_s), 1)) DAY)
WHERE t.plan_start < m.win_s OR t.plan_end > m.win_e;
