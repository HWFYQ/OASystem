-- =====================================================================
-- 代码度量 + 需求交付周期分析
-- 1) rdm_commit 增加改动行数统计；rdm_commit_file 记录每个提交改了哪些文件（模块热点）
-- 2) rdm_requirement_stage_log 需求状态流转流水（交付周期 / 阶段耗时的数据源）
-- 3) 演示回填：现有需求按状态链补阶段流水；现有提交补改动行数
-- =====================================================================
USE oasys;

-- 1.1 rdm_commit 增加统计列（幂等）
SET @c1 := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='oasys' AND table_name='rdm_commit' AND column_name='additions');
SET @s1 := IF(@c1=0, 'ALTER TABLE rdm_commit ADD COLUMN additions INT DEFAULT NULL COMMENT ''新增行数''', 'SELECT 1');
PREPARE p1 FROM @s1; EXECUTE p1; DEALLOCATE PREPARE p1;

SET @c2 := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='oasys' AND table_name='rdm_commit' AND column_name='deletions');
SET @s2 := IF(@c2=0, 'ALTER TABLE rdm_commit ADD COLUMN deletions INT DEFAULT NULL COMMENT ''删除行数''', 'SELECT 1');
PREPARE p2 FROM @s2; EXECUTE p2; DEALLOCATE PREPARE p2;

SET @c3 := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='oasys' AND table_name='rdm_commit' AND column_name='files_changed');
SET @s3 := IF(@c3=0, 'ALTER TABLE rdm_commit ADD COLUMN files_changed INT DEFAULT NULL COMMENT ''改动文件数''', 'SELECT 1');
PREPARE p3 FROM @s3; EXECUTE p3; DEALLOCATE PREPARE p3;

-- 1.2 提交改动文件（模块热点）
CREATE TABLE IF NOT EXISTS rdm_commit_file (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  repo_id      BIGINT      NOT NULL,
  sha          VARCHAR(40) NOT NULL,
  file_path    VARCHAR(500) NOT NULL,
  module_name  VARCHAR(120) DEFAULT NULL COMMENT '按路径首段/二级目录归类的模块',
  additions    INT DEFAULT 0,
  deletions    INT DEFAULT 0,
  change_type  VARCHAR(20)  DEFAULT NULL,
  commit_time  DATETIME     DEFAULT NULL,
  UNIQUE KEY uk_sha_file (sha, file_path(191)),
  KEY idx_repo_time (repo_id, commit_time),
  KEY idx_module (module_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='提交改动文件明细';

-- 2. 需求状态流转流水
CREATE TABLE IF NOT EXISTS rdm_requirement_stage_log (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  requirement_id BIGINT NOT NULL,
  from_status    VARCHAR(20)  DEFAULT NULL,
  to_status      VARCHAR(20)  NOT NULL,
  change_time    DATETIME     NOT NULL,
  operator_id    BIGINT       DEFAULT NULL,
  KEY idx_req (requirement_id, change_time),
  KEY idx_time (change_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='需求状态流转流水（交付周期分析）';

-- 3.1 演示回填：把需求创建时间铺到近 70 天（否则全挤在同一天，周期分析没有跨度）
UPDATE rdm_requirement
   SET create_time = DATE_SUB(NOW(), INTERVAL (25 + (requirement_id * 7 % 45)) DAY)
 WHERE requirement_id > 0;

-- 3.2 演示回填：按状态链补需求阶段流水（真实系统里由需求状态变更自动写入）
--     各阶段给不同耗时（草稿停留短、排期等待长、开发最长），这样卡点识别才有意义
DELETE FROM rdm_requirement_stage_log WHERE operator_id IS NULL;
INSERT INTO rdm_requirement_stage_log (requirement_id, from_status, to_status, change_time)
WITH inc AS (
  SELECT r.requirement_id, r.create_time, s.rk, s.prev_status, s.to_status,
         CASE s.rk
           WHEN 1 THEN 2 + (r.requirement_id % 3)   -- 草稿停留
           WHEN 2 THEN 1 + (r.requirement_id % 2)   -- 评审
           WHEN 3 THEN 5 + (r.requirement_id % 5)   -- 排期等待
           WHEN 4 THEN 9 + (r.requirement_id % 8)   -- 开发
           ELSE          3 + (r.requirement_id % 4) -- 测试验收
         END AS d
  FROM rdm_requirement r
  JOIN (
    SELECT 1 rk, 'DRAFT' prev_status, 'REVIEWING' to_status UNION ALL
    SELECT 2,    'REVIEWING',         'APPROVED'  UNION ALL
    SELECT 3,    'APPROVED',          'DEV'       UNION ALL
    SELECT 4,    'DEV',               'TESTING'   UNION ALL
    SELECT 5,    'TESTING',           'DONE'
  ) s ON s.rk <= CASE r.status
          WHEN 'DRAFT' THEN 0 WHEN 'REVIEWING' THEN 1 WHEN 'APPROVED' THEN 2
          WHEN 'DEV' THEN 3 WHEN 'TESTING' THEN 4 WHEN 'DONE' THEN 5 ELSE 0 END
)
SELECT requirement_id, prev_status, to_status,
       LEAST(DATE_ADD(create_time,
             INTERVAL SUM(d) OVER (PARTITION BY requirement_id ORDER BY rk) DAY), NOW())
FROM inc;

-- 3.3 演示回填：现有提交补改动行数（真实数据由定时任务调 Git 详情接口回填；演示数据先给个量级）
UPDATE rdm_commit
   SET additions = IFNULL(additions, 20 + (CAST(CONV(SUBSTRING(sha, 1, 4), 16, 10) AS SIGNED) % 180)),
       deletions = IFNULL(deletions, 3 + (CAST(CONV(SUBSTRING(sha, 5, 4), 16, 10) AS SIGNED) % 60)),
       files_changed = IFNULL(files_changed, 1 + (CAST(CONV(SUBSTRING(sha, 9, 4), 16, 10) AS SIGNED) % 6))
 WHERE additions IS NULL;

-- 3.4 演示：给演示提交补文件级改动明细（真实提交的明细由定时任务调 Git 详情接口采集）
--     删除方式：DELETE FROM rdm_commit_file WHERE sha LIKE 'demo%';
DELETE FROM rdm_commit_file WHERE sha LIKE 'demo%';
INSERT INTO rdm_commit_file (repo_id, sha, file_path, module_name, additions, deletions, change_type, commit_time)
SELECT c.repo_id, c.sha, f.file_path, f.module_name, f.a, f.d, 'modified', c.commit_time
FROM rdm_commit c
JOIN (
  SELECT 'demo000000000000000000000000000000000001' sha, 'oa-web-frontend/src/views/todo/index.vue' file_path, 'oa-web-frontend/src' module_name, 86 a, 12 d UNION ALL
  SELECT 'demo000000000000000000000000000000000001', 'oa-web-frontend/src/api/todo.js',                 'oa-web-frontend/src', 24, 3  UNION ALL
  SELECT 'demo000000000000000000000000000000000002', 'oa-cloud/oa-cloud-auth/src/service/LoginService.java', 'oa-cloud/oa-cloud-auth', 52, 18 UNION ALL
  SELECT 'demo000000000000000000000000000000000002', 'oa-web-frontend/src/views/login.vue',             'oa-web-frontend/src', 31, 9  UNION ALL
  SELECT 'demo000000000000000000000000000000000003', 'oa-cloud/oa-cloud-flow/src/engine/Cache.java',    'oa-cloud/oa-cloud-flow', 120, 45 UNION ALL
  SELECT 'demo000000000000000000000000000000000003', 'oa-cloud/oa-cloud-flow/src/engine/Chain.java',    'oa-cloud/oa-cloud-flow', 64, 22 UNION ALL
  SELECT 'demo000000000000000000000000000000000003', 'oa-cloud/oa-cloud-flow/src/engine/Node.java',     'oa-cloud/oa-cloud-flow', 38, 11
) f ON f.sha = c.sha
WHERE c.sha LIKE 'demo%';
