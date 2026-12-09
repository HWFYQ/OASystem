package com.oacloud.im.controller;

import com.oacloud.common.result.R;
import com.oacloud.im.service.ImContactService;
import com.oacloud.im.vo.ContactVO;
import com.oacloud.im.vo.DeptVO;
import com.oacloud.im.websocket.ImWebSocketServer;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * IM 联系人 Controller
 *
 * <p>供前端聊天页左侧的"联系人/部门"树与在线状态点使用。
 * 注意：这里不做数据范围过滤——IM 联系人全公司可见（与任务选人同一口径）。</p>
 */
// @RestController：返回 JSON；@RequestMapping：与 ImController 共用 /api/im 前缀
@RestController
@RequestMapping("/api/im")
public class ImContactController {

    /** 联系人业务接口 */
    // @Resource：JSR-250 依赖注入注解
    @Resource
    private ImContactService contactService;

    /**
     * 在职联系人列表（含部门、手机号、状态标记）
     */
    // @GetMapping：映射 HTTP GET 请求
    @GetMapping("/contacts")
    public R<List<ContactVO>> contacts() {
        return R.ok(contactService.listContacts());
    }

    /**
     * 部门列表（联系人树的层级结构）
     */
    @GetMapping("/depts")
    public R<List<DeptVO>> depts() {
        return R.ok(contactService.listDepts());
    }

    /**
     * 查询某用户 WebSocket 在线状态（@PathVariable 绑定 URL 占位符）
     */
    @GetMapping("/online/{userId}")
    public R<Boolean> online(@PathVariable Long userId) {
        return R.ok(ImWebSocketServer.isOnline(userId));
    }
}
