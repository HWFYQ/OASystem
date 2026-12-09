-- 说明：研发条线 5 个职能角色（RD_DIRECTOR / PROJECT_MANAGER / RD_PRODUCT / RD_DEVOPS / RD_QA）
-- 在 RDM 迁移后只持有 73~91（研发项目管理）菜单与 rdm:* 权限点，
-- 导致只挂这些角色的员工（陈立/周晓/郭建/马晓东）登录后侧边栏只剩「研发项目管理」。
--
-- 本项目约定：职能角色自带一份「基础 OA」授权（参照 FINANCE / ADMIN_SPECIALIST / HR_SPECIALIST），
-- 故按普通员工 EMPLOYEE(role_id=3) 的基础子集补齐：
--   菜单：首页/考勤/流程/任务/通知/文件笔记/邮件/讨论区/通讯录/AI 办公/即时通讯/会议/数据大屏
--   权限：EMPLOYEE 的非 rdm:* 操作权限点（排除 rdm:*，避免给 RD_DEVOPS 之类的角色越权扩到写操作）
-- 只做追加合并，不删除任何已有授权。

-- ============ 1. 菜单授权合并（去重升序） ============
UPDATE aoa_role_ tgt
JOIN (
    SELECT r.role_id,
           CAST(CONCAT('[', GROUP_CONCAT(jt.menu_id ORDER BY jt.menu_id), ']') AS JSON) AS merged
    FROM aoa_role_ r
    JOIN JSON_TABLE(
             JSON_MERGE_PRESERVE(r.menu_ids, JSON_ARRAY(
                 1,   -- 首页 /dashboard
                 3,   -- 考勤日程
                 15,  --   考勤打卡
                 16,  --   日程管理
                 17,  --   工作计划
                 4,   -- 流程中心
                 18,  --   流程中心
                 19,  --   新建流程
                 33,  --   我发起的
                 34,  --   我待办的
                 65,  --   抄送我的
                 5,   -- 任务管理
                 20,  --   发布任务
                 21,  --   接收任务
                 6,   -- 通知公告
                 7,   -- 文件笔记
                 22,  --   文件管理
                 23,  --   笔记
                 8,   -- 邮件中心
                 24,  --   收件箱
                 25,  --   发件箱
                 26,  --   邮件概览
                 27,  --   邮箱账号
                 9,   -- 讨论区
                 29,  --   帖子列表
                 30,  --   发新帖
                 10,  -- 通讯录
                 31,  --   联系人
                 32,  --   分享记录
                 37,  --   AI智能助手
                 58,  --   制度问答
                 59,  --   AI智能体
                 60,  --   AI图像识别
                 62,  --   AI审批助手
                 64,  -- AI办公
                 53,  -- 即时通讯
                 46,  -- 会议管理
                 71,  -- 线上参会
                 68,  -- 会议助手
                 66   -- 数据大屏
             )),
             '$[*]' COLUMNS (menu_id BIGINT PATH '$')
         ) jt
    WHERE r.role_id IN (14, 15, 16, 18, 19)
    GROUP BY r.role_id
) m ON m.role_id = tgt.role_id
SET tgt.menu_ids = m.merged;

-- ============ 2. 操作权限点补齐（复制 EMPLOYEE 的非 rdm 权限） ============
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id)
SELECT tgt.role_id, src.permission_id
FROM aoa_role_ tgt
JOIN aoa_role_permission src ON src.role_id = 3
JOIN aoa_permission p ON p.permission_id = src.permission_id
WHERE tgt.role_id IN (14, 15, 16, 18, 19)
  AND p.permission_code NOT LIKE 'rdm:%';
