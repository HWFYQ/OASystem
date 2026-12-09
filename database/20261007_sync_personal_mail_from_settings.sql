-- 同步邮件 settings.accounts 中 external=1 的个人邮箱到 aoa_user.personal_mail
-- 取每个用户第一个外部账号（按 accounts 数组顺序）；没有外部账号的用户保持原值不变。
-- 可重复执行，仅当 personal_mail 为空时才填充。

-- 1. 把需要同步的数据放到临时表（避免 UPDATE 中直接引用被更新表产生限制）
DROP TEMPORARY TABLE IF EXISTS `tmp_personal_mail`;

CREATE TEMPORARY TABLE `tmp_personal_mail` AS
WITH RECURSIVE `idx` AS (
  SELECT 0 AS n
  UNION ALL
  SELECT n + 1 FROM `idx` WHERE n < 10
)
SELECT DISTINCT u.`user_id`,
  JSON_UNQUOTE(
    JSON_EXTRACT(u.`settings`, CONCAT('$.accounts[', i.n, '].mailNumberAccount'))
  ) AS `account`
FROM `aoa_user` u
JOIN `idx` i
  ON i.n < JSON_LENGTH(u.`settings`, '$.accounts')
WHERE u.`settings` IS NOT NULL
  AND JSON_VALID(u.`settings`)
  AND JSON_EXTRACT(u.`settings`, CONCAT('$.accounts[', i.n, '].external')) = 1
  AND (u.`personal_mail` IS NULL OR u.`personal_mail` = '');

-- 2. 同步更新
UPDATE `aoa_user` u
JOIN `tmp_personal_mail` t ON u.`user_id` = t.`user_id`
SET u.`personal_mail` = t.`account`;

DROP TEMPORARY TABLE `tmp_personal_mail`;

-- 校验：显示已同步个人邮箱的用户
SELECT u.`user_id`, u.`user_name`, u.`user_realname`, u.`company_email`, u.`personal_mail`
FROM `aoa_user` u
WHERE u.`personal_mail` IS NOT NULL AND u.`personal_mail` != ''
ORDER BY u.`user_id`;
