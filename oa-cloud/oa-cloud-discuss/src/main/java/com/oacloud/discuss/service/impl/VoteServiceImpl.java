package com.oacloud.discuss.service.impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oacloud.discuss.entity.Content;
import com.oacloud.discuss.entity.Rel;
import com.oacloud.discuss.mapper.ContentMapper;
import com.oacloud.discuss.mapper.RelMapper;
import com.oacloud.discuss.service.VoteService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 投票业务实现：投票标题存 aoa_content（POLL_TITLE），选项与票数存 extra.options，
 * 投票记录存 aoa_rel（VOTE_USER，extra.option 记选项ID）。
 */
// @Service：注册为业务 Bean；@RequiredArgsConstructor：构造器注入 final 字段
@Service
@RequiredArgsConstructor
public class VoteServiceImpl implements VoteService {

    /** 通用内容表 Mapper（投票标题/选项） */
    private final ContentMapper contentMapper;

    /** 通用关系表 Mapper（投票记录） */
    private final RelMapper relMapper;

    /** 查询讨论下的投票原始数据（标题 + 选项列表） */
    @Override
    public List<Map<String, Object>> getVoteByDiscussId(Long discussId) {
        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", "POLL_TITLE").eq("is_deleted", 0);
        List<Content> list = contentMapper.selectList(qw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Content c : list) {
            Long pid = extraLong(c.getExtra(), "discussionId");
            if (pid == null || !pid.equals(discussId)) continue;
            Map<String, Object> m = new HashMap<>();
            m.put("titleId", c.getContentId());
            m.put("discussId", discussId);
            m.put("title", c.getTitle());
            m.put("onevote", c.getExtra() != null && c.getExtra().get("onevote") != null
                    ? Integer.valueOf(c.getExtra().get("onevote").toString()) : 1);
            List<Map<String, Object>> options = (List<Map<String, Object>>)
                    ((c.getExtra() != null && c.getExtra().get("options") != null) ? c.getExtra().get("options") : new ArrayList<>());
            m.put("options", options);
            result.add(m);
        }
        return result;
    }

    /** 投票展示结构：标题/是否多选/总票数/我投过的选项，全部后端组装 */
    @Override
    public Map<String, Object> getVoteView(Long discussId, Long userId) {
        List<Map<String, Object>> polls = getVoteByDiscussId(discussId);
        if (polls.isEmpty()) return null;
        Map<String, Object> poll = polls.get(0);

        // 我投过的选项（VOTE_USER.source_id = titleId）
        Set<Long> myOptions = new HashSet<>();
        if (userId != null) {
            Long titleId = poll.get("titleId") instanceof Number ? ((Number) poll.get("titleId")).longValue() : null;
            if (titleId != null) {
                try {
                    QueryWrapper<Rel> rqw = new QueryWrapper<>();
                    rqw.eq("rel_type", "VOTE_USER").eq("source_id", titleId).eq("target_id", userId);
                    for (Rel r : relMapper.selectList(rqw)) {
                        Long opt = extraLong(r.getExtra(), "option");
                        if (opt != null) myOptions.add(opt);
                    }
                } catch (Exception ignored) {
                    // 记录缺失不影响展示
                }
            }
        }

        List<Map<String, Object>> options = (List<Map<String, Object>>)
                (poll.get("options") instanceof List ? poll.get("options") : new ArrayList<>());
        List<Map<String, Object>> viewOptions = new ArrayList<>();
        int total = 0;
        for (int i = 0; i < options.size(); i++) {
            Map<String, Object> option = options.get(i) == null ? new HashMap<>() : options.get(i);
            Long optionId = extraLong(option, "optionId");
            int count = 0;
            if (option.get("voteCount") != null) {
                try {
                    count = Integer.parseInt(option.get("voteCount").toString());
                } catch (Exception ignored) {
                    count = 0;
                }
            }
            total += count;
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("id", optionId != null ? optionId : (long) (i + 1));
            vo.put("optionId", optionId);
            vo.put("optionText", option.get("name") != null ? option.get("name") : "");
            vo.put("count", count);
            vo.put("votedByMe", optionId != null && myOptions.contains(optionId));
            viewOptions.add(vo);
        }

        int onevote = poll.get("onevote") instanceof Number ? ((Number) poll.get("onevote")).intValue() : 1;
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("titleId", poll.get("titleId"));
        view.put("voteTitle", poll.get("title"));
        view.put("isMultiple", onevote == 2);
        view.put("totalCount", total);
        view.put("voted", !myOptions.isEmpty());
        view.put("options", viewOptions);
        return view;
    }

    /** 新增投票标题：POLL_TITLE 记录 + extra.discussionId/onevote/空选项列表 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addVoteTitle(Long discussId, String title, Integer onevote) {
        Content c = new Content();
        c.setContentType("POLL_TITLE");
        c.setTitle(title);
        c.setTop(0);
        c.setIsDeleted(0);
        Map<String, Object> extra = new HashMap<>();
        extra.put("discussionId", discussId);
        extra.put("onevote", onevote != null ? onevote : 1);
        extra.put("options", new ArrayList<>());
        c.setExtra(extra);
        LocalDateTime now = LocalDateTime.now();
        c.setCreateTime(now);
        c.setUpdateTime(now);
        return contentMapper.insert(c) > 0;
    }

    /** 新增投票选项：向 POLL_TITLE 的 extra.options 追加一项（optionId 用时间戳生成） */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addVoteOption(Long titleId, String voteContent, String voteColor) {
        Content c = contentMapper.selectById(titleId);
        if (c == null || !"POLL_TITLE".equals(c.getContentType())) return false;
        Map<String, Object> extra = c.getExtra() != null ? new HashMap<>(c.getExtra()) : new HashMap<>();
        List<Map<String, Object>> options = (List<Map<String, Object>>)
                (extra.get("options") != null ? extra.get("options") : new ArrayList<>());
        Long optionId = System.currentTimeMillis();
        Map<String, Object> opt = new HashMap<>();
        opt.put("optionId", optionId);
        opt.put("name", voteContent);
        if (voteColor != null) opt.put("voteColor", voteColor);
        opt.put("voteCount", 0);
        options.add(opt);
        extra.put("options", options);
        c.setExtra(extra);
        c.setUpdateTime(LocalDateTime.now());
        return contentMapper.updateById(c) > 0;
    }

    /** 删除讨论下的投票：POLL_TITLE 软删除（is_deleted=1） */
    @Override
    public boolean deleteVoteByDiscussId(Long discussId) {
        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", "POLL_TITLE").eq("is_deleted", 0);
        List<Content> list = contentMapper.selectList(qw);
        for (Content c : list) {
            Long pid = extraLong(c.getExtra(), "discussionId");
            if (pid != null && pid.equals(discussId)) {
                c.setIsDeleted(1);
                c.setUpdateTime(LocalDateTime.now());
                contentMapper.updateById(c);
            }
        }
        return true;
    }

    /**
     * 提交投票：选项票数 +1（写回 extra.options），同时插入 VOTE_USER 关系记录；
     * 单选已投过则跳过，多选允许多条记录。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submitVote(Long userId, Long discussId, List<Long> voteIds) {
        // voteIds 在原逻辑里是选项 VoteList 的 voteId（每个选项一条记录）。
        // 简化模型：我们的选项在 POLL_TITLE extra.options 里，每个选项有 optionId。
        // submit 接口传的 voteIds 视为 optionId 列表。
        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", "POLL_TITLE").eq("is_deleted", 0);
        List<Content> polls = contentMapper.selectList(qw);

        List<Content> targetPolls = new ArrayList<>();
        for (Content c : polls) {
            Long pid = extraLong(c.getExtra(), "discussionId");
            if (pid != null && pid.equals(discussId)) targetPolls.add(c);
        }
        if (targetPolls.isEmpty()) return Collections.singletonMap("success", false);

        for (Content poll : targetPolls) {
            // 检查是否已投票
            QueryWrapper<Rel> rqw = new QueryWrapper<>();
            rqw.eq("rel_type", "VOTE_USER").eq("source_id", poll.getContentId()).eq("target_id", userId);
            Long exists = relMapper.selectCount(rqw);
            Integer onevote = 1;
            if (poll.getExtra() != null && poll.getExtra().get("onevote") != null) {
                onevote = Integer.valueOf(poll.getExtra().get("onevote").toString());
            }
            // 单选：已投过就不更新
            if (onevote == 1 && exists > 0) continue;

            Map<String, Object> extra = poll.getExtra() != null ? new HashMap<>(poll.getExtra()) : new HashMap<>();
            List<Map<String, Object>> options = (List<Map<String, Object>>)
                    (extra.get("options") != null ? extra.get("options") : new ArrayList<>());

            for (Long optionId : voteIds) {
                for (Map<String, Object> opt : options) {
                    Long oid = extraLong(opt, "optionId");
                    if (oid != null && oid.equals(optionId)) {
                        int cnt = 0;
                        if (opt.get("voteCount") != null) cnt = Integer.valueOf(opt.get("voteCount").toString());
                        opt.put("voteCount", cnt + 1);

                        // 写 VOTE_USER 关系
                        Rel r = new Rel();
                        r.setRelType("VOTE_USER");
                        r.setSourceId(poll.getContentId());
                        r.setTargetId(userId);
                        Map<String, Object> re = new HashMap<>();
                        re.put("option", optionId);
                        r.setExtra(re);
                        r.setCreateTime(LocalDateTime.now());
                        relMapper.insert(r);
                    }
                }
            }
            extra.put("options", options);
            poll.setExtra(extra);
            poll.setUpdateTime(LocalDateTime.now());
            contentMapper.updateById(poll);
        }

        Map<String, Object> res = new HashMap<>();
        res.put("success", true);
        return res;
    }

    /** 查询用户在某讨论的投票记录（VOTE_USER 关系列表） */
    @Override
    public List<Map<String, Object>> getUserVoteRecord(Long userId, Long discussId) {
        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", "POLL_TITLE").eq("is_deleted", 0);
        List<Content> polls = contentMapper.selectList(qw);
        List<Long> targetPollIds = new ArrayList<>();
        for (Content c : polls) {
            Long pid = extraLong(c.getExtra(), "discussionId");
            if (pid != null && pid.equals(discussId)) targetPollIds.add(c.getContentId());
        }
        if (targetPollIds.isEmpty()) return new ArrayList<>();

        QueryWrapper<Rel> rqw = new QueryWrapper<>();
        rqw.eq("rel_type", "VOTE_USER").eq("target_id", userId).in("source_id", targetPollIds);
        List<Rel> rels = relMapper.selectList(rqw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Rel r : rels) {
            Map<String, Object> m = new HashMap<>();
            m.put("userId", r.getTargetId());
            m.put("titleId", r.getSourceId());
            m.put("option", r.getExtra() != null ? r.getExtra().get("option") : null);
            m.put("voteTime", r.getCreateTime());
            result.add(m);
        }
        return result;
    }

    private Long extraLong(Map<String, Object> extra, String key) {
        if (extra == null || extra.get(key) == null) return null;
        try {
            return Long.valueOf(extra.get(key).toString());
        } catch (Exception e) { return null; }
    }
}
