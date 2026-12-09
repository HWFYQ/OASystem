-- AI 文档解析结果表
-- 上传的 PDF/Word/Excel/图片经解析后，结构化文本落在这里，供对话工具按 documentId 引用。
-- 不存原始文件字节，只存提取出的文字，避免库膨胀。
USE `oasys`;

CREATE TABLE IF NOT EXISTS `aoa_ai_document` (
  `document_id`   VARCHAR(36)  NOT NULL COMMENT '文档ID，供AI对话引用',
  `user_id`       BIGINT       NOT NULL COMMENT '上传用户ID',
  `file_name`     VARCHAR(200) NOT NULL COMMENT '原始文件名',
  `file_type`     VARCHAR(20)  NOT NULL COMMENT 'pdf/docx/xlsx/image',
  `extract_mode`  VARCHAR(20)  NOT NULL COMMENT 'TEXT文本提取/VISION视觉模型',
  `extracted_text` TEXT         NOT NULL COMMENT '提取出的结构化文字',
  `char_count`    INT          NOT NULL DEFAULT 0 COMMENT '提取字符数',
  `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
  PRIMARY KEY (`document_id`),
  KEY `idx_ai_doc_user` (`user_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI文档解析结果';
