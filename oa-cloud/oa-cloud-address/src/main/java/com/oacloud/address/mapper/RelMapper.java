package com.oacloud.address.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.address.entity.Rel;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 通用关系 Mapper - aoa_rel（通讯录分享 CONTACT_SHARE）
 *
 * <p>除 BaseMapper 通用 CRUD 外，提供一条 4 表 JOIN 的全量分享记录查询。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface RelMapper extends BaseMapper<Rel> {

    /**
     * 全量通讯录分享记录：3 表 JOIN 补所有显示名称
     *  aoa_rel        r → 分享主记录（rel_id/source_id/target_id/status_key/create_time/extra）
     *  aoa_contact    c → 被分享的联系人详情（name/company/position）
     *  aoa_user     own → 分享发起人（联系人 owner）
     *  aoa_user     tgt → 被分享的目标用户
     * @param userId 可选：= owner.user_id 时只返回"我发起的分享"
     */
    @Select("""
            SELECT
              r.rel_id            AS relId,
              r.source_id         AS directorId,
              r.target_id         AS targetUserId,
              r.status_key        AS status,
              r.create_time       AS shareTime,
              c.name              AS contactName,
              c.company           AS contactCompany,
              c.position          AS contactPosition,
              c.mobile            AS contactMobile,
              c.user_id           AS ownerUserId,
              own.user_name       AS ownerUserName,
              own.user_realname   AS ownerRealName,
              tgt.user_name       AS targetUserName,
              tgt.user_realname   AS targetRealName,
              r.extra             AS extra
            FROM aoa_rel r
              LEFT JOIN aoa_contact c ON r.source_id = c.contact_id
              LEFT JOIN aoa_user own ON c.user_id = own.user_id
              LEFT JOIN aoa_user tgt  ON r.target_id = tgt.user_id
            WHERE r.rel_type = 'CONTACT_SHARE'
              AND ( #{userId} IS NULL OR c.user_id = #{userId} )
            ORDER BY r.create_time DESC
            """)
    List<Map<String, Object>> listAllShareRecords(@Param("userId") Long userId);
}
