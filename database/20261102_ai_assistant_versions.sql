-- Upgrade existing assistant execution records for cancellable answer versions.
ALTER TABLE aoa_ai_execution
  ADD COLUMN input_content MEDIUMTEXT DEFAULT NULL,
  ADD COLUMN context_json MEDIUMTEXT DEFAULT NULL,
  ADD COLUMN version_root_id VARCHAR(36) DEFAULT NULL,
  ADD COLUMN version_number INT NOT NULL DEFAULT 1,
  ADD KEY idx_ai_execution_version (version_root_id, version_number);

UPDATE aoa_ai_execution SET version_root_id=execution_id WHERE version_root_id IS NULL;
