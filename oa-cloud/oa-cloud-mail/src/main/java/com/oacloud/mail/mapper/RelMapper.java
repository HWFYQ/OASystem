package com.oacloud.mail.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.mail.entity.Rel;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 邮件关系 Mapper - aoa_rel（MAIL_RECIVER 收件 / MAIL_SENDER 发件）
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用 CRUD，另提供批量收件人联查。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface RelMapper extends BaseMapper<Rel> {

    /**
     * 批量查询多封邮件的收件人列表（关联用户表补姓名/邮箱），
     * &lt;foreach&gt; 把邮件ID集合展开为 IN 占位符。
     */
    @Select("""
            <script>
            SELECT r.source_id AS mailId,
                   u.user_id AS userId,
                   u.user_realname AS userRealname,
                   u.user_name AS userName,
                   u.company_email AS companyEmail
            FROM aoa_rel r
            LEFT JOIN aoa_user u ON u.user_id = r.target_id
            WHERE r.rel_type = 'MAIL_RECIVER'
              AND r.source_id IN
            <foreach collection='mailIds' item='mailId' open='(' separator=',' close=')'>
              #{mailId}
            </foreach>
            ORDER BY r.rel_id
            </script>
            """)
    List<Map<String, Object>> listRecipients(@Param("mailIds") Collection<Long> mailIds);
}
