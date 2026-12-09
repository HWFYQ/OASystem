-- 研发部各组职位治理（2026-11-02）
-- 问题：产品/前端/后端/测试/运维各组员工仍挂工程项目的职位（项目经理/施工员/资料员/安全员/材料员）。
-- 动作：1) 给各组建研发职位（组长+工程师）；2) 现有人员按组归位；3) 每组补普通员工。
-- 说明：只动职位(position)，不动角色(role)——研发项目经理等角色是权限口径，改动会影响项目操作权限。
-- 可重复执行：职位按 name+dept 判重，员工按 user_name 判重。
USE oasys;

-- ==================== 1. 新增各组职位 ====================
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '产品助理', 6, '协助产品经理进行需求整理、竞品调研与产品文档', 19, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='产品助理' AND dept_id=19);
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '前端组长', 5, '负责前端技术方案与代码质量', 20, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='前端组长' AND dept_id=20);
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '前端工程师', 6, '负责前端页面与交互功能开发', 20, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='前端工程师' AND dept_id=20);
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '后端组长', 5, '负责后端服务设计与接口质量', 21, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='后端组长' AND dept_id=21);
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '后端工程师', 6, '负责服务端接口与业务逻辑开发', 21, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='后端工程师' AND dept_id=21);
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '测试组长', 5, '负责测试方案制定与质量把关', 22, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='测试组长' AND dept_id=22);
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '运维组长', 5, '负责部署方案与线上环境治理', 23, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='运维组长' AND dept_id=23);
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '运维工程师', 6, '负责环境维护、发布与监控告警', 23, NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='运维工程师' AND dept_id=23);

-- 职位变量（产品经理=15、测试工程师=17 沿用研发部既有职位）
SET @pos_pm      = (SELECT position_id FROM aoa_position WHERE name='产品经理' LIMIT 1);
SET @pos_pa      = (SELECT position_id FROM aoa_position WHERE name='产品助理' AND dept_id=19);
SET @pos_fe_lead = (SELECT position_id FROM aoa_position WHERE name='前端组长' AND dept_id=20);
SET @pos_fe      = (SELECT position_id FROM aoa_position WHERE name='前端工程师' AND dept_id=20);
SET @pos_be_lead = (SELECT position_id FROM aoa_position WHERE name='后端组长' AND dept_id=21);
SET @pos_be      = (SELECT position_id FROM aoa_position WHERE name='后端工程师' AND dept_id=21);
SET @pos_qa_lead = (SELECT position_id FROM aoa_position WHERE name='测试组长' AND dept_id=22);
SET @pos_qa      = (SELECT position_id FROM aoa_position WHERE name='测试工程师' LIMIT 1);
SET @pos_ops_lead= (SELECT position_id FROM aoa_position WHERE name='运维组长' AND dept_id=23);
SET @pos_ops     = (SELECT position_id FROM aoa_position WHERE name='运维工程师' AND dept_id=23);

-- ==================== 2. 现有人员按组归位 ====================
-- 产品组：张宏(组长/产品经理)、陈立、苏娜
UPDATE aoa_user SET position_id=@pos_pm      WHERE user_id=66;
UPDATE aoa_user SET position_id=@pos_pa      WHERE user_id IN (68,77);
-- 前端组：杨浩(组长)、邓浩然、傅思远
UPDATE aoa_user SET position_id=@pos_fe_lead WHERE user_id=74;
UPDATE aoa_user SET position_id=@pos_fe      WHERE user_id IN (82,83);
-- 后端组：李伟(组长)、赵凯、陆强
UPDATE aoa_user SET position_id=@pos_be_lead WHERE user_id=67;
UPDATE aoa_user SET position_id=@pos_be      WHERE user_id IN (73,75);
-- 测试组：马晓东(组长)、韩冰、田宇、秦朗
UPDATE aoa_user SET position_id=@pos_qa_lead WHERE user_id=72;
UPDATE aoa_user SET position_id=@pos_qa      WHERE user_id IN (76,79,84);
-- 运维组：郭建(组长)、吴军、沈峰
UPDATE aoa_user SET position_id=@pos_ops_lead WHERE user_id=71;
UPDATE aoa_user SET position_id=@pos_ops      WHERE user_id IN (78,85);

-- ==================== 3. 补充普通员工（每组 1~2 人，角色=普通员工） ====================
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, user_isoffice, employment_type, account_status, registration_status, user_jointime)
SELECT 'wangmengyao','E20019','123456','王梦瑶','女',3,19,@pos_pa,'13800000078',1,'REGULAR','ACTIVE',1,NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='wangmengyao');
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, user_isoffice, employment_type, account_status, registration_status, user_jointime)
SELECT 'lishihan','E20020','123456','李诗涵','女',3,19,@pos_pa,'13800000079',1,'REGULAR','ACTIVE',1,NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='lishihan');
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, user_isoffice, employment_type, account_status, registration_status, user_jointime)
SELECT 'liuyiming','E20021','123456','刘一鸣','男',3,20,@pos_fe,'13800000080',1,'REGULAR','ACTIVE',1,NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='liuyiming');
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, user_isoffice, employment_type, account_status, registration_status, user_jointime)
SELECT 'zhouzimo','E20022','123456','周子墨','男',3,20,@pos_fe,'13800000081',1,'REGULAR','ACTIVE',1,NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='zhouzimo');
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, user_isoffice, employment_type, account_status, registration_status, user_jointime)
SELECT 'sunhaoran','E20023','123456','孙浩然','男',3,21,@pos_be,'13800000082',1,'REGULAR','ACTIVE',1,NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='sunhaoran');
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, user_isoffice, employment_type, account_status, registration_status, user_jointime)
SELECT 'zhengyunfan','E20024','123456','郑云帆','男',3,21,@pos_be,'13800000083',1,'REGULAR','ACTIVE',1,NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='zhengyunfan');
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, user_isoffice, employment_type, account_status, registration_status, user_jointime)
SELECT 'linxiaotong','E20025','123456','林晓彤','女',3,22,@pos_qa,'13800000084',1,'REGULAR','ACTIVE',1,NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='linxiaotong');
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, user_isoffice, employment_type, account_status, registration_status, user_jointime)
SELECT 'heyuxin','E20026','123456','何雨欣','女',3,22,@pos_qa,'13800000085',1,'REGULAR','ACTIVE',1,NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='heyuxin');
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id, user_mobile, user_isoffice, employment_type, account_status, registration_status, user_jointime)
SELECT 'gaozihao','E20027','123456','高子豪','男',3,23,@pos_ops,'13800000086',1,'REGULAR','ACTIVE',1,NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='gaozihao');
