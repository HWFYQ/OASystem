-- =============================================================
-- 20261019_rdm_git.sql  代码仓库集成（Gitee/GitHub/Gitea 只读接入 + 源码归档到文件管理）
-- 可重复执行（幂等）
-- =============================================================

-- 1) 仓库配置：项目 ↔ 远程仓库映射（只做只读浏览与归档，不回写代码）
CREATE TABLE IF NOT EXISTS rdm_git_repo (
  repo_id        BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id     BIGINT       NOT NULL                COMMENT '关联 rdm_project.project_id',
  platform       VARCHAR(20)  NOT NULL DEFAULT 'GITEE' COMMENT '平台: GITEE/GITHUB/GITEA',
  repo_key       VARCHAR(120) NOT NULL                COMMENT '仓库标识 owner/repo',
  repo_name      VARCHAR(120) NOT NULL                COMMENT '仓库名称(展示用)',
  repo_url       VARCHAR(255)          DEFAULT NULL   COMMENT '仓库访问地址',
  api_base       VARCHAR(255)          DEFAULT NULL   COMMENT 'API 根地址, 如 https://gitee.com/api/v5',
  default_branch VARCHAR(60)  NOT NULL DEFAULT 'master' COMMENT '默认分支',
  access_token   VARCHAR(255)          DEFAULT NULL   COMMENT '访问令牌(只读即可)',
  status         VARCHAR(20)  NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED',
  create_by      BIGINT                DEFAULT NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time    DATETIME              DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (repo_id),
  UNIQUE KEY uk_repo (project_id, repo_key),
  KEY idx_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='研发仓库配置';

-- 2) 源码归档记录：代码打包后存入文件管理(aoa_file_list)的留痕
CREATE TABLE IF NOT EXISTS rdm_code_archive (
  archive_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id   BIGINT       NOT NULL                COMMENT '项目ID',
  repo_id      BIGINT       NOT NULL                COMMENT 'rdm_git_repo.repo_id',
  ref_type     VARCHAR(10)  NOT NULL DEFAULT 'BRANCH' COMMENT 'BRANCH/TAG',
  ref_name     VARCHAR(120) NOT NULL                COMMENT '分支名或标签名',
  commit_sha   VARCHAR(64)           DEFAULT NULL   COMMENT '归档时的提交SHA',
  file_id      BIGINT                DEFAULT NULL   COMMENT 'aoa_file_list.file_id',
  file_name    VARCHAR(200)          DEFAULT NULL   COMMENT '归档文件名',
  file_size    VARCHAR(30)           DEFAULT NULL   COMMENT '文件大小(字节数字符串)',
  create_by    BIGINT                DEFAULT NULL,
  create_time  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (archive_id),
  KEY idx_project (project_id),
  KEY idx_repo (repo_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='源码归档记录';

-- 3) 项目文档支持挂载文件（源码归档包挂到项目文档里）
SET @existsCol = (SELECT COUNT(*) FROM information_schema.columns
                  WHERE table_schema = DATABASE() AND table_name = 'rdm_project_doc' AND column_name = 'file_id');
SET @ddl = IF(@existsCol = 0,
              'ALTER TABLE rdm_project_doc ADD COLUMN file_id BIGINT DEFAULT NULL COMMENT ''关联 aoa_file_list.file_id'' AFTER doc_name',
              'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4) 菜单：研发项目管理 -> 代码仓库
SET @p = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/rdm/code' LIMIT 1);
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '代码仓库', 'FolderOpened', '/rdm/code', 73, 12, 2, 'C', 'true', 'rdm:code'
WHERE @p IS NULL;
SET @p = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/rdm/code' LIMIT 1);

UPDATE aoa_role_ r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids, JSON_ARRAY()), '$', CAST(@p AS UNSIGNED))
WHERE JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), '73')
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@p AS CHAR));

-- 5) 演示仓库配置：把现有三个项目各挂一个演示仓库（令牌留空，在页面里填）
INSERT INTO rdm_git_repo (project_id, platform, repo_key, repo_name, repo_url, api_base, default_branch, status, create_by)
SELECT * FROM (
  SELECT 1 project_id, 'GITEE' platform, 'oasys/oa-core' repo_key, 'OA 核心后端' repo_name,
         'https://gitee.com/oasys/oa-core' repo_url, 'https://gitee.com/api/v5' api_base, 'master' default_branch,
         'ENABLED' status, 67 create_by
  UNION ALL SELECT 2, 'GITEE', 'oasys/oa-web', 'OA 前端', 'https://gitee.com/oasys/oa-web', 'https://gitee.com/api/v5', 'master', 'ENABLED', 67
  UNION ALL SELECT 3, 'GITEE', 'oasys/oa-ai', 'AI 能力中台', 'https://gitee.com/oasys/oa-ai', 'https://gitee.com/api/v5', 'master', 'ENABLED', 67
) x
WHERE NOT EXISTS (SELECT 1 FROM rdm_git_repo r WHERE r.project_id = x.project_id AND r.repo_key = x.repo_key);
