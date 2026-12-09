-- ============================================================
-- OA 全局桌宠：宠物偏好 + 动作审计
-- 遵循 oa-cloud-ai 的 JdbcTemplate 风格，表前缀 aoa_
-- ============================================================

-- 桌宠偏好（一个用户一条）
CREATE TABLE IF NOT EXISTS aoa_pet_profile (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id BIGINT NOT NULL COMMENT '用户ID',
  pet_name VARCHAR(64) DEFAULT '小鲸' COMMENT '宠物昵称',
  skin VARCHAR(32) DEFAULT 'dsh' COMMENT '形象皮肤标识',
  enabled TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用 0关闭 1开启',
  sound_on TINYINT NOT NULL DEFAULT 0 COMMENT '语音朗读开关',
  quiet_begin VARCHAR(8) DEFAULT '22:00' COMMENT '免打扰开始时间 HH:mm',
  quiet_end VARCHAR(8) DEFAULT '08:00' COMMENT '免打扰结束时间 HH:mm',
  pos_x INT DEFAULT NULL COMMENT '折叠态横坐标',
  pos_y INT DEFAULT NULL COMMENT '折叠态纵坐标',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_pet_profile_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='OA桌宠用户偏好';

-- 桌宠动作审计（写操作留痕）
CREATE TABLE IF NOT EXISTS aoa_pet_action_log (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id BIGINT NOT NULL COMMENT '用户ID',
  intent VARCHAR(64) NOT NULL COMMENT '意图编码',
  params_json TEXT COMMENT '动作参数JSON',
  confirmed TINYINT NOT NULL DEFAULT 0 COMMENT '是否用户确认 0否 1是',
  result VARCHAR(32) DEFAULT '' COMMENT '执行结果 SUCCESS/FAIL/REJECT',
  message VARCHAR(500) DEFAULT '' COMMENT '结果说明',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_pet_action_user_time (user_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='OA桌宠动作审计日志';
