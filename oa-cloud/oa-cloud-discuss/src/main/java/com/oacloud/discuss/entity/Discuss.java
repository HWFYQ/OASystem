package com.oacloud.discuss.entity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 讨论 DTO - 兼容旧前端参数
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class Discuss implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 帖子ID */
    private Long discussId;

    /** 帖子标题 */
    // @NotBlank：Bean Validation 校验注解，请求时该字段不能为空/空白，失败由全局异常处理器返回 400
    @NotBlank(message = "帖子标题不能为空")
    private String discussTitle;

    /** 帖子正文 */
    @NotBlank(message = "帖子正文不能为空")
    private String discussContent;

    /** 发布时间 */
    private Date discussTime;

    /** 分类id */
    private Long typeId;

    /** 是否置顶：1 置顶 / 0 普通 */
    private Integer discussTop;

    /** 浏览量 */
    private Long discussVisits;

    /** 点赞数 */
    private Long discussLove;

    /** 发布人用户ID */
    // @NotNull：Bean Validation 校验注解，发布人不能为 null
    @NotNull(message = "发布人不能为空")
    private Long discussUid;

    /** 帖子状态ID */
    private Long discussStatusId;

    /** Display name saved at publish time; omitted for anonymous posts. */
    private String authorName;

    /** Keep the user ID for authorization while hiding the display name. */
    private Boolean anonymous;

    /** 随帖创建的投票标题（可空） */
    private String voteTitle;

    /** 投票类型：1 单选 / 2 多选 */
    private Integer voteType;

    /** 投票选项列表 */
    private List<String> voteOptions;
}
