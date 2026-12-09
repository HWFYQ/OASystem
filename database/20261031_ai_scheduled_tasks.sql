-- AI assistant scheduled tasks. All DATETIME values use Asia/Shanghai.
CREATE TABLE IF NOT EXISTS aoa_ai_scheduled_task (
  task_id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  name VARCHAR(100) NOT NULL,
  prompt TEXT NOT NULL,
  mode VARCHAR(20) NOT NULL DEFAULT 'CHAT',
  frequency VARCHAR(20) NOT NULL,
  execution_time VARCHAR(5) DEFAULT NULL,
  weekday TINYINT DEFAULT NULL,
  run_at DATETIME DEFAULT NULL,
  enabled TINYINT NOT NULL DEFAULT 1,
  next_run_time DATETIME DEFAULT NULL,
  running_run_id BIGINT DEFAULT NULL,
  last_run_time DATETIME DEFAULT NULL,
  last_status VARCHAR(20) DEFAULT NULL,
  run_count INT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (task_id),
  KEY idx_ai_task_owner (user_id, task_id),
  KEY idx_ai_task_due (enabled, next_run_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS aoa_ai_scheduled_run (
  run_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  trigger_type VARCHAR(20) NOT NULL,
  status VARCHAR(20) NOT NULL,
  prompt TEXT NOT NULL,
  mode VARCHAR(20) NOT NULL,
  result MEDIUMTEXT DEFAULT NULL,
  error_message VARCHAR(1000) DEFAULT NULL,
  conversation_id BIGINT DEFAULT NULL,
  started_at DATETIME NOT NULL,
  finished_at DATETIME DEFAULT NULL,
  PRIMARY KEY (run_id),
  KEY idx_ai_run_task (task_id, run_id),
  KEY idx_ai_run_recovery (status, started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
