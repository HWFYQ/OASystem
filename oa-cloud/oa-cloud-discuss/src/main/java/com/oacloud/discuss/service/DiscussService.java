package com.oacloud.discuss.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.oacloud.common.result.PageResult;
import com.oacloud.discuss.entity.Content;
import com.oacloud.discuss.entity.Discuss;

import java.util.List;
import java.util.Map;

/**
 * 讨论业务接口
 *
 * <p>继承 MyBatis-Plus IService 获得通用 CRUD 能力，其余为讨论区专属业务方法。</p>
 */
public interface DiscussService extends IService<Content> {

    /**
     * 分页查询讨论列表
     * @param userId 当前查看者：用于计算「我是否点过赞」
     */
    PageResult<Map<String, Object>> getDiscussPage(Page<Discuss> page, String keyword, Long typeId,
                                                   Long publisherId, Long userId);

    /** 讨论列表（Feign 使用，可按发布人过滤） */
    List<Map<String, Object>> getDiscussList(Long userId);

    /** 讨论详情（含作者名、点赞数、我是否点过赞等展示字段） */
    Map<String, Object> getDiscussDetail(Long discussId, Long userId);

    /** 字典项（如 discuss_type）：{id, name, color}，供前端下拉/标签直接渲染 */
    List<Map<String, Object>> getDict(String model);

    /** 新增讨论（可附带创建投票） */
    boolean addDiscuss(Discuss discuss);

    /** 更新讨论 */
    boolean updateDiscuss(Discuss discuss);

    /** 删除讨论（级联清理回复/点赞/投票） */
    boolean deleteDiscuss(Long discussId);

    /** 设置/取消置顶 */
    boolean setTop(Long discussId, Integer top);

    /** 点赞/取消点赞（幂等切换），返回最新点赞数与是否已赞 */
    Map<String, Object> loveDiscuss(Long discussId, Long userId);

    /** 帖子点赞数 */
    Integer getLoveCount(Long discussId);
}
