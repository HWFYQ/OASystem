-- 立项单承载目标成本明细（[{subjectId, amount}]），审批通过时写入 pm_budget
ALTER TABLE pm_project_setup ADD COLUMN budget_json JSON NULL COMMENT '目标成本明细 [{subjectId,amount}]' AFTER members;
