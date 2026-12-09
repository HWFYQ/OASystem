package com.oacloud.process.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 流程定义 Entity - aoa_process_definition
 * 一种业务类型（holiday/bursement/…）对应一套审批链。
 */
// @Data（Lombok）：自动生成所有字段的 getter/setter、toString、equals、hashCode，下面不用手写
@Data
// @TableName：指定对应的物理表名；类名 ProcessDefinition 与表名 aoa_process_definition 不一致，必须显式写
@TableName("aoa_process_definition")
// implements Serializable：实现序列化接口，方便缓存/跨服务传输（Spring Data、Redis 缓存都要求）
public class ProcessDefinition implements Serializable {

    // serialVersionUID 是序列化版本号：字段结构变化时用它判断缓存是否还能反序列化
    private static final long serialVersionUID = 1L;

    // @TableId：标记这是主键；value = "def_id" 是表里的列名，type = IdType.AUTO 表示主键由数据库自增生成
    @TableId(value = "def_id", type = IdType.AUTO)
    private Long defId;

    /** 流程类型 */
    // 值域：holiday 请假 / bursement 报销 / evection 出差 / overtime 加班 / regular 转正 / resign 离职 / notepaper 便签
    // 同一个 processType 会有多条记录，靠 version + status 区分哪一条是当前生效的
    private String processType;

    /** 流程名称 */
    // 给用户看的名字，如"请假审批流程"；同类型的多个版本一般共用同一个名称
    private String defName;

    /** 版本号 */
    // 从 1 开始，每次 publishNewVersion 复制出一份新链就 +1，数字越大越新
    private Integer version;

    /** 1启用 0停用 2历史版本（被新版本取代，在途流程仍按此行执行） */
    // 新建流程时只取 status = 1 的那一条；停用后历史流程仍能按自己的 def_id 继续推进
    private Integer status;

    // 备注/说明，可空
    private String remark;

    // @JsonFormat：只影响返回给前端的 JSON 格式，按 pattern 输出 "2026-12-07 09:30:00"；
    // timezone = GMT+8 保证不管服务器在哪个时区都按北京时间输出
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /** 最后更新时间（改名称/状态/节点后刷新） */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;

    /** 发布时间 */
    // 点"发布新版本"那一刻的时间；未发布过的定义这个字段为空
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date publishedTime;

    /** 上一版本定义ID，便于追溯版本 lineage */
    // 新版指向旧版的 def_id，顺着 parent_def_id 往上就能还原整条版本链
    private Long parentDefId;
}
