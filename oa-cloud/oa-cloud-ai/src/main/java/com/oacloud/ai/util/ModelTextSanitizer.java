package com.oacloud.ai.util;

import java.util.regex.Pattern;

/**
 * 模型输出清洗：去掉模型凭空编造的下载链接。
 *
 * <p>GLM 从训练数据里学会了 ChatGPT 的 sandbox:/mnt/data/... 链接格式，
 * 但本系统真实下载走 /api/ai/artifacts/{id}/download，且产物卡片由前端根据
 * artifacts 字段渲染。假链接会误导用户以为文件在别处，必须清除。</p>
 */
public final class ModelTextSanitizer {

    /**
     * 匹配 [文字](sandbox:/...) 或 [文字](sandbox:/mnt/data/...) 形式的 markdown 链接，
     * 也匹配裸露的 sandbox:/... URL。用 DOTALL 防止路径里的括号提前截断。
     */
    private static final Pattern MD_SANDBOX_LINK =
            Pattern.compile("!?\\[([^\\]]{1,200})\\]\\(\\s*sandbox:[^)]*\\)", Pattern.DOTALL); // compile 的两个参数：要匹配的正则串、DOTALL 开关（让 . 也匹配换行）
    /** 裸露的 sandbox:/... 地址（没有 markdown 包裹），匹配到就整段删掉 */
    private static final Pattern BARE_SANDBOX_URL = Pattern.compile("sandbox:/[^\\s)）】\\]】]+");
    /** 模型偶尔编造的 /mnt/data/... 路径 */
    private static final Pattern MNT_DATA_URL = Pattern.compile("(?:file:)?/mnt/data/[^\\s)）】\\]]+");
    /** 清除后若出现「下载：」「链接：」这类悬空引导语，一并收尾 */
    private static final Pattern DANGLING_LEAD = Pattern.compile("(?:下载|链接|下载地址)\\s*[:：]\\s*(?=[。！!；;\\n]|$)");

    /** 纯静态工具类，禁止实例化。 */
    private ModelTextSanitizer() {}

    /**
     * 清洗模型正文里的假下载链接，保留链接显示文字。
     * 「[工作总结.docx](sandbox:/...)」→「工作总结.docx（请在下方产物列表中下载）」
     */
    public static String clean(String content) {
        // 空文本不用处理，原样返回
        if (content == null || content.isBlank()) return content;
        String result = content; // 之后的每一步替换都改 result，原文 content 保持不变
        // matcher 找出所有 markdown 假链接；replaceAll 的参数是替换规则，match 是其中一处匹配
        result = MD_SANDBOX_LINK.matcher(result).replaceAll(match -> {
            // group(1) 是方括号里的显示文字，例如「工作总结.docx」
            String label = match.group(1);
            // 没有显示文字就删掉整段链接，有文字则改成提示去产物列表下载
            return label.isEmpty() ? "" : label + "（请在下方产物列表中下载）";
        });
        // 后面三个 replaceAll 的参数都是空串，表示把匹配到的内容删掉
        result = BARE_SANDBOX_URL.matcher(result).replaceAll("");
        result = MNT_DATA_URL.matcher(result).replaceAll(""); // 去掉 /mnt/data/... 这类本地路径
        result = DANGLING_LEAD.matcher(result).replaceAll(""); // 去掉「下载：」这种链接删掉后留下的空引导语
        // \\n{3,} 表示连续 3 个及以上换行，收成两个；stripTrailing 去掉末尾空白
        return result.replaceAll("\\n{3,}", "\n\n").stripTrailing();
    }
}
