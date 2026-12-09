package com.oacloud.attendance.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 人脸打卡校验流水 - 对应表 aoa_attendance_face_log
 *
 * <p>每次打卡尝试留一条（通过/未通过都记），用于事后追溯和阈值标定：
 * 相似度、当次生效阈值、耗时、失败原因都在里面。</p>
 */
@Data
@TableName("aoa_attendance_face_log")
public class AttendanceFaceLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "log_id", type = IdType.AUTO)
    private Long logId;

    /** 被校验用户 */
    private Long userId;

    /** 考勤日期 */
    private LocalDate attendDate;

    /** AM 上班 / PM 下班 */
    private String punchType;

    /** 1通过 0未通过 */
    private Integer verified;

    /** 相似度 0~1 */
    private BigDecimal similarity;

    /** 当次生效阈值 */
    private BigDecimal threshold;

    /** 活体是否通过：1是 0否 */
    private Integer liveness;

    /** 图像质量分 0~1 */
    private BigDecimal quality;

    /** 本次使用的识别方案 */
    private String provider;

    /** 校验耗时（毫秒） */
    private Integer elapsedMs;

    /** 未通过原因 */
    private String message;

    /** 打卡现场图路径 */
    private String imagePath;

    /** 来源IP */
    private String ip;

    private LocalDateTime createTime;
}
