package com.oacloud.address.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.address.entity.Address;
import com.oacloud.address.service.AddressService;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 通讯录 Controller - 适配新精简表
 * 路径保持 /api/address 不变
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "通讯录管理", description = "通讯录列表、新增、删除、分享、按用户查询")
// @RestController：返回 JSON；@RequestMapping 支持两个前缀（兼容旧路径 /api/address/address）
@RestController
@RequestMapping({"/api/address", "/api/address/address"})
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class AddressController {

    /** 通讯录业务接口 */
    private final AddressService addressService;

    /**
     * 分页查询通讯录，支持关键字过滤
     */
    @Operation(summary = "分页查询通讯录")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") Long current,
                                                   @RequestParam(defaultValue = "10") Long size,
                                                   @RequestParam(required = false) Long userId,
                                                   @RequestParam(required = false) String keyword) {
        Page<Address> page = new Page<>(current, size);
        return R.ok(addressService.getAddressPage(page, userId, keyword));
    }

    @Operation(summary = "获取某用户的通讯录列表（Feign使用）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestParam Long userId) {
        return R.ok(addressService.getAddressList(userId));
    }

    @Operation(summary = "获取通讯录详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable("id") Long directorId) {
        return R.ok(addressService.getAddressDetail(directorId));
    }

    @Operation(summary = "新增通讯录")
    @PostMapping
    public R<Void> add(@RequestBody Address address) {
        return addressService.addAddress(address) ? R.ok() : R.fail("新增通讯录失败");
    }

    @Operation(summary = "更新通讯录")
    @PutMapping
    public R<Void> update(@RequestBody Address address) {
        return addressService.updateAddress(address) ? R.ok() : R.fail("更新通讯录失败");
    }

    @Operation(summary = "删除通讯录（同时删除分享记录）")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable("id") Long directorId) {
        return addressService.deleteAddress(directorId) ? R.ok() : R.fail("删除通讯录失败");
    }

    @Operation(summary = "分享通讯录给用户")
    @PostMapping("/share")
    public R<Map<String, Object>> share(@RequestParam Long directorId,
                                        @RequestParam(required = false) Long userId,
                                        @RequestParam Long shareUserId,
                                        @RequestParam(required = false) String catelogName) {
        Map<String, Object> result = addressService.shareAddress(directorId, userId, shareUserId, catelogName);
        return result != null ? R.ok(result) : R.fail("联系人不存在，或不能分享给联系人创建者本人");
    }

    @Operation(summary = "获取分享给某用户的通讯录列表")
    @GetMapping("/sharedTo")
    public R<List<Map<String, Object>>> sharedTo(@RequestParam Long shareUserId) {
        return R.ok(addressService.getSharedToUser(shareUserId));
    }

    @Operation(summary = "获取某通讯录的分享记录")
    @GetMapping("/{id}/shares")
    public R<List<Map<String, Object>>> shareRecords(@PathVariable("id") Long directorId) {
        return R.ok(addressService.getShareRecords(directorId));
    }

    @Operation(summary = "[兼容]获取分享记录（路径 shareRecords）")
    @GetMapping("/{id}/shareRecords")
    public R<List<Map<String, Object>>> shareRecordsCompat(@PathVariable("id") Long directorId) {
        return shareRecords(directorId);
    }

    @Operation(summary = "更新分享处理状态")
    @PutMapping("/share/{directorUsersId}/handle")
    public R<Void> updateHandle(@PathVariable Long directorUsersId,
                                @RequestParam(defaultValue = "1") Integer isHandle) {
        return addressService.updateShareHandle(directorUsersId, isHandle) ? R.ok() : R.fail("更新失败");
    }

    @Operation(summary = "取消分享")
    @DeleteMapping("/share/{directorUsersId}")
    public R<Void> cancelShare(@PathVariable Long directorUsersId) {
        return addressService.cancelShare(directorUsersId) ? R.ok() : R.fail("取消分享失败");
    }

    @Operation(summary = "[兼容]取消分享（按 id+shareUserId 查询参数）")
    @DeleteMapping("/cancelShare")
    public R<Void> cancelShareByQuery(@RequestParam Long id, @RequestParam Long shareUserId) {
        return addressService.cancelShareByUser(id, shareUserId) ? R.ok() : R.fail("取消分享失败");
    }

    @Operation(summary = "全量通讯录分享记录（侧边栏【分享记录】独立页面）")
    @GetMapping("/shareAllRecords")
    public R<List<Map<String, Object>>> shareAllRecords(@RequestParam(required = false) Long userId) {
        return R.ok(addressService.getAllShareRecords(userId));
    }
}
