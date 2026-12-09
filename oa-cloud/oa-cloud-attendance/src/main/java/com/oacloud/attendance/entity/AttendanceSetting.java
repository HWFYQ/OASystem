package com.oacloud.attendance.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 全局考勤作息配置，系统仅使用 setting_id=1 的记录。 */
@Data
@TableName("aoa_attendance_setting")
public class AttendanceSetting implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "setting_id", type = IdType.INPUT)
    private Long settingId;

    private String workStartTime;

    private String workEndTime;

    private String ruleName;

    /** ISO weekday numbers separated by commas: Monday=1, Sunday=7. */
    private String workDays;

    private Integer lateGraceMinutes;

    private Integer earlyLeaveGraceMinutes;

    private Integer enabled;

    /** 旷工预警阈值：统计窗口内累计旷工达到该天数即向人事专员预警 */
    private Integer absentThresholdDays;

    /** 是否启用旷工预警：0关闭 1启用 */
    private Integer absentNotifyEnabled;

    /** 上班最早可打卡时间（HH:mm），默认 07:00；早于该时间不能打卡 */
    private String checkInStartTime;

    /** 上班正常打卡截止时间（HH:mm），默认 09:00；超过该时间仍可打卡，按迟到记录 */
    private String checkInEndTime;

    /** 下班最早可打卡时间（HH:mm），默认 18:00；早于该时间不能打卡，早于下班时间的打卡记为早退 */
    private String checkOutStartTime;

    /** 下班参考截止时间（HH:mm），默认 20:00；超过该时间仍可打卡，仅作为旷工判定的起点 */
    private String checkOutEndTime;

    /* ===== 打卡位置校验：原为 application.yml 硬编码，改为管理员在后台配置 ===== */

    /** 是否校验打卡位置：0否 1是 */
    private Integer locationEnabled;

    /** 打卡中心位置名称，例如：湖南科技职业学院（天心校区北院） */
    private String locationName;

    /** 打卡中心经度（WGS-84，与浏览器原生定位同坐标系） */
    private Double locationLongitude;

    /** 打卡中心纬度（WGS-84） */
    private Double locationLatitude;

    /** 允许打卡的半径（米），打卡点超出该半径直接拒绝 */
    private Integer locationRadiusMeters;

    /** 拿不到定位或精度不足时：0=放行但标记未校验并生成核验单 1=拒绝打卡 */
    private Integer locationBlockWhenUnavailable;

    /* ===== 人脸打卡校验：与 location_* 同一套思路，管理员后台维护，缺省回退 application.yml ===== */

    /** 是否启用人脸打卡：0否 1是 */
    private Integer faceEnabled;

    /** 识别方案：BROWSER（浏览器端提特征）/ ARCSOFT（本地SDK）/ COMPREFACE（自托管服务） */
    private String faceProvider;

    /** 相似度阈值，大于等于该值判定为同一个人；过高容易误拒，一般 0.55~0.70 */
    private BigDecimal faceThreshold;

    /** 是否要求活体检测（眨眼等）通过：0否 1是 */
    private Integer faceLivenessEnabled;

    /** 员工未录入人脸时：0=放行并在备注提示 1=拒绝打卡 */
    private Integer faceRequireEnroll;

    /** 人脸不通过或取不到画面时：0=放行 1=拒绝打卡 */
    private Integer faceBlockWhenFailed;

    /** 打卡现场图保留天数（到期清理；第一期不落图，先留配置项） */
    private Integer faceRetentionDays;

    /** 打卡范围说明文案，由后端按当前配置推导，前端直接展示 */
    @TableField(exist = false)
    private String locationTip;

    /** 人脸打卡说明文案，同样由后端按当前配置推导，前端直接展示 */
    @TableField(exist = false)
    private String faceTip;

    /** 迟到判定时间（上班时间+宽限），晚于该时间打上班卡记为迟到；由后端计算后返回给前端展示 */
    @TableField(exist = false)
    private String lateThresholdTime;

    /** 早退判定时间（下班时间-宽限），早于该时间打下班卡记为早退；由后端计算后返回给前端展示 */
    @TableField(exist = false)
    private String earlyLeaveThresholdTime;

    /** 打卡规则说明文案，前端直接展示，避免前端自行拼装业务规则 */
    @TableField(exist = false)
    private String ruleTip;

    private Long updatedBy;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updateTime;
}
