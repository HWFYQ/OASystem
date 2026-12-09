package com.oacloud.attendance.controller;

import com.oacloud.attendance.service.FaceService;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 人脸底库 Controller
 * 路由前缀：/api/attendance/face（兼容 /api/attend/face）
 *
 * <p>录入建议只在本人（或管理员代录）范围内开放；
 * 删除接口是合规要求：员工有权要求删除自己的人脸特征。</p>
 */
@Tag(name = "人脸打卡", description = "人脸底库录入、状态查询、删除")
@RestController
@RequestMapping({"/api/attendance/face", "/api/attend/face"})
@RequiredArgsConstructor
@Validated
public class FaceController {

    private final FaceService faceService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "查询当前用户的人脸底库状态")
    @GetMapping("/status")
    public R<Map<String, Object>> status(@RequestHeader("X-User-Id") Long requesterId) {
        FaceService.FaceStatus faceStatus = faceService.status(requesterId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("enrolled", faceStatus.enrolled());
        data.put("provider", faceStatus.provider());
        data.put("algorithm", faceStatus.algorithm());
        data.put("enrolledAt", faceStatus.enrolledAt());
        return R.ok(data);
    }

    @Operation(summary = "录入或更新人脸底库")
    @PostMapping("/enroll")
    public R<Map<String, Object>> enroll(@RequestBody Map<String, Object> params,
                                        @RequestHeader("X-User-Id") Long requesterId) {
        Long targetUserId = params.get("userId") != null
                ? Long.valueOf(params.get("userId").toString()) : requesterId;
        if (!targetUserId.equals(requesterId)
                && !permissionGuard.hasPermission(requesterId, "system:attendance:setting")) {
            throw new BusinessException("只能录入本人人脸");
        }
        faceService.enroll(targetUserId, FaceService.fromMap(params), requesterId);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", targetUserId);
        data.put("enrolled", true);
        data.put("provider", faceService.provider());
        data.put("algorithm", faceService.algorithm());
        return R.ok(data);
    }

    @Operation(summary = "删除人脸底库（员工可删除本人，或管理员删除）")
    @DeleteMapping("/{userId}")
    public R<Void> delete(@Parameter(description = "用户ID") @PathVariable Long userId,
                          @RequestHeader("X-User-Id") Long requesterId) {
        if (!userId.equals(requesterId)
                && !permissionGuard.hasPermission(requesterId, "system:attendance:setting")) {
            throw new BusinessException("无权删除他人人脸信息");
        }
        faceService.delete(userId);
        return R.ok();
    }

}
