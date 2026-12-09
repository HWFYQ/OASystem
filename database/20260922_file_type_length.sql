-- 修复流程/文件上传失败：file_type 字段长度不足，导致 MIME 类型（如 Office 文档）无法写入
ALTER TABLE `aoa_file_list`
    MODIFY COLUMN `file_type` VARCHAR(255) DEFAULT NULL COMMENT '文件MIME类型';
