-- Group user, registration and employee pages under a personnel directory.
INSERT INTO `aoa_sys_menu`
(`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`) VALUES
(44,'人员管理','UserFilled','/system/personnel',2,1,2,'M','true','system:personnel')
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `menu_icon` = VALUES(`menu_icon`),
  `menu_url` = VALUES(`menu_url`),
  `parent_id` = VALUES(`parent_id`),
  `sort_id` = VALUES(`sort_id`),
  `menu_grade` = VALUES(`menu_grade`),
  `menu_type` = VALUES(`menu_type`),
  `is_show` = VALUES(`is_show`),
  `perm_code` = VALUES(`perm_code`);

UPDATE `aoa_sys_menu`
SET `parent_id` = 44,
    `menu_grade` = 3,
    `sort_id` = CASE `menu_id` WHEN 11 THEN 1 WHEN 35 THEN 2 WHEN 36 THEN 3 END,
    `menu_icon` = CASE `menu_id` WHEN 11 THEN 'User' WHEN 35 THEN 'Postcard' WHEN 36 THEN 'Document' END
WHERE `menu_id` IN (11,35,36);

-- Add the directory to every role that already owns at least one of its children.
UPDATE `aoa_role_`
SET `menu_ids` = JSON_ARRAY_APPEND(`menu_ids`, '$', 44)
WHERE `menu_ids` IS NOT NULL
  AND JSON_VALID(`menu_ids`)
  AND (
    JSON_CONTAINS(`menu_ids`, '11', '$')
    OR JSON_CONTAINS(`menu_ids`, '35', '$')
    OR JSON_CONTAINS(`menu_ids`, '36', '$')
  )
  AND NOT JSON_CONTAINS(`menu_ids`, '44', '$');
