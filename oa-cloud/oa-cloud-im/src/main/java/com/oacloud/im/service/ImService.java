package com.oacloud.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.R;
import com.oacloud.im.dto.CreateGroupReq;
import com.oacloud.im.dto.CreatePrivateReq;
import com.oacloud.im.dto.SendMessageReq;
import com.oacloud.im.dto.UpdateMemberSettingReq;
import com.oacloud.im.entity.Conversation;
import com.oacloud.im.entity.ConversationMember;
import com.oacloud.im.entity.Message;
import com.oacloud.im.mapper.ConversationMapper;
import com.oacloud.im.mapper.ConversationMemberMapper;
import com.oacloud.im.mapper.MessageMapper;
import com.oacloud.im.vo.ConversationVO;
import com.oacloud.im.vo.MemberVO;
import com.oacloud.im.vo.MessageVO;
import com.oacloud.im.websocket.ImWebSocketServer;
import jakarta.annotation.Resource;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * IM 会话与消息业务实现
 *
 * <p>核心链路：发消息 = 落消息表 → 更新会话摘要 → 他人未读数 +1 → WebSocket 推送；
 * 私聊幂等（同两人已有会话直接复用）；已读 = 清零未读并记录 last_read_message_id。</p>
 */
// @Service：注册为业务 Bean
@Service
public class ImService {

    /** 会话表 Mapper */
    @Resource
    private ConversationMapper conversationMapper;
    /** 会话成员表 Mapper */
    @Resource
    private ConversationMemberMapper memberMapper;
    /** 消息表 Mapper */
    @Resource
    private MessageMapper messageMapper;
    /** JdbcTemplate：用户表查询（发送者姓名/头像） */
    @Resource
    private JdbcTemplate jdbcTemplate;

    /**
     * 我的会话列表：单聊会话名/头像替换为对方真实姓名与头像。
     */
    public List<ConversationVO> listConversations(Long userId) {
        List<ConversationVO> list = conversationMapper.selectConversationList(userId);
        for (ConversationVO vo : list) {
            if (vo.getType() == 1) {
                // 单聊：用对方真实姓名作为会话名
                String realName = vo.getTargetRealName();
                if (realName == null || realName.isEmpty()) {
                    realName = vo.getTargetName();
                }
                vo.setName(realName);
                vo.setAvatar(vo.getTargetAvatar());
            }
            if (vo.getLastMessageContent() == null) {
                vo.setLastMessageContent("");
            }
        }
        return list;
    }

    /** 未读消息汇总：总未读数 + 会话总数（页签红点用） */
    public R<Map<String, Object>> getUnreadSummary(Long userId) {
        List<ConversationVO> list = listConversations(userId);
        int totalUnread = list.stream().mapToInt(ConversationVO::getUnreadCount).sum();
        Map<String, Object> map = new HashMap<>();
        map.put("totalUnread", totalUnread);
        map.put("conversationCount", list.size());
        return R.ok(map);
    }

    /**
     * 创建私聊会话：不允许给自己发起；已存在同两人的私聊则幂等返回；
     * 否则新建会话 + 双方成员记录，同一事务完成。
     */
    @Transactional(rollbackFor = Exception.class)
    public R<ConversationVO> createPrivateConversation(Long userId, CreatePrivateReq req) {
        if (userId.equals(req.getTargetUserId())) {
            return R.fail("不能给自己发起单聊");
        }
        Long existId = conversationMapper.selectPrivateConversationId(userId, req.getTargetUserId());
        if (existId != null) {
            return R.ok(getConversationVO(existId, userId));
        }
        Conversation conversation = new Conversation();
        conversation.setType(1);
        conversation.setName("单聊");
        conversationMapper.insert(conversation);

        insertMember(conversation.getConversationId(), userId, 0);
        insertMember(conversation.getConversationId(), req.getTargetUserId(), 0);

        return R.ok(getConversationVO(conversation.getConversationId(), userId));
    }

    /**
     * 创建群聊会话：创建者自动入群并设为群主（role=1），其余成员 role=0。
     */
    @Transactional(rollbackFor = Exception.class)
    public R<ConversationVO> createGroupConversation(Long userId, CreateGroupReq req) {
        // LinkedHashSet 去重并保证创建者一定在群里（即使前端漏传）
        Set<Long> userIds = new LinkedHashSet<>(req.getUserIds());
        userIds.add(userId);

        Conversation conversation = new Conversation();
        conversation.setType(2);
        conversation.setName(req.getName());
        conversationMapper.insert(conversation);

        for (Long uid : userIds) {
            int role = uid.equals(userId) ? 1 : 0;
            insertMember(conversation.getConversationId(), uid, role);
        }

        return R.ok(getConversationVO(conversation.getConversationId(), userId));
    }

    /** 新增会话成员记录（默认未读 0、已读基准 0、开启通知） */
    private void insertMember(Long conversationId, Long userId, int role) {
        ConversationMember member = new ConversationMember();
        member.setConversationId(conversationId);
        member.setUserId(userId);
        member.setRole(role);
        member.setUnreadCount(0);
        member.setLastReadMessageId(0L);
        member.setIsPinned(0);
        member.setIsMuted(0);
        member.setIsNotificationEnabled(1);
        memberMapper.insert(member);
    }

    /** 查询单个会话的展示 VO（从"我的会话列表"结果中过滤定位） */
    public ConversationVO getConversationVO(Long conversationId, Long userId) {
        List<ConversationVO> list = conversationMapper.selectConversationList(userId);
        return list.stream()
                .filter(c -> c.getConversationId().equals(conversationId))
                .findFirst()
                .orElse(null);
    }

    /**
     * 发送消息核心链路：成员校验 → 落消息 → 更新会话摘要 → 未读数变更 → WebSocket 推送。
     */
    @Transactional(rollbackFor = Exception.class)
    public R<MessageVO> sendMessage(Long userId, SendMessageReq req) {
        // 校验发送者是会话成员，防止越权往任意会话发消息
        ConversationMember selfMember = memberMapper.selectOne(new LambdaQueryWrapper<ConversationMember>()
                .eq(ConversationMember::getConversationId, req.getConversationId())
                .eq(ConversationMember::getUserId, userId));
        if (selfMember == null) {
            return R.fail("您不在该会话中");
        }

        Message message = new Message();
        message.setConversationId(req.getConversationId());
        message.setSenderId(userId);
        message.setMessageType(req.getMessageType() == null ? 1 : req.getMessageType());
        message.setContent(req.getContent());
        message.setFileName(req.getFileName());
        message.setFileSize(req.getFileSize());
        message.setSendTime(LocalDateTime.now());
        messageMapper.insert(message);

        // 更新会话最后消息
        Conversation conversation = new Conversation();
        conversation.setConversationId(req.getConversationId());
        conversation.setLastMessageId(message.getMessageId());
        String preview = buildPreview(message);
        conversation.setLastMessageContent(preview);
        conversation.setLastMessageTime(message.getSendTime());
        conversationMapper.updateById(conversation);

        // 其他人未读数 +1
        memberMapper.increaseUnreadCount(req.getConversationId(), userId);
        // 发送者自己已读这条
        memberMapper.clearUnreadCount(req.getConversationId(), userId, message.getMessageId());

        MessageVO vo = convertMessageVO(message, userId);

        // WebSocket 推送
        ImWebSocketServer.broadcastMessage(req.getConversationId(), vo);

        return R.ok(vo);
    }

    /** 会话列表摘要文案：图片显示[图片]、文件显示[文件]+文件名、文本截断 50 字 */
    private String buildPreview(Message message) {
        if (message.getMessageType() == 2) return "[图片]";
        if (message.getMessageType() == 3) return "[文件] " + (message.getFileName() == null ? "" : message.getFileName());
        String c = message.getContent();
        return c.length() > 50 ? c.substring(0, 50) + "..." : c;
    }

    /** 历史消息分页：Mapper 倒序取页，这里反转回正序交给前端按时间递增渲染 */
    public Page<MessageVO> listMessages(Long userId, Long conversationId, int current, int size) {
        Page<MessageVO> page = new Page<>(current, size);
        Page<MessageVO> result = messageMapper.selectMessagePage(page, conversationId);
        for (MessageVO vo : result.getRecords()) {
            vo.setSelf(vo.getSenderId().equals(userId) ? 1 : 0);
        }
        Collections.reverse(result.getRecords());
        return result;
    }

    /**
     * 标记会话已读：取该会话最新消息ID作为已读基准，清零未读数。
     */
    @Transactional(rollbackFor = Exception.class)
    public R<Void> markRead(Long userId, Long conversationId) {
        Long lastMessageId = jdbcTemplate.queryForObject(
                "SELECT MAX(message_id) FROM aoa_im_message WHERE conversation_id = ? AND is_deleted = 0",
                Long.class, conversationId);
        if (lastMessageId == null) {
            lastMessageId = 0L;
        }
        memberMapper.clearUnreadCount(conversationId, userId, lastMessageId);
        return R.ok();
    }

    /** 会话成员列表 */
    public R<List<MemberVO>> listMembers(Long conversationId) {
        return R.ok(memberMapper.selectMembersByConversationId(conversationId));
    }

    /**
     * 更新成员个人设置：只更新传入字段（null 不覆盖），按"会话+用户"唯一定位成员记录。
     */
    @Transactional(rollbackFor = Exception.class)
    public R<Void> updateMemberSetting(Long userId, Long conversationId, UpdateMemberSettingReq req) {
        ConversationMember member = new ConversationMember();
        member.setConversationId(conversationId);
        member.setUserId(userId);
        if (req.getIsPinned() != null) member.setIsPinned(req.getIsPinned());
        if (req.getIsMuted() != null) member.setIsMuted(req.getIsMuted());
        if (req.getIsNotificationEnabled() != null) member.setIsNotificationEnabled(req.getIsNotificationEnabled());

        memberMapper.update(member, new LambdaQueryWrapper<ConversationMember>()
                .eq(ConversationMember::getConversationId, conversationId)
                .eq(ConversationMember::getUserId, userId));
        return R.ok();
    }

    /** 消息实体 -> 展示 VO：补 self 标记（是否本人发送）与发送者姓名/头像 */
    private MessageVO convertMessageVO(Message message, Long currentUserId) {
        MessageVO vo = new MessageVO();
        vo.setMessageId(message.getMessageId());
        vo.setConversationId(message.getConversationId());
        vo.setSenderId(message.getSenderId());
        vo.setMessageType(message.getMessageType());
        vo.setContent(message.getContent());
        vo.setFileName(message.getFileName());
        vo.setFileSize(message.getFileSize());
        vo.setSendTime(message.getSendTime());
        vo.setSelf(message.getSenderId().equals(currentUserId) ? 1 : 0);

        // 查询发送者信息
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT user_name, user_realname, user_image FROM aoa_user WHERE user_id = ?", message.getSenderId());
        if (!rows.isEmpty()) {
            Map<String, Object> row = rows.get(0);
            String realName = (String) row.get("user_realname");
            vo.setSenderName(realName != null && !realName.isEmpty() ? realName : (String) row.get("user_name"));
            vo.setSenderRealName(realName);
            vo.setSenderAvatar((String) row.get("user_image"));
        }
        return vo;
    }
}
