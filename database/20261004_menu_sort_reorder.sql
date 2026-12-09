-- 侧边栏一级菜单重排序（MySQL 8.x，可重复执行）
-- 排序原则：高频前置 + 场景聚类
--   1  工作台      ：首页
--   2  核心工作流  ：流程中心、任务管理
--   3  信息传达    ：通知公告
--   4  个人事务    ：考勤日程
--   5  沟通协作    ：邮件中心、即时通讯、讨论区、通讯录
--   6  知识资源    ：文件笔记
--   7  办公资源    ：会议室信息
--   8  组织人员    ：人员管理
--   9  智能工具    ：AI智能助手
--  10  其他        ：薪资管理、系统管理
--
-- 说明：前端 Sidebar 会把 system 分组下有权限的子菜单提升为一级入口，
--       提升后这些菜单与其它顶级菜单一起按 sort_id 排序，因此这里直接
--       给"会议室信息 / 人员管理"也分配一级席位。

UPDATE `aoa_sys_menu`
SET `sort_id` = CASE `menu_name`
  WHEN '首页'       THEN 1
  WHEN '流程中心'   THEN 2
  WHEN '任务管理'   THEN 3
  WHEN '通知公告'   THEN 4
  WHEN '考勤日程'   THEN 5
  WHEN '邮件中心'   THEN 6
  WHEN '即时通讯'   THEN 7
  WHEN '讨论区'     THEN 8
  WHEN '通讯录'     THEN 9
  WHEN '文件笔记'   THEN 10
  WHEN '会议室信息' THEN 11
  WHEN '人员管理'   THEN 12
  WHEN 'AI智能助手' THEN 13
  WHEN '薪资管理'   THEN 14
  WHEN '系统管理'   THEN 15
  ELSE `sort_id`
END
WHERE `menu_name` IN (
  '首页','流程中心','任务管理','通知公告','考勤日程','邮件中心',
  '即时通讯','讨论区','通讯录','文件笔记',
  '会议室信息','人员管理','AI智能助手','薪资管理','系统管理'
);

-- 平台工作台（系统管理员首页）保持 sort_id = 0，始终排在最前
UPDATE `aoa_sys_menu`
SET `sort_id` = 0
WHERE `menu_url` = '/system/home';
