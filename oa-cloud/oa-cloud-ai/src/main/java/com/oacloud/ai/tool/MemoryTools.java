package com.oacloud.ai.tool;

import com.oacloud.ai.service.AiMemoryService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.Map;

/**
 * 记忆工具箱：让 AI 显式记住用户偏好、查看已记住内容。
 * 记忆是 AI 自身数据，不涉及业务系统写操作，直接执行（不走确认卡片）；
 * 用户随时可在「AI 记忆」列表里查看与删除。
 * 记忆会按最近更新取前 8 条注入系统提示词，所以只允许存用户原话，不能由模型自行总结写入。
 */
public class MemoryTools {

    /** 记忆服务：真正读写 aoa_ai_memory 的地方 */
    private final AiMemoryService memoryService;
    /** 当前登录人：工具只能读写本人记忆，模型无法指定别人 */
    private final Long userId;
    /** 本次对话编号：记下这条记忆来自哪次对话，便于溯源；为空表示非对话场景 */
    private final Long conversationId;

    /** 构造器注入记忆服务与当前用户：userId 由服务端传入，工具只能读写本人的记忆；conversationId 记录记忆来自哪次对话。 */
    public MemoryTools(AiMemoryService memoryService, Long userId, Long conversationId) {
        this.memoryService = memoryService; // 把外部传进来的服务对象存到本类字段，后面调用它的方法
        this.userId = userId; // 记住当前用户，工具内所有读写都带上这个编号
        this.conversationId = conversationId; // 记住对话编号，用于标记这条记忆的来源
    }

    /** 记住一条长期偏好：内容去空格后落库，单条最多 500 字、每人最多 50 条（超上限淘汰最旧一条）。 */
    @Tool(description = "记住用户明确表达的长期偏好或习惯（如「我的报销单都走张总审批」「重点关注移动办公APP的成本」）。"
            + "仅当用户明确说「记住」「以后都…」「帮我记一下」这类持久性表述时调用；" // description 是给模型看的说明书，模型据此判断何时调用这个工具
            + "一次性请求（今天请假、本次查询）不要调用。")
    public String rememberPreference(@ToolParam(description = "要记住的内容，一句话，必须来自用户原话") String content) { // 参数由模型从用户原话里抽取，不能自己改写
        try { // 库异常要兜住，否则一次记忆失败会打断整轮对话
            // 类型固定 PREFERENCE：HABIT/FOCUS/FACT 由对话结束后的静默提取写入，这里只存用户明说的偏好
            // add 返回 null 表示库里已有同一句话（服务按 userId+content 去重），不再重复插入
            Long id = memoryService.add(userId, "PREFERENCE", content, conversationId);
            return id == null ? "这条内容已经记过了，无需重复记忆。"
                    : "已记住：" + content.trim() + "。用户可在「AI 记忆」中随时查看或删除。"; // 三目运算：没插入成功就告诉模型「已存在」
        } catch (Exception e) {
            // 内容超长/空串或库不可用都在这里收口，只把原因回给模型，不中断当前对话
            return "记忆失败：" + e.getMessage();
        }
    }

    /** 列出本人记忆并按顺序编号（最多 100 条），模型删除记忆时按这里显示的顺序数。 */
    @Tool(description = "查看当前已为用户记住的全部偏好。当用户问「你记住了什么」「我的偏好有哪些」时调用。")
    public String listMyMemories() {
        try { // 查询失败也要给模型一句人话，而不是抛异常
            Map<String, Object> result = memoryService.myMemories(userId);
            // 返回结构 {items:[{memoryId,memoryType,content,createTime}],total:n}，按 memoryId 倒序，最新在前
            // items 每条含 memoryId/memoryType/content/createTime，这里只拼 content，编号从 1 开始给人看
            @SuppressWarnings("unchecked")
            java.util.List<Map<String, Object>> items = (java.util.List<Map<String, Object>>) result.get("items"); // 从 Map 里取出列表，需要强转，故压制未检查警告
            if (items == null || items.isEmpty()) return "暂无已记住的偏好。"; // 没有记忆就直说，避免模型编造
            StringBuilder text = new StringBuilder("已记住 ").append(items.size()).append(" 条："); // 用 StringBuilder 逐行拼出给人看的清单
            int i = 1; // 展示用的序号，从 1 开始
            for (Map<String, Object> item : items) { // 一条记忆一行
                text.append("\n").append(i++).append("）").append(item.get("content")); // 拼成「1）内容」，序号自增
            }
            text.append("\n用户说「忘掉第X条」时可以删除对应记忆。"); // 末尾提示怎么删，方便用户接着说
            // 编号与返回顺序绑定：用户删「第 X 条」时，模型必须照这里的行号传 index，不能按内容猜
            return text.toString();
        } catch (Exception e) {
            return "查询记忆失败：" + e.getMessage(); // 把失败原因回给模型，由它转述给用户
        }
    }

    /** 按列表序号删除记忆：先取一次列表定位 memoryId，越界就提示先查看；删除为软删（is_active=0）。 */
    @Tool(description = "删除一条已记住的偏好。仅当用户明确说「忘掉/删除某条记忆」时调用，"
            + "编号取自 listMyMemories 的返回顺序（第1条对应列表第1行）。")
    public String forgetMemory(@ToolParam(description = "要删除的记忆在列表中的序号，从1开始") int index) { // index 是用户看到的第几行，不是数据库主键
        try { // 同样兜住异常，删除失败不影响对话
            Map<String, Object> result = memoryService.myMemories(userId); // 先查一遍列表，才能把「第几条」换成记忆编号
            @SuppressWarnings("unchecked")
            java.util.List<Map<String, Object>> items = (java.util.List<Map<String, Object>>) result.get("items"); // 取出记忆列表
            if (items == null || index < 1 || index > items.size()) { // 序号越界：没有记忆、小于 1 或大于总数
                return "没有找到第 " + index + " 条记忆，请先用 listMyMemories 查看现有记忆。";
            }
            // 序号是用户看到的列表第几行，换算成数组下标要减 1；先校验范围，避免删到不存在或别人的记忆
            Object id = items.get(index - 1).get("memoryId");
            // JDBC 把 memory_id 映射成 Integer 还是 Long 不确定，统一按 Number 取 long 再传给服务
            memoryService.forget(userId, ((Number) id).longValue());
            // forget 的 UPDATE 带 user_id 条件，序号即使串到别人的记忆也更新不到，只影响本人
            return "已忘掉：" + items.get(index - 1).get("content"); // 回显被删掉的内容，方便用户确认
        } catch (Exception e) {
            return "删除记忆失败：" + e.getMessage(); // 失败原因回给模型
        }
    }
}
