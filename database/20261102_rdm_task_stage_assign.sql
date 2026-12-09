-- 历史任务归属生命周期阶段（2026-11-02）
-- 依据：任务名语义 + 原有 WBS 分组（阶段根任务与其子任务跟随）。
-- 计划与立项 / 结项两段历史上没有对应任务，保持为空。
USE oasys;

-- 项目1 协同办公平台 V3.0（REQUIREMENT=4, CODING=10, TESTING=13, DEPLOY=16）
UPDATE rdm_project_task SET stage_id = 4  WHERE task_id IN (15);                    -- 需求与方案阶段（根+组）
UPDATE rdm_project_task SET stage_id = 10 WHERE task_id IN (16,22,23,24,25,26,27,40,41,43,51,52); -- 研发实施组及开发/联调类
UPDATE rdm_project_task SET stage_id = 13 WHERE task_id IN (17,42,45,59,62);        -- 测试发布阶段及验证/压测/灰度类

-- 项目2 移动办公 APP（DESIGN=8, CODING=11, TESTING=14, DEPLOY=17）
UPDATE rdm_project_task SET stage_id = 11 WHERE task_id IN (18,28,29,46,47,48,53);  -- APP 重构组及接口/改造类
UPDATE rdm_project_task SET stage_id = 8  WHERE task_id IN (60);                    -- 扫码登录安全评审（设计阶段评审）
UPDATE rdm_project_task SET stage_id = 14 WHERE task_id IN (54,63);                 -- 回归/压测
UPDATE rdm_project_task SET stage_id = 17 WHERE task_id IN (19,55,56);              -- 上线准备：灰度下发/渠道包构建

-- 项目3 AI 能力中台（CODING=12, TESTING=15, DEPLOY=18）
UPDATE rdm_project_task SET stage_id = 12 WHERE task_id IN (20,30,31,32,44,57,58,61,64); -- 能力底座组及开发/联调/工具类
UPDATE rdm_project_task SET stage_id = 15 WHERE task_id IN (49,50);                 -- 效果评测/用例集
UPDATE rdm_project_task SET stage_id = 18 WHERE task_id IN (21);                    -- 内测版发布（里程碑）
