-- 交付物数据与当前项目治理对齐（2026-11-02）
-- 口径：交付物的提交人 = 该项目成员（干这个阶段任务的人）；审批人 = 项目经理（李伟）。
--      之前的数据是老结构的账：李伟（经理）名下挂着 3 条交付物、审批人还是张宏、
--      “技术架构方案”挂在需求分析阶段、“数据库设计说明书”的提交人是运维工程师。
USE oasys;

-- 1 需求规格说明书 V1（需求分析）→ 需求任务负责人 李诗涵
UPDATE rdm_deliverable SET owner_id=88, submit_by=88 WHERE deliverable_id=1;

-- 2 接口设计说明书（设计）→ 设计任务负责人 杨光；审批人 张宏 -> 项目经理 李伟
UPDATE rdm_deliverable SET owner_id=49, submit_by=49, approve_by=67 WHERE deliverable_id=2;

-- 3 技术架构方案 → 归位到设计阶段，提交人 杨光；审批人 张宏 -> 李伟
UPDATE rdm_deliverable
SET stage_id=(SELECT stage_id FROM rdm_stage WHERE project_id=3 AND stage_code='DESIGN'),
    owner_id=49, submit_by=49, approve_by=67
WHERE deliverable_id=3;

-- 4 数据库设计说明书（设计）→ 设计任务负责人 杨光
UPDATE rdm_deliverable SET owner_id=49, submit_by=49 WHERE deliverable_id=4;

-- 5 部署运维手册（部署与运维）→ 部署任务负责人 高子豪
UPDATE rdm_deliverable SET owner_id=95, submit_by=95 WHERE deliverable_id=5;

-- 校验：交付物的提交人应全部是普通员工，审批人应是项目经理
SELECT d.deliverable_id, s.stage_name, d.name, d.status,
       su.user_realname AS submitter, pu.name AS submitter_position,
       au.user_realname AS reviewer
FROM rdm_deliverable d
LEFT JOIN rdm_stage s ON s.stage_id=d.stage_id
LEFT JOIN aoa_user su ON su.user_id=d.submit_by
LEFT JOIN aoa_position pu ON pu.position_id=su.position_id
LEFT JOIN aoa_user au ON au.user_id=d.approve_by
ORDER BY d.deliverable_id;
