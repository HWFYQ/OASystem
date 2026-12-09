-- =====================================================================
-- 第二件：每日快照 + 燃尽图 / 迭代速率
-- 1) rdm_iteration_snapshot  迭代每日剩余工作量快照（燃尽图数据源）
--    统计口径：迭代内需求 + 这些需求下的任务，完成态为 DONE
-- 2) 后端每日 00:10 自动快照；演示数据按当前进度线性回填历史（INSERT IGNORE 幂等）
-- =====================================================================
USE oasys;

CREATE TABLE IF NOT EXISTS rdm_iteration_snapshot (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  iteration_id    BIGINT NOT NULL,
  snapshot_date   DATE   NOT NULL,
  total_items     INT    NOT NULL DEFAULT 0 COMMENT '迭代范围内条目总数（需求+任务）',
  done_items      INT    NOT NULL DEFAULT 0 COMMENT '已完成条目数',
  remaining_items INT    NOT NULL DEFAULT 0 COMMENT '剩余条目数',
  create_time     DATETIME DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_iter_date (iteration_id, snapshot_date),
  KEY idx_date (snapshot_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='迭代每日剩余工作量快照';

-- 演示数据补齐（仅演示库使用）：把未挂迭代的需求归入进行中的迭代，并按迭代进度置完成态，
-- 否则每个迭代只有 2 条未完成任务，燃尽图是一条直线，看不出形状
UPDATE rdm_requirement SET iteration_id = 6 WHERE iteration_id IS NULL AND status IN ('REVIEWING', 'APPROVED');
UPDATE rdm_requirement SET iteration_id = 7 WHERE iteration_id IS NULL AND status = 'DRAFT';
UPDATE rdm_requirement SET iteration_id = 8 WHERE iteration_id IS NULL;
UPDATE rdm_requirement SET status = 'DONE' WHERE iteration_id = 6 AND status = 'TESTING';
UPDATE rdm_requirement SET status = 'DONE' WHERE iteration_id = 7 AND status = 'TESTING';

-- 演示回填：为进行中的迭代补 起始日~今天 的每日快照（按当前完成量线性铺开，便于立即看到燃尽曲线）
DELETE FROM rdm_iteration_snapshot WHERE iteration_id IN (SELECT iteration_id FROM rdm_iteration WHERE status IN ('ACTIVE','RUNNING','DONE'));
INSERT IGNORE INTO rdm_iteration_snapshot (iteration_id, snapshot_date, total_items, done_items, remaining_items)
WITH RECURSIVE seq(n) AS (SELECT 0 UNION ALL SELECT n + 1 FROM seq WHERE n < 90),
base AS (
  SELECT i.iteration_id, i.start_date,
         (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id)
         + (SELECT COUNT(*) FROM rdm_project_task t
            WHERE t.requirement_id IN (SELECT r.requirement_id FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id)) AS total_items,
         (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id AND r.status = 'DONE')
         + (SELECT COUNT(*) FROM rdm_project_task t
            WHERE t.requirement_id IN (SELECT r.requirement_id FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id)
              AND t.status = 'DONE') AS done_items
  FROM rdm_iteration i
  WHERE i.status IN ('ACTIVE', 'RUNNING', 'DONE')
)
SELECT b.iteration_id,
       b.start_date + INTERVAL seq.n DAY,
       b.total_items,
       LEAST(b.total_items, FLOOR(b.done_items * (seq.n + 1) / GREATEST(DATEDIFF(CURDATE(), b.start_date) + 1, 1))),
       b.total_items - LEAST(b.total_items, FLOOR(b.done_items * (seq.n + 1) / GREATEST(DATEDIFF(CURDATE(), b.start_date) + 1, 1)))
FROM base b
JOIN seq ON seq.n <= DATEDIFF(CURDATE(), b.start_date)
WHERE b.total_items > 0;
