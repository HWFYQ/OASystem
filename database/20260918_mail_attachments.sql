-- ============================================================================
-- 2026-09-18 邮件附件数据修正（前端只展示，业务数据以库为准）
-- 背景：
--   1) aoa_file_list.file_path 里的邮件附件存的是目录串 '/upload/mail/'，
--      物理文件不存在 → 下载/预览接口返回 404
--   2) file_shuffix 少了前导点（docx 而非 .docx）→ 后端类型识别不准
-- 处理：
--   1) 生成示例附件实体文件到文件服务上传目录，并把真实绝对路径写回 file_path
--   2) 统一补齐 file_shuffix 的前导点
--   3) 同步真实字节数到 file_size
-- ============================================================================

SET NAMES utf8mb4;

-- 1. 统一补齐后缀前导点（邮件附件 + 其它缺点的记录）
UPDATE `aoa_file_list`
SET `file_shuffix` = CONCAT('.', `file_shuffix`)
WHERE `file_shuffix` IS NOT NULL
  AND `file_shuffix` <> ''
  AND `file_shuffix` NOT LIKE '.%';

-- 2. 邮件示例附件：写回真实文件路径与大小
UPDATE `aoa_file_list`
SET `file_path` = 'D:/Java/Javacode/OASystem/data/files/mail/contract_1023.pdf',
    `file_size` = '836',
    `file_shuffix` = '.pdf',
    `model` = 'MAIL',
    `model_id` = 1001
WHERE `file_id` = 1023;

UPDATE `aoa_file_list`
SET `file_path` = 'D:/Java/Javacode/OASystem/data/files/mail/quotation_1024.xlsx',
    `file_size` = '1718',
    `file_shuffix` = '.xlsx',
    `model` = 'MAIL',
    `model_id` = 1001
WHERE `file_id` = 1024;

UPDATE `aoa_file_list`
SET `file_path` = 'D:/Java/Javacode/OASystem/data/files/mail/resume_1025.pdf',
    `file_size` = '800',
    `file_shuffix` = '.pdf',
    `model` = 'MAIL',
    `model_id` = 1004
WHERE `file_id` = 1025;

UPDATE `aoa_file_list`
SET `file_path` = 'D:/Java/Javacode/OASystem/data/files/mail/requirement_change_1026.docx',
    `file_size` = '1088',
    `file_shuffix` = '.docx',
    `model` = 'MAIL',
    `model_id` = 1005
WHERE `file_id` = 1026;

-- 3. 校验
SELECT `file_id`, `file_name`, `file_shuffix`, `file_size`, `file_path`
FROM `aoa_file_list`
WHERE `file_id` IN (1023, 1024, 1025, 1026);
