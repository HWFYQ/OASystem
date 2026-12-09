package com.oacloud.im.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.R;
import com.oacloud.im.dto.CreateGroupReq;
import com.oacloud.im.dto.CreatePrivateReq;
import com.oacloud.im.dto.SendMessageReq;
import com.oacloud.im.dto.UpdateMemberSettingReq;
import com.oacloud.im.service.ImService;
import com.oacloud.im.vo.ConversationVO;
import com.oacloud.im.vo.MemberVO;
import com.oacloud.im.vo.MessageVO;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * IM 会话与消息 Controller
 *
 * <p>覆盖会话列表、创建私聊/群聊、历史消息分页、发消息、已读标记、成员与成员设置。
 * 用户身份一律从网关透传的 X-User-Id 请求头获取，不信任前端参数。</p>
 */
// @RestController：@Controller + @ResponseBody，返回值直接序列化为 JSON
@RestController
// @RequestMapping：本类所有接口的统一路径前缀
@RequestMapping("/api/im")
public class ImController {

    /** IM 业务接口 */
    // @Resource：JSR-250 依赖注入注解（按名称/类型注入，等效于 @Autowired）
    @Resource
    private ImService imService;

    /**
     * 我的会话列表（含未读数、最后一条消息摘要，按置顶/时间排序）
     */
    // @GetMapping：映射 HTTP GET 请求
    @GetMapping("/conversations")
    public R<List<ConversationVO>> conversations(@RequestHeader("X-User-Id") Long userId) {
        // @RequestHeader：从请求头取出网关透传的用户身份
        return R.ok(imService.listConversations(userId));
    }

    /**
     * 未读消息汇总（总未读数 + 各会话未读明细）
     */
    @GetMapping("/unread-summary")
    public R<Map<String, Object>> unreadSummary(@RequestHeader("X-User-Id") Long userId) {
        return imService.getUnreadSummary(userId);
    }

    /**
     * 创建/复用私聊会话（与目标用户已有一对一会话时直接返回已有会话）
     */
    @PostMapping("/conversation/private")
    public R<ConversationVO> createPrivate(@RequestHeader("X-User-Id") Long userId,
                                            // @Valid：触发 DTO 上的 Bean Validation 校验
                                            @Valid @RequestBody CreatePrivateReq req) {
        // @RequestBody：JSON 请求体反序列化为 DTO
        return imService.createPrivateConversation(userId, req);
    }

    /**
     * 创建群聊会话（创建者自动成为群主）
     */
    @PostMapping("/conversation/group")
    public R<ConversationVO> createGroup(@RequestHeader("X-User-Id") Long userId,
                                          @Valid @RequestBody CreateGroupReq req) {
        return imService.createGroupConversation(userId, req);
    }

    /**
     * 历史消息分页（按会话，倒序分页回溯）
     */
    @GetMapping("/conversation/{conversationId}/messages")
    public R<Page<MessageVO>> messages(@RequestHeader("X-User-Id") Long userId,
                                        // @PathVariable：URL 占位符绑定到方法参数
                                        @PathVariable Long conversationId,
                                        // @RequestParam(defaultValue=...)：查询参数带缺省值
                                        @RequestParam(defaultValue = "1") int current,
                                        @RequestParam(defaultValue = "20") int size) {
        return R.ok(imService.listMessages(userId, conversationId, current, size));
    }

    /**
     * 发送消息：落库 + WebSocket 推送给会话内其他成员
     */
    @PostMapping("/message/send")
    public R<MessageVO> send(@RequestHeader("X-User-Id") Long userId,
                              @Valid @RequestBody SendMessageReq req) {
        return imService.sendMessage(userId, req);
    }

    /**
     * 标记会话已读（清零当前用户在该会话的未读数）
     */
    @PostMapping("/conversation/{conversationId}/read")
    public R<Void> markRead(@RequestHeader("X-User-Id") Long userId,
                            @PathVariable Long conversationId) {
        return imService.markRead(userId, conversationId);
    }

    /**
     * 会话成员列表
     */
    @GetMapping("/conversation/{conversationId}/members")
    public R<List<MemberVO>> members(@PathVariable Long conversationId) {
        return imService.listMembers(conversationId);
    }

    /**
     * 更新我在该会话的个人设置（置顶/免打扰/通知开关）
     */
    @PutMapping("/conversation/{conversationId}/setting")
    public R<Void> setting(@RequestHeader("X-User-Id") Long userId,
                           @PathVariable Long conversationId,
                           @RequestBody UpdateMemberSettingReq req) {
        return imService.updateMemberSetting(userId, conversationId, req);
    }
}
