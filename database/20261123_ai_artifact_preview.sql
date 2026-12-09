-- AI 产物在线预览：生成时同步存一份 HTML 预览，前端弹窗直接渲染，无需引入 Office 预览库
USE `oasys`;

ALTER TABLE `aoa_ai_artifact`
  ADD COLUMN `preview_html` MEDIUMTEXT NULL COMMENT '在线预览HTML（docx/xlsx/pptx生成时同步产出）' AFTER `file_bytes`;
