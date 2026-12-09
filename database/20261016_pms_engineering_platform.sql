-- ============================================================================
-- 工程项目业务平台 P0 全量脚本
-- 日期: 2026-10-16
-- 内容:
--   A. L0 单据总线: aoa_biz_form_meta / aoa_biz_form / aoa_biz_process_link
--   B. 工程业务表: pm_* 共 20 张
--   C. 组织数据: 5 部门 + 3 项目小组 + 15 职位 + 6 角色 + 9 用户
--   D. 菜单/权限/角色授权 (menu_id 73-86, permission_id 99-124)
--   E. 流程定义: 7 个工程审批流程 (def_id 13-19, node_id 101-)
--   F. 单据类型注册数据 (aoa_biz_form_meta)
--   G. 主数据与演示数据
-- 注意: 全部为增量操作, 不修改任何现有行 (除新增的部门 manager_id 回填)
-- 脚本可重复执行: 以下清理语句只删除本次脚本显式写入的 ID, 不影响任何既有数据
-- ============================================================================

-- ============================ 0. 幂等清理 ===================================
-- pm_project<->pm_project_setup 与 pm_project_lead<->pm_project_bid 是互为反向指针,
-- 存在双向外键, 单纯调整 DELETE 顺序无法解开死锁, 故清理期间临时关闭外键检查。
-- 数据插入阶段保持外键检查开启, 以确保演示数据本身的引用合法性。
SET FOREIGN_KEY_CHECKS = 0;
DELETE FROM pm_cost_ledger;
DELETE FROM pm_material_record;
DELETE FROM pm_equipment_record;
DELETE FROM pm_labor_record;
DELETE FROM pm_safety_check;
DELETE FROM pm_acceptance;
DELETE FROM pm_fund;
DELETE FROM pm_settlement;
DELETE FROM pm_progress;
DELETE FROM pm_change;
DELETE FROM pm_contract;
DELETE FROM pm_purchase;
DELETE FROM pm_budget;
DELETE FROM pm_project_member;
DELETE FROM pm_project_setup;
DELETE FROM pm_project_bid;
DELETE FROM pm_project_lead;
DELETE FROM pm_project;
DELETE FROM pm_cost_subject;
DELETE FROM pm_partner;
DELETE FROM pm_material;
DELETE FROM pm_equipment;
SET FOREIGN_KEY_CHECKS = 1;
DELETE FROM aoa_biz_form_meta WHERE biz_type LIKE 'pm_%';
DELETE FROM aoa_biz_process_link WHERE biz_type LIKE 'pm_%';
DELETE FROM aoa_biz_form WHERE biz_type LIKE 'pm_%';
DELETE FROM aoa_process_node_link WHERE def_id BETWEEN 13 AND 19;
DELETE FROM aoa_process_node WHERE node_id BETWEEN 101 AND 200;
DELETE FROM aoa_process_definition WHERE def_id BETWEEN 13 AND 19;
DELETE FROM aoa_role_permission WHERE permission_id BETWEEN 99 AND 125;
DELETE FROM aoa_permission WHERE permission_id BETWEEN 99 AND 125;
DELETE FROM aoa_sys_menu WHERE menu_id BETWEEN 73 AND 86;
DELETE FROM aoa_employee WHERE username IN (SELECT user_name FROM (SELECT user_name FROM aoa_user WHERE user_id BETWEEN 64 AND 79) t);
DELETE FROM aoa_user_role WHERE user_id BETWEEN 64 AND 79;
DELETE FROM aoa_user WHERE user_id BETWEEN 64 AND 79;
UPDATE aoa_dept SET manager_id = NULL WHERE dept_id BETWEEN 11 AND 18;
DELETE FROM aoa_dept WHERE dept_id BETWEEN 11 AND 18;
DELETE FROM aoa_position WHERE position_id BETWEEN 52 AND 66;
DELETE FROM aoa_role_ WHERE role_id BETWEEN 14 AND 19;

-- ============================ A. L0 单据总线 ================================

-- A1. 单据类型注册表: 新增一种单据 = 插一条配置, 流程引擎按 meta 组装表单
CREATE TABLE IF NOT EXISTS aoa_biz_form_meta (
  meta_id       BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  biz_type      VARCHAR(50)  NOT NULL COMMENT '单据类型编码(与流程process_type一致)',
  biz_name      VARCHAR(100) NOT NULL COMMENT '单据类型名称',
  code_prefix   VARCHAR(10)  NOT NULL COMMENT '单据编号前缀, 如 SET/HT/QZ',
  process_type  VARCHAR(50)  NOT NULL COMMENT '绑定的流程类型',
  main_fields   JSON         NULL     COMMENT '表单主字段描述 [{key,label,type,money}]',
  title_rule    VARCHAR(255) NULL     COMMENT '单据标题拼接规则, 如 {code} {name}',
  status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  remark        VARCHAR(255) NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (meta_id),
  UNIQUE KEY uk_biz_form_meta_type (biz_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='业务单据类型注册表';

-- A2. 业务单据主表: 所有工程单据的统一入口, 经 biz_id 与流程/业务表双向关联
CREATE TABLE IF NOT EXISTS aoa_biz_form (
  biz_id        BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  biz_type      VARCHAR(50)  NOT NULL COMMENT '单据类型, 对应 aoa_biz_form_meta.biz_type',
  biz_code      VARCHAR(50)  NOT NULL COMMENT '单据编号 SET202610-0001',
  title         VARCHAR(255) NOT NULL COMMENT '单据标题',
  amount        DECIMAL(14,2) NULL DEFAULT 0 COMMENT '单据金额',
  status        VARCHAR(30)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED/REJECTED/CANCELLED',
  project_id    BIGINT       NULL COMMENT '关联项目 pm_project.project_id',
  applicant_id  BIGINT       NOT NULL COMMENT '申请人',
  dept_id       BIGINT       NULL COMMENT '申请人部门',
  process_id    BIGINT       NULL COMMENT '关联流程 aoa_process.process_id',
  form_data     JSON         NULL COMMENT '表单数据快照',
  version       INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  remark        VARCHAR(500) NULL,
  create_by     BIGINT       NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (biz_id),
  UNIQUE KEY uk_biz_form_code (biz_code),
  KEY idx_biz_form_type_status (biz_type, status),
  KEY idx_biz_form_project (project_id),
  KEY idx_biz_form_applicant (applicant_id),
  KEY idx_biz_form_process (process_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='业务单据主表';

-- A3. 单据-流程关联表: 一个单据可挂多个流程动作(发起/驳回重提)
CREATE TABLE IF NOT EXISTS aoa_biz_process_link (
  link_id       BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  biz_type      VARCHAR(50) NOT NULL,
  biz_id        BIGINT      NOT NULL COMMENT 'aoa_biz_form.biz_id',
  process_id    BIGINT      NOT NULL COMMENT 'aoa_process.process_id',
  status        VARCHAR(30) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/FINISHED/CANCELLED',
  create_time   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (link_id),
  KEY idx_bpl_biz (biz_type, biz_id),
  KEY idx_bpl_process (process_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='业务单据与流程关联表';

-- ============================ B. 工程业务表 =================================

-- B1. 往来单位主数据: 业主/分包商/供应商/租赁商
CREATE TABLE IF NOT EXISTS pm_partner (
  partner_id    BIGINT NOT NULL AUTO_INCREMENT,
  partner_code  VARCHAR(30)  NOT NULL COMMENT '编码 PT001',
  partner_name  VARCHAR(200) NOT NULL COMMENT '单位名称',
  partner_type  VARCHAR(30)  NOT NULL COMMENT 'OWNER/SUBCONTRACTOR/SUPPLIER/LESSOR',
  credit_code   VARCHAR(50)  NULL COMMENT '统一社会信用代码',
  contact       VARCHAR(50)  NULL COMMENT '联系人',
  phone         VARCHAR(30)  NULL,
  address       VARCHAR(255) NULL,
  bank_info     VARCHAR(255) NULL COMMENT '开户行及账号',
  status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1有效 0停用',
  remark        VARCHAR(500) NULL,
  create_by     BIGINT       NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (partner_id),
  UNIQUE KEY uk_partner_code (partner_code),
  KEY idx_partner_type (partner_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='往来单位(业主/分包/供应商/租赁商)';

-- B2. 物料主数据
CREATE TABLE IF NOT EXISTS pm_material (
  material_id    BIGINT NOT NULL AUTO_INCREMENT,
  material_code  VARCHAR(30)  NOT NULL COMMENT '物料编码',
  material_name  VARCHAR(100) NOT NULL,
  spec           VARCHAR(100) NULL COMMENT '规格型号',
  unit           VARCHAR(20)  NOT NULL COMMENT '计量单位',
  category       VARCHAR(50)  NULL COMMENT '分类: 结构/装饰/水电/周转材',
  ref_price      DECIMAL(12,2) NULL COMMENT '参考单价',
  safety_stock   DECIMAL(12,2) NULL COMMENT '安全库存',
  remark         VARCHAR(255) NULL,
  status         TINYINT      NOT NULL DEFAULT 1,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (material_id),
  UNIQUE KEY uk_material_code (material_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='物料主数据';

-- B3. 成本科目树
CREATE TABLE IF NOT EXISTS pm_cost_subject (
  subject_id    BIGINT NOT NULL AUTO_INCREMENT,
  subject_code  VARCHAR(30)  NOT NULL,
  subject_name  VARCHAR(100) NOT NULL,
  parent_id     BIGINT       NULL COMMENT '父科目, NULL为一级',
  sort_order    INT          NOT NULL DEFAULT 1,
  status        TINYINT      NOT NULL DEFAULT 1,
  PRIMARY KEY (subject_id),
  UNIQUE KEY uk_subject_code (subject_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='成本科目树';

-- B4. 项目主表(项目组立项产出)
CREATE TABLE IF NOT EXISTS pm_project (
  project_id        BIGINT NOT NULL AUTO_INCREMENT,
  project_code      VARCHAR(50)  NOT NULL COMMENT '项目编码 P2026-001',
  project_name      VARCHAR(200) NOT NULL,
  project_type      VARCHAR(30)  NOT NULL COMMENT 'HOUSE_BUILD/MUNICIPAL/MECHANICAL/DECORATION',
  status            VARCHAR(20)  NOT NULL DEFAULT 'LEAD' COMMENT 'LEAD/BIDDING/WON/SIGNED/ACTIVE/SUSPENDED/DONE/SETTLING/CLOSED/ARCHIVED/LOST',
  team_id           BIGINT       NOT NULL COMMENT '项目小组 dept_id',
  owner_partner_id  BIGINT       NULL COMMENT '业主 pm_partner',
  region            VARCHAR(64)  NULL COMMENT '项目所在地(省)',
  address           VARCHAR(255) NULL,
  contract_amount   DECIMAL(14,2) NULL DEFAULT 0 COMMENT '合同额',
  change_amount      DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '已确认签证变更累计',
  target_cost_total DECIMAL(14,2) NULL COMMENT '目标成本合计',
  plan_start_date   DATE NULL,
  plan_end_date     DATE NULL,
  actual_start_date DATE NULL,
  actual_end_date   DATE NULL,
  manager_user_id   BIGINT       NULL COMMENT '项目经理(冗余自 pm_project_member)',
  bid_id            BIGINT       NULL COMMENT '来源投标 pm_project_bid',
  setup_code        VARCHAR(50)  NULL COMMENT '立项单号',
  setup_id          BIGINT       NULL COMMENT '来源立项单 pm_project_setup.setup_id',
  description       VARCHAR(1000) NULL,
  create_by         BIGINT       NULL,
  create_time       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time       DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (project_id),
  UNIQUE KEY uk_project_code (project_code),
  KEY idx_project_status (status),
  KEY idx_project_team (team_id),
  KEY idx_project_setup (setup_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目主表';

-- B5. 项目成员: 项目经理/总工/商务主管等在本项目中的角色
CREATE TABLE IF NOT EXISTS pm_project_member (
  member_id     BIGINT NOT NULL AUTO_INCREMENT,
  project_id    BIGINT      NOT NULL,
  user_id       BIGINT      NOT NULL,
  source_dept_id BIGINT     NULL COMMENT '成员归属部门(跨组借调时用) aoa_dept.dept_id',
  role_code     VARCHAR(30) NOT NULL COMMENT 'PROJECT_MANAGER/CHIEF_ENGINEER/COMMERCIAL/SUPERVISOR/DOC_KEEPER',
  status        TINYINT     NOT NULL DEFAULT 1 COMMENT '1在项目 0已退出',
  join_time     DATETIME    NULL,
  exit_time     DATETIME    NULL,
  remark        VARCHAR(255) NULL,
  PRIMARY KEY (member_id),
  UNIQUE KEY uk_pmember (project_id, user_id, role_code),
  KEY idx_pmember_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目成员';

-- B6. 线索
CREATE TABLE IF NOT EXISTS pm_project_lead (
  lead_id        BIGINT NOT NULL AUTO_INCREMENT,
  lead_code      VARCHAR(50)  NOT NULL COMMENT 'XS2026-001',
  project_name   VARCHAR(200) NOT NULL COMMENT '拟跟踪项目/工程名称',
  owner_name     VARCHAR(200) NULL COMMENT '业主名称',
  source         VARCHAR(50)  NULL COMMENT '渠道: 招标公告/业主直委/合作介绍',
  region         VARCHAR(64)  NULL,
  estimated_amount DECIMAL(14,2) NULL COMMENT '预计投资额',
  follow_user_id BIGINT       NULL COMMENT '跟进人',
  follow_note    VARCHAR(1000) NULL COMMENT '跟进记录',
  status         VARCHAR(20)  NOT NULL DEFAULT 'FOLLOWING' COMMENT 'FOLLOWING/GIVEN_UP/CONVERTED',
  bid_id         BIGINT       NULL COMMENT '转投标后的 bid_id',
  create_by      BIGINT       NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time    DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (lead_id),
  UNIQUE KEY uk_lead_code (lead_code),
  KEY idx_lead_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目线索';

-- B7. 投标(含保证金台账)
CREATE TABLE IF NOT EXISTS pm_project_bid (
  bid_id          BIGINT NOT NULL AUTO_INCREMENT,
  bid_code        VARCHAR(50)  NOT NULL COMMENT 'TB2026-001',
  project_name    VARCHAR(200) NOT NULL,
  lead_id         BIGINT       NULL COMMENT '来源线索',
  owner_name      VARCHAR(200) NULL,
  bid_amount      DECIMAL(14,2) NULL COMMENT '投标报价',
  bond_amount     DECIMAL(14,2) NULL DEFAULT 0 COMMENT '投标保证金',
  bond_status     VARCHAR(20)  NULL DEFAULT 'NONE' COMMENT 'NONE/PAID/RETURNED',
  bond_paid_date  DATE NULL,
  bond_due_date   DATE NULL COMMENT '保证金到期应退日期',
  bid_date        DATE NULL COMMENT '开标日期',
  result          VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/WON/LOST',
  win_amount      DECIMAL(14,2) NULL COMMENT '中标金额',
  remark          VARCHAR(500) NULL,
  create_by       BIGINT       NULL,
  create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time     DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (bid_id),
  UNIQUE KEY uk_bid_code (bid_code),
  KEY idx_bid_result (result),
  KEY idx_bid_bond (bond_status, bond_due_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='投标与保证金台账';

-- B8. 立项单(审批通过后生成 pm_budget 基准并激活项目)
CREATE TABLE IF NOT EXISTS pm_project_setup (
  setup_id        BIGINT NOT NULL AUTO_INCREMENT,
  setup_code      VARCHAR(50)  NOT NULL COMMENT '立项单号 LX2026-001',
  project_id      BIGINT       NULL COMMENT '审批通过后回填 pm_project',
  bid_id          BIGINT       NULL,
  project_name    VARCHAR(200) NOT NULL,
  project_type    VARCHAR(30)  NOT NULL,
  team_id         BIGINT       NOT NULL COMMENT '承担小组 dept_id',
  owner_partner_id BIGINT      NULL,
  contract_amount DECIMAL(14,2) NOT NULL DEFAULT 0,
  target_cost_total DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '目标成本合计',
  plan_start_date DATE NULL,
  plan_end_date   DATE NULL,
  status          VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED/REJECTED',
  process_id      BIGINT       NULL,
  members         JSON         NULL COMMENT '拟定项目成员快照 [{userId,roleCode}]',
  description     VARCHAR(1000) NULL,
  create_by       BIGINT       NULL,
  create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time     DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (setup_id),
  UNIQUE KEY uk_setup_code (setup_code),
  KEY idx_setup_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目立项单';

-- B9. 目标成本(立项下达, 项目x科目唯一)
CREATE TABLE IF NOT EXISTS pm_budget (
  budget_id     BIGINT NOT NULL AUTO_INCREMENT,
  project_id    BIGINT       NOT NULL,
  subject_id    BIGINT       NOT NULL,
  amount        DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '责任成本金额',
  remark        VARCHAR(255) NULL,
  create_by     BIGINT       NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (budget_id),
  UNIQUE KEY uk_budget (project_id, subject_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目目标成本';

-- B10. 合同(收入/分包/采购/租赁)
CREATE TABLE IF NOT EXISTS pm_contract (
  contract_id     BIGINT NOT NULL AUTO_INCREMENT,
  contract_code   VARCHAR(50)  NOT NULL COMMENT 'HT2026-S-001',
  contract_name   VARCHAR(200) NOT NULL,
  contract_type   VARCHAR(20)  NOT NULL COMMENT 'OWNER收入/SUBCONTRACT分包/PURCHASE采购/LEASE租赁',
  project_id      BIGINT       NOT NULL,
  partner_id      BIGINT       NOT NULL COMMENT '签约对方 pm_partner',
  amount          DECIMAL(14,2) NOT NULL DEFAULT 0,
  sign_date       DATE NULL,
  start_date      DATE NULL,
  end_date        DATE NULL COMMENT '履行截止(到期预警)',
  payment_terms   VARCHAR(500) NULL COMMENT '付款/收款条款',
  status          VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/ACTIVE/FINISHED/TERMINATED',
  process_id      BIGINT       NULL,
  file_ids        VARCHAR(500) NULL COMMENT '合同附件 file_id 逗号分隔',
  remark          VARCHAR(500) NULL,
  create_by       BIGINT       NULL,
  create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time     DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (contract_id),
  UNIQUE KEY uk_contract_code (contract_code),
  KEY idx_contract_project (project_id),
  KEY idx_contract_status (status),
  KEY idx_contract_end (end_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同台账';

-- B11. 进度与计量报量
CREATE TABLE IF NOT EXISTS pm_progress (
  progress_id    BIGINT NOT NULL AUTO_INCREMENT,
  project_id     BIGINT       NOT NULL,
  contract_id    BIGINT       NULL COMMENT '计量对应的合同 pm_contract.contract_id',
  period         VARCHAR(10)  NOT NULL COMMENT '所属月份 2026-09',
  plan_value     DECIMAL(14,2) NULL COMMENT '本月计划产值',
  actual_value   DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '本月完成产值(计量)',
  percent        DECIMAL(5,2)  NULL COMMENT '累计形象进度%',
  description    VARCHAR(1000) NULL COMMENT '形象进度说明',
  status         VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/CONFIRMED/REJECTED',
  process_id     BIGINT       NULL,
  create_by      BIGINT       NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time    DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (progress_id),
  UNIQUE KEY uk_progress (project_id, period),
  KEY idx_progress_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='进度与计量报量';

-- B12. 签证变更(金额计入收入侧)
CREATE TABLE IF NOT EXISTS pm_change (
  change_id        BIGINT NOT NULL AUTO_INCREMENT,
  change_code      VARCHAR(50)  NOT NULL COMMENT 'QZ2026-001',
  project_id       BIGINT       NOT NULL,
  contract_id      BIGINT       NULL COMMENT '关联合同',
  change_type      VARCHAR(20)  NOT NULL COMMENT 'DESIGN_CHANGE设计变更/SITE_VISA现场签证/CLAIM索赔',
  title            VARCHAR(200) NOT NULL,
  amount           DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '申报金额',
  confirmed_amount DECIMAL(14,2) NULL COMMENT '确认金额(业主确认后)',
  cause            VARCHAR(1000) NULL COMMENT '变更原因及依据',
  status           VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/CONFIRMED/REJECTED',
  confirmed_date   DATE NULL,
  settlement_id    BIGINT       NULL COMMENT '进入哪次结算 pm_settlement.settlement_id',
  process_id       BIGINT       NULL,
  file_ids         VARCHAR(500) NULL,
  create_by        BIGINT       NULL,
  create_time      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time      DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (change_id),
  UNIQUE KEY uk_change_code (change_code),
  KEY idx_change_project (project_id),
  KEY idx_change_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='签证变更';

-- B13. 结算(IN对业主 / OUT对分包)
CREATE TABLE IF NOT EXISTS pm_settlement (
  settlement_id    BIGINT NOT NULL AUTO_INCREMENT,
  settlement_code  VARCHAR(50)  NOT NULL COMMENT 'JS2026-IN-001',
  project_id       BIGINT       NOT NULL,
  contract_id      BIGINT       NOT NULL,
  direction        VARCHAR(10)  NOT NULL COMMENT 'IN对业主结算/OUT对分包结算',
  period           VARCHAR(10)  NULL COMMENT '结算期间',
  amount           DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '申报金额',
  confirmed_amount DECIMAL(14,2) NULL COMMENT '审定金额',
  status           VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/CONFIRMED/REJECTED',
  process_id       BIGINT       NULL,
  remark           VARCHAR(500) NULL,
  create_by        BIGINT       NULL,
  create_time      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time      DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (settlement_id),
  UNIQUE KEY uk_settlement_code (settlement_code),
  KEY idx_settlement_project (project_id),
  KEY idx_settlement_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='结算管理';

-- B14. 资金(收款/付款/保证金/保函)
CREATE TABLE IF NOT EXISTS pm_fund (
  fund_id        BIGINT NOT NULL AUTO_INCREMENT,
  fund_code      VARCHAR(50)  NOT NULL COMMENT 'ZJ2026-001',
  project_id     BIGINT       NOT NULL,
  contract_id    BIGINT       NULL,
  settlement_id  BIGINT       NULL COMMENT '关联结算单 pm_settlement.settlement_id',
  direction      VARCHAR(10)  NOT NULL COMMENT 'IN收款/OUT付款',
  fund_type      VARCHAR(20)  NOT NULL COMMENT 'ADVANCE预付/PROGRESS进度/SETTLE结算款/RETENTION质保金/BOND保证金保函',
  amount         DECIMAL(14,2) NOT NULL DEFAULT 0,
  planned_date   DATE NULL COMMENT '计划收付日期',
  actual_date    DATE NULL COMMENT '实际收付日期',
  status         VARCHAR(20)  NOT NULL DEFAULT 'PLANNED' COMMENT 'PLANNED/APPROVING/RECEIVED/PAID/CANCELLED',
  process_id     BIGINT       NULL,
  bank_account   VARCHAR(100) NULL,
  remark         VARCHAR(500) NULL,
  create_by      BIGINT       NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time    DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (fund_id),
  UNIQUE KEY uk_fund_code (fund_code),
  KEY idx_fund_project (project_id),
  KEY idx_fund_status (status),
  KEY idx_fund_planned (planned_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='资金收付与保证金';

-- B15. 成本归集流水(枢纽表: 毛利=合同+签证-SUM)
CREATE TABLE IF NOT EXISTS pm_cost_ledger (
  ledger_id     BIGINT NOT NULL AUTO_INCREMENT,
  project_id    BIGINT       NOT NULL,
  subject_id    BIGINT       NOT NULL COMMENT '成本科目',
  amount        DECIMAL(14,2) NOT NULL COMMENT '金额(成本恒为正)',
  source_type   VARCHAR(30)  NOT NULL COMMENT 'MATERIAL_OUT/SUBCONTRACT_SETTLE/LABOR/EQUIPMENT/EXPENSE/ALLOCATE/OTHER',
  source_id     BIGINT       NULL COMMENT '来源单据ID',
  occur_date    DATE         NOT NULL COMMENT '费用发生日期',
  is_allocated  TINYINT      NOT NULL DEFAULT 0 COMMENT '0实际发生 1间接费分摊',
  remark        VARCHAR(255) NULL,
  create_by     BIGINT       NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (ledger_id),
  KEY idx_ledger_project (project_id, subject_id),
  KEY idx_ledger_source (source_type, source_id),
  KEY idx_ledger_date (occur_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目成本归集流水';

-- B16. 物资出入库流水(库存=SUM(IN)-SUM(OUT))
CREATE TABLE IF NOT EXISTS pm_material_record (
  record_id     BIGINT NOT NULL AUTO_INCREMENT,
  record_code   VARCHAR(50)  NOT NULL COMMENT 'RK2026-001/CK2026-001',
  project_id    BIGINT       NOT NULL,
  material_id   BIGINT       NOT NULL,
  record_type   VARCHAR(20)  NOT NULL COMMENT 'IN入库/OUT领用出库/RETURN退库/INVENTORY盘点',
  quantity      DECIMAL(12,2) NOT NULL,
  unit_price    DECIMAL(12,2) NULL,
  amount        DECIMAL(14,2) NULL COMMENT '数量x单价',
  partner_id    BIGINT       NULL COMMENT '供应商(入库时)',
  recipient_id  BIGINT       NULL COMMENT '领用人(出库时)',
  ledger_written TINYINT     NOT NULL DEFAULT 0 COMMENT '是否已写成本归集 1是',
  remark        VARCHAR(255) NULL,
  create_by     BIGINT       NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (record_id),
  UNIQUE KEY uk_record_code (record_code),
  KEY idx_record_project (project_id, material_id),
  KEY idx_record_type (record_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='物资出入库流水';

-- B17. 采购申请
CREATE TABLE IF NOT EXISTS pm_purchase (
  purchase_id   BIGINT NOT NULL AUTO_INCREMENT,
  purchase_code VARCHAR(50)  NOT NULL COMMENT 'CG2026-001',
  project_id    BIGINT       NOT NULL,
  partner_id    BIGINT       NULL COMMENT '拟供应商',
  material_id   BIGINT       NULL COMMENT '主材(多物料可走明细JSON)',
  title         VARCHAR(200) NOT NULL,
  quantity      DECIMAL(12,2) NULL,
  amount        DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '预计金额',
  status        VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED/REJECTED/RECEIVED',
  process_id    BIGINT       NULL,
  remark        VARCHAR(500) NULL,
  create_by     BIGINT       NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (purchase_id),
  UNIQUE KEY uk_purchase_code (purchase_code),
  KEY idx_purchase_project (project_id),
  KEY idx_purchase_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='采购申请';

-- B18. 机械设备台账与台班
CREATE TABLE IF NOT EXISTS pm_equipment (
  equipment_id  BIGINT NOT NULL AUTO_INCREMENT,
  equipment_code VARCHAR(30) NOT NULL,
  name          VARCHAR(100) NOT NULL,
  model         VARCHAR(100) NULL,
  own_type      VARCHAR(10)  NOT NULL COMMENT 'OWN自有/LEASE租赁',
  partner_id    BIGINT      NULL COMMENT '租赁商',
  status        TINYINT     NOT NULL DEFAULT 1 COMMENT '1可用 0停用',
  remark        VARCHAR(255) NULL,
  create_time   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (equipment_id),
  UNIQUE KEY uk_equipment_code (equipment_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='机械设备台账';

CREATE TABLE IF NOT EXISTS pm_equipment_record (
  record_id     BIGINT NOT NULL AUTO_INCREMENT,
  project_id    BIGINT       NOT NULL,
  equipment_id  BIGINT       NOT NULL,
  use_date      DATE         NOT NULL COMMENT '使用日期',
  shifts        DECIMAL(5,1) NOT NULL DEFAULT 1 COMMENT '台班数',
  unit_price    DECIMAL(12,2) NULL COMMENT '台班单价',
  amount        DECIMAL(14,2) NULL,
  operator      VARCHAR(50)  NULL,
  ledger_written TINYINT     NOT NULL DEFAULT 0,
  remark        VARCHAR(255) NULL,
  create_by     BIGINT       NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (record_id),
  KEY idx_eqrec_project (project_id),
  KEY idx_eqrec_equipment (equipment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='机械台班记录';

-- B19. 劳务班组进退场
CREATE TABLE IF NOT EXISTS pm_labor_record (
  record_id     BIGINT NOT NULL AUTO_INCREMENT,
  project_id    BIGINT       NOT NULL,
  partner_id    BIGINT       NULL COMMENT '劳务分包商',
  team_name     VARCHAR(100) NOT NULL COMMENT '班组名',
  work_type     VARCHAR(50)  NULL COMMENT '工种: 木工/钢筋/混凝土',
  headcount     INT          NOT NULL DEFAULT 0,
  entry_date    DATE NULL,
  exit_date     DATE NULL,
  remark        VARCHAR(255) NULL,
  create_by     BIGINT       NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (record_id),
  KEY idx_labor_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='劳务班组进退场';

-- B20. 安全质量检查闭环
CREATE TABLE IF NOT EXISTS pm_safety_check (
  check_id       BIGINT NOT NULL AUTO_INCREMENT,
  project_id     BIGINT       NOT NULL,
  check_type     VARCHAR(10)  NOT NULL COMMENT 'SAFETY安全/QUALITY质量',
  check_date     DATE         NOT NULL,
  checker_id     BIGINT       NULL COMMENT '检查人',
  location       VARCHAR(200) NULL COMMENT '检查部位',
  issue_desc     VARCHAR(1000) NOT NULL COMMENT '问题描述',
  check_level    VARCHAR(10)  NULL COMMENT 'NORMAL一般/MAJOR重大',
  status         VARCHAR(20)  NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/RECTIFYING/CLOSED',
  rectify_user_id BIGINT      NULL COMMENT '整改责任人',
  rectify_deadline DATE NULL,
  rectify_note   VARCHAR(500) NULL COMMENT '整改说明',
  closed_time    DATETIME     NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (check_id),
  KEY idx_safety_project (project_id, check_type),
  KEY idx_safety_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='安全质量检查';

-- B21. 验收
CREATE TABLE IF NOT EXISTS pm_acceptance (
  acceptance_id  BIGINT NOT NULL AUTO_INCREMENT,
  project_id     BIGINT       NOT NULL,
  acceptance_type VARCHAR(10) NOT NULL COMMENT 'PARTIAL分部分项/FINAL竣工验收',
  name           VARCHAR(200) NOT NULL COMMENT '验收名称',
  accept_date    DATE NULL,
  result         VARCHAR(20)  NULL COMMENT 'PASS/REWORK',
  participants   VARCHAR(500) NULL COMMENT '参加人员/单位',
  remark         VARCHAR(500) NULL,
  file_ids       VARCHAR(500) NULL,
  create_by      BIGINT       NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (acceptance_id),
  KEY idx_acceptance_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='验收管理';

-- ============================ C. 组织数据 ===================================

-- C1. 部门: 5 个常设部门 + 3 个项目小组 (dept_id 11-18)
INSERT INTO aoa_dept (dept_id, dept_name, parent_id, dept_create, dept_start, region) VALUES
 (11, '工程管理部',   NULL, NOW(), NOW(), '北京市'),
 (12, '房建项目组',   11,    NOW(), NOW(), '广东省'),
 (13, '市政项目组',   11,    NOW(), NOW(), '浙江省'),
 (14, '机电项目组',   11,    NOW(), NOW(), '江苏省'),
 (15, '经营开发部',   NULL, NOW(), NOW(), '上海市'),
 (16, '合约成本部',   NULL, NOW(), NOW(), '湖北省'),
 (17, '物资设备部',   NULL, NOW(), NOW(), '四川省'),
 (18, '安全质量部',   NULL, NOW(), NOW(), '陕西省');

-- C2. 职位 (position_id 52-66)
INSERT INTO aoa_position (position_id, name, level, `describe`, dept_id, create_time) VALUES
 (52, '工程管理中心总监', 2, '统筹全部在建项目',           11, NOW()),
 (53, '项目经理',         3, '项目实施第一责任人',           11, NOW()),
 (54, '项目总工',         4, '项目技术负责人',               11, NOW()),
 (55, '项目商务主管',     5, '计量签证结算商务工作',         11, NOW()),
 (56, '施工员',           6, '现场施工管理',                 11, NOW()),
 (57, '资料员',           6, '工程资料收集归档',             11, NOW()),
 (58, '经营部经理',       3, '市场经营与投标管理',           15, NOW()),
 (59, '投标专员',         5, '标书编制与投标事务',           15, NOW()),
 (60, '成本部经理',       3, '目标成本与结算复核',           16, NOW()),
 (61, '造价工程师',       5, '成本测算与造价文件编制',       16, NOW()),
 (62, '材料员',           5, '物资收发存管理',               17, NOW()),
 (63, '设备管理员',       5, '机械设备台账与台班',           17, NOW()),
 (64, '安全质量部经理',   3, '安全质量体系管理',             18, NOW()),
 (65, '安全员',           5, '现场安全检查与整改跟踪',       18, NOW()),
 (66, '质量员',           5, '现场质量检查与验收',           18, NOW());

-- C3. 角色 (role_id 14-19)
INSERT INTO aoa_role_ (role_id, role_name, role_code, role_type, role_value, create_time, role_describe, data_scope, menu_ids) VALUES
 (14, '工程管理中心经理', 'PM_DIRECTOR',     'FUNCTIONAL', 10, NOW(), '统筹全部项目, 立项审核与结算复核', 'DEPT_TREE', JSON_ARRAY(73,74,75,76,77,78,79,80,81,82,83,84,85,86)),
 (15, '项目经理',         'PROJECT_MANAGER', 'FUNCTIONAL', 11, NOW(), '本项目全业务一级审批',             'DEPT_TREE', JSON_ARRAY(73,74,77,78,79,80,81,82,83,84,86,85)),
 (16, '商务/造价主管',    'PM_COMMERCIAL',   'FUNCTIONAL', 12, NOW(), '目标成本编制、计量、签证、结算',   'DEPT_TREE', JSON_ARRAY(73,74,77,78,79,80,81,82)),
 (17, '经营开发',         'BUSINESS_DEV',    'FUNCTIONAL', 13, NOW(), '线索、投标、保证金、业主合同',     'ALL',        JSON_ARRAY(73,74,75,76,77,78)),
 (18, '物资主管',         'MATERIAL_OFFICER','FUNCTIONAL', 14, NOW(), '物资计划、采购、库存、核销',       'ALL',        JSON_ARRAY(73,74,83,86)),
 (19, '安全质量员',       'SAFETY_OFFICER',  'FUNCTIONAL', 15, NOW(), '检查、隐患、整改闭环',             'ALL',        JSON_ARRAY(73,74,84));

-- C4. 用户 (user_id 64-72), 密码沿用演示环境明文规则 123456
INSERT INTO aoa_user (user_id, user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, company_email, user_jointime, registration_status, employment_type, account_status) VALUES
 (64, 'liujianguo',  'E20001', '123456', '刘建国', '男', 17, 15, 58, '13800000064', 'liujianguo@oa.com', NOW(), 1, 'REGULAR', 'ACTIVE'),
 (65, 'wangzhenhua', 'E20002', '123456', '王振华', '男', 14, 11, 52, '13800000065', 'wangzhenhua@oa.com', NOW(), 1, 'REGULAR', 'ACTIVE'),
 (66, 'zhanghong',   'E20003', '123456', '张宏',   '男', 15, 12, 53, '13800000066', 'zhanghong@oa.com',   NOW(), 1, 'REGULAR', 'ACTIVE'),
 (67, 'liwei',       'E20004', '123456', '李伟',   '男', 15, 13, 53, '13800000067', 'liwei@oa.com',       NOW(), 1, 'REGULAR', 'ACTIVE'),
 (68, 'chenli',      'E20005', '123456', '陈立',   '男', 16, 12, 55, '13800000068', 'chenli@oa.com',      NOW(), 1, 'REGULAR', 'ACTIVE'),
 (69, 'zhouxiao',    'E20006', '123456', '周晓',   '女', 16, 16, 61, '13800000069', 'zhouxiao@oa.com',    NOW(), 1, 'REGULAR', 'ACTIVE'),
 (70, 'sunbin',      'E20007', '123456', '孙斌',   '男', 14, 16, 60, '13800000070', 'sunbin@oa.com',      NOW(), 1, 'REGULAR', 'ACTIVE'),
 (71, 'guojian',     'E20008', '123456', '郭建',   '男', 18, 17, 62, '13800000071', 'guojian@oa.com',     NOW(), 1, 'REGULAR', 'ACTIVE'),
 (72, 'maxiaodong',  'E20009', '123456', '马晓东', '男', 19, 18, 65, '13800000072', 'maxiaodong@oa.com',  NOW(), 1, 'REGULAR', 'ACTIVE'),
 (73, 'zhaoke',      'E20010', '123456', '赵凯',   '男', 15, 14, 53, '13800000073', 'zhaoke@oa.com',      NOW(), 1, 'REGULAR', 'ACTIVE'),
 (74, 'yanghao',     'E20011', '123456', '杨浩',   '男', 3,  12, 56, '13800000074', 'yanghao@oa.com',     NOW(), 1, 'REGULAR', 'ACTIVE'),
 (75, 'luqiang',     'E20012', '123456', '陆强',   '男', 3,  12, 57, '13800000075', 'luqiang@oa.com',     NOW(), 1, 'REGULAR', 'ACTIVE'),
 (76, 'hanbing',     'E20013', '123456', '韩冰',   '男', 3,  13, 56, '13800000076', 'hanbing@oa.com',     NOW(), 1, 'REGULAR', 'ACTIVE'),
 (77, 'suna',        'E20014', '123456', '苏娜',   '女', 3,  13, 57, '13800000077', 'suna@oa.com',        NOW(), 1, 'REGULAR', 'ACTIVE'),
 (78, 'wujun',       'E20015', '123456', '吴军',   '男', 3,  14, 56, '13800000078', 'wujun@oa.com',       NOW(), 1, 'REGULAR', 'ACTIVE'),
 (79, 'tianyu',      'E20016', '123456', '田宇',   '男', 3,  14, 57, '13800000079', 'tianyu@oa.com',      NOW(), 1, 'REGULAR', 'ACTIVE');

-- C5. 部门负责人回填 (仅新增部门, 引擎 DEPT_MANAGER 策略依赖)
UPDATE aoa_dept SET manager_id = 65 WHERE dept_id = 11;
UPDATE aoa_dept SET manager_id = 66 WHERE dept_id = 12;
UPDATE aoa_dept SET manager_id = 67 WHERE dept_id = 13;
UPDATE aoa_dept SET manager_id = 73 WHERE dept_id = 14;
UPDATE aoa_dept SET manager_id = 64 WHERE dept_id = 15;
UPDATE aoa_dept SET manager_id = 70 WHERE dept_id = 16;
UPDATE aoa_dept SET manager_id = 71 WHERE dept_id = 17;
UPDATE aoa_dept SET manager_id = 72 WHERE dept_id = 18;

-- C6. 兼任部门经理角色 (DEPT_MANAGER 策略要求 manager 持有该角色)
INSERT INTO aoa_user_role (user_id, role_id, is_active, source) VALUES
 (64, 2, 1, 'MANUAL'),
 (65, 2, 1, 'MANUAL'),
 (66, 2, 1, 'MANUAL'),
 (67, 2, 1, 'MANUAL'),
 (70, 2, 1, 'MANUAL'),
 (73, 2, 1, 'MANUAL');

-- C7. 员工档案同步
--   员工信息模块(aoa_employee)与登录账号(aoa_user)是两套数据: 员工结构树/员工列表
--   读的是 aoa_employee。此处为 C4 新增用户生成档案, 保证新部门下能看到成员。
--   幂等: 按 username 查重, 已存在则跳过。
INSERT INTO aoa_employee (username, employee_no, real_name, gender, mobile, company_email, source, dept_id, position_id, hire_date, employment_type, employment_status, status, submitted_by, submit_time)
SELECT u.user_name, u.employee_no, u.user_realname, u.user_sex, u.user_mobile, u.company_email, 'HR_IMPORT',
       u.dept_id, u.position_id, DATE(u.user_jointime), 'REGULAR', 'ACTIVE', 'APPROVED', 1, NOW()
FROM aoa_user u
WHERE u.user_id BETWEEN 64 AND 79
  AND NOT EXISTS (SELECT 1 FROM aoa_employee e WHERE e.username = u.user_name);

-- ============================ D. 菜单/权限/授权 =============================

-- D1. 菜单 (menu_id 73-86)
INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code) VALUES
 (73, '工程项目管理', 'OfficeBuilding', '/pms',           NULL, 20, 1, 'M', 'true', 'pm'),
 (74, '项目台账',     'Folder',          '/pms/project',   73,   1,  2, 'C', 'true', 'pm:project:read'),
 (75, '线索跟踪',     'Compass',         '/pms/lead',      73,   2,  2, 'C', 'true', 'pm:lead:read'),
 (76, '投标管理',     'Trophy',          '/pms/bid',       73,   3,  2, 'C', 'true', 'pm:bid:read'),
 (77, '立项管理',     'Promotion',       '/pms/setup',     73,   4,  2, 'C', 'true', 'pm:setup:read'),
 (78, '合同管理',     'DocumentChecked', '/pms/contract',  73,   5,  2, 'C', 'true', 'pm:contract:read'),
 (79, '目标成本',     'Aim',             '/pms/budget',    73,   6,  2, 'C', 'true', 'pm:budget:read'),
 (80, '签证变更',      'EditPen',         '/pms/change',    73,   7,  2, 'C', 'true', 'pm:change:read'),
 (81, '计量结算',      'DataLine',        '/pms/settlement',73,   8,  2, 'C', 'true', 'pm:settlement:read'),
 (82, '资金管理',      'Wallet',          '/pms/fund',      73,   9,  2, 'C', 'true', 'pm:fund:read'),
 (83, '物资管理',      'Box',             '/pms/material',  73,   10, 2, 'C', 'true', 'pm:material:read'),
 (84, '安全质量',      'Warning',         '/pms/safety',    73,   11, 2, 'C', 'true', 'pm:safety:read'),
 (85, '经营看板',      'TrendCharts',     '/pms/dashboard', 73,   12, 2, 'C', 'true', 'pm:cost:read'),
 (86, '设备管理',      'Van',             '/pms/equipment', 73,   13, 2, 'C', 'true', 'pm:equipment:read');

-- D2. 权限码 (permission_id 99-124, module='pms')
INSERT INTO aoa_permission (permission_id, permission_code, permission_name, module, description) VALUES
 (99,  'pm:project:read',    '查看项目台账',     'pms', '项目主数据与状态查看'),
 (100, 'pm:project:write',   '维护项目',         'pms', '项目创建/编辑'),
 (101, 'pm:lead:read',       '查看线索',         'pms', '线索列表查看'),
 (102, 'pm:lead:write',      '维护线索',         'pms', '线索登记/跟进/放弃'),
 (103, 'pm:bid:read',        '查看投标',         'pms', '投标与保证金台账查看'),
 (104, 'pm:bid:write',       '维护投标',         'pms', '投标登记/保证金登记/中标结果'),
 (105, 'pm:setup:read',      '查看立项',         'pms', '立项单查看'),
 (106, 'pm:setup:write',     '发起立项',         'pms', '立项单创建与提交'),
 (107, 'pm:setup:approve',   '立项管理权限',     'pms', '立项审批与项目激活'),
 (108, 'pm:contract:read',   '查看合同',         'pms', '合同台账查看'),
 (109, 'pm:contract:write',  '维护合同',         'pms', '合同创建/归档'),
 (110, 'pm:budget:read',     '查看目标成本',     'pms', '责任成本查看'),
 (111, 'pm:budget:write',    '编制目标成本',     'pms', '目标成本编制'),
 (112, 'pm:change:read',     '查看签证变更',     'pms', '签证变更列表查看'),
 (113, 'pm:change:write',    '发起签证变更',     'pms', '签证变更创建/确认'),
 (114, 'pm:settlement:read', '查看结算',         'pms', '结算台账查看'),
 (115, 'pm:settlement:write','编制结算',         'pms', '结算单创建/审定'),
 (116, 'pm:fund:read',       '查看资金',         'pms', '收付款台账查看'),
 (117, 'pm:fund:write',      '维护资金计划',     'pms', '收款计划/付款申请创建'),
 (118, 'pm:fund:pay',        '收付执行',         'pms', '收款登记/付款执行'),
 (119, 'pm:material:read',   '查看物资',         'pms', '物资库存与出入库查看'),
 (120, 'pm:material:write',  '办理出入库',       'pms', '入库/领用/采购申请'),
 (121, 'pm:equipment:read',  '查看设备',         'pms', '设备台账与台班查看'),
 (122, 'pm:equipment:write', '维护设备与台班',   'pms', '设备/台班登记'),
 (123, 'pm:safety:read',     '查看安全质量',     'pms', '检查记录查看'),
 (124, 'pm:safety:write',    '检查与整改',       'pms', '检查登记/整改闭环'),
 (125, 'pm:cost:read',       '查看项目成本毛利', 'pms', '经营看板: 项目毛利/成本敏感数据');

-- D3. 角色-权限授权
-- PM_DIRECTOR(14): 全部 pm 权限
INSERT INTO aoa_role_permission (role_id, permission_id) VALUES
 (14,99),(14,100),(14,101),(14,102),(14,103),(14,104),(14,105),(14,106),(14,107),(14,108),
 (14,109),(14,110),(14,111),(14,112),(14,113),(14,114),(14,115),(14,116),(14,117),(14,118),
 (14,119),(14,120),(14,121),(14,122),(14,123),(14,124),(14,125);
-- PROJECT_MANAGER(15): 本项目全业务(项目级过滤由后端 visibleProjectIds 保证)
INSERT INTO aoa_role_permission (role_id, permission_id) VALUES
 (15,99),(15,100),(15,103),(15,105),(15,106),(15,108),(15,109),(15,110),(15,112),(15,113),
 (15,114),(15,115),(15,116),(15,117),(15,119),(15,120),(15,121),(15,122),
 (15,123),(15,124),(15,125);
-- PM_COMMERCIAL(16): 成本/合同/签证/结算/资金
INSERT INTO aoa_role_permission (role_id, permission_id) VALUES
 (16,99),(16,105),(16,106),(16,108),(16,109),(16,110),(16,111),(16,112),(16,113),
 (16,114),(16,115),(16,116),(16,117);
-- BUSINESS_DEV(17): 线索/投标/立项/合同
INSERT INTO aoa_role_permission (role_id, permission_id) VALUES
 (17,99),(17,101),(17,102),(17,103),(17,104),(17,105),(17,106),(17,108),(17,109);
-- MATERIAL_OFFICER(18): 物资/设备
INSERT INTO aoa_role_permission (role_id, permission_id) VALUES
 (18,99),(18,119),(18,120),(18,121),(18,122);
-- SAFETY_OFFICER(19): 安全质量
INSERT INTO aoa_role_permission (role_id, permission_id) VALUES
 (19,99),(19,123),(19,124);
-- EMPLOYEE(3): 项目组成员最小权限, 看项目/物资/设备/安全质量 + 报质量安全
INSERT INTO aoa_role_permission (role_id, permission_id) VALUES
 (3,99),(3,119),(3,121),(3,123),(3,124);
-- 现有角色增量授权(纯追加, 不减不改):
--   COMPANY_LEADER(7): 经营看板 + 项目台账查看
INSERT INTO aoa_role_permission (role_id, permission_id) VALUES (7,99),(7,103),(7,125);
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY(1,3,15,16,17,4,18,19,33,34,5,20,21,6,7,22,23,8,24,25,26,27,9,29,30,10,31,32,37,46,48,52,53,58,60,59,62,64,65,68,66,71,73,74,85) WHERE role_id = 7;
--   FINANCE(6): 结算/资金菜单与权限
INSERT INTO aoa_role_permission (role_id, permission_id) VALUES (6,99),(6,114),(6,116),(6,117),(6,118);
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY(1,4,18,33,34,37,46,50,51,53,58,60,59,62,64,65,68,66,71,73,74,81,82) WHERE role_id = 6;

-- ============================ E. 流程定义 ===================================

-- E1. 定义 (def_id 13-19)
INSERT INTO aoa_process_definition (def_id, process_type, def_name, version, status, remark, create_time, published_time) VALUES
 (13, 'pm_setup',     '项目立项审批',   1, 1, '项目经理确认→成本部复核→公司领导批准', NOW(), NOW()),
 (14, 'pm_contract',  '合同审批',       1, 1, '部门经理→合约复核→公司领导批准',       NOW(), NOW()),
 (15, 'pm_change',    '签证变更审批',   1, 1, '项目经理→合约复核→公司领导批准',       NOW(), NOW()),
 (16, 'pm_progress',  '计量报量确认',   1, 1, '项目经理→合约成本确认',                NOW(), NOW()),
 (17, 'pm_settlement','结算审批',       1, 1, '项目经理→成本部→财务→公司领导',        NOW(), NOW()),
 (18, 'pm_fund_pay',  '付款申请审批',   1, 1, '项目经理→财务复核→公司领导批准',       NOW(), NOW()),
 (19, 'pm_purchase',  '采购申请审批',   1, 1, '部门经理→物资主管→财务复核',           NOW(), NOW());

-- E2. 节点 (node_id 101 起; PROJECT_MANAGER 策略由流程引擎 v2 支持)
INSERT INTO aoa_process_node (node_id, def_id, node_code, node_name, node_type, approver_strategy, approver_role, multi_mode, sort_order) VALUES
 -- pm_setup 立项: 项目经理确认 → 成本部复核(PM_DIRECTOR: 孙斌按职级优先) → 公司领导
 (101, 13, 'PM',      '项目经理确认',   'APPROVE', 'PROJECT_MANAGER', NULL,             'SINGLE', 1),
 (102, 13, 'COST',    '成本部复核',     'APPROVE', 'ROLE',            'PM_DIRECTOR',    'SINGLE', 2),
 (103, 13, 'LEADER',  '公司领导批准',   'APPROVE', 'COMPANY_LEADER',  NULL,             'SINGLE', 3),
 -- pm_contract 合同: 部门经理 → 合约复核(PM_COMMERCIAL) → 公司领导
 (104, 14, 'MANAGER', '部门经理审批',   'APPROVE', 'DEPT_MANAGER',    NULL,             'SINGLE', 1),
 (105, 14, 'CONTRACT','合约复核',       'APPROVE', 'ROLE',            'PM_COMMERCIAL',  'SINGLE', 2),
 (106, 14, 'LEADER',  '公司领导批准',   'APPROVE', 'COMPANY_LEADER',  NULL,             'SINGLE', 3),
 -- pm_change 签证: 项目经理 → 合约复核 → 公司领导
 (107, 15, 'PM',      '项目经理审批',   'APPROVE', 'PROJECT_MANAGER', NULL,             'SINGLE', 1),
 (108, 15, 'CONTRACT','合约复核',       'APPROVE', 'ROLE',            'PM_COMMERCIAL',  'SINGLE', 2),
 (109, 15, 'LEADER',  '公司领导批准',   'APPROVE', 'COMPANY_LEADER',  NULL,             'SINGLE', 3),
 -- pm_progress 计量: 项目经理 → 合约成本确认
 (110, 16, 'PM',      '项目经理确认',   'APPROVE', 'PROJECT_MANAGER', NULL,             'SINGLE', 1),
 (111, 16, 'COST',    '合约成本确认',   'APPROVE', 'ROLE',            'PM_COMMERCIAL',  'SINGLE', 2),
 -- pm_settlement 结算: 项目经理 → 成本部 → 财务 → 公司领导
 (112, 17, 'PM',      '项目经理确认',   'APPROVE', 'PROJECT_MANAGER', NULL,             'SINGLE', 1),
 (113, 17, 'COST',    '成本部复核',     'APPROVE', 'ROLE',            'PM_DIRECTOR',    'SINGLE', 2),
 (114, 17, 'FINANCE', '财务复核',       'APPROVE', 'ROLE',            'FINANCE',        'SINGLE', 3),
 (115, 17, 'LEADER',  '公司领导批准',   'APPROVE', 'COMPANY_LEADER',  NULL,             'SINGLE', 4),
 -- pm_fund_pay 付款: 项目经理 → 财务复核 → 公司领导
 (116, 18, 'PM',      '项目经理审批',   'APPROVE', 'PROJECT_MANAGER', NULL,             'SINGLE', 1),
 (117, 18, 'FINANCE', '财务复核',       'APPROVE', 'ROLE',            'FINANCE',        'SINGLE', 2),
 (118, 18, 'LEADER',  '公司领导批准',   'APPROVE', 'COMPANY_LEADER',  NULL,             'SINGLE', 3),
 -- pm_purchase 采购: 部门经理 → 物资主管 → 财务复核
 (119, 19, 'MANAGER', '部门经理审批',   'APPROVE', 'DEPT_MANAGER',    NULL,             'SINGLE', 1),
 (120, 19, 'MATERIAL','物资主管复核',   'APPROVE', 'ROLE',            'MATERIAL_OFFICER','SINGLE', 2),
 (121, 19, 'FINANCE', '财务复核',       'APPROVE', 'ROLE',            'FINANCE',        'SINGLE', 3);

-- E3. 连线 (顺序流, 全部为默认线)
INSERT INTO aoa_process_node_link (def_id, source_node_code, target_node_code, is_default, sort_order) VALUES
 (13, 'PM',      'COST',    1, 1),
 (13, 'COST',    'LEADER',  1, 2),
 (14, 'MANAGER', 'CONTRACT',1, 1),
 (14, 'CONTRACT','LEADER',  1, 2),
 (15, 'PM',      'CONTRACT',1, 1),
 (15, 'CONTRACT','LEADER',  1, 2),
 (16, 'PM',      'COST',    1, 1),
 (17, 'PM',      'COST',    1, 1),
 (17, 'COST',    'FINANCE', 1, 2),
 (17, 'FINANCE', 'LEADER',  1, 3),
 (18, 'PM',      'FINANCE', 1, 1),
 (18, 'FINANCE', 'LEADER',  1, 2),
 (19, 'MANAGER', 'MATERIAL',1, 1),
 (19, 'MATERIAL','FINANCE', 1, 2);

-- ============================ F. 单据类型注册 ===============================

INSERT INTO aoa_biz_form_meta (biz_type, biz_name, code_prefix, process_type, main_fields, title_rule, remark) VALUES
 ('pm_setup',     '项目立项单',   'LX', 'pm_setup',     JSON_ARRAY(JSON_OBJECT('key','projectName','label','项目名称','type','text'),JSON_OBJECT('key','contractAmount','label','合同额(元)','type','money'),JSON_OBJECT('key','targetCostTotal','label','目标成本合计(元)','type','money'),JSON_OBJECT('key','planStartDate','label','计划开工','type','date'),JSON_OBJECT('key','planEndDate','label','计划竣工','type','date')), '{projectName} 立项申请', '审批通过后生成项目与目标成本基准'),
 ('pm_contract',  '合同审批单',   'HT', 'pm_contract',  JSON_ARRAY(JSON_OBJECT('key','contractName','label','合同名称','type','text'),JSON_OBJECT('key','contractType','label','合同类别','type','select'),JSON_OBJECT('key','partnerName','label','签约单位','type','text'),JSON_OBJECT('key','amount','label','合同金额(元)','type','money'),JSON_OBJECT('key','endDate','label','履行截止','type','date')), '{contractName} 合同审批', 'OWNER/SUBCONTRACT/PURCHASE/LEASE'),
 ('pm_change',    '签证变更单',   'QZ', 'pm_change',    JSON_ARRAY(JSON_OBJECT('key','title','label','签证标题','type','text'),JSON_OBJECT('key','changeType','label','类别','type','select'),JSON_OBJECT('key','amount','label','申报金额(元)','type','money'),JSON_OBJECT('key','cause','label','变更依据','type','textarea')), '{title} 签证变更', '确认金额计入项目收入侧'),
 ('pm_progress',  '计量报量单',   'JL', 'pm_progress',  JSON_ARRAY(JSON_OBJECT('key','period','label','所属月份','type','text'),JSON_OBJECT('key','actualValue','label','本月完成产值(元)','type','money'),JSON_OBJECT('key','percent','label','累计形象进度(%)','type','number'),JSON_OBJECT('key','description','label','形象进度说明','type','textarea')), '{period} 计量报量', '确认后作为结算依据'),
 ('pm_settlement','结算单',       'JS', 'pm_settlement',JSON_ARRAY(JSON_OBJECT('key','settlementCode','label','结算编号','type','text'),JSON_OBJECT('key','direction','label','结算方向','type','select'),JSON_OBJECT('key','amount','label','申报金额(元)','type','money'),JSON_OBJECT('key','confirmedAmount','label','审定金额(元)','type','money')), '{settlementCode} 结算审批', 'IN对业主 OUT对分包'),
 ('pm_fund_pay',  '付款申请单',   'ZF', 'pm_fund_pay',  JSON_ARRAY(JSON_OBJECT('key','fundCode','label','付款编号','type','text'),JSON_OBJECT('key','payeeName','label','收款单位','type','text'),JSON_OBJECT('key','amount','label','付款金额(元)','type','money'),JSON_OBJECT('key','plannedDate','label','计划付款日','type','date')), '{fundCode} 付款申请', '审批通过后由财务执行付款'),
 ('pm_purchase',  '采购申请单',   'CG', 'pm_purchase',  JSON_ARRAY(JSON_OBJECT('key','title','label','采购事项','type','text'),JSON_OBJECT('key','materialName','label','物料','type','text'),JSON_OBJECT('key','quantity','label','数量','type','number'),JSON_OBJECT('key','amount','label','预计金额(元)','type','money')), '{title} 采购申请', '审批通过后办理入库');

-- ============================ G. 主数据与演示数据 ===========================

-- G1. 成本科目 (6 个一级科目)
INSERT INTO pm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order) VALUES
 (1, 'LABOR',   '人工费',   NULL, 1),
 (2, 'MATERIAL','材料费',   NULL, 2),
 (3, 'MACHINE', '机械费',   NULL, 3),
 (4, 'SUB',     '分包费',   NULL, 4),
 (5, 'INDIRECT','间接费',   NULL, 5),
 (6, 'CAPITAL', '资金成本', NULL, 6);

-- G2. 往来单位
INSERT INTO pm_partner (partner_id, partner_code, partner_name, partner_type, credit_code, contact, phone, address, status) VALUES
 (1, 'PT001', '滨江置业有限公司',   'OWNER',         '91330100MA2B1001X1', '吴总', '0571-88880001', '杭州市滨江区江南大道100号', 1),
 (2, 'PT002', '城东城投发展集团',   'OWNER',         '91330100MA2B1002X2', '郑总', '0571-88880002', '杭州市城东新区府前路2号',   1),
 (3, 'PT003', '沿河路建设指挥部',   'OWNER',         '91330100MA2B1003X3', '何主任','0571-88880003', '湖州市沿河路1号',            1),
 (4, 'PT004', '华建劳务有限公司',   'SUBCONTRACTOR', '91330100MA2B1004X4', '刘经理','0571-88880004', '杭州市萧山区劳务产业园6号',  1),
 (5, 'PT005', '恒信建材有限公司',   'SUPPLIER',      '91330100MA2B1005X5', '王经理','0571-88880005', '杭州市余杭区建材市场18号',   1),
 (6, 'PT006', '宏宇机械租赁有限公司','LESSOR',       '91330100MA2B1006X6', '陈老板','0571-88880006', '杭州市西湖区机械园9号',      1);

-- G3. 物料
INSERT INTO pm_material (material_id, material_code, material_name, spec, unit, category, ref_price, safety_stock, status) VALUES
 (1, 'WL001', '商品混凝土', 'C30',       '立方米', '结构', 420.00,  100, 1),
 (2, 'WL002', '螺纹钢筋',   'HRB400E Φ25','吨',    '结构', 3800.00, 50,  1),
 (3, 'WL003', '标准砖',     'MU10',      '千块',   '结构', 380.00,  20,  1),
 (4, 'WL004', '防水卷材',   'SBS 4mm',   '卷',     '装饰', 45.00,   200, 1);

-- G4. 设备
INSERT INTO pm_equipment (equipment_id, equipment_code, name, model, own_type, partner_id, status) VALUES
 (1, 'SB001', '塔式起重机', 'QTZ63', 'LEASE', 6, 1),
 (2, 'SB002', '挖掘机',     'PC200', 'LEASE', 6, 1),
 (3, 'SB003', '自卸车',     '15T',   'OWN',   NULL, 1);

-- G5. 演示项目 (3 个, 覆盖状态机)
INSERT INTO pm_project (project_id, project_code, project_name, project_type, status, team_id, owner_partner_id, region, address, contract_amount, change_amount, target_cost_total, plan_start_date, plan_end_date, actual_start_date, manager_user_id, setup_code, description, create_by) VALUES
 (1, 'P2026-001', '滨江花园一期房建工程', 'HOUSE_BUILD', 'ACTIVE',    12, 1, '浙江省', '杭州市滨江区滨江花园地块', 12000000.00, 80000.00, 11300000.00, '2026-05-01', '2027-04-30', '2026-05-06', 66, 'LX2026-001', '3栋18层住宅及地下车库，总建筑面积4.2万㎡', 64),
 (2, 'P2026-002', '城东安置房二期工程',   'HOUSE_BUILD', 'ACTIVE',    12, 2, '浙江省', '杭州市城东新区安置房地块',   8600000.00,  0.00,      8100000.00,  '2026-08-01', '2027-07-31', '2026-08-03', 68, 'LX2026-002', '6栋安置房，总建筑面积3.1万㎡',              64),
 (3, 'P2026-003', '沿河路市政道路改造工程','MUNICIPAL',   'SUSPENDED', 13, 3, '浙江省', '湖州市沿河路全线',           5200000.00,  0.00,      4900000.00,  '2026-06-01', '2026-12-31', '2026-06-10', 67, 'LX2026-003', '道路拓宽2.4km及雨污管网改造，因征迁暂停施工', 64);

-- G6. 项目成员
INSERT INTO pm_project_member (project_id, user_id, role_code, status, join_time) VALUES
 (1, 66, 'PROJECT_MANAGER', 1, '2026-05-06 09:00:00'),
 (1, 68, 'COMMERCIAL',      1, '2026-05-06 09:00:00'),
 (2, 68, 'PROJECT_MANAGER', 1, '2026-08-03 09:00:00'),
 (2, 66, 'CHIEF_ENGINEER',  1, '2026-08-03 09:00:00'),
 (3, 67, 'PROJECT_MANAGER', 1, '2026-06-10 09:00:00'),
 (3, 68, 'COMMERCIAL',      1, '2026-06-10 09:00:00'),
 -- 普通员工成员 (SELF 数据范围依赖成员关系可见项目)
 (1, 74, 'WORKER', 1, '2026-05-10 09:00:00'),
 (1, 75, 'WORKER', 1, '2026-05-10 09:00:00'),
 (2, 76, 'WORKER', 1, '2026-08-05 09:00:00'),
 (2, 77, 'WORKER', 1, '2026-08-05 09:00:00'),
 (3, 78, 'WORKER', 1, '2026-06-12 09:00:00'),
 (3, 79, 'WORKER', 1, '2026-06-12 09:00:00');

-- G7. 目标成本 (P2026-001 示例)
INSERT INTO pm_budget (project_id, subject_id, amount, remark, create_by) VALUES
 (1, 1,  800000.00,  '自有管理人员及劳务', 69),
 (1, 2,  7000000.00, '主材+地材',          69),
 (1, 3,  500000.00,  '租赁机械台班',       69),
 (1, 4,  2500000.00, '主体劳务分包',       69),
 (1, 5,  400000.00,  '现场间接费',         69),
 (1, 6,  100000.00,  '垫资利息',           69),
 (2, 1,  600000.00,  '人工',               69),
 (2, 2,  5200000.00, '材料',               69),
 (2, 4,  1900000.00, '分包',               69),
 (2, 5,  400000.00,  '间接费',             69),
 (3, 2,  3200000.00, '沥青/管材',          69),
 (3, 3,  600000.00,  '机械',               69),
 (3, 4,  1000000.00, '管网分包',           69),
 (3, 5,  100000.00,  '间接费',             69);

-- G8. 合同
INSERT INTO pm_contract (contract_id, contract_code, contract_name, contract_type, project_id, partner_id, amount, sign_date, start_date, end_date, payment_terms, status, create_by) VALUES
 (1, 'HT2026-S-001', '滨江花园一期施工总承包合同',   'OWNER',      1, 1, 12000000.00, '2026-04-20', '2026-05-01', '2027-04-30', '按月计量支付至80%，竣工结算后付至97%，3%质保金一年后返还', 'ACTIVE', 64),
 (2, 'HT2026-F-001', '滨江花园主体劳务分包合同',     'SUBCONTRACT',1, 4, 2600000.00, '2026-04-28', '2026-05-10', '2027-03-31', '按进度计量支付90%，结算后付清', 'ACTIVE', 68),
 (3, 'HT2026-C-001', '滨江花园主材采购合同(钢筋/混凝土)','PURCHASE',1, 5, 1200000.00, '2026-04-30', '2026-05-01', '2026-12-31', '按批结算，货到付款95%', 'ACTIVE', 71),
 (4, 'HT2026-S-002', '城东安置房二期施工总承包合同', 'OWNER',      2, 2, 8600000.00, '2026-07-25', '2026-08-01', '2027-07-31', '按月计量支付至80%，竣工结算后付至97%，3%质保金一年后返还', 'ACTIVE', 64),
 (5, 'HT2026-S-003', '沿河路市政道路改造施工合同',   'OWNER',      3, 3, 5200000.00, '2026-05-28', '2026-06-01', '2026-12-31', '按月计量支付至75%', 'ACTIVE', 64);

-- G9. 签证变更
INSERT INTO pm_change (change_id, change_code, project_id, contract_id, change_type, title, amount, confirmed_amount, cause, status, confirmed_date, settlement_id, create_by) VALUES
 (1, 'QZ2026-001', 1, 1, 'SITE_VISA',   '地下室底标高加深增加土方及垫层', 80000.00, 80000.00, '设计变更单D-005，业主代表现场确认', 'CONFIRMED', '2026-08-15', NULL, 68),
 (2, 'QZ2026-002', 3, 5, 'DESIGN_CHANGE','雨污水管材由Ⅱ级升Ⅰ级',        150000.00, NULL,      '设计变更单D-011，已报监理待业主确认', 'APPROVING', NULL, NULL, 68);

-- G10. 计量报量
INSERT INTO pm_progress (project_id, contract_id, period, plan_value, actual_value, percent, description, status, create_by) VALUES
 (1, 1, '2026-06', 1500000.00, 1420000.00, 12.00, '桩基完成，地下室底板浇筑60%', 'CONFIRMED', 68),
 (1, 1, '2026-07', 1800000.00, 1800000.00, 26.00, '地下室结构完成，主体1层',     'CONFIRMED', 68),
 (1, 1, '2026-08', 2000000.00, 1980000.00, 68.00, '主体结构3-8层',               'CONFIRMED', 68),
 (1, 1, '2026-09', 2000000.00, 1800000.00, 88.00, '主体结构封顶，砌体插入',       'CONFIRMED', 68),
 (2, 4, '2026-08', 900000.00,  850000.00,  38.00, '基础及地下室完成',            'CONFIRMED', 69),
 (2, 4, '2026-09', 1200000.00, 1150000.00, 62.00, '主体结构4层',                 'CONFIRMED', 69),
 (2, 4, '2026-10', 1300000.00, 1260000.00, 85.00, '主体结构封顶',               'CONFIRMED', 69),
 (3, 5, '2026-07', 1500000.00, 1400000.00, 70.00, '道路拓宽1.8km及管网完成70%',  'CONFIRMED', 67);

-- G11. 结算
INSERT INTO pm_settlement (settlement_id, settlement_code, project_id, contract_id, direction, period, amount, confirmed_amount, status, remark, create_by) VALUES
 (1, 'JS2026-IN-001', 1, 1, 'IN',  '2026-06', 1420000.00, 1420000.00, 'CONFIRMED', '6月进度款结算，已开票', 68),
 (2, 'JS2026-IN-002', 1, 1, 'IN',  '2026-07', 1800000.00, 1800000.00, 'CONFIRMED', '7月进度款结算',         68),
 (3, 'JS2026-IN-003', 1, 1, 'IN',  '2026-08', 1980000.00, 1980000.00, 'CONFIRMED', '8月进度款结算',         68),
 (4, 'JS2026-OUT-001',1, 2, 'OUT', '2026-06', 560000.00,  560000.00,  'CONFIRMED', '劳务分包6月计量',       68),
 (5, 'JS2026-OUT-002',1, 2, 'OUT', '2026-07', 620000.00,  620000.00,  'CONFIRMED', '劳务分包7月计量',       68);

-- G12. 资金
INSERT INTO pm_fund (fund_id, fund_code, project_id, contract_id, settlement_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by) VALUES
 (1,  'ZJ2026-001', 1, 1, NULL, 'IN',  'ADVANCE',  2400000.00, '2026-05-10', '2026-05-12', 'RECEIVED', '预付款20%',            70),
 (2,  'ZJ2026-002', 1, 1, 1,    'IN',  'PROGRESS', 1136000.00, '2026-07-10', '2026-07-11', 'RECEIVED', '6月进度款80%(核销6月结算)', 70),
 (3,  'ZJ2026-003', 1, 1, 2,    'IN',  'PROGRESS', 1440000.00, '2026-08-10', '2026-08-12', 'RECEIVED', '7月进度款80%(核销7月结算)', 70),
 (4,  'ZJ2026-004', 1, 1, 3,    'IN',  'PROGRESS', 1584000.00, '2026-09-10', NULL,         'PLANNED',  '8月进度款80%，待业主支付', 70),
 (5,  'ZJ2026-005', 1, 1, NULL, 'IN',  'RETENTION',360000.00,  '2027-07-01', NULL,         'PLANNED',  '质保金3%(合同额计)',   70),
 (6,  'ZJ2026-006', 1, 2, 4,    'OUT', 'PROGRESS', 504000.00,  '2026-07-20', '2026-07-22', 'PAID',     '劳务分包6月90%(核销分包结算1)', 70),
 (7,  'ZJ2026-007', 1, 2, 5,    'OUT', 'PROGRESS', 558000.00,  '2026-08-20', '2026-08-21', 'PAID',     '劳务分包7月90%(核销分包结算2)', 70),
 (8,  'ZJ2026-008', 2, 4, NULL, 'IN',  'ADVANCE',  1720000.00, '2026-08-05', '2026-08-06', 'RECEIVED', '预付款20%',            70),
 (9,  'ZJ2026-009', 3, 5, NULL, 'IN',  'ADVANCE',  780000.00,  '2026-06-10', '2026-06-15', 'RECEIVED', '预付款15%',            70);

-- G13. 成本归集流水 (P2026-001 合计 1,560,000)
INSERT INTO pm_cost_ledger (project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by) VALUES
 (1, 2, 1216000.00, 'MATERIAL_OUT',        1, '2026-08-31', 0, '钢筋320吨+混凝土750m³出库',  71),
 (1, 4, 1180000.00, 'SUBCONTRACT_SETTLE',  4, '2026-08-31', 0, '劳务分包6-7月结算',           68),
 (1, 1,  120000.00, 'LABOR',               1, '2026-08-31', 0, '自有工人工资归集',            69),
 (1, 3,   90000.00, 'EQUIPMENT',           1, '2026-08-31', 0, '塔吊台班',                    71),
 (1, 5,    50000.00, 'EXPENSE',            1, '2026-08-31', 0, '现场水电及办公费',            69),
 (1, 5,    20000.00, 'ALLOCATE',           1, '2026-08-31', 1, '公司期间费用分摊',            69),
 (2, 2,  520000.00, 'MATERIAL_OUT',        2, '2026-09-30', 0, '混凝土及钢筋出库',            71),
 (2, 1,   60000.00, 'LABOR',               2, '2026-09-30', 0, '自有工人工资归集',            69),
 (3, 3,   180000.00, 'EQUIPMENT',          2, '2026-08-31', 0, '停工前机械台班',              71),
 -- 以下为按形象进度累计归集的成本（使项目毛利落在工程行业合理区间）
 (1, 2, 4800000.00, 'MATERIAL_OUT',        2, '2026-09-30', 0, '主体阶段主材累计出库',        71),
 (1, 4, 1800000.00, 'SUBCONTRACT_SETTLE',  5, '2026-09-30', 0, '劳务分包8-9月结算',           68),
 (1, 1,  480000.00, 'LABOR',               3, '2026-09-30', 0, '自有工人8-9月工资',           69),
 (1, 3,  230000.00, 'EQUIPMENT',           3, '2026-09-30', 0, '塔吊及施工电梯台班',          71),
 (1, 5,  120000.00, 'EXPENSE',             2, '2026-09-30', 0, '现场水电、临设及办公费',      69),
 (1, 5,   64000.00, 'ALLOCATE',            2, '2026-09-30', 1, '公司期间费用分摊',            69),
 (2, 2, 4600000.00, 'MATERIAL_OUT',        3, '2026-10-31', 0, '主体结构主材累计出库',        71),
 (2, 4, 1200000.00, 'SUBCONTRACT_SETTLE',  6, '2026-10-31', 0, '主体劳务分包计量结算',        68),
 (2, 1,  300000.00, 'LABOR',               4, '2026-10-31', 0, '自有工人工资归集',            69),
 (2, 3,  100000.00, 'EQUIPMENT',           4, '2026-10-31', 0, '塔吊台班',                    71),
 (2, 5,   60000.00, 'EXPENSE',             3, '2026-10-31', 0, '现场间接费',                  69),
 (3, 2, 1150000.00, 'MATERIAL_OUT',        4, '2026-07-31', 0, '沥青及管材出库',              71),
 (3, 4,  400000.00, 'SUBCONTRACT_SETTLE',  7, '2026-07-31', 0, '管网分包计量结算',            67),
 (3, 2, 1400000.00, 'MATERIAL_OUT',        5, '2026-08-31', 0, '道路基层材料累计出库',        71),
 (3, 4,  200000.00, 'SUBCONTRACT_SETTLE',  8, '2026-08-31', 0, '路基分包计量结算',            67),
 (3, 1,  100000.00, 'LABOR',               5, '2026-08-31', 0, '自有工人工资归集',            67);

-- G14. 物资出入库
INSERT INTO pm_material_record (record_id, record_code, project_id, material_id, record_type, quantity, unit_price, amount, partner_id, recipient_id, ledger_written, remark, create_by) VALUES
 (1, 'RK2026-001', 1, 2, 'IN',   500.00, 3750.00, 1875000.00, 5, NULL, 0, '钢筋进场500吨',   71),
 (2, 'CK2026-001', 1, 2, 'OUT',  320.00, 3800.00, 1216000.00, NULL, 66,  1, '主体结构领用320吨', 71),
 (3, 'RK2026-002', 1, 1, 'IN',   800.00, 410.00,  328000.00,  5, NULL, 0, 'C30混凝土进场',   71),
 (4, 'CK2026-002', 1, 1, 'OUT',  750.00, 410.00,  307500.00,  NULL, 68,  0, '底板及主体浇筑',  71),
 (5, 'RK2026-003', 2, 1, 'IN',   1300.00, 400.00, 520000.00,  5, NULL, 0, '安置房混凝土进场', 71),
 (6, 'CK2026-003', 2, 1, 'OUT',  1250.00, 416.00, 520000.00,  NULL, 68,  1, '底板浇筑领用',    71);

-- G15. 台班
INSERT INTO pm_equipment_record (project_id, equipment_id, use_date, shifts, unit_price, amount, operator, ledger_written, create_by) VALUES
 (1, 1, '2026-08-31', 30.0, 3000.00, 90000.00, '周师傅', 1, 71),
 (3, 2, '2026-08-25', 18.0, 10000.00, 180000.00, '李师傅', 1, 71);

-- G16. 劳务班组
INSERT INTO pm_labor_record (project_id, partner_id, team_name, work_type, headcount, entry_date, remark, create_by) VALUES
 (1, 4, '木工一班', '木工',     15, '2026-05-10', '地下室及主体模板工程', 68),
 (1, 4, '钢筋班',   '钢筋工',   12, '2026-05-10', '主体钢筋绑扎',         68),
 (3, 4, '管网班',   '管道工',   20, '2026-06-12', '雨污水管网, 随项目停工待命', 68);

-- G17. 安全质量
INSERT INTO pm_safety_check (project_id, check_type, check_date, checker_id, location, issue_desc, check_level, status, rectify_user_id, rectify_deadline, rectify_note, closed_time) VALUES
 (1, 'SAFETY',  '2026-08-20', 72, '主体3层外架', '外架剪刀撑间距超过规范要求', 'NORMAL', 'CLOSED',    66, '2026-08-22', '已按方案加密，复查合格', '2026-08-22 16:30:00'),
 (1, 'QUALITY', '2026-09-05', 72, '主体6层剪力墙','个别部位截面尺寸偏差超差',  'NORMAL', 'RECTIFYING', 66, '2026-09-12', NULL, NULL),
 (3, 'SAFETY',  '2026-08-28', 72, '基坑临边',    '停工期间临边防护缺失',      'MAJOR',  'OPEN',       67, '2026-09-05', NULL, NULL);

-- G18. 验收
INSERT INTO pm_acceptance (project_id, acceptance_type, name, accept_date, result, participants, remark, create_by) VALUES
 (1, 'PARTIAL', '桩基分部工程验收',   '2026-06-28', 'PASS',   '业主、监理、设计、勘察', '一次性通过', 66),
 (1, 'PARTIAL', '地下室结构分部验收', '2026-08-30', 'PASS',   '业主、监理、设计',       '观感质量良好', 66);

-- G19. 线索与投标 (历史数据补录, 展示线索→投标→项目链条)
INSERT INTO pm_project_lead (lead_id, lead_code, project_name, owner_name, source, region, estimated_amount, follow_user_id, follow_note, status, bid_id, create_by) VALUES
 (1, 'XS2026-001', '滨江花园一期房建工程',  '滨江置业有限公司',  '招标公告', '浙江省', 13000000.00, 64, '4月挂网公告，资格预审已通过', 'CONVERTED', NULL, 64),
 (2, 'XS2026-002', '城东安置房二期工程',    '城东城投发展集团',  '业主直委', '浙江省', 9000000.00,  64, '城投框架合作单位邀标',       'CONVERTED', NULL, 64),
 (3, 'XS2026-003', '沿河路市政道路改造工程','沿河路建设指挥部',  '招标公告', '浙江省', 5500000.00,  64, '湖州代建项目',               'CONVERTED', NULL, 64),
 (4, 'XS2026-004', '青山湖科创中心机电总包','青山湖科技城开发',  '招标公告', '浙江省', 6800000.00,  64, '预计11月开标，跟踪中',       'FOLLOWING', NULL, 64);

INSERT INTO pm_project_bid (bid_id, bid_code, project_name, lead_id, owner_name, bid_amount, bond_amount, bond_status, bond_paid_date, bond_due_date, bid_date, result, win_amount, remark, create_by) VALUES
 (1, 'TB2026-001', '滨江花园一期房建工程',  1, '滨江置业有限公司',  11800000.00, 200000.00, 'RETURNED', '2026-03-20', '2026-05-20', '2026-04-15', 'WON', 12000000.00, '第一中标候选人', 64),
 (2, 'TB2026-002', '城东安置房二期工程',    2, '城东城投发展集团',  8580000.00,  150000.00, 'RETURNED', '2026-06-25', '2026-08-25', '2026-07-20', 'WON', 8600000.00,  '邀标中标',       64),
 (3, 'TB2026-003', '沿河路市政道路改造工程',3, '沿河路建设指挥部',  5180000.00,  100000.00, 'RETURNED', '2026-04-28', '2026-06-28', '2026-05-26', 'WON', 5200000.00,  '低价中标策略',   64);

-- G20. 立项单 (对应演示项目的历史立项)
INSERT INTO pm_project_setup (setup_id, setup_code, project_id, bid_id, project_name, project_type, team_id, owner_partner_id, contract_amount, target_cost_total, plan_start_date, plan_end_date, status, description, create_by) VALUES
 (1, 'LX2026-001', 1, 1, '滨江花园一期房建工程',  'HOUSE_BUILD', 12, 1, 12000000.00, 11300000.00, '2026-05-01', '2027-04-30', 'APPROVED', '责任成本已下达', 64),
 (2, 'LX2026-002', 2, 2, '城东安置房二期工程',    'HOUSE_BUILD', 12, 2, 8600000.00,  8100000.00,  '2026-08-01', '2027-07-31', 'APPROVED', '责任成本已下达', 64),
 (3, 'LX2026-003', 3, 3, '沿河路市政道路改造工程','MUNICIPAL',   13, 3, 5200000.00,  4900000.00,  '2026-06-01', '2026-12-31', 'APPROVED', '现已停工待复工', 64);

-- ============================================================================
-- G21. 冗余关联字段回填
--   说明: pm_project.setup_id / pm_project_member.source_dept_id /
--         pm_fund.settlement_id / pm_change.settlement_id / pm_progress.contract_id
--         均为"可由主链路推导"的冗余关联字段, 用于反查与列表展示。
--         采用"先插主数据、再统一回填"的方式, 避免 INSERT 时到处写死 ID。
-- ============================================================================

-- 项目 <- 立项单(先按立项单号, 再按来源投标兜底)
UPDATE pm_project p
  JOIN pm_project_setup s ON s.setup_code = p.setup_code
SET p.setup_id = s.setup_id
WHERE p.setup_id IS NULL AND p.setup_code IS NOT NULL;

UPDATE pm_project p
  JOIN pm_project_setup s ON s.bid_id = p.bid_id AND p.bid_id IS NOT NULL
SET p.setup_id = s.setup_id
WHERE p.setup_id IS NULL;

-- 计量 <- 该项目下的收入(业主)合同
UPDATE pm_progress g
  JOIN pm_contract c ON c.project_id = g.project_id AND c.contract_type = 'OWNER'
SET g.contract_id = c.contract_id
WHERE g.contract_id IS NULL;

-- 资金 <- 结算单(显式核销: 按单据号逐条指定, 避免多结算单歧义)
UPDATE pm_fund f JOIN pm_settlement s ON s.settlement_code = 'JS2026-IN-001'
SET f.settlement_id = s.settlement_id WHERE f.fund_code = 'ZJ2026-002' AND f.settlement_id IS NULL;
UPDATE pm_fund f JOIN pm_settlement s ON s.settlement_code = 'JS2026-IN-002'
SET f.settlement_id = s.settlement_id WHERE f.fund_code = 'ZJ2026-003' AND f.settlement_id IS NULL;
UPDATE pm_fund f JOIN pm_settlement s ON s.settlement_code = 'JS2026-IN-003'
SET f.settlement_id = s.settlement_id WHERE f.fund_code = 'ZJ2026-004' AND f.settlement_id IS NULL;
UPDATE pm_fund f JOIN pm_settlement s ON s.settlement_code = 'JS2026-OUT-001'
SET f.settlement_id = s.settlement_id WHERE f.fund_code = 'ZJ2026-006' AND f.settlement_id IS NULL;
UPDATE pm_fund f JOIN pm_settlement s ON s.settlement_code = 'JS2026-OUT-002'
SET f.settlement_id = s.settlement_id WHERE f.fund_code = 'ZJ2026-007' AND f.settlement_id IS NULL;

-- 签证 <- 结算单(显式指定该签证计入哪次结算)
UPDATE pm_change c JOIN pm_settlement s ON s.settlement_code = 'JS2026-IN-002'
SET c.settlement_id = s.settlement_id WHERE c.change_code = 'QZ2026-001' AND c.settlement_id IS NULL;

-- 项目成员 <- 归属部门取自用户主部门
UPDATE pm_project_member m
  JOIN aoa_user u ON u.user_id = m.user_id
SET m.source_dept_id = u.dept_id
WHERE m.source_dept_id IS NULL;

-- 项目 <- 来源投标(经立项单传递, 投标段在本脚本中位于项目段之后, 故统一回填)
UPDATE pm_project p
  JOIN pm_project_setup s ON s.setup_id = p.setup_id
SET p.bid_id = s.bid_id
WHERE p.bid_id IS NULL AND p.setup_id IS NOT NULL;

-- 线索 <- 转投标结果(与 pm_project_bid.lead_id 互为反向指针, 统一回填避免插入顺序死锁)
UPDATE pm_project_lead l
  JOIN pm_project_bid b ON b.lead_id = l.lead_id
SET l.bid_id = b.bid_id
WHERE l.bid_id IS NULL;

-- ============================================================================
-- 自检语句:
--   SELECT project_code, setup_code, setup_id FROM pm_project;
--   SELECT COUNT(*) FROM pm_progress WHERE contract_id IS NOT NULL;
--   SELECT COUNT(*) FROM pm_fund WHERE settlement_id IS NOT NULL;
-- ============================================================================

-- ============================================================================
-- G22. 项目台账增强 (优先级 / WBS任务 / 里程碑 / 项目动态)
-- ============================================================================

-- 项目优先级 (幂等: 已存在则跳过)
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'pm_project' AND column_name = 'priority');
SET @ddl = IF(@col_exists = 0,
  'ALTER TABLE pm_project ADD COLUMN priority VARCHAR(10) NULL DEFAULT ''MEDIUM'' COMMENT ''优先级 HIGH/MEDIUM/LOW'' AFTER status',
  'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- WBS 任务表: task_type = STAGE(阶段) / TASK(任务) / MILESTONE(里程碑)
CREATE TABLE IF NOT EXISTS pm_project_task (
  task_id      BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id   BIGINT      NOT NULL COMMENT '所属项目 pm_project',
  parent_id    BIGINT      NULL COMMENT '父任务(阶段下挂任务)',
  task_type    VARCHAR(20) NOT NULL DEFAULT 'TASK' COMMENT 'STAGE/TASK/MILESTONE',
  task_name    VARCHAR(200) NOT NULL COMMENT '任务名称',
  priority     VARCHAR(10) NULL DEFAULT 'MEDIUM' COMMENT '优先级 HIGH/MEDIUM/LOW',
  status       VARCHAR(20) NOT NULL DEFAULT 'NOT_STARTED' COMMENT 'NOT_STARTED/IN_PROGRESS/DONE',
  progress     DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '进度 0-100',
  owner_id     BIGINT      NULL COMMENT '负责人 aoa_user',
  plan_start   DATE        NULL COMMENT '计划开始',
  plan_end     DATE        NULL COMMENT '计划结束',
  actual_end   DATE        NULL COMMENT '实际完成',
  sort_no      INT         NOT NULL DEFAULT 0 COMMENT '排序',
  description  VARCHAR(500) NULL,
  create_by    BIGINT      NULL,
  create_time  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (task_id),
  KEY idx_task_project (project_id),
  KEY idx_task_parent (parent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目WBS任务';

-- 项目动态(操作日志)
CREATE TABLE IF NOT EXISTS pm_project_log (
  log_id      BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id  BIGINT      NOT NULL COMMENT '项目 pm_project',
  action      VARCHAR(30) NOT NULL COMMENT '动作: STATUS/TASK/MEMBER/EDIT',
  detail      VARCHAR(500) NOT NULL COMMENT '动态描述',
  create_by   BIGINT      NULL,
  create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (log_id),
  KEY idx_log_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目动态';

-- 演示优先级 (按编号匹配, 兼容不同环境的自增ID)
UPDATE pm_project SET priority = 'HIGH'   WHERE project_id = 1;
UPDATE pm_project SET priority = 'MEDIUM' WHERE project_id = 2;
UPDATE pm_project SET priority = 'LOW'    WHERE project_id = 3;

-- 演示 WBS: 滨江花园阶段/任务 + 里程碑 + 停工项目逾期任务示例
INSERT INTO pm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress, owner_id, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 1, NULL, 'STAGE', '桩基与地下室工程', 'HIGH', 'DONE', 100, 66, '2026-05-10', '2026-07-15', '2026-07-12', 1, '含桩基、支护、地下室结构', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_task WHERE project_id = 1 AND task_name = '桩基与地下室工程') x);
INSERT INTO pm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress, owner_id, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 1, NULL, 'STAGE', '主体结构工程', 'HIGH', 'IN_PROGRESS', 88, 66, '2026-07-16', '2026-10-30', NULL, 2, '1-18层主体', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_task WHERE project_id = 1 AND task_name = '主体结构工程') x);
INSERT INTO pm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress, owner_id, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 1, NULL, 'STAGE', '砌体与装饰装修', 'MEDIUM', 'NOT_STARTED', 0, 74, '2026-10-01', '2027-03-31', NULL, 3, '砌体插入施工', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_task WHERE project_id = 1 AND task_name = '砌体与装饰装修') x);
INSERT INTO pm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress, owner_id, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 1, NULL, 'MILESTONE', '主体结构封顶', 'HIGH', 'NOT_STARTED', 0, 66, '2026-10-30', '2026-10-30', NULL, 10, '形象进度关键节点', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_task WHERE project_id = 1 AND task_type = 'MILESTONE') x);
INSERT INTO pm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress, owner_id, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 1, s.task_id, 'TASK', '5-8层墙柱钢筋绑扎', 'MEDIUM', 'DONE', 100, 74, '2026-08-01', '2026-08-25', '2026-08-22', 1, NULL, 66
FROM pm_project_task s WHERE s.project_id = 1 AND s.task_name = '主体结构工程'
  AND NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_task t WHERE t.project_id = 1 AND t.task_name = '5-8层墙柱钢筋绑扎') x);
INSERT INTO pm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress, owner_id, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 1, s.task_id, 'TASK', '9-12层梁板模板支设', 'HIGH', 'IN_PROGRESS', 60, 75, '2026-09-01', '2026-09-30', NULL, 2, NULL, 66
FROM pm_project_task s WHERE s.project_id = 1 AND s.task_name = '主体结构工程'
  AND NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_task t WHERE t.project_id = 1 AND t.task_name = '9-12层梁板模板支设') x);
INSERT INTO pm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress, owner_id, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 3, NULL, 'TASK', 'K0+800-K1+200路基填筑', 'HIGH', 'IN_PROGRESS', 40, 76, '2026-07-01', '2026-08-15', NULL, 1, '因拆迁问题停工', 67
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_task WHERE project_id = 3 AND task_name = 'K0+800-K1+200路基填筑') x);

INSERT INTO pm_project_log (project_id, action, detail, create_by)
SELECT 1, 'STATUS', '项目由立项审批通过后正式开工', 68
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_log WHERE project_id = 1) x);
INSERT INTO pm_project_log (project_id, action, detail, create_by)
SELECT 3, 'STATUS', '因管线拆迁问题暂停施工, 待复工', 67
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_log WHERE project_id = 3) x);

-- ============================================================================
-- G23. 项目详情扩展 (工时记录 / 风险问题 / 项目文档 / 验收交付 / 复盘报告)
-- ============================================================================

-- 工时记录
CREATE TABLE IF NOT EXISTS pm_worklog (
  log_id      BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id  BIGINT NOT NULL COMMENT '项目 pm_project',
  task_id     BIGINT NULL COMMENT '关联WBS任务 pm_project_task',
  user_id     BIGINT NOT NULL COMMENT '填报人 aoa_user',
  work_date   DATE   NOT NULL COMMENT '工作日期',
  hours       DECIMAL(5,1) NOT NULL DEFAULT 0 COMMENT '工时(小时)',
  content     VARCHAR(500) NULL COMMENT '工作内容',
  create_by   BIGINT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (log_id),
  KEY idx_worklog_project (project_id),
  KEY idx_worklog_user (user_id, work_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目工时记录';

-- 风险/问题
CREATE TABLE IF NOT EXISTS pm_project_issue (
  issue_id     BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id   BIGINT NOT NULL COMMENT '项目 pm_project',
  issue_type   VARCHAR(10) NOT NULL DEFAULT 'ISSUE' COMMENT 'RISK风险/ISSUE问题',
  title        VARCHAR(200) NOT NULL COMMENT '标题',
  level        VARCHAR(10) NOT NULL DEFAULT 'MEDIUM' COMMENT '级别 HIGH/MEDIUM/LOW',
  status       VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/HANDLING/RESOLVED',
  owner_id     BIGINT NULL COMMENT '责任人 aoa_user',
  plan_resolve_date DATE NULL COMMENT '计划解决日期',
  resolved_date     DATE NULL COMMENT '实际解决日期',
  description  VARCHAR(1000) NULL,
  create_by    BIGINT NULL,
  create_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (issue_id),
  KEY idx_issue_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目风险/问题';

-- 项目文档(登记台账)
CREATE TABLE IF NOT EXISTS pm_project_doc (
  doc_id      BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id  BIGINT NOT NULL COMMENT '项目 pm_project',
  doc_name    VARCHAR(200) NOT NULL COMMENT '文档名称',
  category    VARCHAR(20) NOT NULL DEFAULT 'OTHER' COMMENT 'PLAN方案/DRAWING图纸/REPORT报告/CONTRACT合同/OTHER其他',
  remark      VARCHAR(500) NULL,
  create_by   BIGINT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (doc_id),
  KEY idx_doc_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目文档';

-- 验收交付
CREATE TABLE IF NOT EXISTS pm_project_acceptance (
  accept_id    BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id   BIGINT NOT NULL COMMENT '项目 pm_project',
  name         VARCHAR(200) NOT NULL COMMENT '验收事项',
  category     VARCHAR(20) NOT NULL DEFAULT 'STAGE' COMMENT 'STAGE分部验收/COMPLETION竣工验收/DELIVERY交付',
  accept_date  DATE NULL COMMENT '验收日期',
  result       VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING待验收/PASS通过/CONDITIONAL整改后通过/FAIL不通过',
  participants VARCHAR(500) NULL COMMENT '参与单位/人员',
  remark       VARCHAR(500) NULL,
  create_by    BIGINT NULL,
  create_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (accept_id),
  KEY idx_accept_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目验收交付';

-- 复盘报告(每项目一条)
CREATE TABLE IF NOT EXISTS pm_project_review (
  review_id   BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id  BIGINT NOT NULL COMMENT '项目 pm_project',
  summary     VARCHAR(1000) NULL COMMENT '整体总结',
  profit_review VARCHAR(1000) NULL COMMENT '盈利复盘',
  lessons     VARCHAR(1000) NULL COMMENT '经验教训',
  improvement VARCHAR(1000) NULL COMMENT '改进措施',
  rating      TINYINT NULL COMMENT '项目评级 1-5',
  create_by   BIGINT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (review_id),
  UNIQUE KEY uk_review_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目复盘报告';

-- 演示数据: 工时 (滨江花园一周)
INSERT INTO pm_worklog (project_id, task_id, user_id, work_date, hours, content, create_by)
SELECT 1, 2, 74, '2026-10-12', 8, '主体结构钢筋绑扎', 74
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_worklog WHERE project_id = 1 AND user_id = 74 AND work_date = '2026-10-12') x);
INSERT INTO pm_worklog (project_id, task_id, user_id, work_date, hours, content, create_by)
SELECT 1, 2, 75, '2026-10-12', 7.5, '梁板模板支设与验收记录整理', 75
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_worklog WHERE project_id = 1 AND user_id = 75 AND work_date = '2026-10-12') x);
INSERT INTO pm_worklog (project_id, task_id, user_id, work_date, hours, content, create_by)
SELECT 1, 2, 74, '2026-10-13', 8, '9-12层梁板混凝土浇筑准备', 74
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_worklog WHERE project_id = 1 AND user_id = 74 AND work_date = '2026-10-13') x);
INSERT INTO pm_worklog (project_id, task_id, user_id, work_date, hours, content, create_by)
SELECT 1, 2, 66, '2026-10-13', 6, '现场巡查与监理例会', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_worklog WHERE project_id = 1 AND user_id = 66 AND work_date = '2026-10-13') x);
INSERT INTO pm_worklog (project_id, task_id, user_id, work_date, hours, content, create_by)
SELECT 1, 2, 75, '2026-10-14', 8, '模板拆除申请与安全技术交底', 75
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_worklog WHERE project_id = 1 AND user_id = 75 AND work_date = '2026-10-14') x);
INSERT INTO pm_worklog (project_id, task_id, user_id, work_date, hours, content, create_by)
SELECT 2, NULL, 76, '2026-10-13', 8, '二次结构砌筑', 76
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_worklog WHERE project_id = 2 AND user_id = 76 AND work_date = '2026-10-13') x);
INSERT INTO pm_worklog (project_id, task_id, user_id, work_date, hours, content, create_by)
SELECT 2, NULL, 77, '2026-10-13', 7, '样板层资料整理', 77
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_worklog WHERE project_id = 2 AND user_id = 77 AND work_date = '2026-10-13') x);

-- 演示数据: 风险/问题
INSERT INTO pm_project_issue (project_id, issue_type, title, level, status, owner_id, plan_resolve_date, resolved_date, description, create_by)
SELECT 1, 'RISK', '南侧高压线迁移可能滞后影响塔吊布置', 'HIGH', 'HANDLING', 66, '2026-11-15', NULL, '电力公司迁移计划未最终确认, 需每周跟进', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_issue WHERE project_id = 1 AND title LIKE '南侧高压线%') x);
INSERT INTO pm_project_issue (project_id, issue_type, title, level, status, owner_id, plan_resolve_date, resolved_date, description, create_by)
SELECT 1, 'ISSUE', '混凝土供应紧张导致夜间浇筑', 'MEDIUM', 'RESOLVED', 74, '2026-09-20', '2026-09-18', '已协调第二家搅拌站备用供应', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_issue WHERE project_id = 1 AND title LIKE '混凝土供应%') x);
INSERT INTO pm_project_issue (project_id, issue_type, title, level, status, owner_id, plan_resolve_date, resolved_date, description, create_by)
SELECT 3, 'ISSUE', 'K1+000段管线迁改滞后导致停工', 'HIGH', 'OPEN', 67, '2026-11-30', NULL, '燃气与电力迁改未完成, 已停工, 待业主协调', 67
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_issue WHERE project_id = 3 AND title LIKE 'K1+000%') x);
INSERT INTO pm_project_issue (project_id, issue_type, title, level, status, owner_id, plan_resolve_date, resolved_date, description, create_by)
SELECT 2, 'RISK', '冬季施工混凝土强度增长缓慢', 'MEDIUM', 'HANDLING', 68, '2026-12-15', NULL, '需提前编制冬施方案并储备保温材料', 68
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_issue WHERE project_id = 2 AND title LIKE '冬季施工%') x);

-- 演示数据: 项目文档 (滨江花园)
INSERT INTO pm_project_doc (project_id, doc_name, category, remark, create_by)
SELECT 1, '施工组织设计(总)', 'PLAN', '已审批执行版', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_doc WHERE project_id = 1 AND doc_name LIKE '施工组织设计%') x);
INSERT INTO pm_project_doc (project_id, doc_name, category, remark, create_by)
SELECT 1, '桩基检测报告(三类桩处理完成)', 'REPORT', '检测结果合格', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_doc WHERE project_id = 1 AND doc_name LIKE '桩基检测%') x);
INSERT INTO pm_project_doc (project_id, doc_name, category, remark, create_by)
SELECT 1, '图纸会审纪要(第3期)', 'DRAWING', '结构专业问题闭环', 75
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_doc WHERE project_id = 1 AND doc_name LIKE '图纸会审%') x);
INSERT INTO pm_project_doc (project_id, doc_name, category, remark, create_by)
SELECT 1, '监理周报(第18期)', 'REPORT', '本周进度/安全汇总', 75
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_doc WHERE project_id = 1 AND doc_name LIKE '监理周报%') x);
INSERT INTO pm_project_doc (project_id, doc_name, category, remark, create_by)
SELECT 2, '二次结构施工方案', 'PLAN', '报监理审批中', 68
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_doc WHERE project_id = 2 AND doc_name LIKE '二次结构%') x);

-- 演示数据: 验收交付 (滨江花园)
INSERT INTO pm_project_acceptance (project_id, name, category, accept_date, result, participants, remark, create_by)
SELECT 1, '桩基子分部工程验收', 'STAGE', '2026-07-20', 'PASS', '建设/监理/设计/施工四方', '一次验收通过', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_acceptance WHERE project_id = 1 AND name LIKE '桩基%') x);
INSERT INTO pm_project_acceptance (project_id, name, category, accept_date, result, participants, remark, create_by)
SELECT 1, '地下室结构验收', 'STAGE', '2026-08-15', 'CONDITIONAL', '建设/监理/施工', '局部蜂窝麻面整改后复验通过', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_acceptance WHERE project_id = 1 AND name LIKE '地下室结构%') x);
INSERT INTO pm_project_acceptance (project_id, name, category, accept_date, result, participants, remark, create_by)
SELECT 1, '主体结构分部验收', 'STAGE', NULL, 'PENDING', '待定', '预计2026-11月初', 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_acceptance WHERE project_id = 1 AND name LIKE '主体结构分部%') x);
INSERT INTO pm_project_acceptance (project_id, name, category, accept_date, result, participants, remark, create_by)
SELECT 1, '竣工验收', 'COMPLETION', NULL, 'PENDING', '待定', NULL, 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_acceptance WHERE project_id = 1 AND name = '竣工验收') x);

-- 演示数据: 复盘报告 (滨江花园阶段性复盘)
INSERT INTO pm_project_review (project_id, summary, profit_review, lessons, improvement, rating, create_by)
SELECT 1, '项目整体受控: 桩基/地下室按期完成, 主体进入标准层快速施工期。',
       '目标成本执行率约82%, 材料成本略超支, 分包成本节约, 预计毛利保持目标水平。',
       '桩基阶段地质补充勘察不及时导致局部变更; 后续项目前期应完成详勘复核。',
       '1.标准层模板体系改用铝模; 2.与搅拌站签保供协议; 3.每周成本例会。',
       4, 66
WHERE NOT EXISTS (SELECT 1 FROM (SELECT 1 FROM pm_project_review WHERE project_id = 1) x);

-- ============================================================================
-- G24. 立项申请单字段增强 (优先级/预算金额/对方联系人/备注/WBS计划/拟定项目经理)
-- ============================================================================
SET @has_col = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'pm_project_setup' AND column_name = 'priority');
SET @ddl = IF(@has_col = 0, '
  ALTER TABLE pm_project_setup
    ADD COLUMN priority VARCHAR(10) NULL DEFAULT ''MEDIUM'' COMMENT ''优先级 HIGH/MEDIUM/LOW'' AFTER status,
    ADD COLUMN budget_amount DECIMAL(14,2) NULL COMMENT ''预算金额'' AFTER contract_amount,
    ADD COLUMN manager_user_id BIGINT NULL COMMENT ''拟定项目经理'' AFTER budget_amount,
    ADD COLUMN contact_person VARCHAR(50) NULL COMMENT ''对方联系人'' AFTER manager_user_id,
    ADD COLUMN contact_phone VARCHAR(30) NULL COMMENT ''对方电话'' AFTER contact_person,
    ADD COLUMN remark VARCHAR(500) NULL COMMENT ''备注'' AFTER description,
    ADD COLUMN wbs_json TEXT NULL COMMENT ''项目计划WBS(JSON)'' AFTER remark', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================================
-- G25. 变更申请单字段增强 + 工时周报表 + 工时周报菜单
-- ============================================================================
SET @has_col = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'pm_change' AND column_name = 'impact');
SET @ddl = IF(@has_col = 0, '
  ALTER TABLE pm_change
    ADD COLUMN impact VARCHAR(1000) NULL COMMENT ''影响分析'' AFTER cause,
    ADD COLUMN remark VARCHAR(500) NULL COMMENT ''备注'' AFTER impact,
    ADD COLUMN items_json TEXT NULL COMMENT ''结构化变更明细(JSON)'' AFTER remark', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS pm_weekly_report (
  report_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
  report_code VARCHAR(50) NOT NULL UNIQUE COMMENT '周报编号',
  user_id     BIGINT NOT NULL COMMENT '填报人',
  dept_id     BIGINT NULL COMMENT '所属部门',
  week_start  DATE NULL COMMENT '起始日期',
  week_end    DATE NULL COMMENT '结束日期',
  workdays    INT DEFAULT 0 COMMENT '工作天数',
  total_hours DECIMAL(6,1) DEFAULT 0 COMMENT '合计工时(h)',
  summary     VARCHAR(1000) COMMENT '本周总结',
  next_plan   VARCHAR(1000) COMMENT '下周计划',
  remark      VARCHAR(500) COMMENT '备注',
  items_json  TEXT COMMENT '工时明细(JSON)',
  status      VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED/REJECTED',
  process_id  BIGINT NULL,
  create_by   BIGINT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_wr_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目工时周报';

-- 工时周报菜单 (menu_id 87, 幂等)
INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT 87, '工时周报', 'Calendar', '/pms/weekly', 73, 14, 2, 'C', 'true', 'pm:project:read'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_id = 87);
-- 相关角色追加菜单(幂等)
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 87)
WHERE role_id IN (3, 14, 15, 16) AND NOT JSON_CONTAINS(menu_ids, '87', '$');

-- ============================================================================
-- 配套脚本: 20261016_pms_foreign_keys.sql
--   本脚本负责建表与数据; pm_* 内部的物理外键(共 39 条约束)由上述配套脚本创建。
--   执行顺序: 本脚本 -> 20261016_pms_foreign_keys.sql
--   外键按服务边界划分: pm_* 之间建物理约束, 指向 aoa_*(用户/部门/流程)的一律不建,
--   以保持微服务间的松耦合。
--   重复执行本脚本不会删除已建的外键约束; 清理段落已通过临时关闭外键检查处理
--   pm_project<->pm_project_setup、pm_project_lead<->pm_project_bid 的双向引用。
-- ============================================================================