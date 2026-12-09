-- ============================================
-- 人脸打卡
--   1) aoa_user_face               员工人脸底库
--   2) aoa_attendance_face_log     人脸校验流水（每次打卡一条）
--   3) aoa_attends                 增加上下班人脸冗余列（列表展示用）
--   4) aoa_attendance_setting      增加人脸配置项（同 aoa_attendance_setting 的 location_* 用法）
-- 幂等：可重复执行
-- ============================================

USE `oasys`;

-- ---------- 1. 员工人脸底库 ----------
CREATE TABLE IF NOT EXISTS `aoa_user_face` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`         BIGINT       NOT NULL COMMENT '用户ID',
  `face_image_path` VARCHAR(255) DEFAULT NULL COMMENT '底图路径（复用现有文件服务），争议复核用；可为空只存特征',
  `face_feature`    MEDIUMBLOB   DEFAULT NULL COMMENT '人脸特征二进制；字节数随算法而变，不可跨算法使用',
  `algorithm`       VARCHAR(32)  NOT NULL DEFAULT 'DEFAULT' COMMENT '特征提取算法+版本；升级后需重新录入',
  `provider`        VARCHAR(20)  NOT NULL DEFAULT 'BROWSER' COMMENT 'BROWSER/ARCSOFT/COMPREFACE',
  `status`          TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用（停用后该员工走纯位置打卡）',
  `fail_count`      INT          NOT NULL DEFAULT 0 COMMENT '连续比对失败次数，用于限流',
  `last_fail_time`  DATETIME     DEFAULT NULL COMMENT '最近一次失败时间',
  `create_by`       BIGINT       DEFAULT NULL,
  `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`       BIGINT       DEFAULT NULL,
  `update_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_face_user` (`user_id`),
  KEY `idx_face_algo` (`algorithm`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='员工人脸底库（敏感个人信息）';

-- ---------- 2. 人脸校验流水 ----------
CREATE TABLE IF NOT EXISTS `aoa_attendance_face_log` (
  `log_id`      BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT       NOT NULL COMMENT '被校验用户',
  `attend_date` DATE         NOT NULL COMMENT '考勤日期',
  `punch_type`  VARCHAR(10)  DEFAULT NULL COMMENT 'AM 上班 / PM 下班',
  `verified`    TINYINT      NOT NULL DEFAULT 0 COMMENT '1通过 0未通过',
  `similarity`  DECIMAL(5,4) DEFAULT NULL COMMENT '相似度（0~1），留存审计',
  `threshold`   DECIMAL(4,3) DEFAULT NULL COMMENT '当次生效阈值（阈值可能被改过，需留痕）',
  `liveness`    TINYINT      DEFAULT NULL COMMENT '活体是否通过：1通过 0未通过 NULL未做活体',
  `quality`     DECIMAL(5,4) DEFAULT NULL COMMENT '图像质量分（0~1）',
  `provider`    VARCHAR(20)  DEFAULT NULL COMMENT '本次使用的识别方案',
  `elapsed_ms`  INT          DEFAULT NULL COMMENT '校验耗时（毫秒），便于排查性能',
  `message`     VARCHAR(200) DEFAULT NULL COMMENT '未通过原因',
  `image_path`  VARCHAR(255) DEFAULT NULL COMMENT '打卡现场图（按保留天数到期清理）',
  `ip`          VARCHAR(64)  DEFAULT NULL COMMENT '来源IP',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`log_id`),
  KEY `idx_face_log_user` (`user_id`, `attend_date`),
  KEY `idx_face_log_date` (`attend_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='人脸打卡校验流水';

-- ---------- 3. aoa_attends 增加人脸冗余列 ----------
-- 上班卡：是否通过人脸校验
SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attends' AND COLUMN_NAME = 'am_face_verified');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attends` ADD COLUMN `am_face_verified` TINYINT DEFAULT NULL COMMENT '上班是否通过人脸校验：1是 0否' AFTER `pm_status_key`",
  "SELECT 'skip am_face_verified' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

-- 下班卡：是否通过人脸校验
SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attends' AND COLUMN_NAME = 'pm_face_verified');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attends` ADD COLUMN `pm_face_verified` TINYINT DEFAULT NULL COMMENT '下班是否通过人脸校验：1是 0否' AFTER `am_face_verified`",
  "SELECT 'skip pm_face_verified' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

-- 上班卡：相似度
SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attends' AND COLUMN_NAME = 'am_face_similarity');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attends` ADD COLUMN `am_face_similarity` DECIMAL(5,4) DEFAULT NULL COMMENT '上班人脸相似度' AFTER `pm_face_verified`",
  "SELECT 'skip am_face_similarity' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

-- 下班卡：相似度
SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attends' AND COLUMN_NAME = 'pm_face_similarity');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attends` ADD COLUMN `pm_face_similarity` DECIMAL(5,4) DEFAULT NULL COMMENT '下班人脸相似度' AFTER `am_face_similarity`",
  "SELECT 'skip pm_face_similarity' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- 4. aoa_attendance_setting 增加人脸配置项 ----------
SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'face_enabled');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attendance_setting` ADD COLUMN `face_enabled` TINYINT DEFAULT 0 COMMENT '是否启用人脸打卡：0否 1是' AFTER `location_block_when_unavailable`",
  "SELECT 'skip face_enabled' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'face_provider');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attendance_setting` ADD COLUMN `face_provider` VARCHAR(20) DEFAULT 'BROWSER' COMMENT '识别方案：BROWSER/ARCSOFT/COMPREFACE' AFTER `face_enabled`",
  "SELECT 'skip face_provider' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'face_threshold');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attendance_setting` ADD COLUMN `face_threshold` DECIMAL(4,3) DEFAULT 0.800 COMMENT '人脸相似度阈值，大于等于该值判定通过' AFTER `face_provider`",
  "SELECT 'skip face_threshold' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'face_liveness_enabled');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attendance_setting` ADD COLUMN `face_liveness_enabled` TINYINT DEFAULT 1 COMMENT '是否要求活体检测：0否 1是' AFTER `face_threshold`",
  "SELECT 'skip face_liveness_enabled' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'face_require_enroll');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attendance_setting` ADD COLUMN `face_require_enroll` TINYINT DEFAULT 0 COMMENT '未录入人脸时：0放行并提示 1拒绝打卡' AFTER `face_liveness_enabled`",
  "SELECT 'skip face_require_enroll' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'face_block_when_failed');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attendance_setting` ADD COLUMN `face_block_when_failed` TINYINT DEFAULT 1 COMMENT '人脸未通过或取不到画面时：0放行 1拒绝打卡' AFTER `face_require_enroll`",
  "SELECT 'skip face_block_when_failed' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

SET @exists_col := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'face_retention_days');
SET @ddl := IF(@exists_col = 0,
  "ALTER TABLE `aoa_attendance_setting` ADD COLUMN `face_retention_days` INT DEFAULT 90 COMMENT '打卡现场图保留天数，到期清理' AFTER `face_block_when_failed`",
  "SELECT 'skip face_retention_days' AS info");
PREPARE st FROM @ddl; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- 结果核对 ----------
SELECT TABLE_NAME, TABLE_COMMENT FROM information_schema.TABLES
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('aoa_user_face', 'aoa_attendance_face_log');

SELECT COLUMN_NAME, COLUMN_TYPE, COLUMN_COMMENT FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attends'
    AND COLUMN_NAME LIKE '%face%'
  ORDER BY ORDINAL_POSITION;

SELECT COLUMN_NAME, COLUMN_TYPE, COLUMN_DEFAULT, COLUMN_COMMENT FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting'
    AND COLUMN_NAME LIKE 'face%'
  ORDER BY ORDINAL_POSITION;

SELECT setting_id, IFNULL(face_enabled,-1) AS face_enabled, IFNULL(face_provider,'-') AS face_provider,
       IFNULL(face_threshold,-1) AS face_threshold, IFNULL(face_liveness_enabled,-1) AS face_liveness_enabled,
       IFNULL(face_require_enroll,-1) AS face_require_enroll, IFNULL(face_block_when_failed,-1) AS face_block_when_failed,
       IFNULL(face_retention_days,-1) AS face_retention_days
  FROM aoa_attendance_setting WHERE setting_id = 1;
