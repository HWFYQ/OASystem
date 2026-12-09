package com.oacloud.system.controller;

import com.oacloud.common.result.R;
import com.oacloud.system.entity.Dict;
import com.oacloud.system.service.DictService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 字典管理 Controller
 * 统一了原 aoa_status_list / aoa_type_list / aoa_subject 三张表
 *
 * 可用 dict_model:
 *   attend_status / process_status / task_status / notice_status
 *   attend_type / process_type / holiday / notice_type / task_type
 *   note_type / schedule_type / subject
 *
 * 路径: /api/system/dict/* (主接口, 推荐)
 * 兼容路径: /api/sys/status /api/sys/type (转发到 dict, 保持前端不改动)
 */
@Tag(name = "字典管理")
@RestController
@RequestMapping({"/api", "/api/system"})
@RequiredArgsConstructor
public class DictController {

    private final DictService dictService;

    // ==================== 主接口 (推荐) ====================

    @Operation(summary = "按模型查询字典 - 主接口")
    @GetMapping("/dict/{model}")
    public R<List<Map<String, Object>>> getByModel(@PathVariable String model) {
        return R.ok(dictService.getByModel(model));
    }

    @Operation(summary = "全部字典")
    @GetMapping("/dict/all")
    public R<List<Map<String, Object>>> all() {
        return R.ok(dictService.getAll());
    }

    @PostMapping("/dict")
    public R<Void> add(@RequestBody Dict dict) {
        return dictService.addDict(dict) ? R.ok() : R.fail();
    }

    @PutMapping("/dict")
    public R<Void> update(@RequestBody Dict dict) {
        return dictService.updateDict(dict) ? R.ok() : R.fail();
    }

    @DeleteMapping("/dict/{id}")
    public R<Void> delete(@PathVariable Long id) {
        return dictService.deleteDict(id) ? R.ok() : R.fail();
    }

    // ==================== 兼容原 SystemStatus 路径 ====================

    @Operation(summary = "兼容: 按模块获取状态")
    @GetMapping("/sys/status")
    public R<List<Map<String, Object>>> statusByModel(@RequestParam String model) {
        return R.ok(dictService.getByModel(model));
    }

    @Operation(summary = "兼容: 全部系统状态")
    @GetMapping("/sys/status/all")
    public R<List<Map<String, Object>>> statusAll() {
        return R.ok(dictService.getAll());
    }

    // ==================== 兼容原 SystemType 路径 ====================

    @Operation(summary = "兼容: 按模块获取类型")
    @GetMapping("/sys/type")
    public R<List<Map<String, Object>>> typeByModel(@RequestParam String model) {
        return R.ok(dictService.getByModel(model));
    }

    @Operation(summary = "兼容: 全部系统类型")
    @GetMapping("/sys/type/all")
    public R<List<Map<String, Object>>> typeAll() {
        return R.ok(dictService.getAll());
    }
}
