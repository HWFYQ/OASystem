package com.oacloud.discuss.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oacloud.discuss.entity.Content;
import com.oacloud.discuss.entity.Rel;
import com.oacloud.discuss.mapper.ContentMapper;
import com.oacloud.discuss.mapper.RelMapper;
import com.oacloud.discuss.mapper.UserMapper;
import com.oacloud.discuss.service.ReplyService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 回复/评论业务实现：回复与评论统一存 aoa_content（REPLY/COMMENT），
 * 父级关系（挂在哪个帖子/回复下）存 extra.parentId，点赞存 aoa_rel（LOVE_REPLY）。
 */
// @Service：注册为业务 Bean；@RequiredArgsConstructor：构造器注入 final 字段
@Service
@RequiredArgsConstructor
public class ReplyServiceImpl implements ReplyService {

    /** 通用内容表 Mapper（回复/评论记录） */
    private final ContentMapper contentMapper;

    /** 通用关系表 Mapper（回复点赞记录） */
    private final RelMapper relMapper;

    /** 用户表 Mapper（批量查作者显示名） */
    private final UserMapper userMapper;

    /**
     * 某讨论的回复列表：查回复 → 查评论 → 批量取作者名 → 树形组装（评论挂回复下）。
     */
    @Override
    public List<Map<String, Object>> getReplyByDiscussId(Long discussId, Long currentUserId) {
        // 1. 找出 discussId 下所有 REPLY（extra.parentId = discussId）
        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", "REPLY").eq("is_deleted", 0).orderByAsc("create_time");
        List<Content> allReplies = contentMapper.selectList(qw);
        List<Content> replies = new ArrayList<>();
        for (Content c : allReplies) {
            Long pid = extraLong(c.getExtra(), "parentId");
            if (pid != null && pid.equals(discussId)) replies.add(c);
        }

        // 2. 找出 REPLY 下的所有 COMMENT（extra.parentId in replyIds）
        List<Long> replyIds = new ArrayList<>();
        for (Content r : replies) replyIds.add(r.getContentId());
        List<Content> allComments = new ArrayList<>();
        if (!replyIds.isEmpty()) {
            QueryWrapper<Content> cqw = new QueryWrapper<>();
            cqw.eq("content_type", "COMMENT").eq("is_deleted", 0).orderByAsc("create_time");
            List<Content> cl = contentMapper.selectList(cqw);
            for (Content c : cl) {
                Long pid = extraLong(c.getExtra(), "parentId");
                if (pid != null && replyIds.contains(pid)) allComments.add(c);
            }
        }

        // 3. 组装 comments by replyId（评论作者名由后端补齐）
        Set<Long> userIds = new HashSet<>();
        for (Content c : allComments) if (c.getUserId() != null) userIds.add(c.getUserId());
        for (Content r : replies) if (r.getUserId() != null) userIds.add(r.getUserId());
        Map<Long, String> userNames = getDisplayNames(userIds);

        Map<Long, List<Map<String, Object>>> commentsByReply = new HashMap<>();
        for (Content c : allComments) {
            Long pid = extraLong(c.getExtra(), "parentId");
            if (pid == null) continue;
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("id", c.getContentId());
            cm.put("commentId", c.getContentId());
            cm.put("content", c.getContent());
            cm.put("comment", c.getContent());
            cm.put("createTime", c.getCreateTime());
            cm.put("commentTime", c.getCreateTime());
            cm.put("commentUserId", c.getUserId());
            cm.put("authorName", displayName(c.getUserId(), userNames));
            commentsByReply.computeIfAbsent(pid, k -> new ArrayList<>()).add(cm);
        }

        // 4. 组装 replies（展示字段：作者名、头像色、是否点过赞全部后端给）
        List<Map<String, Object>> result = new ArrayList<>();
        for (Content r : replies) {
            Long replyId = r.getContentId();
            String authorName = displayName(r.getUserId(), userNames);
            Map<String, Object> rm = new LinkedHashMap<>();
            rm.put("id", replyId);
            rm.put("replyId", replyId);
            rm.put("replyContent", r.getContent());
            rm.put("content", r.getContent());
            rm.put("createTime", r.getCreateTime());
            rm.put("replyTime", r.getCreateTime());
            rm.put("replyUserId", r.getUserId());
            rm.put("authorId", r.getUserId());
            rm.put("authorName", authorName);
            rm.put("authorColor", authorColor(r.getUserId(), authorName));
            rm.put("replyUser", extraLong(r.getExtra(), "replyUser"));
            rm.put("discussId", discussId);
            rm.put("comments", commentsByReply.getOrDefault(replyId, new ArrayList<>()));
            rm.put("loveCount", getReplyLoveCount(replyId));
            rm.put("loved", currentUserId != null && hasLoved(replyId, currentUserId));
            result.add(rm);
        }
        return result;
    }

    /** 批量取显示名：真实姓名优先，查询失败兜底"用户ID" */
    private Map<Long, String> getDisplayNames(Set<Long> userIds) {
        if (userIds.isEmpty() || userMapper == null) return Collections.emptyMap();
        Map<Long, String> names = new HashMap<>();
        try {
            for (Map<String, Object> user : userMapper.selectDisplayNamesByIds(userIds)) {
                Object userId = user.get("userId");
                if (!(userId instanceof Number)) continue;
                String realName = asNonBlank(user.get("userRealname"));
                String userName = asNonBlank(user.get("userName"));
                if (realName != null || userName != null) {
                    names.put(((Number) userId).longValue(), realName != null ? realName : userName);
                }
            }
        } catch (Exception ignored) {
            // 用户表不可用时兜底显示"用户ID"
        }
        return names;
    }

    /** 单个用户显示名：批量结果优先，兜底"用户+ID" */
    private String displayName(Long userId, Map<Long, String> names) {
        if (userId == null) return "未知用户";
        String name = names.get(userId);
        return name != null ? name : "用户" + userId;
    }

    /** 头像底色按作者稳定取色，前端不再自己算 */
    private String authorColor(Long userId, String authorName) {
        String[] palette = {"#409EFF", "#67C23A", "#E6A23C", "#F56C6C", "#909399", "#A855F7", "#06B6D4", "#F97316"};
        long seed = userId != null ? userId : (authorName == null ? 0L : authorName.hashCode());
        return palette[(int) (Math.abs(seed) % palette.length)];
    }

    /** 判断用户是否已点赞该回复 */
    private boolean hasLoved(Long replyId, Long userId) {
        try {
            QueryWrapper<Rel> qw = new QueryWrapper<>();
            qw.eq("rel_type", "LOVE_REPLY").eq("source_id", replyId).eq("target_id", userId);
            return relMapper.selectCount(qw) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private String asNonBlank(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }

    /** 新增回复：REPLY 记录 + extra.parentId 指向讨论 + 被回复人 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addReply(Long discussId, Long userId, String content, Long replyUser) {
        Content c = new Content();
        c.setContentType("REPLY");
        c.setContent(content);
        c.setUserId(userId);
        c.setTop(0);
        c.setIsDeleted(0);
        Map<String, Object> extra = new HashMap<>();
        extra.put("parentId", discussId);
        if (replyUser != null) extra.put("replyUser", replyUser);
        c.setExtra(extra);
        LocalDateTime now = LocalDateTime.now();
        c.setCreateTime(now);
        c.setUpdateTime(now);
        return contentMapper.insert(c) > 0;
    }

    /** 删除回复：is_deleted 置 1 软删除 */
    @Override
    public boolean deleteReply(Long replyId) {
        Content c = contentMapper.selectById(replyId);
        if (c == null) return false;
        c.setIsDeleted(1);
        c.setUpdateTime(LocalDateTime.now());
        return contentMapper.updateById(c) > 0;
    }

    /** 新增评论：COMMENT 记录 + extra.parentId 指向所属回复 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addComment(Long replyId, Long commentUserId, String comment) {
        Content c = new Content();
        c.setContentType("COMMENT");
        c.setContent(comment);
        c.setUserId(commentUserId);
        c.setTop(0);
        c.setIsDeleted(0);
        Map<String, Object> extra = new HashMap<>();
        extra.put("parentId", replyId);
        c.setExtra(extra);
        LocalDateTime now = LocalDateTime.now();
        c.setCreateTime(now);
        c.setUpdateTime(now);
        return contentMapper.insert(c) > 0;
    }

    /** 删除评论：is_deleted 置 1 软删除 */
    @Override
    public boolean deleteComment(Long commentId) {
        Content c = contentMapper.selectById(commentId);
        if (c == null) return false;
        c.setIsDeleted(1);
        c.setUpdateTime(LocalDateTime.now());
        return contentMapper.updateById(c) > 0;
    }

    /** 点赞/取消点赞回复（幂等切换），返回最新状态与计数 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> loveReply(Long replyId, Long userId) {
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.eq("rel_type", "LOVE_REPLY").eq("source_id", replyId).eq("target_id", userId);
        Rel exists = relMapper.selectOne(qw);
        boolean loved;
        if (exists != null) {
            relMapper.deleteById(exists.getRelId());
            loved = false;
        } else {
            Rel r = new Rel();
            r.setRelType("LOVE_REPLY");
            r.setSourceId(replyId);
            r.setTargetId(userId);
            Map<String, Object> extra = new HashMap<>();
            extra.put("source_type", "reply");
            r.setExtra(extra);
            r.setCreateTime(LocalDateTime.now());
            relMapper.insert(r);
            loved = true;
        }
        int count = getReplyLoveCount(replyId);
        Map<String, Object> res = new HashMap<>();
        res.put("loved", loved);
        res.put("count", count);
        return res;
    }

    /** 回复点赞数 = LOVE_REPLY 关系记录条数 */
    @Override
    public Integer getReplyLoveCount(Long replyId) {
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.eq("rel_type", "LOVE_REPLY").eq("source_id", replyId);
        Long count = relMapper.selectCount(qw);
        return count.intValue();
    }

    private Long extraLong(Map<String, Object> extra, String key) {
        if (extra == null || extra.get(key) == null) return null;
        try {
            return Long.valueOf(extra.get(key).toString());
        } catch (Exception e) { return null; }
    }
}
