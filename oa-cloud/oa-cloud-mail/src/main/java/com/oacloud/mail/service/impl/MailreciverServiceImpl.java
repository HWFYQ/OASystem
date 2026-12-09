package com.oacloud.mail.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.mail.entity.Rel;
import com.oacloud.mail.mapper.RelMapper;
import com.oacloud.mail.service.MailreciverService;
import org.springframework.stereotype.Service;

/**
 * 收件关系实现：全部操作落在 aoa_rel（MAIL_RECIVER）单行上。
 */
// @Service：注册为业务 Bean；继承 ServiceImpl 获得 MyBatis-Plus 通用 CRUD
@Service
public class MailreciverServiceImpl extends ServiceImpl<RelMapper, Rel> implements MailreciverService {

    /** 按邮件+收件人定位唯一关系记录（getOne 第二参 false：多条时不抛异常取第一条） */
    @Override
    public Rel getByMailAndReciver(Long mailId, Long userId) {
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.eq("rel_type", "MAIL_RECIVER").eq("source_id", mailId).eq("target_id", userId);
        return this.getOne(qw, false);
    }

    @Override
    public boolean markAsRead(Long pkId) {
        Rel r = this.getById(pkId);
        if (r == null) return false;
        r.setReadFlag(1);
        return this.updateById(r);
    }

    @Override
    public boolean toggleStar(Long pkId, Boolean starred) {
        Rel r = this.getById(pkId);
        if (r == null) return false;
        r.setStarFlag((starred != null && starred) ? 1 : 0);
        return this.updateById(r);
    }

    @Override
    public boolean permanentDelete(Long pkId) {
        return this.removeById(pkId);
    }
}
