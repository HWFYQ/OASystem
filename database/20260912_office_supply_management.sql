-- 办公用品类别与库存管理（MySQL 8.x，可重复执行）
-- 业务权限仅授予 ADMIN_SPECIALIST（行政专员）功能角色。

CREATE TABLE IF NOT EXISTS `aoa_office_supply_category` (
  `category_id` BIGINT NOT NULL AUTO_INCREMENT,
  `category_name` VARCHAR(80) NOT NULL,
  `category_code` VARCHAR(40) NOT NULL,
  `sort_order` INT NOT NULL DEFAULT 0,
  `enabled` TINYINT NOT NULL DEFAULT 1,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`category_id`),
  UNIQUE KEY `uk_supply_category_code` (`category_code`),
  UNIQUE KEY `uk_supply_category_name` (`category_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='办公用品类别';

CREATE TABLE IF NOT EXISTS `aoa_office_supply` (
  `supply_id` BIGINT NOT NULL AUTO_INCREMENT,
  `supply_name` VARCHAR(120) NOT NULL,
  `supply_code` VARCHAR(60) NOT NULL,
  `category_id` BIGINT NOT NULL,
  `management_type` VARCHAR(20) NOT NULL DEFAULT 'CONSUMABLE' COMMENT 'CONSUMABLE/ASSET',
  `specification` VARCHAR(160) DEFAULT NULL,
  `unit` VARCHAR(20) NOT NULL DEFAULT '件',
  `reference_price` DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  `stock_quantity` INT NOT NULL DEFAULT 0,
  `minimum_stock` INT NOT NULL DEFAULT 0,
  `converted_asset` TINYINT NOT NULL DEFAULT 0,
  `image_url` VARCHAR(500) DEFAULT NULL,
  `remark` VARCHAR(500) DEFAULT NULL,
  `is_deleted` TINYINT NOT NULL DEFAULT 0,
  `create_by` BIGINT DEFAULT NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` BIGINT DEFAULT NULL,
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`supply_id`),
  UNIQUE KEY `uk_supply_code` (`supply_code`),
  KEY `idx_supply_category` (`category_id`),
  KEY `idx_supply_stock` (`stock_quantity`,`minimum_stock`),
  CONSTRAINT `fk_supply_category` FOREIGN KEY (`category_id`) REFERENCES `aoa_office_supply_category` (`category_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='办公用品';

CREATE TABLE IF NOT EXISTS `aoa_office_supply_stock_log` (
  `stock_log_id` BIGINT NOT NULL AUTO_INCREMENT,
  `supply_id` BIGINT NOT NULL,
  `change_type` VARCHAR(20) NOT NULL COMMENT 'INBOUND/OUTBOUND/ADJUST',
  `quantity` INT NOT NULL,
  `before_quantity` INT NOT NULL,
  `after_quantity` INT NOT NULL,
  `remark` VARCHAR(500) DEFAULT NULL,
  `operator_id` BIGINT DEFAULT NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`stock_log_id`),
  KEY `idx_supply_stock_log` (`supply_id`,`create_time`),
  CONSTRAINT `fk_stock_log_supply` FOREIGN KEY (`supply_id`) REFERENCES `aoa_office_supply` (`supply_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='办公用品库存变更记录';

INSERT INTO `aoa_office_supply_category` (`category_name`,`category_code`,`sort_order`,`enabled`) VALUES
  ('文具类','STATIONERY',1,1),
  ('打印耗材','PRINTING',2,1),
  ('生活用品','LIFE',3,1),
  ('电脑办公','COMPUTER',4,1),
  ('办公设备/电器','EQUIPMENT',5,1),
  ('财务用品','FINANCE',6,1)
ON DUPLICATE KEY UPDATE `category_name`=VALUES(`category_name`), `sort_order`=VALUES(`sort_order`), `enabled`=VALUES(`enabled`);

INSERT INTO `aoa_office_supply`
  (`supply_name`,`supply_code`,`category_id`,`management_type`,`specification`,`unit`,`reference_price`,`stock_quantity`,`minimum_stock`,`converted_asset`,`remark`)
SELECT v.supply_name, v.supply_code, c.category_id, v.management_type, v.specification, v.unit,
       v.reference_price, v.stock_quantity, v.minimum_stock, v.converted_asset, v.remark
FROM (
  SELECT 'A4复印纸' supply_name,'ST-0001' supply_code,'STATIONERY' category_code,'CONSUMABLE' management_type,'80g 500张/包' specification,'包' unit,28.00 reference_price,120 stock_quantity,20 minimum_stock,0 converted_asset,'日常打印用纸' remark
  UNION ALL SELECT '黑色签字笔','ST-0002','STATIONERY','CONSUMABLE','0.5mm','支',2.50,300,50,0,'办公书写'
  UNION ALL SELECT '文件夹','ST-0003','STATIONERY','CONSUMABLE','A4 双夹','个',8.80,80,15,0,'资料归档'
  UNION ALL SELECT '激光打印机硒鼓','PR-0001','PRINTING','CONSUMABLE','适配HP M403','个',680.00,12,3,0,'打印耗材'
  UNION ALL SELECT '饮用水','LI-0001','LIFE','CONSUMABLE','550ml x 24瓶','箱',36.00,40,8,0,'会议及日常饮用'
  UNION ALL SELECT '无线键盘','PC-0001','COMPUTER','ASSET','办公标准款','套',169.00,18,3,1,'固定资产类设备'
  UNION ALL SELECT '无线鼠标','PC-0002','COMPUTER','ASSET','2.4G 无线','个',89.00,26,5,1,'固定资产类设备'
  UNION ALL SELECT '订书机','EQ-0001','EQUIPMENT','CONSUMABLE','标准办公型','个',25.00,35,8,0,'办公设备'
  UNION ALL SELECT '财务凭证装订机','FN-0001','FINANCE','ASSET','自动装订型','台',1299.00,3,1,1,'财务部专用设备'
) v
JOIN `aoa_office_supply_category` c ON c.category_code = v.category_code
ON DUPLICATE KEY UPDATE `supply_name`=VALUES(`supply_name`), `category_id`=VALUES(`category_id`),
  `management_type`=VALUES(`management_type`), `specification`=VALUES(`specification`), `unit`=VALUES(`unit`),
  `reference_price`=VALUES(`reference_price`), `minimum_stock`=VALUES(`minimum_stock`), `converted_asset`=VALUES(`converted_asset`),
  `remark`=VALUES(`remark`), `is_deleted`=0;

INSERT INTO `aoa_permission` (`permission_code`,`permission_name`,`module`,`description`) VALUES
  ('office:supply:read','查看办公用品','office','查询办公用品与库存'),
  ('office:supply:create','新增办公用品','office','创建办公用品档案'),
  ('office:supply:update','编辑办公用品','office','编辑办公用品档案'),
  ('office:supply:delete','删除办公用品','office','删除办公用品档案'),
  ('office:supply:import','导入办公用品','office','批量导入办公用品'),
  ('office:supply:export','导出办公用品','office','导出办公用品清单'),
  ('office:supply:stock','办公用品入库','office','登记办公用品入库'),
  ('office:supply:category','管理办公用品类别','office','维护办公用品类别')
ON DUPLICATE KEY UPDATE `permission_name`=VALUES(`permission_name`), `module`=VALUES(`module`), `description`=VALUES(`description`);

INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id,p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code='ADMIN_SPECIALIST' AND p.permission_code LIKE 'office:supply:%';

SET @office_menu_id = (SELECT COALESCE(MAX(menu_id),0)+1 FROM `aoa_sys_menu` m);
INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT @office_menu_id,'办公用品类别','Goods','system/office-supplies',2,8,2,'MENU','true','office:supply:read'
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url`='system/office-supplies');
SET @office_menu_id = (SELECT menu_id FROM `aoa_sys_menu` WHERE `menu_url`='system/office-supplies' LIMIT 1);
UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @office_menu_id)
WHERE r.role_code='ADMIN_SPECIALIST' AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@office_menu_id AS JSON), '$');
