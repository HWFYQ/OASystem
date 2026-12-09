package com.oacloud.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * OA 工具箱回调各业务服务的内部地址。
 *
 * <p>AI 模块不走 Feign / Nacos：本项目单机开发模式下各服务端口固定，
 * 且只有 system 与 mail 开启了服务发现。这里用可配置地址直连，
 * 集群部署时把地址换成网关即可，无需改动代码。
 */
@Data
@Component
@ConfigurationProperties(prefix = "oa.service")
public class OaServiceProperties {

    /** 流程审批服务内部地址（已含 context-path /process） */
    private String processUrl = "http://localhost:8083/process";

    /** 考勤服务内部地址（已含 context-path /attendance） */
    private String attendanceUrl = "http://localhost:8082/attendance";

    /** 公告服务内部地址（已含 context-path /notice） */
    private String noticeUrl = "http://localhost:8085/notice";

    /** 任务服务内部地址（已含 context-path /task） */
    private String taskUrl = "http://localhost:8084/task";

    /** 邮件服务内部地址（已含 context-path /mail） */
    private String mailUrl = "http://localhost:8087/mail";

    /** 研发经营服务内部地址（已含 context-path /rdm） */
    private String rdmUrl = "http://localhost:8094/rdm";

    /** 系统管理服务内部地址（已含 context-path /system） */
    private String systemUrl = "http://localhost:8081/system";
}
