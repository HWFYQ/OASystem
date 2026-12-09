package com.oacloud.attendance.service;

import com.oacloud.common.result.PageResult;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 人脸底库管理（人事侧）
 *
 * <p>归属：人事经理(HR_MANAGER) 与 人事专员(HR_SPECIALIST) 日常使用，
 * 系统管理员只保留兜底入口；员工自助录入/删除走 FaceService，不在这里。</p>
 *
 * <p>边界：**管理页面一律不返回人脸图像与特征值**，只给状态、时间、结论这类元信息；
 * 管理人也不代员工采集人脸，只提供"催录 / 重置 / 删除"三种动作。</p>
 */
public interface FaceManageService {

    /** 查看人脸底库 */
    String READ_PERMISSION = "attendance:face:read";
    /** 维护人脸底库（催录、重置、删除） */
    String MANAGE_PERMISSION = "attendance:face:manage";

    /**
     * 概览：覆盖率、需重录人数、今日校验情况与当前生效的人脸规则。
     * 百分比、通过率、提示文案都在后端算好，前端只负责渲染。
     */
    Map<String, Object> summary(Long requesterId);

    /**
     * 底库名单分页。
     *
     * @param status enrolled=已录入 / missing=未录入 / stale=算法变更需重录，空或 all 表示不过滤
     */
    PageResult<Map<String, Object>> list(long current, long size, Long deptId, Long userId,
                                         String userName, String status, Long requesterId);

    /**
     * 人脸校验流水分页。
     *
     * @param result pass=通过 / fail=未通过，空或 all 表示不过滤
     */
    PageResult<Map<String, Object>> logs(long current, long size, Long userId, String userName,
                                         LocalDate startDate, LocalDate endDate, String result, Long requesterId);

    /**
     * 催录：向未录入（或需重录）的员工发一条站内通知，让他自己去打卡页录脸。
     *
     * @param userIds 为空时自动定位全部未录入/需重录的人
     */
    Map<String, Object> remind(List<Long> userIds, String note, Long requesterId);

    /**
     * 重置：把底库置为停用，员工下次打卡前必须重新录入（保留记录便于追溯）。
     * 与 delete 的区别是"停用重录"而非"彻底删除不愿保留的生物特征"。
     */
    Map<String, Object> reset(List<Long> userIds, Long requesterId);

    /**
     * 删除：物理删除人脸特征。员工要求删除个人信息时必须删得干净。
     */
    Map<String, Object> remove(List<Long> userIds, Long requesterId);
}
