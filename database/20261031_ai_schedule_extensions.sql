-- Run once after 20261031_ai_scheduled_tasks.sql, before restarting AI and mail services.
ALTER TABLE aoa_ai_scheduled_task ADD COLUMN options_json TEXT NULL;
ALTER TABLE aoa_ai_scheduled_run ADD COLUMN options_json TEXT NULL;
ALTER TABLE aoa_ai_scheduled_run ADD COLUMN delivery_json TEXT NULL;
ALTER TABLE aoa_ai_scheduled_run ADD COLUMN delivery_started_at DATETIME NULL;

CREATE TABLE IF NOT EXISTS aoa_ai_task_notification (
  notification_id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  task_id BIGINT NOT NULL,
  run_id BIGINT NOT NULL,
  title VARCHAR(150) NOT NULL,
  status VARCHAR(30) NOT NULL,
  conversation_id BIGINT NULL,
  read_flag TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL,
  UNIQUE KEY uk_ai_notification_run (run_id),
  KEY idx_ai_notification_user (user_id,read_flag,notification_id)
);

CREATE TABLE IF NOT EXISTS aoa_mail_scheduled_delivery (
  delivery_id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  request_key VARCHAR(100) NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  mail_id BIGINT NOT NULL,
  delivery_state VARCHAR(30) NOT NULL,
  create_time DATETIME NOT NULL,
  UNIQUE KEY uk_mail_schedule_key (user_id,request_key)
);
