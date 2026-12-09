-- ============================================================================
-- 2026-09-18 公告模块数据修正（前端只展示，业务数据以库为准）
-- 背景：公告类型/状态改用 aoa_dict（notice_type 401~404、notice_status 40~42），
--       但 content_id=1056 这条测试数据仍使用旧字典值（type=1 / status=2），
--       后端字典匹配不到会显示成原始数字。
-- 处理：把该条数据对齐到 aoa_dict 的键，并补齐发布人。
-- ============================================================================

SET NAMES utf8mb4;

UPDATE `aoa_content`
SET `type_key`   = 401,
    `status_key` = 41,
    `extra`      = JSON_OBJECT('noticeUrgent', CAST(0 AS JSON), 'publisherName', '系统管理员')
WHERE `content_type` = 'notice'
  AND `content_id` = 1056;

-- 兜底：所有公告都应有 is_deleted 标记，避免逻辑删除判断出现 NULL
UPDATE `aoa_content`
SET `is_deleted` = 0
WHERE `content_type` = 'notice'
  AND `is_deleted` IS NULL;

-- 校验
SELECT `content_id`, `title`, `type_key`, `status_key`, `is_deleted`
FROM `aoa_content`
WHERE `content_type` = 'notice'
ORDER BY `content_id`;
