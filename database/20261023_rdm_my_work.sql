-- 研发待办中心（我的待办）
--
-- 门禁只管卡，待办管催：把 SDLC 里所有"等人动手"的事汇总到一处——
-- 待我评审、待我处理的问题项、我负责的产出物/故障/工单、没人认领的告警、
-- 还没回报结果的部署。流程建好了没人跟进，等于没建。
--
-- 只加一个菜单入口，不新增表：待办是从既有业务表实时查出来的，不落库。

INSERT IGNORE INTO aoa_sys_menu
  (menu_id, parent_id, menu_name, menu_icon, menu_url, menu_type, menu_grade, sort_id, is_show, perm_code)
VALUES
  (110, 73, '我的待办', 'Bell', '/rdm/my-work', 'C', 2, 2, 1, 'rdm:project:read');
