-- 数据大屏「运营地图」：部门所在地区（MySQL 8.x，可重复执行）
-- 背景：大屏中间要一张按地区聚合的地图（人数 / 流程量 / 在审量 / 办结量），
--       系统此前没有任何地域字段（aoa_user.user_address、user_lastip 均为空，
--       aoa_dept 只有 dept_floor 楼层），因此在部门上补一个「所在地区」，
--       员工通过所属部门归属地区参与地区统计，避免每人维护一份冗余的地域。

-- 1. 部门所在地区（取值与前端地图 GeoJSON 的省份名保持一致）
SET @has_region := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_dept' AND COLUMN_NAME = 'region'
);
SET @ddl := IF(@has_region = 0,
  'ALTER TABLE `aoa_dept` ADD COLUMN `region` varchar(64) DEFAULT NULL COMMENT ''所在地区(省份)'' AFTER `dept_email`',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. 地区初始化（示例办公地分布；上线时按实际分支机构/办公地维护即可）
UPDATE `aoa_dept` SET `region` = '北京市'   WHERE `dept_id` = 1;  -- 总经办
UPDATE `aoa_dept` SET `region` = '广东省'   WHERE `dept_id` = 2;  -- 研发部
UPDATE `aoa_dept` SET `region` = '上海市'   WHERE `dept_id` = 3;  -- 财务部
UPDATE `aoa_dept` SET `region` = '浙江省'   WHERE `dept_id` = 4;  -- 市场部
UPDATE `aoa_dept` SET `region` = '江苏省'   WHERE `dept_id` = 5;  -- 人事部
UPDATE `aoa_dept` SET `region` = '四川省'   WHERE `dept_id` = 8;  -- 销售部
UPDATE `aoa_dept` SET `region` = '湖北省'   WHERE `dept_id` = 9;  -- 业务部
UPDATE `aoa_dept` SET `region` = '陕西省'   WHERE `dept_id` = 10; -- 行政部

-- 3. 未维护地区的部门统一兜底，避免地图上出现空白区域归属不明
UPDATE `aoa_dept` SET `region` = '北京市' WHERE `region` IS NULL OR `region` = '';
