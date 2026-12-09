-- =============================================================
-- 数据修复：从 extra.comments 反推历史任务的完成时间
-- 2026-10-28
-- =============================================================
-- 背景：
--   aoa_task.task_finish_time 是本次新加的列，此前所有已完成任务该列都是 NULL，
--   导致「按期完成率」算不出这些历史任务。
--
-- 口径（与 TaskServiceImpl.resolveFinishTime 保持一致）：
--   1. 只补 status_key='32'（已完成）且 task_finish_time IS NULL 的任务；
--   2. 取日志里 statusId=32 的【最早】一条时间 —— 首次进入已完成的时刻，
--      与代码里「重复点完成不刷新时间」的语义一致；
--   3. 只认 32，不认旧编码（历史日志里存在 statusId=2 这类早期值，含义不明，
--      宁可不补也不猜）；
--   4. 补出来的时间可能晚于 task_end_time，那它就是真实的「逾期完成」，
--      不做任何修正 —— 数据修复不是美颜。
--
-- 幂等：WHERE task_finish_time IS NULL，重复执行不会覆盖已有值。
-- =============================================================

-- ------------------------------------------------ 1) 反推并落到临时表
DROP TEMPORARY TABLE IF EXISTS tmp_task_finish_fix;
CREATE TEMPORARY TABLE tmp_task_finish_fix (
    task_id     BIGINT PRIMARY KEY,
    finish_time DATETIME NOT NULL
);

INSERT INTO tmp_task_finish_fix (task_id, finish_time)
SELECT g.task_id, MIN(g.log_time) AS finish_time
FROM (
    SELECT x.task_id,
           CASE
               -- 时间被序列化成毫秒时间戳的情况
               WHEN x.raw_time REGEXP '^[0-9]{10,}$'
                   THEN FROM_UNIXTIME(CAST(x.raw_time AS UNSIGNED) / 1000)
               -- 正常是 "2026-09-07 16:36:59.922"，兼容无毫秒
               ELSE COALESCE(STR_TO_DATE(x.raw_time, '%Y-%m-%d %H:%i:%s.%f'),
                             STR_TO_DATE(x.raw_time, '%Y-%m-%d %H:%i:%s'))
           END AS log_time
    FROM (
        -- 日志节点里 createTime / time 两个键都写过，取有的那个
        SELECT t.task_id,
               COALESCE(NULLIF(jt.create_time, ''), jt.time_alt) AS raw_time,
               jt.status_id, jt.status_key
        FROM aoa_task t
        JOIN JSON_TABLE(t.extra, '$.comments[*]' COLUMNS (
                 create_time VARCHAR(40) PATH '$.createTime',
                 time_alt    VARCHAR(40) PATH '$.time',
                 status_id   INT         PATH '$.statusId',
                 status_key  INT         PATH '$.status_key'
             )) jt
        WHERE t.status_key = '32'
          AND t.task_finish_time IS NULL
    ) x
    WHERE x.raw_time IS NOT NULL
      AND (x.status_id = 32 OR x.status_key = 32)
) g
WHERE g.log_time IS NOT NULL
GROUP BY g.task_id;

-- ------------------------------------------------ 2) 预览（dry-run）
SELECT f.task_id, t.task_title, t.task_end_time, f.finish_time AS guessed_finish_time,
       CASE WHEN f.finish_time <= t.task_end_time THEN '按期完成'
            ELSE '逾期完成' END AS timing
FROM tmp_task_finish_fix f JOIN aoa_task t ON t.task_id = f.task_id
ORDER BY f.task_id;

SELECT COUNT(*) AS will_fix FROM tmp_task_finish_fix;

-- ------------------------------------------------ 3) 回填
UPDATE aoa_task t
JOIN tmp_task_finish_fix f ON f.task_id = t.task_id
SET t.task_finish_time = f.finish_time
WHERE t.task_finish_time IS NULL;

-- ------------------------------------------------ 4) 结果
SELECT COUNT(*) AS still_unknown
FROM aoa_task WHERE status_key = '32' AND task_finish_time IS NULL;

DROP TEMPORARY TABLE IF EXISTS tmp_task_finish_fix;
