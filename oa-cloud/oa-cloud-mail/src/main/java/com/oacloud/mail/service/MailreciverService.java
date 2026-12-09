package com.oacloud.mail.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.oacloud.mail.entity.Rel;

/**
 * 收件关系服务（继承 IService 获得通用 CRUD）：已读/星标/删除标记的维护。
 */
public interface MailreciverService extends IService<Rel> {

    /** 查询某用户在某邮件上的收件关系记录 */
    Rel getByMailAndReciver(Long mailId, Long userId);

    /** 标记已读（read_flag 置 1） */
    boolean markAsRead(Long pkId);

    /** 星标/取消星标 */
    boolean toggleStar(Long pkId, Boolean starred);

    /** 彻底删除该收件关系（物理删除） */
    boolean permanentDelete(Long pkId);
}
