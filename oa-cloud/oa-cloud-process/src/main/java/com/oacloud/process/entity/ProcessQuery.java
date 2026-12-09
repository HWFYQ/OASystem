package com.oacloud.process.entity;

import lombok.Data;

/**
 * 流程列表筛选条件。
 * 前端只负责收集条件并回传，条件如何翻译成 SQL 由后端决定。
 */
// @Data（Lombok）：生成 getter/setter，Service 里用 query.getProcessName() 这类方法取值
@Data
// 注意：本类不对应任何表，只是 Controller → Service 之间传筛选条件的载体，所以没有 @TableName 也没有主键
public class ProcessQuery {

    /** 流程名称（模糊） */
    // 对应 SQL: process_name LIKE '%关键字%'；为空表示不按名称过滤
    private String processName;

    /** 流程类型：字典 key / 英文类型码 / 中文名 均可 */
    // 三种写法都能识别：ProcessServiceImpl 会通过 TYPE_CODE_TO_DICT_KEY 等映射表归一成库里存的值，
    // 然后再展开成 IN (...) 集合（因为同一类型在库里可能同时存在新旧两种写法）
    private String processType;

    /** 流程状态：字典 key（新旧编码由后端展开为兼容集合） */
    // 例：传 2（审批中）时，后端会展开成 in (1,2) 之类的兼容集合，兼容历史数据的旧编码
    private Integer processStatus;

    /** 申请时间起（yyyy-MM-dd） */
    // 字符串形式从前端来，Service 用 parseDayStart 解析成当天 00:00:00 再作为 >= 条件
    private String startDate;

    /** 申请时间止（yyyy-MM-dd，含当天 23:59:59） */
    // Service 用 parseDayEnd 解析成当天 23:59:59 再作为 <= 条件，否则当天的单据会被漏掉
    private String endDate;
}
