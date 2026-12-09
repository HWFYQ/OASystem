package com.oacloud.attendance.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 员工人脸底库 - 对应表 aoa_user_face
 *
 * <p>一个用户一条：face_feature 是算法提取出的特征（不可反推出人脸原图），
 * face_image_path 是可选项，留着做争议复核，允许只存特征不存图。</p>
 *
 * <p>algorithm 记录的是"特征由哪个算法提取出来的"——换算法后旧特征不能再用，
 * 必须重新录入，所以这个字段的同时也决定了要不要提示员工重录。</p>
 */
@Data
@TableName("aoa_user_face")
public class UserFace implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 用户ID */
    private Long userId;

    /** 底图路径（复用现有文件服务），可为空 */
    private String faceImagePath;

    /** 人脸特征二进制 */
    private byte[] faceFeature;

    /** 特征提取算法+版本，例如 FACEAPI-128F */
    private String algorithm;

    /** 识别方案：BROWSER/ARCSOFT/COMPREFACE */
    private String provider;

    /** 1启用 0停用 */
    private Integer status;

    /** 连续比对失败次数，用于限流 */
    private Integer failCount;

    /** 最近一次失败时间 */
    private LocalDateTime lastFailTime;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;
}
