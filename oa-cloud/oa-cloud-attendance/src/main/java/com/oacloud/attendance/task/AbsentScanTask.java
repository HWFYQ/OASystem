package com.oacloud.attendance.task;

import com.oacloud.attendance.service.AttendService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * 考勤旷工定时扫描：
 * 1. 工作日上下班均未打卡的员工记为旷工；
 * 2. 统计窗口内累计旷工达到阈值的员工，向人事专员下发预警通知。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AbsentScanTask {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final AttendService attendService;

    @Scheduled(cron = "${attendance.absent-scan-cron:0 30 23 * * ?}")
    public void scanAbsent() {
        try {
            int marked = attendService.scanAbsent(LocalDate.now(BUSINESS_ZONE));
            List<Map<String, Object>> warnings = attendService.checkAbsentWarnings();
            log.info("考勤旷工扫描完成：判定旷工 {} 人次，新增预警 {} 条", marked, warnings.size());
        } catch (Exception exception) {
            log.error("考勤旷工扫描失败", exception);
        }
    }
}
