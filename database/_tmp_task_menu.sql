SELECT m.menu_id, m.menu_name, m.menu_url, m.parent_id, m.perm_code
FROM aoa_sys_menu m
WHERE m.menu_url LIKE '%task%'
ORDER BY m.menu_id;

SELECT m.menu_id, m.menu_name, m.menu_url,
       (SELECT GROUP_CONCAT(r.role_name SEPARATOR ', ')
        FROM aoa_role_ r
        WHERE JSON_CONTAINS(IFNULL(r.menu_ids, '[]'), CAST(m.menu_id AS JSON))) AS roles
FROM aoa_sys_menu m
WHERE m.menu_url LIKE '%task%'
ORDER BY m.menu_id;
