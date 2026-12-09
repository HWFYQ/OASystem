-- 交付物版本表同步对齐（承接 20261102_deliverable_owner_align.sql）
-- 「已审批」「版本留档」视图走的是版本表 rdm_deliverable_version，
-- 主表对齐后版本表的 submit_by/approve_by 也要同步，否则审批留痕还是旧人。
-- 口径与主表一致：提交人 = 该项目成员（干这个阶段任务的人），审批人 = 项目经理 李伟(67)。
USE oasys;

-- 交付物 1 需求规格说明书 V1：无版本记录（草稿未提交过），无需处理

-- 交付物 2 接口设计说明书：提交人 李伟 -> 杨光(49)，审批人 张宏 -> 李伟(67)
UPDATE rdm_deliverable_version SET submit_by=49, approve_by=67 WHERE deliverable_id=2;

-- 交付物 3 技术架构方案：提交人 李伟 -> 杨光(49)，审批人 张宏 -> 李伟(67)
UPDATE rdm_deliverable_version SET submit_by=49, approve_by=67 WHERE deliverable_id=3;

-- 交付物 4 数据库设计说明书：提交人 吴军 -> 杨光(49)（审批人已是李伟，不动）
UPDATE rdm_deliverable_version SET submit_by=49 WHERE deliverable_id=4;

-- 交付物 5 部署运维手册：提交人 吴军 -> 高子豪(95)
UPDATE rdm_deliverable_version SET submit_by=95 WHERE deliverable_id=5;

-- 校验
SELECT v.deliverable_id, d.name, v.version, v.status,
       su.user_realname AS submitter, ua.user_realname AS reviewer
FROM rdm_deliverable_version v
JOIN rdm_deliverable d ON d.deliverable_id=v.deliverable_id
LEFT JOIN aoa_user su ON su.user_id=v.submit_by
LEFT JOIN aoa_user ua ON ua.user_id=v.approve_by
ORDER BY v.deliverable_id, v.version;
