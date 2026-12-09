-- 任务负责人改为各组普通员工（2026-11-02）
-- 原则：项目经理（张宏/杨浩/李伟/马晓东/郭建）不再负责任务；
--      每个阶段的任务按阶段性质分给对应小组的普通员工，组内按 task_id 轮换均衡：
--      计划/需求/结项 -> 产品组；设计/编码 -> 后端组+前端组；测试 -> 测试组；部署 -> 运维组。
-- 可重复执行（结果幂等）。
USE oasys;

-- 计划与立项 -> 产品组（陈立/王梦瑶/李诗涵）
UPDATE rdm_project_task t JOIN rdm_stage s ON s.stage_id=t.stage_id
SET t.owner_id = ELT(MOD(t.task_id,3)+1, 68,87,88)
WHERE s.stage_code='PLAN';

-- 需求分析 -> 产品组（陈立/苏娜/王梦瑶/李诗涵）
UPDATE rdm_project_task t JOIN rdm_stage s ON s.stage_id=t.stage_id
SET t.owner_id = ELT(MOD(t.task_id,4)+1, 68,77,87,88)
WHERE s.stage_code='REQUIREMENT';

-- 设计 -> 后端组（杨光-架构师/陈昊/孙浩然）
UPDATE rdm_project_task t JOIN rdm_stage s ON s.stage_id=t.stage_id
SET t.owner_id = ELT(MOD(t.task_id,3)+1, 49,18,91)
WHERE s.stage_code='DESIGN';

-- 编码 -> 后端组+前端组（赵凯/陈昊/孙浩然/郑云帆/邓浩然/傅思远/刘一鸣/周子墨）
UPDATE rdm_project_task t JOIN rdm_stage s ON s.stage_id=t.stage_id
SET t.owner_id = ELT(MOD(t.task_id,8)+1, 73,18,91,92,82,83,89,90)
WHERE s.stage_code='CODING';

-- 测试 -> 测试组（韩冰/田宇/刘洋/林晓彤/何雨欣）
UPDATE rdm_project_task t JOIN rdm_stage s ON s.stage_id=t.stage_id
SET t.owner_id = ELT(MOD(t.task_id,5)+1, 76,79,19,93,94)
WHERE s.stage_code='TESTING';

-- 部署与运维 -> 运维组（吴军/沈峰/高子豪，含"内测版发布"里程碑）
UPDATE rdm_project_task t JOIN rdm_stage s ON s.stage_id=t.stage_id
SET t.owner_id = ELT(MOD(t.task_id,3)+1, 78,85,95)
WHERE s.stage_code='DEPLOY';

-- 结项/废弃 -> 产品组（陈立/苏娜/王梦瑶）
UPDATE rdm_project_task t JOIN rdm_stage s ON s.stage_id=t.stage_id
SET t.owner_id = ELT(MOD(t.task_id,3)+1, 68,77,87)
WHERE s.stage_code='CLOSURE';

-- 校验：不应再有任务挂在项目经理名下
SELECT t.task_id, t.task_name, u.user_realname, p.name position_name
FROM rdm_project_task t
JOIN aoa_user u ON u.user_id = t.owner_id
JOIN aoa_position p ON p.position_id = u.position_id
WHERE p.name = '项目经理';
