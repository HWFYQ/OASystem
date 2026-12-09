-- =====================================================================
-- 提交联动「演示数据」：真实同步已跑通（repo 5 拉回 6 条真实提交），
-- 但现有 commit message 都没写 #REQ-n / #BUG-n，所以关联表是空的，页面看不到东西。
-- 这里插入 3 条演示提交 + 关联关系，用于演示「需求/缺陷详情 → 关联提交」的展示效果。
-- 删除方式：DELETE FROM rdm_commit WHERE sha LIKE 'demo%';
--          DELETE FROM rdm_commit_ref WHERE sha LIKE 'demo%';
-- =====================================================================
USE oasys;

DELETE FROM rdm_commit_ref WHERE sha LIKE 'demo%';
DELETE FROM rdm_commit WHERE sha LIKE 'demo%';

INSERT INTO rdm_commit (repo_id, sha, author_name, message, commit_time) VALUES
 (5, 'demo000000000000000000000000000000000001', '李伟', 'feat: 待办中心支持批量改优先级 #REQ-3',    NOW() - INTERVAL 5 DAY),
 (5, 'demo000000000000000000000000000000000002', '李伟', 'fix: 修复验证码刷新竞态导致登录失败 #BUG-2', NOW() - INTERVAL 3 DAY),
 (5, 'demo000000000000000000000000000000000003', '张伟', 'refactor: 流程引擎审批链缓存优化 #REQ-6',   NOW() - INTERVAL 1 DAY);

INSERT INTO rdm_commit_ref (repo_id, sha, ref_type, ref_id, auto_action) VALUES
 (5, 'demo000000000000000000000000000000000001', 'REQ', 3, NULL),
 (5, 'demo000000000000000000000000000000000002', 'BUG', 2, 'AUTO_FIXED'),
 (5, 'demo000000000000000000000000000000000003', 'REQ', 6, NULL);
