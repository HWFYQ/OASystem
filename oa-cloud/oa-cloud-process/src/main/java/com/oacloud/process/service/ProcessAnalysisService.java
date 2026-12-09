package com.oacloud.process.service;

import java.util.Map;

/**
 * 流程审批数据分析服务：瓶颈定位、时效统计、优化建议。
 */
// 接口只声明"能做什么"，具体怎么查库、怎么聚合在 ProcessAnalysisServiceImpl 里。
// 之所以定义接口：Controller 只依赖接口，将来换实现（比如改成走数据仓库）不用改上层。
public interface ProcessAnalysisService {

    /**
     * 流程瓶颈分析：各节点平均停留时长、流程类型耗时、优化建议。
     */
    // 无入参：统计范围是全库已结束流程 + 在途流程的已发生节点，不做按人过滤。
    // 返回的 Map 键（都由实现类填好，前端只渲染）：
    //   summary        汇总卡片：totalFinished/totalPending/avgTotalHours/medianTotalHours/maxTotalHours/timeoutRate/slowestStage
    //   byType         按流程类型聚合：type/count/avgHours/medianHours/maxHours/rejectedRate，按平均耗时降序
    //   byStage        按节点聚合：stage/count/avgHours/medianHours/maxHours/timeoutRate，按平均停留降序
    //   slowProcesses  最慢流程 TOP10：processId/type/totalHours
    //   suggestions    文字建议列表：level(info/warning/success)/title/detail
    //   updateTime     统计时间字符串，前端显示"数据统计于 xxx"
    Map<String, Object> bottleneckAnalysis();

    /**
     * 按流程类型 + 时间区间的趋势数据（用于大屏折线）。
     */
    // 参数：processType 流程类型，null/空串表示"全部类型"；
    //       startDate/endDate 是 yyyy-MM-dd 字符串，为 null 时实现类会兜底成"近 30 天 ~ 今天"。
    // 返回：dates 逐日日期数组（区间内每天都补齐，没数据的记 0，折线才不会断）；
    //       avgHoursSeries 类型 → 逐日平均小时数数组；countSeries 类型 → 逐日流程条数数组。
    // 两个 series 的数组长度都与 dates 一致，下标一一对应。
    Map<String, Object> trend(String processType, String startDate, String endDate);
}
