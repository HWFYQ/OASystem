package com.oacloud.ai.dto;

/**
 * 管理员在页面上提交的 AI 运行配置，圆括号里每个参数对应一项设置。
 *
 * <p>整体是局部更新：未传的字段保持原值；要清空密钥必须显式传 clearApiKey=true，
 * 只把 apiKey 留空不会删除已保存的密钥。</p>
 */
public record AiConfigRequest(
        Boolean enabled, // 是否启用 AI
        String provider, // 模型服务商
        String baseUrl, // 接口地址
        String apiKey, // 密钥；留空通常表示不修改原密钥
        Boolean clearApiKey, // 为 true 时清掉已保存的密钥
        String model, // 模型名
        Double temperature, // 温度，越高回答越发散
        Integer maxTokens, // 单次最多生成的 token 数
        Integer timeoutSeconds, // 调用超时秒数
        Integer historyMessageCount, // 带入对话的历史消息条数
        Boolean maskSensitive, // 是否遮挡敏感内容
        String systemPrompt // 系统提示词，用来规定助手的角色
) {
}
