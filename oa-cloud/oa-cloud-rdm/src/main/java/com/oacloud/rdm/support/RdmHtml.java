package com.oacloud.rdm.support;

import java.util.regex.Pattern;

/**
 * 需求描述/验收标准的富文本清洗。
 *
 * <p>需求正文用 contenteditable 编辑，保存的是 HTML，展示时会 v-html 渲染——
 * 没有清洗就等于把 XSS 直接打开。这里做白名单之外的清除：
 * 删掉可执行的标签（script/iframe/object/embed/meta/link/style）、
 * 事件属性（onclick 等）、javascript: 伪协议链接。</p>
 */
public final class RdmHtml {

    private static final Pattern SCRIPT = Pattern.compile("(?is)<\\s*(script|iframe|object|embed|meta|link|form|input|button)[^>]*>.*?(<\\s*/\\s*\\1\\s*>|$)");
    private static final Pattern LONE_TAG = Pattern.compile("(?is)<\\s*/?\\s*(script|iframe|object|embed|meta|link|form|input|button)[^>]*/?\\s*>");
    private static final Pattern EVENT = Pattern.compile("(?i)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)");
    private static final Pattern JS_HREF = Pattern.compile("(?i)(href|src)\\s*=\\s*(\"|')?\\s*javascript:[^\"'>]*");
    private static final Pattern EXPRESSION = Pattern.compile("(?i)expression\\s*\\(");
    private static final Pattern TAG = Pattern.compile("(?s)<[^>]*>");

    private RdmHtml() {
    }

    /** 清洗富文本，返回可直接渲染的 HTML */
    public static String sanitize(String html) {
        if (html == null || html.isBlank()) return "";
        String s = html;
        s = SCRIPT.matcher(s).replaceAll("");
        s = LONE_TAG.matcher(s).replaceAll("");
        s = JS_HREF.matcher(s).replaceAll("");
        s = EVENT.matcher(s).replaceAll("");
        s = EXPRESSION.matcher(s).replaceAll("");
        return s.trim();
    }

    /** 富文本转纯文本，用于列表摘要与 Excel 导出 */
    public static String plainText(String html) {
        if (html == null || html.isBlank()) return "";
        String s = html
                .replaceAll("(?is)<\\s*br\\s*/?\\s*>", "\n")
                .replaceAll("(?is)<\\s*/\\s*(p|div|li|h[1-6]|tr)\\s*>", "\n")
                .replaceAll("(?is)<\\s*li\\s*[^>]*>", "- ");
        s = TAG.matcher(s).replaceAll("");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"");
        return s.replaceAll("[ \\t]+", " ").replaceAll("\n{3,}", "\n\n").trim();
    }
}
