package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 字典实体 - 对应表 aoa_dict
 * 统一了 aoa_status_list / aoa_type_list / aoa_subject 三张表
 *
 * dict_model 可取值:
 *   attend_status   - 考勤状态
 *   process_status  - 流程状态
 *   task_status     - 任务状态
 *   notice_status   - 公告状态
 *   attend_type     - 考勤类型
 *   process_type    - 流程类型
 *   holiday         - 假期/请假类型
 *   notice_type     - 公告类型
 *   task_type       - 任务类型
 *   note_type       - 笔记类型
 *   schedule_type   - 日程类型
 *   subject         - 费用科目
 */
@Data
@TableName("aoa_dict")
public class Dict implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId("dict_id")
    private Long dictId;

    /** 字典模型 (模块/类型)，如 attend_status, process_type, holiday */
    private String dictModel;

    /** 字典键 (编码) */
    private String dictKey;

    /** 字典值 (展示名称) */
    private String dictValue;

    /** 标签颜色 (可选) */
    private String dictColor;

    /** 排序值 */
    private Integer sortValue;

    /** 扩展字段 JSON (原 status_describe / type_describe / 其他扩展) */
    private String extra;
}
