-- ============================================================================
-- 2026-09-18 笔记模块数据：分类树 + 状态字典（前端只展示，业务数据以库为准）
-- 背景：
--   1) aoa_dict 里 note_catalog 只有 1 条（应用软件），但笔记 extra.catalogId
--      引用了 1008/1010/1014/1016/1018/3，分类树与分类名都对不上
--   2) 笔记状态（1 正常 / 2 草稿 / 3 已归档）原先写死在前端，现改为读字典
-- 处理：补齐分类树与 note_status 字典，并隐掉测试数据 1057
-- ============================================================================

SET NAMES utf8mb4;

-- 1. 笔记状态字典
INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_status', '1', '正常',   '#67C23A', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_status' AND d.`dict_key` = '1');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_status', '2', '草稿',   '#E6A23C', 2 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_status' AND d.`dict_key` = '2');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_status', '3', '已归档', '#909399', 3 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_status' AND d.`dict_key` = '3');

-- 2. 笔记分类树（dict_color 复用存放 extra JSON：parentId）
INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_catalog', '1', '工作笔记', '{"parentId":0}', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_catalog' AND d.`dict_key` = '1');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_catalog', '2', '职能资料', '{"parentId":0}', 2 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_catalog' AND d.`dict_key` = '2');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_catalog', '3', '学习资料', '{"parentId":0}', 3 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_catalog' AND d.`dict_key` = '3');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_catalog', '1008', '产品文档', '{"parentId":1}', 11 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_catalog' AND d.`dict_key` = '1008');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_catalog', '1010', '研发资料', '{"parentId":1}', 12 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_catalog' AND d.`dict_key` = '1010');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_catalog', '1012', '会议纪要', '{"parentId":1}', 13 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_catalog' AND d.`dict_key` = '1012');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_catalog', '1014', '财务报表', '{"parentId":2}', 21 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_catalog' AND d.`dict_key` = '1014');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_catalog', '1016', '市场推广', '{"parentId":2}', 22 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_catalog' AND d.`dict_key` = '1016');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'note_catalog', '1018', '人事档案', '{"parentId":2}', 23 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'note_catalog' AND d.`dict_key` = '1018');

-- 3. 隐掉造数留下的脏笔记（content_id=1057 标题为 "1"）
UPDATE `aoa_content`
SET `is_deleted` = 1
WHERE `content_type` = 'NOTE'
  AND `content_id` = 1057;

-- 4. 校验
SELECT `dict_key`, `dict_value`, `dict_color` FROM `aoa_dict` WHERE `dict_model` = 'note_catalog' ORDER BY `sort_value`;
SELECT `dict_key`, `dict_value` FROM `aoa_dict` WHERE `dict_model` = 'note_status' ORDER BY `sort_value`;
