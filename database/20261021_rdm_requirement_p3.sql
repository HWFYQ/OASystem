-- =====================================================================
-- 研发需求管理 P3：需求基线 / 需求模板库 / 批量操作 / 需求评论 / 缺陷闭环统计
-- 幂等，可重复执行
-- =====================================================================
USE oasys;

-- ---------------------------------------------------------------- 1) 需求基线
-- 基线是"当时答应做哪些需求"的冻结记录，用来事后回答"我们是不是做多了/做少了"
CREATE TABLE IF NOT EXISTS rdm_requirement_baseline (
    baseline_id    BIGINT       NOT NULL AUTO_INCREMENT,
    baseline_code  VARCHAR(50)  NOT NULL COMMENT '基线编号 BL20260001',
    project_id     BIGINT       NOT NULL,
    iteration_id   BIGINT       NULL COMMENT '为空表示按整个项目冻结',
    name           VARCHAR(200) NOT NULL COMMENT '基线名称',
    remark         VARCHAR(500) NULL,
    req_count      INT          NOT NULL DEFAULT 0 COMMENT '冻结的需求数量',
    create_by      BIGINT       NULL,
    create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (baseline_id),
    UNIQUE KEY uk_baseline_code (baseline_code),
    KEY idx_baseline_project (project_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '需求基线';

-- 基线明细：冻结那一刻需求长什么样
CREATE TABLE IF NOT EXISTS rdm_requirement_baseline_item (
    item_id        BIGINT       NOT NULL AUTO_INCREMENT,
    baseline_id    BIGINT       NOT NULL,
    requirement_id BIGINT       NOT NULL,
    req_code       VARCHAR(50)  NULL,
    title          VARCHAR(200) NULL,
    req_type       VARCHAR(20)  NULL,
    priority       VARCHAR(20)  NULL,
    status         VARCHAR(20)  NULL,
    owner_id       BIGINT       NULL,
    plan_finish    DATE         NULL,
    criteria       VARCHAR(1000) NULL,
    PRIMARY KEY (item_id),
    UNIQUE KEY uk_baseline_item (baseline_id, requirement_id),
    KEY idx_baseline_item_req (requirement_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '需求基线明细';

-- ---------------------------------------------------------------- 2) 需求模板库
CREATE TABLE IF NOT EXISTS rdm_requirement_template (
    template_id    BIGINT       NOT NULL AUTO_INCREMENT,
    template_code  VARCHAR(50)  NOT NULL COMMENT '模板编号 TPL20260001',
    name           VARCHAR(200) NOT NULL COMMENT '模板名称',
    req_type       VARCHAR(20)  NOT NULL DEFAULT 'FUNC' COMMENT 'FUNC/PERF/TECH/INTERFACE',
    priority       VARCHAR(20)  NOT NULL DEFAULT 'MEDIUM' COMMENT 'HIGH/MEDIUM/LOW',
    source         VARCHAR(30)  NOT NULL DEFAULT 'INTERNAL' COMMENT 'CUSTOMER/INTERNAL/COMPETITOR/REGULATION',
    title_tpl      VARCHAR(200) NULL COMMENT '标题范式',
    description    VARCHAR(2000) NULL COMMENT '需求描述（可含富文本）',
    criteria       VARCHAR(1000) NULL COMMENT '验收标准（可含富文本）',
    use_count      INT          NOT NULL DEFAULT 0 COMMENT '被套用次数',
    create_by      BIGINT       NULL,
    create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (template_id),
    UNIQUE KEY uk_template_code (template_code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '需求模板库';

-- ---------------------------------------------------------------- 3) 需求评论
CREATE TABLE IF NOT EXISTS rdm_requirement_comment (
    comment_id     BIGINT       NOT NULL AUTO_INCREMENT,
    requirement_id BIGINT       NOT NULL,
    content        VARCHAR(1000) NOT NULL,
    at_user_ids    VARCHAR(200) NULL COMMENT '被 @ 的用户ID，逗号分隔',
    create_by      BIGINT       NULL,
    create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (comment_id),
    KEY idx_comment_req (requirement_id, create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '需求评论';

-- ---------------------------------------------------------------- 4) 权限码
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT v.code, v.name, 'rdm', v.remark FROM (
    SELECT 'rdm:requirement:baseline' AS code, '需求基线' AS name, '冻结需求范围并做基线对比' AS remark
    UNION ALL SELECT 'rdm:requirement:template', '需求模板库', '需求模板的创建与套用'
    UNION ALL SELECT 'rdm:requirement:batch', '需求批量操作', '批量指派/改优先级/推进状态'
    UNION ALL SELECT 'rdm:requirement:comment', '需求评论', '在需求下评论并 @ 他人'
) v
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission p WHERE p.permission_code = v.code);

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r
JOIN aoa_permission p ON p.permission_code IN
    ('rdm:requirement:baseline', 'rdm:requirement:template',
     'rdm:requirement:batch', 'rdm:requirement:comment')
WHERE r.role_id IN (14, 15, 16, 19)
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

-- ---------------------------------------------------------------- 5) 预置需求模板
INSERT INTO rdm_requirement_template (template_code, name, req_type, priority, source, title_tpl, description, criteria, create_by)
SELECT v.code, v.name, v.req_type, v.priority, 'INTERNAL', v.title_tpl, v.description, v.criteria, 15
FROM (
    SELECT 'TPL20260001' AS code, '功能需求-标准' AS name, 'FUNC' AS req_type, 'MEDIUM' AS priority,
           '【功能】{功能名称}' AS title_tpl,
           '<p><b>需求背景：</b></p><p><b>目标用户：</b></p><p><b>业务流程：</b></p>' AS description,
           '<p>1. 主流程可走通</p><p>2. 异常场景有明确提示</p>' AS criteria
    UNION ALL SELECT 'TPL20260002', '接口需求-对外', 'INTERFACE', 'MEDIUM',
           '【接口】{接口名称}',
           '<p><b>接口用途：</b></p><p><b>调用方：</b></p><p><b>出入参约定：</b></p><p><b>幂等与限流：</b></p>',
           '<p>1. 出入参与文档一致</p><p>2. 异常码完整</p><p>3. 压测达标</p>'
    UNION ALL SELECT 'TPL20260003', '性能需求-优化', 'PERF', 'HIGH',
           '【性能】{场景名称}',
           '<p><b>当前指标：</b></p><p><b>目标指标：</b></p><p><b>压测场景：</b></p>',
           '<p>1. 目标场景下 P95 达标</p><p>2. 资源占用在阈值内</p>'
    UNION ALL SELECT 'TPL20260004', '技术需求-重构', 'TECH', 'LOW',
           '【技术】{模块名称}重构',
           '<p><b>现状问题：</b></p><p><b>重构范围：</b></p><p><b>影响面与回滚方案：</b></p>',
           '<p>1. 原有功能回归通过</p><p>2. 无新增缺陷</p>'
) v
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_template t WHERE t.template_code = v.code);

-- ---------------------------------------------------------------- 6) 缺陷归属到需求
-- 缺陷闭环统计的前提：缺陷得知道自己从哪个需求来的。
-- 已交付的需求留着没关掉的缺陷（典型：文档预览的乱码），才看得出闭环率不是个摆设。
-- 幂等：只补 requirement_id 还为空的，且要求同项目，避免跨项目错配。
UPDATE rdm_bug b
JOIN rdm_requirement r ON r.project_id = b.project_id
    AND r.req_code = CASE b.bug_code
        WHEN 'BUG-2026-001' THEN 'REQ-2026-001'
        WHEN 'BUG-2026-002' THEN 'REQ-2026-005'
        WHEN 'BUG-2026-003' THEN 'REQ-2026-005'
        WHEN 'BUG-2026-004' THEN 'REQ-2026-003'
        WHEN 'BUG-2026-005' THEN 'REQ-2026-004'
        WHEN 'BUG-2026-006' THEN 'REQ-2026-008'
        WHEN 'BUG-2026-007' THEN 'REQ-2026-008'
        WHEN 'BUG-2026-008' THEN 'REQ-2026-010'
        WHEN 'BUG-2026-009' THEN 'REQ-2026-011'
    END
SET b.requirement_id = r.requirement_id, b.iteration_id = r.iteration_id
WHERE b.requirement_id IS NULL
  AND b.bug_code IN ('BUG-2026-001', 'BUG-2026-002', 'BUG-2026-003', 'BUG-2026-004', 'BUG-2026-005',
                     'BUG-2026-006', 'BUG-2026-007', 'BUG-2026-008', 'BUG-2026-009');
