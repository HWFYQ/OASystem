package com.oacloud.ai.service;

import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.Map;

/** 定时任务跑完后的站内通知：查询、标已读、写入一条通知。 */
@Service
@RequiredArgsConstructor
public class AiTaskNotificationService {
    /** 直接读写通知表 aoa_ai_task_notification */
    private final JdbcTemplate jdbc;
    /** 权限校验：通知列表/未读数/标已读都要 ai:chat */
    private final PermissionGuard permissions;

    /** 分页查出某个用户的任务通知。page 从 1 开始，每页 20 条。 */
    public Map<String, Object> list(Long userId, int page) {
        // require 的两个参数：用户编号，以及必须拥有的权限码
        permissions.require(userId, "ai:chat");
        // 页码最小是 1，最大封顶，避免 OFFSET 算出负数或过大
        int safePage = Math.max(1, Math.min(page, 1000000));
        // queryForList 的参数按顺序填进 SQL 里的 ?：用户编号，以及跳过前面多少条
        var items = jdbc.queryForList("SELECT notification_id AS notificationId,task_id AS taskId,run_id AS runId,"
                + "title,status,conversation_id AS conversationId,read_flag AS readFlag,create_time AS createTime " // AS 起别名：前端直接用这个字段名
                + "FROM aoa_ai_task_notification WHERE user_id=? ORDER BY notification_id DESC LIMIT 20 OFFSET ?", // 两个 ? 依次是用户编号、跳过多少条
                userId, (safePage - 1) * 20); // 第 1 页跳过 0 条，第 2 页跳过 20 条
        // Map.of 的参数两两一对：键是返回给前端的字段名，值是对应数据
        return Map.of("items", items, "unread", unread(userId), "total", jdbc.queryForObject(
                // queryForObject 的后两个参数：结果要转成的类型，以及填进 ? 的用户编号
                "SELECT COUNT(*) FROM aoa_ai_task_notification WHERE user_id=?", Long.class, userId));
    }

    /** 统计这个用户还有多少条未读通知。 */
    public long unread(Long userId) {
        permissions.require(userId, "ai:chat"); // 没有 ai:chat 权限直接抛异常
        // read_flag=0 表示未读
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_task_notification WHERE user_id=? AND read_flag=0", Long.class, userId);
        return count == null ? 0 : count; // 查不出结果时按 0 条处理
    }

    /** 把通知标成已读。id 为空时标掉该用户的全部通知，否则只标这一条。 */
    public void read(Long userId, Long id) {
        permissions.require(userId, "ai:chat"); // 同上，权限不够直接拒绝
        // update 圆括号里 ? 的填充顺序就是后面跟着的参数顺序
        if (id == null) jdbc.update("UPDATE aoa_ai_task_notification SET read_flag=1 WHERE user_id=?", userId);
        else jdbc.update("UPDATE aoa_ai_task_notification SET read_flag=1 WHERE notification_id=? AND user_id=?", id, userId); // 两个 ? ：通知编号、用户编号，别人的记录改不到
    }

    /** 某次任务执行结束后写一条通知。同一 runId 已经有通知时不再插第二条。 */
    public void publish(Long taskId, Long runId, String status, Long conversationId) {
        // INSERT...SELECT 从定时任务表抄出用户和标题。? 按顺序是：runId、status、conversationId、taskId、再一个 runId
        jdbc.update("INSERT INTO aoa_ai_task_notification (user_id,task_id,run_id,title,status,conversation_id,create_time) "
                        + "SELECT user_id,task_id,?,name,?,?,NOW() FROM aoa_ai_scheduled_task WHERE task_id=? " // 用户名下的任务行，name 是任务名当标题，NOW() 是当前时间
                        + "AND NOT EXISTS (SELECT 1 FROM aoa_ai_task_notification WHERE run_id=?)", // 同一 runId 已通知过就不再插
                runId, status, conversationId, taskId, runId); // 五个 ? 依次是：runId、status、conversationId、taskId、再一个 runId
    }
}
