SELECT menu_id, menu_name, menu_url, perm_code FROM aoa_sys_menu WHERE menu_id IN (103, 111);

SELECT r.role_id, r.role_name, r.data_scope, JSON_OVERLAPS(IFNULL(r.menu_ids,'[]'),'[103]') AS has_board,
       JSON_OVERLAPS(IFNULL(r.menu_ids,'[]'),'[111]') AS has_view
FROM aoa_role_ r ORDER BY r.role_id;

SELECT d.dept_id, d.dept_name, d.parent_id FROM aoa_dept d ORDER BY d.parent_id, d.dept_id;
