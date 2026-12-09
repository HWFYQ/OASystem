package com.oacloud.discuss.service;

import java.util.List;
import java.util.Map;

/**
 * 投票业务接口（投票标题/选项/投票记录都存 aoa_content + aoa_rel）
 */
public interface VoteService {

    /** 讨论下的投票原始数据 */
    List<Map<String, Object>> getVoteByDiscussId(Long discussId);

    /**
     * 投票展示结构（标题、是否多选、总票数、我投过的选项）——由后端组装，前端直接渲染
     */
    Map<String, Object> getVoteView(Long discussId, Long userId);

    /** 新增投票标题（onevote：1 单选 / 2 多选） */
    boolean addVoteTitle(Long discussId, String title, Integer onevote);

    /** 新增投票选项 */
    boolean addVoteOption(Long titleId, String voteContent, String voteColor);

    /** 删除讨论下的投票（标题+选项+投票记录级联清理） */
    boolean deleteVoteByDiscussId(Long discussId);

    /** 提交投票：单选一个ID，多选多个；重复提交按覆盖处理 */
    Map<String, Object> submitVote(Long userId, Long discussId, List<Long> voteIds);

    /** 查询用户在某讨论的投票记录 */
    List<Map<String, Object>> getUserVoteRecord(Long userId, Long discussId);
}
