package com.oacloud.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.im.entity.Message;
import com.oacloud.im.vo.MessageVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 消息 Mapper
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD，历史消息分页走关联查询。</p>
 */
public interface MessageMapper extends BaseMapper<Message> {

    /** 历史消息分页（关联用户表补发送者姓名/头像，按发送时间倒序取页） */
    @Select("SELECT m.*, u.user_realname as senderName, u.user_image as senderAvatar " +
            "FROM aoa_im_message m " +
            "JOIN aoa_user u ON m.sender_id = u.user_id " +
            "WHERE m.conversation_id = #{conversationId} AND m.is_deleted = 0 " +
            "ORDER BY m.send_time DESC")
    Page<MessageVO> selectMessagePage(Page<MessageVO> page, @Param("conversationId") Long conversationId);
}
