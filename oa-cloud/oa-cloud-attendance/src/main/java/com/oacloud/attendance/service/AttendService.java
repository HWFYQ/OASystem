package com.oacloud.attendance.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.attendance.entity.Attend;
import com.oacloud.attendance.entity.AttendanceSetting;
import com.oacloud.attendance.dto.AttendanceAdminOverview;
import com.oacloud.common.result.PageResult;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 考勤打卡服务接口（精简表适配版）
 * 保持前端契约不变：打卡 / 分页查询 / 月视图 / 迟到判断
 */
public interface AttendService {

    /**
     * 打卡考勤
     * @param params 包含 userId, typeId, attendsIp, attendsRemark 等
     * @return 打卡结果（保持旧字段名称）
     */
    Map<String, Object> attend(Map<String, Object> params);

    /**
     * 分页查询考勤记录
     * @param attendDate 精确到某一天的考勤日期(yyyy-MM-dd)，可选
     * @param statusKey 考勤状态(10正常 11迟到 12早退 13缺卡 14旷工)，可选
     */
    PageResult<Map<String, Object>> getAttendPage(Page<Attend> page, Long userId, String attendDate,
                                                  String startDate, String endDate, Integer statusKey);

    /**
     * 获取用户某月考勤记录（月视图）
     */
    List<Map<String, Object>> getMonthAttends(Long userId, Integer year, Integer month);

    /**
     * 获取用户某月考勤统计
     */
    Map<String, Object> getMonthAttendStats(Long userId, Integer year, Integer month);

    /** 获取当前上下班时间配置。 */
    AttendanceSetting getAttendanceSetting();

    /** 仅系统管理员可更新上下班时间配置。 */
    AttendanceSetting updateAttendanceSetting(Map<String, Object> params, Long requesterId);

    /** Administrator overview containing rule execution and recent attendance data. */
    AttendanceAdminOverview getAttendanceAdminOverview(Integer days, Long requesterId);

    /**
     * 根据ID获取考勤详情
     */
    Attend getAttendById(Long attendsId);

    /**
     * 更新考勤记录
     */
    boolean updateAttend(Attend attend);

    /**
     * 删除考勤记录
     */
    boolean deleteAttend(Long attendsId);

    // ==================== 人事专员考勤管理 ====================

    /** 人事专员分页查询打卡记录（含用户/部门信息） */
    PageResult<Map<String, Object>> recordPage(long current, long size, Long deptId, Long userId, String userName,
                                                  String startDate, String endDate, String amStatus, Long requesterId);

    /** 人事专员新增/补录打卡记录 */
    Map<String, Object> createRecord(Map<String, Object> payload, Long requesterId);

    /** 人事专员编辑打卡记录 */
    Map<String, Object> updateRecord(Long attendsId, Map<String, Object> payload, Long requesterId);

    /** 人事专员删除打卡记录 */
    void deleteRecord(Long attendsId, Long requesterId);

    /** 人事专员批量删除打卡记录 */
    void batchDeleteRecords(List<Long> ids, Long requesterId);

    /** 导出打卡记录 */
    byte[] exportRecords(Long deptId, Long userId, String userName, String startDate, String endDate,
                         String amStatus, Long requesterId);

    /** 导入外部考勤数据（返回成功条数） */
    int importRecords(List<Map<String, Object>> rows, Long requesterId);

    /** 打卡统计概览卡片 */
    Map<String, Object> statisticsOverview(Long deptId, Long userId, String startDate, String endDate, Long requesterId);

    /** 打卡统计分页（按人汇总） */
    PageResult<Map<String, Object>> statisticsPage(long current, long size, Long deptId, Long userId, String userName,
                                                    String startDate, String endDate, Boolean onlyAbnormal,
                                                    Long requesterId);

    /** 导出打卡统计 */
    byte[] exportStatistics(Long deptId, Long userId, String userName, String startDate, String endDate,
                            Boolean onlyAbnormal, Long requesterId);

    /** 查看某员工在指定周期的每日明细 */
    List<Map<String, Object>> statisticsDetail(Long userId, String startDate, String endDate, Long requesterId);

    // ==================== 旷工判定与人事预警 ====================

    /**
     * 扫描指定日期的旷工：工作日既未打上班卡也未打下班卡的员工记为旷工（status_key=14）。
     * 权限由 Controller 校验，定时任务直接调用。
     * @return 本次判定为旷工的人数
     */
    int scanAbsent(LocalDate date);

    /**
     * 按统计窗口累计旷工天数，达到阈值的员工向人事专员下发预警通知。
     * @return 本次新增下发的预警列表
     */
    List<Map<String, Object>> checkAbsentWarnings();

    /** 查询已下发的旷工预警列表 */
    List<Map<String, Object>> listAbsentWarnings(int days);

    // ==================== 定位未校验核验（人事专员核验，系统管理员只读） ====================

    /**
     * 分页查询定位未校验核验单
     * @param status PENDING待核验 / PASSED核验通过 / REJECTED核验未通过，为空表示全部
     */
    PageResult<Map<String, Object>> verifyPage(long current, long size, Long userId, String userName,
                                                String startDate, String endDate, String status, Long requesterId);

    /** 核验单概览：待核验数、超期未核验数、已通过数、未通过数 */
    Map<String, Object> verifyStats(Long requesterId);

    /**
     * 人事专员核验。result=PASS 打卡有效；result=REJECT 该次打卡计缺卡并通知本人走补卡。
     * 系统管理员没有 attendance:verify:handle 权限，接口层面会被拒绝。
     */
    Map<String, Object> verifyHandle(Map<String, Object> payload, Long requesterId);
}
