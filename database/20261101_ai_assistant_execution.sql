-- Assistant execution state. No existing business data is modified.
CREATE TABLE IF NOT EXISTS aoa_ai_execution (
  execution_id VARCHAR(36) NOT NULL PRIMARY KEY,
  user_id BIGINT NOT NULL,
  conversation_id BIGINT NOT NULL,
  mode VARCHAR(20) NOT NULL,
  request_key VARCHAR(80) NOT NULL,
  active_key BIGINT DEFAULT NULL,
  status VARCHAR(30) NOT NULL,
  result_json MEDIUMTEXT DEFAULT NULL,
  error_message VARCHAR(1000) DEFAULT NULL,
  assistant_message_id BIGINT DEFAULT NULL,
  input_content MEDIUMTEXT DEFAULT NULL,
  context_json MEDIUMTEXT DEFAULT NULL,
  version_root_id VARCHAR(36) DEFAULT NULL,
  version_number INT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_ai_execution_request (user_id, request_key),
  UNIQUE KEY uk_ai_execution_active (active_key),
  KEY idx_ai_execution_conversation (user_id, conversation_id),
  KEY idx_ai_execution_version (version_root_id, version_number)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS aoa_ai_execution_action (
  action_id VARCHAR(36) NOT NULL PRIMARY KEY,
  execution_id VARCHAR(36) NOT NULL,
  user_id BIGINT NOT NULL,
  tool_name VARCHAR(80) NOT NULL,
  args_json MEDIUMTEXT NOT NULL,
  status VARCHAR(30) NOT NULL,
  result_text TEXT DEFAULT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_ai_action_execution (execution_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS aoa_ai_artifact (
  artifact_id VARCHAR(36) NOT NULL PRIMARY KEY,
  execution_id VARCHAR(36) NOT NULL,
  user_id BIGINT NOT NULL,
  file_name VARCHAR(160) NOT NULL,
  media_type VARCHAR(120) NOT NULL,
  file_size INT NOT NULL,
  file_bytes MEDIUMBLOB NOT NULL,
  preview_html TEXT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_ai_artifact_execution (execution_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
