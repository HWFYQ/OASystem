-- ============================================================
-- AI 菜单向普通用户角色授权
-- 背景：之前把 AI 子菜单提升为一级菜单后，只有系统管理员的 menu_ids 包含它们；
--       其他角色的接口权限（aoa_role_permission）已具备，但左侧导航不显示。
-- 操作：给所有非管理员角色追加 58/59/60/62 四个 AI 一级菜单；
--       管理员补上 62（AI审批助手）。
-- ============================================================

-- 1. 制度问答 (58) → 所有非管理员角色
UPDATE aoa_role_
SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 58)
WHERE role_id != 1 AND NOT JSON_CONTAINS(menu_ids, CAST(58 AS JSON));

-- 2. AI 图像识别 (60) → 所有非管理员角色
UPDATE aoa_role_
SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 60)
WHERE role_id != 1 AND NOT JSON_CONTAINS(menu_ids, CAST(60 AS JSON));

-- 3. AI 智能体 (59) → 所有非管理员角色
UPDATE aoa_role_
SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 59)
WHERE role_id != 1 AND NOT JSON_CONTAINS(menu_ids, CAST(59 AS JSON));

-- 4. AI 审批助手 (62) → 所有非管理员角色
UPDATE aoa_role_
SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 62)
WHERE role_id != 1 AND NOT JSON_CONTAINS(menu_ids, CAST(62 AS JSON));

-- 5. 系统管理员补上 AI 审批助手 (62)
UPDATE aoa_role_
SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 62)
WHERE role_id = 1 AND NOT JSON_CONTAINS(menu_ids, CAST(62 AS JSON));

-- 校验
SELECT role_id, role_name,
       JSON_CONTAINS(menu_ids, CAST(58 AS JSON)) has_knowledge,
       JSON_CONTAINS(menu_ids, CAST(60 AS JSON)) has_ocr,
       JSON_CONTAINS(menu_ids, CAST(59 AS JSON)) has_agent,
       JSON_CONTAINS(menu_ids, CAST(62 AS JSON)) has_approval
FROM aoa_role_
ORDER BY role_id;
