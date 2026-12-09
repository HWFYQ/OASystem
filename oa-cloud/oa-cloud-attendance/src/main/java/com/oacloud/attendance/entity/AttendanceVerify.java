package com.oacloud.attendance.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Date;

/**
 * 考勤定位未校验核验单 - 对应表 aoa_attendance_verify
 *
 * <p>员工打卡时定位未校验（拿不到定位或精度不足）会自动生成一条，一次打卡一条，
 * 上班/下班分开判定。由人事专员核验：通过则打卡有效，未通过则计缺卡并通知本人补卡。
 * 系统管理员只能查看，不参与核验操作。</p>
 */
@Data
@TableName("aoa_attendance_verify")
public class AttendanceVerify implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：待核验 */
    public static final String STATUS_PENDING = "PENDING";
    /** 状态：核验通过 */
    public static final String STATUS_PASSED = "PASSED";
    /** 状态：核验未通过 */
    public static final String STATUS_REJECTED = "REJECTED";

    /** 打卡类型：上班 */
    public static final String PUNCH_AM = "AM";
    /** 打卡类型：下班 */
    public static final String PUNCH_PM = "PM";

    /** 主键 */
    @TableId(value = "verify_id", type = IdType.AUTO)
    private Long verifyId;

    /** 打卡记录ID */
    private Long attendsId;

    /** 被核验员工 */
    private Long userId;

    /** 考勤日期 */
    @JsonFormat(pattern = "yyyy-MM-dd", timezone = "GMT+8")
    private LocalDate attendDate;

    /** 打卡类型 AM/PM */
    private String punchType;

    /** 原始打卡时间 HH:mm，判定缺卡后仍保留作为证据 */
    private String punchTime;

    /** 未校验原因 */
    private String reason;

    /** 距公司中心距离（米） */
    private Integer distanceMeters;

    /** 定位精度（米） */
    private Integer accuracy;

    /** 状态 PENDING/PASSED/REJECTED */
    private String status;

    /** 核验人（人事专员） */
    private Long hrUserId;

    /** 核验人姓名 */
    private String hrUserName;

    /** 核验时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date hrTime;

    /** 核验意见 */
    private String hrOpinion;

    /** 处理完成时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date handledAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;
}
