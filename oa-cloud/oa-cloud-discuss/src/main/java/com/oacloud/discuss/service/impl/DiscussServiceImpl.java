package com.oacloud.discuss.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.common.result.PageResult;
import com.oacloud.discuss.entity.Content;
import com.oacloud.discuss.entity.Dict;
import com.oacloud.discuss.entity.Discuss;
import com.oacloud.discuss.entity.Rel;
import com.oacloud.discuss.mapper.ContentMapper;
import com.oacloud.discuss.mapper.DictMapper;
import com.oacloud.discuss.mapper.RelMapper;
import com.oacloud.discuss.mapper.UserMapper;
import com.oacloud.discuss.service.DiscussService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 讨论业务实现：帖子存 aoa_content（content_type=DISCUSS），
 * 点赞存 aoa_rel（LOVE_DISCUSS），展示字段（作者名/类型名/头像色/回复数）后端组装。
 */
// @Service：注册为业务 Bean；@RequiredArgsConstructor：构造器注入 final 字段
@Service
@RequiredArgsConstructor
public class DiscussServiceImpl extends ServiceImpl<ContentMapper, Content> implements DiscussService {

    /** 通用关系表 Mapper（点赞记录） */
    private final RelMapper relMapper;

    /** 用户表 Mapper（批量查作者显示名） */
    private final UserMapper userMapper;

    /** 字典表 Mapper（讨论类型名称） */
    private final DictMapper dictMapper;

    /** 内容类型常量：帖子 */
    private static final String CT_DISCUSS = "DISCUSS";

    /**
     * 分页查询讨论列表：置顶优先，再按发布时间倒序。
     */
    @Override
    public PageResult<Map<String, Object>> getDiscussPage(Page<Discuss> page, String keyword, Long typeId,
                                                          Long publisherId, Long userId) {
        QueryWrapper<Content> qw = new QueryWrapper<>();
        // 只查未删除的帖子
        qw.eq("content_type", CT_DISCUSS).eq("is_deleted", 0);
        // 标题或正文模糊搜索
        if (keyword != null && !keyword.isEmpty()) {
            qw.and(w -> w.like("title", keyword).or().like("content", keyword));
        }
        if (typeId != null) qw.eq("type_key", String.valueOf(typeId));
        if (publisherId != null) qw.eq("user_id", publisherId);
        // 置顶帖排最前，其余按发布时间倒序
        qw.orderByDesc("top").orderByDesc("create_time");

        Page<Content> p = new Page<>(page.getCurrent(), page.getSize());
        Page<Content> resultPage = this.page(p, qw);

        // 批量构建展示上下文（作者名/回复数/点赞），避免逐条查询
        DiscussViewContext ctx = buildContext(resultPage.getRecords(), userId);
        List<Map<String, Object>> records = new ArrayList<>();
        for (Content c : resultPage.getRecords()) {
            records.add(toDiscussMap(c, ctx));
        }
        return PageResult.of(records, resultPage.getTotal(), resultPage.getCurrent(), resultPage.getSize());
    }

    /** 讨论列表（Feign 使用，可按查看者计算点赞态） */
    @Override
    public List<Map<String, Object>> getDiscussList(Long userId) {
        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", CT_DISCUSS).eq("is_deleted", 0)
          .orderByDesc("top").orderByDesc("create_time");
        List<Content> list = this.list(qw);
        DiscussViewContext ctx = buildContext(list, userId);
        List<Map<String, Object>> res = new ArrayList<>();
        for (Content c : list) res.add(toDiscussMap(c, ctx));
        return res;
    }

    /**
     * 讨论详情：每次查看浏览量 +1（写回 extra.view_count），再返回组装后的展示 Map。
     */
    @Override
    public Map<String, Object> getDiscussDetail(Long discussId, Long userId) {
        Content c = this.getById(discussId);
        if (c == null) return new HashMap<>();
        Map<String, Object> extra = c.getExtra() == null ? new HashMap<>() : new HashMap<>(c.getExtra());
        long views = 0L;
        if (extra.get("view_count") != null) {
            views = Long.valueOf(extra.get("view_count").toString());
        }
        // 浏览量自增并回写
        views++;
        extra.put("view_count", views);
        c.setExtra(extra);
        c.setUpdateTime(LocalDateTime.now());
        this.updateById(c);
        return toDiscussMap(c, buildContext(Collections.singletonList(c), userId));
    }

    /** 讨论字典项（discuss_type 等），按字典ID升序返回 */
    @Override
    public List<Map<String, Object>> getDict(String model) {
        if (model == null || model.isBlank() || dictMapper == null) return Collections.emptyList();
        try {
            QueryWrapper<Dict> qw = new QueryWrapper<>();
            qw.eq("dict_model", model).orderByAsc("dict_id");
            List<Map<String, Object>> res = new ArrayList<>();
            for (Dict d : dictMapper.selectList(qw)) {
                Map<String, Object> m = new LinkedHashMap<>();
                Object id;
                try {
                    id = Long.valueOf(d.getDictKey().trim());
                } catch (Exception e) {
                    id = d.getDictKey();
                }
                m.put("id", id);
                m.put("name", d.getDictValue());
                m.put("color", d.getDictColor());
                res.add(m);
            }
            return res;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    /** 字典名称：从 aoa_dict 读取 */
    private String dictName(String model, String key) {
        if (model == null || key == null || key.isBlank() || dictMapper == null) return null;
        try {
            QueryWrapper<Dict> qw = new QueryWrapper<>();
            qw.eq("dict_model", model).eq("dict_key", key.trim()).last("LIMIT 1");
            Dict d = dictMapper.selectOne(qw);
            return d == null ? null : d.getDictValue();
        } catch (Exception e) {
            return null;
        }
    }

    /** 展示所需的批量上下文：作者名、回复数、我点过的赞 */
    private DiscussViewContext buildContext(Collection<Content> contents, Long userId) {
        DiscussViewContext ctx = new DiscussViewContext();
        ctx.authorNames = getAuthorNames(contents);

        List<Long> ids = new ArrayList<>();
        for (Content c : contents) {
            if (c.getContentId() != null) ids.add(c.getContentId());
        }
        if (!ids.isEmpty()) {
            // 回复数：REPLY 的 extra.parentId 指向讨论
            try {
                QueryWrapper<Content> rQw = new QueryWrapper<>();
                rQw.eq("content_type", "REPLY")
                        .and(w -> w.eq("is_deleted", 0).or().isNull("is_deleted"));
                for (Content r : this.list(rQw)) {
                    Long pid = extraLong(r.getExtra(), "parentId");
                    if (pid != null && ids.contains(pid)) {
                        ctx.replyCounts.merge(pid, 1, Integer::sum);
                    }
                }
            } catch (Exception ignored) {
                // 统计失败不影响主流程
            }
            // 我点过赞的讨论
            if (userId != null) {
                try {
                    QueryWrapper<Rel> lQw = new QueryWrapper<>();
                    lQw.eq("rel_type", "LOVE_DISCUSS").eq("target_id", userId).in("source_id", ids);
                    for (Rel rel : relMapper.selectList(lQw)) {
                        if (rel.getSourceId() != null) ctx.lovedIds.add(rel.getSourceId());
                    }
                } catch (Exception ignored) {
                    // 同上
                }
            }
        }
        return ctx;
    }

    private Long extraLong(Map<String, Object> extra, String key) {
        if (extra == null || extra.get(key) == null) return null;
        try {
            return Long.valueOf(extra.get(key).toString().trim());
        } catch (Exception e) {
            return null;
        }
    }

    /** 展示上下文内部类：一次批量计算，列表渲染时复用 */
    private static final class DiscussViewContext {
        /** 帖子ID -> 作者显示名 */
        private Map<Long, String> authorNames = Collections.emptyMap();
        /** 帖子ID -> 回复数 */
        private final Map<Long, Integer> replyCounts = new HashMap<>();
        /** 当前用户点过赞的帖子ID集合 */
        private final Set<Long> lovedIds = new HashSet<>();
    }

    /**
     * 新增讨论：帖子落 aoa_content；若带投票则同事务再落 POLL_TITLE 记录（选项存 extra.options）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addDiscuss(Discuss discuss) {
        Content c = new Content();
        c.setContentType(CT_DISCUSS);
        c.setTitle(discuss.getDiscussTitle());
        c.setContent(discuss.getDiscussContent());
        c.setUserId(discuss.getDiscussUid());
        if (discuss.getTypeId() != null) c.setTypeKey(String.valueOf(discuss.getTypeId()));
        if (discuss.getDiscussStatusId() != null) c.setStatusKey(String.valueOf(discuss.getDiscussStatusId()));
        c.setTop(discuss.getDiscussTop() != null && discuss.getDiscussTop() == 1 ? 1 : 0);
        Map<String, Object> extra = new HashMap<>();
        extra.put("view_count", 0L);
        boolean anonymous = Boolean.TRUE.equals(discuss.getAnonymous());
        extra.put("anonymous", anonymous);
        if (!anonymous && discuss.getAuthorName() != null && !discuss.getAuthorName().isBlank()) {
            extra.put("author_name", discuss.getAuthorName().trim());
        }
        boolean hasVote = discuss.getVoteTitle() != null && !discuss.getVoteTitle().isBlank()
                && discuss.getVoteOptions() != null && !discuss.getVoteOptions().isEmpty();
        if (hasVote && discuss.getVoteOptions().stream()
                .filter(option -> option != null && !option.isBlank()).count() < 2) {
            return false;
        }
        extra.put("has_vote", hasVote);
        c.setExtra(extra);
        LocalDateTime now = LocalDateTime.now();
        c.setCreateTime(now);
        c.setUpdateTime(now);
        c.setIsDeleted(0);
        if (!this.save(c)) return false;
        if (hasVote) {
            Content poll = new Content();
            poll.setContentType("POLL_TITLE");
            poll.setTitle(discuss.getVoteTitle().trim());
            poll.setTop(0);
            poll.setIsDeleted(0);
            Map<String, Object> pollExtra = new HashMap<>();
            pollExtra.put("discussionId", c.getContentId());
            pollExtra.put("onevote", discuss.getVoteType() != null ? discuss.getVoteType() : 1);
            List<Map<String, Object>> options = new ArrayList<>();
            long optionSeed = System.currentTimeMillis();
            for (String option : discuss.getVoteOptions()) {
                if (option == null || option.isBlank()) continue;
                Map<String, Object> item = new HashMap<>();
                item.put("optionId", optionSeed++);
                item.put("name", option.trim());
                item.put("voteCount", 0);
                options.add(item);
            }
            if (options.size() < 2) return false;
            pollExtra.put("options", options);
            poll.setExtra(pollExtra);
            poll.setCreateTime(now);
            poll.setUpdateTime(now);
            if (!this.save(poll)) {
                throw new IllegalStateException("保存投票失败");
            }
        }
        return true;
    }

    /** 更新讨论：按传入字段增量更新（null 不覆盖） */
    @Override
    public boolean updateDiscuss(Discuss discuss) {
        Content c = this.getById(discuss.getDiscussId());
        if (c == null) return false;
        if (discuss.getDiscussTitle() != null) c.setTitle(discuss.getDiscussTitle());
        if (discuss.getDiscussContent() != null) c.setContent(discuss.getDiscussContent());
        if (discuss.getTypeId() != null) c.setTypeKey(String.valueOf(discuss.getTypeId()));
        if (discuss.getDiscussStatusId() != null) c.setStatusKey(String.valueOf(discuss.getDiscussStatusId()));
        if (discuss.getDiscussTop() != null) c.setTop(discuss.getDiscussTop() == 1 ? 1 : 0);
        c.setUpdateTime(LocalDateTime.now());
        return this.updateById(c);
    }

    /** 删除讨论：is_deleted 置 1 的软删除，保留数据可追溯 */
    @Override
    public boolean deleteDiscuss(Long discussId) {
        Content c = this.getById(discussId);
        if (c == null) return false;
        c.setIsDeleted(1);
        c.setUpdateTime(LocalDateTime.now());
        return this.updateById(c);
    }

    /** 设置/取消置顶（top 字段 1/0） */
    @Override
    public boolean setTop(Long discussId, Integer top) {
        Content c = this.getById(discussId);
        if (c == null) return false;
        c.setTop((top != null && top == 1) ? 1 : 0);
        c.setUpdateTime(LocalDateTime.now());
        return this.updateById(c);
    }

    /**
     * 点赞/取消点赞（幂等切换）：已有点赞记录则删除（取消），否则插入；返回最新状态与计数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> loveDiscuss(Long discussId, Long userId) {
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.eq("rel_type", "LOVE_DISCUSS").eq("source_id", discussId).eq("target_id", userId);
        Rel exists = relMapper.selectOne(qw);
        boolean loved;
        if (exists != null) {
            // 已点过赞 → 删除记录即取消点赞
            relMapper.deleteById(exists.getRelId());
            loved = false;
        } else {
            Rel r = new Rel();
            r.setRelType("LOVE_DISCUSS");
            r.setSourceId(discussId);
            r.setTargetId(userId);
            r.setCreateTime(LocalDateTime.now());
            relMapper.insert(r);
            loved = true;
        }
        int count = getLoveCount(discussId);
        Map<String, Object> res = new HashMap<>();
        res.put("loved", loved);
        res.put("count", count);
        return res;
    }

    /** 帖子点赞数 = LOVE_DISCUSS 关系记录条数 */
    @Override
    public Integer getLoveCount(Long discussId) {
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.eq("rel_type", "LOVE_DISCUSS").eq("source_id", discussId);
        Long count = relMapper.selectCount(qw);
        return count.intValue();
    }

    /**
     * 帖子实体 -> 前端 Map：新旧字段名双输出，作者名/类型名/头像色/回复数/点赞态等展示字段统一组装。
     */
    private Map<String, Object> toDiscussMap(Content c, DiscussViewContext ctx) {
        Map<String, Object> m = new LinkedHashMap<>();
        Long discussId = c.getContentId();
        m.put("id", discussId);
        m.put("discussId", discussId);
        m.put("discussTitle", c.getTitle());
        m.put("discussContent", c.getContent());
        m.put("discussTime", c.getCreateTime());
        // 类型名称由后端查字典返回
        m.put("typeName", dictName("discuss_type", c.getTypeKey()));
        try {
            m.put("typeId", c.getTypeKey() != null ? Long.valueOf(c.getTypeKey()) : null);
        } catch (Exception e) { m.put("typeId", null); }
        m.put("discussTop", c.getTop() != null ? c.getTop() : 0);
        m.put("isTop", c.getTop() != null && c.getTop() == 1);
        long views = 0L;
        if (c.getExtra() != null && c.getExtra().get("view_count") != null) {
            views = Long.valueOf(c.getExtra().get("view_count").toString());
        }
        m.put("discussVisits", views);
        m.put("viewCount", views);
        m.put("discussLove", (long) getLoveCount(c.getContentId()));
        m.put("loveCount", getLoveCount(c.getContentId()));
        m.put("discussUid", c.getUserId());
        m.put("authorId", c.getUserId());
        boolean anonymous = c.getExtra() != null && Boolean.TRUE.equals(c.getExtra().get("anonymous"));
        m.put("anonymous", anonymous);
        String authorName = anonymous ? "匿名" : getAuthorName(c, ctx.authorNames);
        m.put("authorName", authorName);
        // 头像底色由后端按作者稳定分配，前端不再自己算
        m.put("authorColor", authorColor(c.getUserId(), authorName));
        m.put("createTime", c.getCreateTime());
        m.put("hasVote", c.getExtra() != null && Boolean.TRUE.equals(c.getExtra().get("has_vote")));
        m.put("replyCount", ctx.replyCounts.getOrDefault(discussId, 0));
        m.put("commentCount", ctx.replyCounts.getOrDefault(discussId, 0));
        m.put("loved", ctx.lovedIds.contains(discussId));
        m.put("attachments", c.getAttachIds() == null ? Collections.emptyList() : c.getAttachIds());
        try {
            m.put("discussStatusId", c.getStatusKey() != null ? Long.valueOf(c.getStatusKey()) : null);
        } catch (Exception e) { m.put("discussStatusId", null); }
        return m;
    }

    /** 作者头像底色：同色板按作者稳定取色 */
    private String authorColor(Long userId, String authorName) {
        String[] palette = {"#409EFF", "#67C23A", "#E6A23C", "#F56C6C", "#909399", "#A855F7", "#06B6D4", "#F97316"};
        long seed = userId != null ? userId : (authorName == null ? 0L : authorName.hashCode());
        return palette[(int) (Math.abs(seed) % palette.length)];
    }

    /** 批量取作者显示名（真实姓名优先，匿名帖不入集合） */
    private Map<Long, String> getAuthorNames(Collection<Content> contents) {
        Set<Long> userIds = new HashSet<>();
        for (Content content : contents) {
            boolean anonymous = content.getExtra() != null && Boolean.TRUE.equals(content.getExtra().get("anonymous"));
            if (!anonymous && content.getUserId() != null) {
                userIds.add(content.getUserId());
            }
        }
        if (userIds.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<Long, String> authorNames = new HashMap<>();
        for (Map<String, Object> user : userMapper.selectDisplayNamesByIds(userIds)) {
            Object userId = user.get("userId");
            if (!(userId instanceof Number)) {
                continue;
            }
            String realName = asNonBlankString(user.get("userRealname"));
            String userName = asNonBlankString(user.get("userName"));
            if (realName != null || userName != null) {
                authorNames.put(((Number) userId).longValue(), realName != null ? realName : userName);
            }
        }
        return authorNames;
    }

    /** 取单个作者名：优先批量上下文，其次帖子发布时快照的 author_name，兜底"未知用户" */
    private String getAuthorName(Content content, Map<Long, String> authorNames) {
        String databaseName = authorNames.get(content.getUserId());
        if (databaseName != null) {
            return databaseName;
        }
        if (content.getExtra() != null && content.getExtra().get("author_name") != null) {
            String name = asNonBlankString(content.getExtra().get("author_name"));
            if (name != null) return name;
        }
        return "未知用户";
    }

    private String asNonBlankString(Object value) {
        if (value == null) {
            return null;
        }
        String stringValue = value.toString().trim();
        return stringValue.isEmpty() ? null : stringValue;
    }
}
