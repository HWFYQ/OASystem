package com.oacloud.api.mail;

import com.oacloud.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 邮件服务 Feign 接口
 *
 * <p>供其它微服务查询用户站内邮件、代发系统通知邮件（如工资条发布后自动通知员工）。</p>
 */
// @FeignClient：声明式远程调用客户端
//   name = 目标服务名 oa-cloud-mail（Nacos 服务发现）
//   path = 目标服务 context-path /mail
@FeignClient(name = "oa-cloud-mail", path = "/mail")
public interface MailClient {

    /**
     * 获取收件箱邮件
     */
    @GetMapping("/api/mail/inbox")
    R<List<Map<String, Object>>> getInbox(@RequestParam("userId") Long userId);

    /**
     * 获取发件箱邮件
     */
    @GetMapping("/api/mail/sent")
    R<List<Map<String, Object>>> getSentMails(@RequestParam("userId") Long userId);

    /**
     * 发送站内邮件（工资条等系统通知）
     * params 支持: inMailTitle / inMailContent / inMailPushUserId / fromEmail / reciverIds(用户ID集合)
     */
    // @PostMapping + @RequestBody：POST 请求，参数以 JSON 请求体传输
    @PostMapping("/api/mail/send")
    R<Void> sendMail(@RequestBody Map<String, Object> params);
}
