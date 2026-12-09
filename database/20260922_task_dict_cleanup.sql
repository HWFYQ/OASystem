-- 任务字典编码统一清洗
-- 旧编码 1-5 与真实字典编码混用，本脚本将存量数据统一为 aoa_dict 真实编码
-- task_status: 30 未开始 / 31 进行中 / 32 已完成 / 33 已暂停 / 34 已取消 / 35 已逾期
-- task_type:  301 开发任务 / 302 测试任务 / 303 运维任务 / 304 会议任务 / 305 临时任务

-- 任务主表状态旧编码清洗
UPDATE aoa_task SET status_key = '31' WHERE status_key = '2';
UPDATE aoa_task SET status_key = '32' WHERE status_key = '3';
UPDATE aoa_task SET status_key = '33' WHERE status_key = '4';
UPDATE aoa_task SET status_key = '35' WHERE status_key = '5';

-- 任务主表类型旧编码清洗
UPDATE aoa_task SET type_key = '301' WHERE type_key = '1';
UPDATE aoa_task SET type_key = '302' WHERE type_key = '2';
UPDATE aoa_task SET type_key = '303' WHERE type_key = '3';
UPDATE aoa_task SET type_key = '304' WHERE type_key = '4';

-- 接收人关系表状态旧编码清洗
UPDATE aoa_rel SET status_key = '31' WHERE rel_type = 'TASK_USER' AND status_key = '2';
UPDATE aoa_rel SET status_key = '32' WHERE rel_type = 'TASK_USER' AND status_key = '3';
UPDATE aoa_rel SET status_key = '33' WHERE rel_type = 'TASK_USER' AND status_key = '4';
UPDATE aoa_rel SET status_key = '35' WHERE rel_type = 'TASK_USER' AND status_key = '5';
