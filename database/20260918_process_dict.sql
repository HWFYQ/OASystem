-- ============================================================================
-- 2026-09-18 流程中心数据：状态 / 类型字典补齐
-- 背景：流程状态（审批中/已通过/已驳回...）与流程类型（请假申请/报销申请...）
--       之前散落在前端页面里硬编码，现统一由后端读 aoa_dict 返回：
--         - dict_model = 'process_status' -> 状态下拉 + 状态文案
--         - dict_model = 'process_type'   -> 类型下拉 + 类型展示名
--       aoa_process.status_key 历史上存在两套编码（旧：20~26；新：1~5），
--       两套的等价关系由后端 ProcessServiceImpl#compatibleStatusKeys 展开，
--       这里只保证字典里有一套完整的展示编码（20~26）。
-- ============================================================================

SET NAMES utf8mb4;

-- 1. 流程状态字典（已存在 20~26，此处保证幂等补齐）
INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_status', '20', '审批中', '#409EFF', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_status' AND d.`dict_key` = '20');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_status', '21', '已通过', '#67C23A', 2 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_status' AND d.`dict_key` = '21');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_status', '22', '已驳回', '#F56C6C', 3 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_status' AND d.`dict_key` = '22');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_status', '23', '已撤销', '#909399', 4 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_status' AND d.`dict_key` = '23');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_status', '24', '待经理审批', '#E6A23C', 5 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_status' AND d.`dict_key` = '24');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_status', '25', '待人事审批', '#E6A23C', 6 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_status' AND d.`dict_key` = '25');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_status', '26', '待财务审批', '#E6A23C', 7 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_status' AND d.`dict_key` = '26');

-- 2. 流程类型字典：已有 20~25（请假/报销/出差/加班/转正/离职），补齐立项与 7 类新表单
INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_type', '26', '项目立项', '#409EFF', 7 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_type' AND d.`dict_key` = '26');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_type', '40', '工作汇报', '#409EFF', 8 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_type' AND d.`dict_key` = '40');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_type', '41', '会议室预定申请单', '#67C23A', 9 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_type' AND d.`dict_key` = '41');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_type', '42', '办公用品领用申请', '#E6A23C', 10 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_type' AND d.`dict_key` = '42');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_type', '43', '公文发文', '#409EFF', 11 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_type' AND d.`dict_key` = '43');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_type', '44', '公文收文', '#909399', 12 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_type' AND d.`dict_key` = '44');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_type', '45', '考勤补卡', '#409EFF', 13 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_type' AND d.`dict_key` = '45');

INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'process_type', '46', '便签', '#909399', 14 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` d WHERE d.`dict_model` = 'process_type' AND d.`dict_key` = '46');

-- 3. 校验
SELECT `dict_key`, `dict_value`, `dict_color` FROM `aoa_dict`
WHERE `dict_model` = 'process_status' ORDER BY `sort_value`;
SELECT `dict_key`, `dict_value`, `dict_color` FROM `aoa_dict`
WHERE `dict_model` = 'process_type' ORDER BY `sort_value`;
