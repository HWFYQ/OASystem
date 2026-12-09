package com.oacloud.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.im.entity.Conversation;
import com.oacloud.im.vo.ConversationVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 会话 Mapper
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD，另提供两条注解式关联查询。</p>
 */
public interface ConversationMapper extends BaseMapper<Conversation> {

    /**
     * 我的会话列表：会话 + 我的成员信息（未读/置顶/免打扰） + 单聊对方信息（子查询定位），
     * 排序：置顶优先，再按最后消息时间倒序。
     */
    @Select("SELECT c.*, m.unread_count as unreadCount, m.is_pinned as isPinned, m.is_muted as isMuted, " +
"target_user.user_id as targetUserId, target_user.user_name as targetName, target_user.user_realname as targetRealName, target_user.user_image as targetAvatar " +
            "FROM aoa_im_conversation c " +
            "JOIN aoa_im_conversation_member m ON c.conversation_id = m.conversation_id " +
            "LEFT JOIN aoa_user target_user ON c.type = 1 AND target_user.user_id = ( " +
            "  SELECT m2.user_id FROM aoa_im_conversation_member m2 WHERE m2.conversation_id = c.conversation_id AND m2.user_id != #{userId} LIMIT 1 " +
            ") " +
            "WHERE m.user_id = #{userId} " +
            "ORDER BY m.is_pinned DESC, c.last_message_time DESC")
    List<ConversationVO> selectConversationList(@Param("userId") Long userId);

    /** 查两人之间已有的私聊会话ID（幂等创建用，双方都是成员且 type=1 才算命中） */
    @Select("SELECT c.conversation_id " +
            "FROM aoa_im_conversation c " +
            "JOIN aoa_im_conversation_member m1 ON c.conversation_id = m1.conversation_id AND m1.user_id = #{userId1} " +
            "JOIN aoa_im_conversation_member m2 ON c.conversation_id = m2.conversation_id AND m2.user_id = #{userId2} " +
            "WHERE c.type = 1")
    Long selectPrivateConversationId(@Param("userId1") Long userId1, @Param("userId2") Long userId2);
}
