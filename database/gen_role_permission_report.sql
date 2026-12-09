-- =====================================================================
-- 生成《角色权限清单》markdown：每个角色能看到哪些菜单、能做哪些操作
-- 权限从 aoa_role_permission + aoa_permission 取，菜单从 aoa_role_.menu_ids 取
--
-- 用法（secure_file_priv 限制只能先写到 Uploads，再 copy 出来）：
--   Remove-Item "C:\ProgramData\MySQL\MySQL Server 8.0\Uploads\role-permission.md" -EA SilentlyContinue
--   mysql -uroot -p123456 --default-character-set=utf8mb4 -D oasys -e "source database/gen_role_permission_report.sql"
--   Copy-Item "C:\ProgramData\MySQL\MySQL Server 8.0\Uploads\role-permission.md" "docs/role-permission.md"
-- =====================================================================
USE oasys;

SET SESSION group_concat_max_len = 1000000;

SELECT t.md
INTO OUTFILE 'C:/ProgramData/MySQL/MySQL Server 8.0/Uploads/role-permission.md'
CHARACTER SET utf8mb4
-- ESCAPED BY '' 必须加：默认的转义会把文本里的换行变成行尾一个反斜杠
FIELDS ESCAPED BY ''
LINES TERMINATED BY '\n'
FROM (
    SELECT 0 AS ord,
           CONCAT('# 角色权限清单\n\n> 由 `database/gen_role_permission_report.sql` 生成于 ',
                  DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i'),
                  '。菜单能不能看到由 `aoa_role_.menu_ids` 决定，按钮能不能点由 `aoa_role_permission` 决定——两码事。\n') AS md
    UNION ALL
    SELECT r.role_id,
           CONCAT(
               '## ', r.role_name, '（role_id=', r.role_id, '）\n\n',
               '权限 ', (SELECT COUNT(*) FROM aoa_role_permission rp WHERE rp.role_id = r.role_id), ' 条 · 菜单 ',
               (SELECT COUNT(*) FROM aoa_sys_menu m
                WHERE m.is_show = 'true' AND JSON_CONTAINS(r.menu_ids, CAST(m.menu_id AS CHAR))), ' 个\n\n',
               '### 可见菜单\n',
               -- 按完整路径排序，父菜单才会排在它自己的子项前面
               COALESCE((SELECT GROUP_CONCAT(CONCAT('- ', y.pth) ORDER BY y.pth SEPARATOR '\n')
                         FROM (SELECT CONCAT(
                                   IFNULL((SELECT CONCAT(pp.menu_name, ' › ')
                                           FROM aoa_sys_menu pm
                                           LEFT JOIN aoa_sys_menu pp ON pp.menu_id = pm.parent_id
                                           WHERE pm.menu_id = m.parent_id), ''),
                                   IFNULL((SELECT CONCAT(pm2.menu_name, ' › ')
                                           FROM aoa_sys_menu pm2 WHERE pm2.menu_id = m.parent_id), ''),
                                   m.menu_name) AS pth
                               FROM aoa_sys_menu m
                               WHERE m.is_show = 'true'
                                 AND JSON_CONTAINS(r.menu_ids, CAST(m.menu_id AS CHAR))) y), '（无）'),
               '\n\n### 操作权限\n',
               COALESCE((SELECT GROUP_CONCAT(CONCAT('- **', x.module, '**：', x.names) ORDER BY x.module SEPARATOR '\n')
                         FROM (SELECT p.module AS module,
                                      GROUP_CONCAT(CONCAT(p.permission_name, ' `', p.permission_code, '`')
                                                   ORDER BY p.permission_code SEPARATOR '、') AS names
                               FROM aoa_role_permission rp2
                               JOIN aoa_permission p ON p.permission_id = rp2.permission_id
                               WHERE rp2.role_id = r.role_id
                               GROUP BY p.module) x), '（无）'),
               '\n') AS md
    FROM aoa_role_ r
) t
ORDER BY t.ord;
