package com.oacloud.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.im.entity.ConversationMember;
import com.oacloud.im.vo.MemberVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 会话成员 Mapper
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD，另提供成员查询与未读数维护。</p>
 */
public interface ConversationMemberMapper extends BaseMapper<ConversationMember> {

    /** 会话成员列表（关联用户表补姓名/头像） */
    @Select("SELECT m.*, u.user_name as userName, u.user_realname as realName, u.user_image as avatar " +
            "FROM aoa_im_conversation_member m " +
            "JOIN aoa_user u ON m.user_id = u.user_id " +
            "WHERE m.conversation_id = #{conversationId}")
    List<MemberVO> selectMembersByConversationId(@Param("conversationId") Long conversationId);

    /** 会话内除发送者外所有成员的未读数 +1 */
    @Update("UPDATE aoa_im_conversation_member SET unread_count = unread_count + 1 " +
            "WHERE conversation_id = #{conversationId} AND user_id != #{senderId}")
    int increaseUnreadCount(@Param("conversationId") Long conversationId, @Param("senderId") Long senderId);

    /** 清零指定成员的未读数并记录已读基准消息ID */
    @Update("UPDATE aoa_im_conversation_member SET unread_count = 0, last_read_message_id = #{lastMessageId} " +
            "WHERE conversation_id = #{conversationId} AND user_id = #{userId}")
    int clearUnreadCount(@Param("conversationId") Long conversationId, @Param("userId") Long userId, @Param("lastMessageId") Long lastMessageId);
}
