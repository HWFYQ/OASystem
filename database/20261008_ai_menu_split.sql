-- ============================================================
-- AI 菜单拆分：不再把所有 AI 能力都塞进「AI 智能助手」一个入口
--   - AI知识库 提升为独立一级菜单，改名为「制度问答」
--   - AI图像识别、AI智能体 提升为独立一级菜单
--   - 新增「AI 审批助手」入口（指向 /ai/approval）
--   - 调整排序：放在「文件笔记」之后，「薪资管理」之前
-- 幂等：可重复执行
-- ============================================================

-- 1. 把 AI 子菜单提升为独立一级菜单
UPDATE aoa_sys_menu SET parent_id = NULL, menu_grade = 1 WHERE menu_id IN (58, 59, 60);

-- 2. 调整一级菜单排序
--    先把薪资管理、系统管理挪到后面，腾出 11-15 给 AI 能力
UPDATE aoa_sys_menu SET sort_id = sort_id + 100 WHERE menu_id IN (50, 2);

UPDATE aoa_sys_menu SET sort_id = 11 WHERE menu_id = 37;                            -- AI智能助手
UPDATE aoa_sys_menu SET sort_id = 12, menu_name = '制度问答', menu_icon = 'Collection' WHERE menu_id = 58;
UPDATE aoa_sys_menu SET sort_id = 13 WHERE menu_id = 60;                            -- AI图像识别
UPDATE aoa_sys_menu SET sort_id = 14 WHERE menu_id = 59;                            -- AI智能体

-- 3. 新增/更新 AI 审批助手入口（幂等）
DELETE FROM aoa_sys_menu WHERE menu_url = '/ai/approval';
INSERT INTO aoa_sys_menu (menu_name, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code, menu_icon)
VALUES ('AI审批助手', '/ai/approval', NULL, 15, 1, 'C', 'true', 'ai:agent:run', 'Aim');

-- 4. 薪资管理、系统管理复位
UPDATE aoa_sys_menu SET sort_id = 17 WHERE menu_id = 50;
UPDATE aoa_sys_menu SET sort_id = 18 WHERE menu_id = 2;

-- 5. 确保所有 AI 一级菜单都显示
UPDATE aoa_sys_menu SET is_show = 'true' WHERE menu_url IN ('/ai/assistant','/ai/knowledge','/ai/ocr','/ai/agent','/ai/approval');

-- 校验
SELECT menu_id, menu_name, menu_url, parent_id, sort_id, menu_grade, perm_code
FROM aoa_sys_menu
WHERE menu_url IN ('/ai/assistant','/ai/knowledge','/ai/ocr','/ai/agent','/ai/approval')
ORDER BY sort_id;
