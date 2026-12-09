package com.oacloud.system.controller;

import com.oacloud.common.result.R;
import com.oacloud.system.entity.SystemSetting;
import com.oacloud.system.service.SystemSettingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 系统参数与界面个性化配置 Controller
 *
 * 平台治理模块：
 *   - 常规参数 / 界面个性化：需 system:setting:manage
 *   - AI 分组参数（ai.*）：需 system:ai:manage
 */
@Tag(name = "系统设置")
@RestController
@RequestMapping({"/api/system"})
@RequiredArgsConstructor
public class SystemSettingController {

    private final SystemSettingService systemSettingService;

    @Operation(summary = "参数列表")
    @GetMapping("/setting/list")
    public R<List<SystemSetting>> list(@RequestParam(required = false) String group,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(systemSettingService.list(group, requesterId));
    }

    @Operation(summary = "参数键值映射")
    @GetMapping("/setting/map")
    public R<Map<String, String>> map(@RequestParam(required = false) String group,
                                      @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(systemSettingService.map(group, requesterId));
    }

    @Operation(summary = "登录前公开参数")
    @GetMapping("/setting/public")
    public R<Map<String, String>> publicSettings() {
        return R.ok(systemSettingService.publicSettings());
    }

    @Operation(summary = "保存参数")
    @PutMapping("/setting")
    public R<Map<String, String>> save(@RequestBody Map<String, String> values,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(systemSettingService.save(values, requesterId));
    }

    @Operation(summary = "一键应用界面方案")
    @PutMapping("/setting/preset/{preset}")
    public R<Map<String, String>> applyPreset(@PathVariable String preset,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(systemSettingService.applyPreset(preset, requesterId));
    }
}
