-- 按项目要求改为明文密码。仅适用于本地教学环境，不建议用于生产环境。
USE `oasys`;

-- e10adc... 是已知密码 123456 的 MD5；空密码账号也恢复为默认密码。
UPDATE `aoa_user`
SET `password` = '123456'
WHERE `password` = 'e10adc3949ba59abbe56e057f20f883e'
   OR `password` IS NULL
   OR `password` = '';
