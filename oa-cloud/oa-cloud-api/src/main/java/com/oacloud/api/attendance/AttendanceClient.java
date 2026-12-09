package com.oacloud.api.attendance;

import com.oacloud.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 考勤日程服务 Feign 接口
 *
 * <p>供其它微服务代用户打卡、查询某月考勤记录与个人日程（如首页工作台汇总展示）。</p>
 */
// @FeignClient：声明式远程调用客户端
//   name = 目标服务名 oa-cloud-attendance（Nacos 服务发现）
//   path = 目标服务 context-path /attendance
@FeignClient(name = "oa-cloud-attendance", path = "/attendance")
public interface AttendanceClient {

    /**
     * 打卡考勤
     *
     * @param params 打卡参数（userId、打卡时间、类型等）
     * @return 打卡结果
     */
    // @PostMapping + @RequestBody：POST 请求，参数以 JSON 请求体传输
    @PostMapping("/api/attend")
    R<Map<String, Object>> attend(@RequestBody Map<String, Object> params);

    /**
     * 获取用户某月考勤记录
     *
     * @param userId 用户ID
     * @param year   年份
     * @param month  月份
     * @return 该月每天的打卡记录列表
     */
    @GetMapping("/api/attend/month")
    R<List<Map<String, Object>>> getMonthAttends(@RequestParam("userId") Long userId,
                                                  @RequestParam("year") Integer year,
                                                  @RequestParam("month") Integer month);

    /**
     * 获取日程列表
     *
     * @param userId 用户ID（路径参数，绑定 URL 占位符 {userId}）
     * @return 该用户的日程安排列表
     */
    @GetMapping("/api/schedule/user/{userId}")
    R<List<Map<String, Object>>> getUserSchedules(@PathVariable("userId") Long userId);
}
