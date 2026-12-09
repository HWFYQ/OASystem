-- 讨论区与即时通讯侧边栏图标重复，给讨论区换一个不同的图标
UPDATE `aoa_sys_menu` SET `menu_icon` = 'Comment' WHERE `menu_id` = 9;
