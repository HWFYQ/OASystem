package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("aoa_user_role")
public class UserRole {
    @TableId(value = "user_role_id", type = IdType.AUTO)
    private Long userRoleId;
    private Long userId;
    private Long roleId;
    private LocalDate validFrom;
    private LocalDate validUntil;
    private Integer isActive;
    private String source;
    private Long createdBy;
    private LocalDateTime createTime;
}
