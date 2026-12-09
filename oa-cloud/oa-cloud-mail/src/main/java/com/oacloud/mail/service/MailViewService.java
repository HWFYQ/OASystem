package com.oacloud.mail.service;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.Map;

/**
 * 邮件视图服务：把 aoa_content / aoa_rel / aoa_user / aoa_file_list 组装成前端可直接渲染的邮件对象。
 * 所有业务判断（已读/星标/草稿/删除/是否含附件/摘要/发件人信息/筛选/排序/分页）都在后端完成，
 * 前端只负责展示。
 */
public interface MailViewService {

    /**
     * @param folder       inbox / sent / starred / draft / deleted
     * @param keyword      标题、正文、发件人姓名或邮箱模糊匹配
     * @param filter       all / unread / attach
     * @param sendStatus   all / success / draft / failed / sending（发送状态，后端判定）
     * @param accountEmail 当前选中的邮箱账号地址；为空表示不过滤。
     *                     收件箱/星标/已删除按「投递到该邮箱」过滤，已发送/草稿按「从该邮箱发出」过滤。
     */
    IPage<Map<String, Object>> listMails(Long current, Long size, Long userId, String folder,
                                         String keyword, String filter, String sendStatus, String accountEmail);

    /** 邮件详情（含收件人、附件等完整信息） */
    Map<String, Object> getDetail(Long id, Long userId);

    /**
     * 邮件统计（概览页）：各文件夹数量 + 近 7 天收发趋势，全部在后端计算
     * 返回：{ inbox, sent, starred, deleted, trend: [{ date, inbox, sent }] }
     *
     * @param accountEmail 当前选中的邮箱账号地址；为空表示不过滤
     */
    Map<String, Object> getStats(Long userId, String accountEmail);
}
