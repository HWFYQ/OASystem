package com.oacloud.attendance.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Date;

/**
 * 考勤打卡实体 - 对应精简表 aoa_attends
 * 每天一条记录，am_time=上午打卡，pm_time=下午打卡
 */
@Data
@TableName("aoa_attends")
public class Attend implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键ID */
    @TableId(value = "attends_id", type = IdType.AUTO)
    private Long attendsId;

    /** 打卡用户ID */
    private Long userId;

    /** 考勤日期 (DATE) */
    @JsonFormat(pattern = "yyyy-MM-dd", timezone = "GMT+8")
    private LocalDate attendDate;

    /** 上午打卡时间 HH:mm */
    private String amTime;

    /** 下午打卡时间 HH:mm */
    private String pmTime;

    /** 打卡时分时间 (兼容旧字段) */
    private String attendHmtime;

    /** 星期几 */
    private String weekOfday;

    /** 年月 yyyy-MM */
    private String monthOfyear;

    /** 打卡IP地址 */
    private String ip;

    /** 备注 */
    private String remark;

    /** 状态key - 字典 attend_status: 10=正常 11=迟到 12=早退 13=缺卡 */
    private Integer statusKey;

    /** 上班打卡状态：10=正常 11=迟到 */
    private Integer amStatusKey;

    /** 下班打卡状态：10=正常 12=早退 */
    private Integer pmStatusKey;

    /* ===== 人脸打卡：上下班各自单独记（一天一条记录） ===== */

    /** 上班是否通过人脸校验：1是 0否 */
    private Integer amFaceVerified;

    /** 下班是否通过人脸校验：1是 0否 */
    private Integer pmFaceVerified;

    /** 上班人脸相似度 */
    private BigDecimal amFaceSimilarity;

    /** 下班人脸相似度 */
    private BigDecimal pmFaceSimilarity;

    /** 请假天数 */
    private Double holidayDays;

    /** 假期开始时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date holidayStart;

    /** 类型key - 字典 attend_type: 8=上班 9=下班 */
    private Integer typeKey;

    /* ========== 兼容旧字段 (getter/setter 别名，Service层用) ========== */

    /** 旧字段 attendsIp -> ip */
    public String getAttendsIp() {
        return this.ip;
    }
    public void setAttendsIp(String attendsIp) {
        this.ip = attendsIp;
    }

    /** 旧字段 attendsRemark -> remark */
    public String getAttendsRemark() {
        return this.remark;
    }
    public void setAttendsRemark(String attendsRemark) {
        this.remark = attendsRemark;
    }

    /** 旧字段 attendsUserId -> userId */
    public Long getAttendsUserId() {
        return this.userId;
    }
    public void setAttendsUserId(Long attendsUserId) {
        this.userId = attendsUserId;
    }

    /** 旧字段 statusId -> statusKey */
    public Long getStatusId() {
        return this.statusKey != null ? this.statusKey.longValue() : null;
    }
    public void setStatusId(Long statusId) {
        this.statusKey = statusId != null ? statusId.intValue() : null;
    }

    /** 旧字段 typeId -> typeKey */
    public Long getTypeId() {
        return this.typeKey != null ? this.typeKey.longValue() : null;
    }
    public void setTypeId(Long typeId) {
        this.typeKey = typeId != null ? typeId.intValue() : null;
    }
}
