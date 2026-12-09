-- =====================================================================
-- 代码仓库演示数据：提交记录 + 改动文件明细
--
-- 目的：让「仓库洞察」（作者贡献 / 模块热点 / 提交活跃度）与
--       提交历史的筛选分页有真实可看的内容。
--
-- 约定：
--   1. sha 统一用 demo2026 前缀。RdmCodeMetricsService.enrichCommitDetails()
--      只补 sha NOT LIKE 'demo%' 的提交，所以这批数据不会被定时任务重算覆盖。
--   2. 前缀用 demo2026 而不是 demo，是为了和早期那批 40 位的 demo 种子
--      （demo000...0001）区分开，删旧数据时不会误伤。
--   3. 幂等：先按前缀删除，再整批重建。
--   4. 时间铺在近 90 天，跨越多个 ISO 周，活跃度柱状图才有多段起伏。
-- =====================================================================

SET NAMES utf8mb4;

-- 清理本脚本此前生成的数据（只认 demo2026 前缀）
DELETE FROM rdm_commit_file WHERE sha LIKE 'demo2026%';
DELETE FROM rdm_commit      WHERE sha LIKE 'demo2026%';

-- ---------------------------------------------------------------------
-- 1) 提交记录：130 条，按 4:3:2:1 分到 4 个仓库
-- ---------------------------------------------------------------------
INSERT IGNORE INTO rdm_commit
  (repo_id, sha, author_name, message, commit_time, synced_at, additions, deletions, files_changed)
WITH RECURSIVE seq AS (
  SELECT 0 AS n
  UNION ALL
  SELECT n + 1 FROM seq WHERE n < 129
)
SELECT
  -- 仓库按 n%4 轮转，和下面的消息周期错开：都用 n%10 的话，
  -- 每个仓库只会拿到固定的那几个余数，消息种类被一起锁死
  -- （之前 repo 5 拿到的全是余数 9，于是 13 条提交同一条消息）
  CASE n % 4 WHEN 0 THEN 1 WHEN 1 THEN 2 WHEN 2 THEN 3 ELSE 5 END AS repo_id,
  CONCAT('demo2026', LPAD(n, 4, '0')) AS sha,
  -- 步长要和名字个数互质，否则取模后只在少数几个人身上打转
  ELT(1 + (n % 9),
      '张宏', '李伟', '陈立', '赵凯', '马晓东', '郭建', '韩冰', '孙斌', '王振华') AS author_name,
  ELT(1 + (FLOOR(n / 4) % 10),
      'feat: 需求基线支持批量导出 #REQ-101',
      'fix: 修复迭代燃尽图跨月计算偏差 #BUG-58',
      'refactor: 抽取项目门禁判定逻辑，合并重复分支',
      'feat: 逾期台账增加部门维度筛选 #REQ-118',
      'perf: 提交同步改为增量拉取，减少无效请求',
      'fix: 处置抽屉在深色主题下文字不可读 #BUG-63',
      'test: 补充发布单生成的单元测试',
      'docs: 补写代码仓库接入说明',
      'feat: 支持从 Tag 自动生成发布单 #REQ-124',
      'chore: 升级依赖版本并处理编译告警') AS message,
  DATE_SUB(NOW(), INTERVAL FLOOR((130 - n) * 0.7) DAY) - INTERVAL (n * 37 % 360) MINUTE AS commit_time,
  NOW() AS synced_at,
  0 AS additions,
  0 AS deletions,
  0 AS files_changed
FROM seq;

-- ---------------------------------------------------------------------
-- 2) 改动文件明细：每条提交 3 个文件，模块名按仓库归属区分
-- ---------------------------------------------------------------------
INSERT IGNORE INTO rdm_commit_file
  (repo_id, sha, file_path, module_name, additions, deletions, change_type, commit_time)
WITH RECURSIVE seq AS (
  SELECT 0 AS n
  UNION ALL
  SELECT n + 1 FROM seq WHERE n < 129
),
k AS (
  SELECT 0 AS i
  UNION ALL
  SELECT i + 1 FROM k WHERE i < 2
),
pick AS (
  SELECT s.n, kk.i,
    CASE s.n % 4
      WHEN 0 THEN ELT(1 + (s.n % 3),
        'oa-cloud-rdm/src/main/java', 'oa-cloud-common/src/main/java', 'oa-cloud-gateway/src/main/java')
      WHEN 1 THEN ELT(1 + (s.n % 3),
        'oa-web-frontend/src/views', 'oa-web-frontend/src/api', 'oa-web-frontend/src/components')
      WHEN 2 THEN ELT(1 + (s.n % 2),
        'ai-service/src/model', 'ai-service/src/api')
      ELSE ELT(1 + (s.n % 2),
        'znt/src/main/java', 'znt/src/main/resources')
    END AS mod_name,
    CASE s.n % 4 WHEN 0 THEN 1 WHEN 1 THEN 2 WHEN 2 THEN 3 ELSE 5 END AS repo_id
  FROM seq s CROSS JOIN k kk
)
SELECT
  p.repo_id,
  CONCAT('demo2026', LPAD(p.n, 4, '0')) AS sha,
  CONCAT(p.mod_name, '/', ELT(1 + ((p.n + p.i) % 4),
    'service', 'controller', 'component', 'support'),
    '/', ELT(1 + ((p.n + p.i) % 6),
    'Task', 'Project', 'Release', 'Sheet', 'Overdue', 'Perf'),
    ELT(1 + ((p.n + p.i) % 3), 'Service', 'Controller', 'Helper'),
    '.java') AS file_path,
  p.mod_name AS module_name,
  8 + ((p.n * 7 + p.i * 13) % 96) AS additions,
  (p.n * 3 + p.i * 5) % 38 AS deletions,
  ELT(1 + ((p.n + p.i) % 4), 'A', 'M', 'M', 'D') AS change_type,
  DATE_SUB(NOW(), INTERVAL FLOOR((130 - p.n) * 0.7) DAY) - INTERVAL (p.n * 37 % 360) MINUTE AS commit_time
FROM pick p;

-- ---------------------------------------------------------------------
-- 3) 回填提交级汇总，保证「+xx −xx」与文件明细之和对得上
--    （不这么做，列表上的行数和点开详情看到的文件明细会打架）
-- ---------------------------------------------------------------------
UPDATE rdm_commit c
JOIN (
  SELECT sha,
         SUM(additions) AS a,
         SUM(deletions) AS d,
         COUNT(*)       AS f
  FROM rdm_commit_file
  WHERE sha LIKE 'demo2026%'
  GROUP BY sha
) t ON t.sha = c.sha
SET c.additions     = t.a,
    c.deletions     = t.d,
    c.files_changed = t.f
WHERE c.sha LIKE 'demo2026%';

-- ---------------------------------------------------------------------
-- 4) 校验
-- ---------------------------------------------------------------------
SELECT '提交数'        AS item, COUNT(*) AS v FROM rdm_commit      WHERE sha LIKE 'demo2026%'
UNION ALL
SELECT '文件明细数',        COUNT(*)      FROM rdm_commit_file WHERE sha LIKE 'demo2026%'
UNION ALL
SELECT '涉及作者数',        COUNT(DISTINCT author_name) FROM rdm_commit WHERE sha LIKE 'demo2026%'
UNION ALL
SELECT '涉及模块数',        COUNT(DISTINCT module_name) FROM rdm_commit_file WHERE sha LIKE 'demo2026%'
UNION ALL
SELECT '时间跨度(天)',      DATEDIFF(MAX(commit_time), MIN(commit_time)) FROM rdm_commit WHERE sha LIKE 'demo2026%';

-- 各项目 30 天内的提交量，对应「仓库洞察」四个总览数字的口径
SELECT p.project_id, p.project_name,
       COUNT(*)                      AS commits_30d,
       COUNT(DISTINCT c.author_name) AS authors_30d,
       IFNULL(SUM(c.additions), 0)   AS additions_30d,
       IFNULL(SUM(c.deletions), 0)   AS deletions_30d
FROM rdm_commit c
JOIN rdm_git_repo r ON r.repo_id = c.repo_id
JOIN rdm_project  p ON p.project_id = r.project_id
WHERE c.commit_time >= DATE_SUB(NOW(), INTERVAL 30 DAY)
GROUP BY p.project_id, p.project_name
ORDER BY p.project_id;
