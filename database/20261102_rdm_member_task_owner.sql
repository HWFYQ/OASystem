-- 项目成员重构 + 任务负责人收归项目成员（2026-11-02）
-- 问题1：任务负责人之前在全公司各组轮换，一人一条、且多数不是项目成员；
-- 问题2：商务部（沈国强）挂在三个项目里，部分成员角色标错。
-- 方案：每个项目 6 人标准配置（项目经理 + 产品/后端/前端/测试/运维 各 1 人），
--      商务部人员移出；任务负责人全部改为项目成员，按阶段性质分配、每人承担多条。
USE oasys;

-- ==================== 1. 重构项目成员（三项目统一 6 人配置） ====================
DELETE FROM rdm_project_member WHERE project_id IN (1,2,3);

-- 项目1 协同办公平台 V3.0：PM 张宏 + 产品陈立 + 后端赵凯 + 前端邓浩然 + 测试韩冰 + 运维吴军
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 1, 66, u.dept_id, 'PROJECT_MANAGER', 1, NOW() FROM aoa_user u WHERE u.user_id=66;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 1, 68, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=68;   -- 需求/计划/结项
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 1, 73, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=73;   -- 设计/后端开发
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 1, 82, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=82;   -- 前端开发
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 1, 76, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=76;   -- 测试
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 1, 78, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=78;   -- 部署运维

-- 项目2 移动办公 APP：PM 陈立 + 产品苏娜 + 后端陆强 + 前端傅思远 + 测试田宇 + 运维沈峰
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 2, 68, u.dept_id, 'PROJECT_MANAGER', 1, NOW() FROM aoa_user u WHERE u.user_id=68;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 2, 77, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=77;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 2, 75, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=75;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 2, 83, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=83;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 2, 79, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=79;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 2, 85, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=85;

-- 项目3 AI 能力中台：PM 李伟 + 产品李诗涵 + 架构师杨光 + 后端孙浩然 + 测试林晓彤 + 运维高子豪
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 3, 67, u.dept_id, 'PROJECT_MANAGER', 1, NOW() FROM aoa_user u WHERE u.user_id=67;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 3, 88, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=88;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 3, 49, u.dept_id, 'CHIEF_ENGINEER', 1, NOW() FROM aoa_user u WHERE u.user_id=49;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 3, 91, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=91;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 3, 93, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=93;
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 3, 95, u.dept_id, 'WORKER', 1, NOW() FROM aoa_user u WHERE u.user_id=95;

-- ==================== 2. 任务负责人收归项目成员（每人多条，按阶段分工） ====================
-- 项目1：需求/计划/结项 -> 陈立；设计 -> 赵凯；编码 后端赵凯/前端邓浩然交替；测试 -> 韩冰；部署 -> 吴军
UPDATE rdm_project_task SET owner_id=68
WHERE project_id=1 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=1 AND stage_code IN ('PLAN','REQUIREMENT','CLOSURE'));
UPDATE rdm_project_task SET owner_id=73
WHERE project_id=1 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=1 AND stage_code='DESIGN');
UPDATE rdm_project_task SET owner_id=IF(MOD(task_id,2)=1,73,82)
WHERE project_id=1 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=1 AND stage_code='CODING');
UPDATE rdm_project_task SET owner_id=76
WHERE project_id=1 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=1 AND stage_code='TESTING');
UPDATE rdm_project_task SET owner_id=78
WHERE project_id=1 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=1 AND stage_code='DEPLOY');

-- 项目2：需求/计划/结项 -> 苏娜；设计/编码 后端陆强/前端傅思远交替；测试 -> 田宇；部署 -> 沈峰
UPDATE rdm_project_task SET owner_id=77
WHERE project_id=2 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=2 AND stage_code IN ('PLAN','REQUIREMENT','CLOSURE'));
UPDATE rdm_project_task SET owner_id=IF(MOD(task_id,2)=1,75,83)
WHERE project_id=2 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=2 AND stage_code IN ('DESIGN','CODING'));
UPDATE rdm_project_task SET owner_id=79
WHERE project_id=2 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=2 AND stage_code='TESTING');
UPDATE rdm_project_task SET owner_id=85
WHERE project_id=2 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=2 AND stage_code='DEPLOY');

-- 项目3：需求/计划/结项 -> 李诗涵；设计 -> 杨光(架构师)；编码 孙浩然/杨光交替；测试 -> 林晓彤；部署 -> 高子豪
UPDATE rdm_project_task SET owner_id=88
WHERE project_id=3 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=3 AND stage_code IN ('PLAN','REQUIREMENT','CLOSURE'));
UPDATE rdm_project_task SET owner_id=49
WHERE project_id=3 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=3 AND stage_code='DESIGN');
UPDATE rdm_project_task SET owner_id=IF(MOD(task_id,2)=1,91,49)
WHERE project_id=3 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=3 AND stage_code='CODING');
UPDATE rdm_project_task SET owner_id=93
WHERE project_id=3 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=3 AND stage_code='TESTING');
UPDATE rdm_project_task SET owner_id=95
WHERE project_id=3 AND stage_id IN (SELECT stage_id FROM rdm_stage WHERE project_id=3 AND stage_code='DEPLOY');

-- ==================== 3. 校验 ====================
-- 任务负责人必须是项目成员
SELECT t.project_id, COUNT(*) not_member_cnt
FROM rdm_project_task t
LEFT JOIN rdm_project_member m
  ON m.project_id = t.project_id AND m.user_id = t.owner_id AND m.status = 1
WHERE m.member_id IS NULL
GROUP BY t.project_id;
