-- =====================================================================
-- 提交联动 + 发布自动同步（定时轮询 Gitee API，无 Webhook、无公网依赖）
-- 1) rdm_commit      提交本地缓存（repo+sha 唯一）
-- 2) rdm_commit_ref  提交↔需求/缺陷 关联（解析 commit message 中 #REQ-n / #BUG-n）
-- 3) rdm_release     扩展 repo_id / tag_name，支持从 Tag 生成发布记录
-- 自动动作：commit message 含 fix/修复 + #BUG-n 时，缺陷 NEW/ASSIGNED → FIXED
-- =====================================================================
USE oasys;

CREATE TABLE IF NOT EXISTS rdm_commit (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  repo_id       BIGINT       NOT NULL,
  sha           VARCHAR(40)  NOT NULL,
  author_name   VARCHAR(80)  DEFAULT NULL,
  message       VARCHAR(1000) DEFAULT NULL,
  commit_time   DATETIME     DEFAULT NULL,
  synced_at     DATETIME     DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_repo_sha (repo_id, sha),
  KEY idx_commit_time (commit_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Git 提交本地缓存';

CREATE TABLE IF NOT EXISTS rdm_commit_ref (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  repo_id       BIGINT      NOT NULL,
  sha           VARCHAR(40) NOT NULL,
  ref_type      VARCHAR(10) NOT NULL COMMENT 'REQ需求 BUG缺陷',
  ref_id        BIGINT      NOT NULL,
  auto_action   VARCHAR(40) DEFAULT NULL COMMENT '自动动作，如 BUG_AUTOFIX',
  create_time   DATETIME    DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_ref (sha, ref_type, ref_id),
  KEY idx_ref_query (ref_type, ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='提交与需求/缺陷关联';

-- MySQL 8.0 不支持 ADD COLUMN IF NOT EXISTS，用动态 SQL 幂等加列
SET @has_repo := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema='oasys' AND table_name='rdm_release' AND column_name='repo_id');
SET @sql := IF(@has_repo=0,
  'ALTER TABLE rdm_release ADD COLUMN repo_id BIGINT DEFAULT NULL COMMENT ''来源仓库''', 'SELECT 1');
PREPARE s1 FROM @sql; EXECUTE s1; DEALLOCATE PREPARE s1;

SET @has_tag := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema='oasys' AND table_name='rdm_release' AND column_name='tag_name');
SET @sql := IF(@has_tag=0,
  'ALTER TABLE rdm_release ADD COLUMN tag_name VARCHAR(60) DEFAULT NULL COMMENT ''来源 Tag''', 'SELECT 1');
PREPARE s2 FROM @sql; EXECUTE s2; DEALLOCATE PREPARE s2;
