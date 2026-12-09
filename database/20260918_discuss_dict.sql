-- ============================================================================
-- 2026-09-18 讨论区数据：分类字典 + 清理测试数据
-- 背景：讨论类型前端写死为 [{1 技术交流},{2 产品建议},{3 综合讨论},{4 活动公告}]，
--       现改为后端读 aoa_dict（discuss_type）返回；同时隐掉造数留下的脏帖。
-- ============================================================================

SET NAMES utf8mb4;

-- 1. 讨论分类字典
INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`)
SELECT 'discuss_type', '1', '技术交流', '#409EFF' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'discuss_type' AND d.`dict_key` = '1');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`)
SELECT 'discuss_type', '2', '产品建议', '#67C23A' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'discuss_type' AND d.`dict_key` = '2');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`)
SELECT 'discuss_type', '3', '综合讨论', '#E6A23C' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'discuss_type' AND d.`dict_key` = '3');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`)
SELECT 'discuss_type', '4', '活动公告', '#F56C6C' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'discuss_type' AND d.`dict_key` = '4');

-- 2. 隐掉造数留下的脏帖（content_id 1058/1059/1062 标题为 "11" / "1" / "22"）
UPDATE `aoa_content`
SET `is_deleted` = 1
WHERE `content_type` = 'DISCUSS'
  AND `content_id` IN (1058, 1059, 1062);

-- 3. 校验
SELECT `dict_key`, `dict_value`, `dict_color` FROM `aoa_dict` WHERE `dict_model` = 'discuss_type' ORDER BY `dict_key`;
SELECT `content_id`, `title`, `type_key`, `top`, `is_deleted`
FROM `aoa_content` WHERE `content_type` = 'DISCUSS' ORDER BY `content_id`;
