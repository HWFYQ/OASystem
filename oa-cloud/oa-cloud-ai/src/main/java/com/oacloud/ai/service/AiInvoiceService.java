package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 发票识别：上传票据图片 → 视觉模型提取结构化字段 → 直接用于填充报销单明细。
 *
 * <p>它复用 {@link AiVisionService} 的视觉通道（同一套模型与配置），
 * 区别只在提示词和结果解析：这里要求模型输出严格 JSON，
 * 后端解析成报销明细行需要的字段（发生日期、金额、发票号、费用类别、描述）。</p>
 *
 * <p><b>识别结果一律以模型真实输出为准，不猜测、不补默认值。</b>
 * 没识别出的字段留空，由用户在表单里补——宁可让人填，也不能悄悄塞个错金额进报销单。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiInvoiceService {

    /** 发票识别提示词：固定 JSON 字段与取值口径（金额纯数字、类别受控），识别不出的字段按约定填空 */
    private static final String INVOICE_PROMPT = """
            请识别这张中国发票或费用票据，提取关键信息后严格按下面的 JSON 格式输出。
            只输出 JSON 本身，不要输出任何解释文字，不要使用代码块标记：
            {"invoiceNo":"发票号码","amount":0.00,"date":"2026-01-01","seller":"销售方名称","category":"交通","item":"商品或服务名称"}
            规则：
            1. amount 只填数字（单位：元），不要带货币符号和千分位逗号
            2. date 用 yyyy-MM-dd 格式；识别不出就填空字符串
            3. category 只能从「交通、住宿、餐饮、办公、招待、其他」中选一个，按票据内容判断
            4. invoiceNo 是发票号码（通常 8-20 位数字）
            5. 识别不出的字段：字符串填空字符串，金额填 0
            """;

    /** 与前端报销明细「费用类别」下拉保持一致 */
    private static final List<String> CATEGORIES = List.of("交通", "住宿", "餐饮", "办公", "招待", "其他");

    /** 直接写识别记录表（图片与识别结果都落在这里） */
    private final JdbcTemplate jdbcTemplate;
    /** 权限校验：发票识别复用 ai:vision:recognize */
    private final PermissionGuard permissionGuard;
    /** 视觉服务：真正把图片交给视觉模型识别 */
    private final AiVisionService aiVisionService;

    // ==================== 识别 ====================

    /**
     * 识别一张发票图片。
     *
     * @return 含原始字段 + {@code detail}（可直接塞进报销明细行的对象）
     */
    public Map<String, Object> recognize(Long userId, Map<String, Object> params) {
        // 权限码 ai:vision:recognize 同时管识别与历史记录，没有它的角色连自己的旧记录也看不到
        permissionGuard.require(userId, "ai:vision:recognize");
        String image = params == null ? "" : text(params.get("image"));
        if (image.isBlank()) throw new BusinessException("请先选择发票图片");
        String fileName = params == null ? "" : text(params.get("fileName"));

        long startedAt = System.currentTimeMillis();
        String model = aiVisionService.config().model();
        String raw = aiVisionService.recognizeText(userId, image, INVOICE_PROMPT);
        // 模型没输出或输出的不是 JSON 时会抛业务异常，提示重试或手填，不生成半成品记录
        Map<String, Object> invoice = parseInvoice(raw);
        int durationMs = (int) (System.currentTimeMillis() - startedAt);

        Long recordId = saveRecord(userId, fileName, image, invoice, raw, model, durationMs);

        // 返回给前端「原始字段 + detail + raw + 模型信息 + 记录号」，一次请求就能填表并展示耗时
        Map<String, Object> result = new LinkedHashMap<>(invoice);
        result.put("detail", toDetailRow(invoice));
        result.put("raw", raw);
        result.put("model", model);
        result.put("durationMs", durationMs);
        result.put("recordId", recordId);
        return result;
    }

    // ==================== 历史记录 ====================

    /** 我最近的发票识别记录（不含图片，避免传输过大） */
    public List<Map<String, Object>> myRecords(Long userId, int limit) {
        permissionGuard.require(userId, "ai:vision:recognize");
        // limit 先夹到 1..50，防止前端传 0 或超大值把全表拉出来
        int size = Math.min(Math.max(limit, 1), 50);
        // SQL 里两个 ? 按顺序对应：第 1 个 user_id（只看本人），第 2 个 LIMIT 条数 size
        return jdbcTemplate.queryForList(
                "SELECT id, file_name, invoice_no, amount, invoice_date, seller, category, item_name, " +
                        "model, duration_ms, create_time FROM aoa_ai_invoice " +
                        "WHERE user_id = ? ORDER BY id DESC LIMIT ?",
                userId, size);
    }

    /** 取某条记录的图片，用于在表单里回看当时识别的是哪张票 */
    public Map<String, Object> recordImage(Long userId, Long id) {
        permissionGuard.require(userId, "ai:vision:recognize");
        if (id == null) throw new BusinessException("缺少记录编号");
        // id + user_id 双条件：既定位记录，也防止拿别人的 id 看发票原图
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT file_name, image_data FROM aoa_ai_invoice WHERE id = ? AND user_id = ?", id, userId);
        if (rows.isEmpty()) throw new BusinessException("记录不存在或无权访问");
        return rows.get(0);
    }

    /**
     * 把这次识别连同发票原图落一行 aoa_ai_invoice。
     * 落库失败只告警并返回 0：前端拿不到 recordId，但识别结果照常返回，历史记录问题不能挡住报销。
     */
    private Long saveRecord(Long userId, String fileName, String image, Map<String, Object> invoice,
                            String raw, String model, int durationMs) {
        try {
            // 原图 image_data 与模型原文 raw_text 一并落库，便于回看当时识别的是哪张票、模型原话是什么
            // ? 按顺序对应：用户、文件名、原图、发票号、金额（元）、开票日期、销售方、费用类别、项目、模型原文、模型名、耗时
            // 文件名/发票号等空串统一转 NULL，前端据此区分「没识别出来」和「识别成空」
            jdbcTemplate.update(
                    "INSERT INTO aoa_ai_invoice (user_id, file_name, image_data, invoice_no, amount, " +
                            "invoice_date, seller, category, item_name, raw_text, model, duration_ms, create_time) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())",
                    // 第 1 个 ?：识别人 user_id
                    userId,
                    // 第 2 个 ?：原始文件名 file_name（空转 NULL）
                    emptyToNull(fileName),
                    // 第 3 个 ?：原图 image_data（base64，用于回看当时识别的是哪张票）
                    image,
                    // 第 4 个 ?：发票号码 invoice_no（识别不出为 NULL）
                    emptyToNull(text(invoice.get("invoiceNo"))),
                    // 第 5 个 ?：金额 amount（元，数值类型，识别不出为 NULL）
                    invoice.get("amount"),
                    // 第 6 个 ?：开票日期 invoice_date（yyyy-MM-dd 文本）
                    emptyToNull(text(invoice.get("date"))),
                    // 第 7 个 ?：销售方 seller
                    emptyToNull(text(invoice.get("seller"))),
                    // 第 8 个 ?：费用类别 category（受控枚举）
                    emptyToNull(text(invoice.get("category"))),
                    // 第 9 个 ?：项目/品名 item_name
                    emptyToNull(text(invoice.get("item"))),
                    // 第 10 个 ?：模型原始返回 raw_text，出问题时可复现
                    raw,
                    // 第 11 个 ?：模型名 model，便于对比换模型后的准确率
                    model,
                    // 第 12 个 ?：本次识别耗时 duration_ms，用于性能观察
                    durationMs);
            // LAST_INSERT_ID() 取本连接刚插入的自增主键，回给前端定位这条记录
            Long id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            return id == null ? 0L : id;
        } catch (Exception exception) {
            // 记录落库失败不能影响识别结果返回
            log.warn("发票识别记录落库失败 userId={}", userId, exception);
            return 0L;
        }
    }

    // ==================== 解析 ====================

    /**
     * 解析模型输出。模型有时会在 JSON 外包 ```json 标记或前后加话，
     * 这里做兼容：去掉代码块 → 截取首尾花括号 → 解析。
     */
    private Map<String, Object> parseInvoice(String raw) {
        if (raw == null || raw.isBlank()) throw new BusinessException("模型未返回任何内容");
        // 有代码块时先剥掉围栏；没有围栏也按首尾花括号截一次，兼容「以下是识别结果：{...}」这种前后加话
        String json = raw.trim();
        if (json.startsWith("```")) {
            int start = json.indexOf('{');
            int end = json.lastIndexOf('}');
            if (start >= 0 && end > start) json = json.substring(start, end + 1);
        } else {
            int start = json.indexOf('{');
            int end = json.lastIndexOf('}');
            // 花括号不在首尾（前面/后面还有解释文字）才裁一次，已经是纯 JSON 就不动原串
            if (start > 0 || end < json.length() - 1) {
                if (start >= 0 && end > start) json = json.substring(start, end + 1);
            }
        }
        JSONObject object;
        try {
            object = JSON.parseObject(json);
        } catch (Exception exception) {
            // 日志截前 300 字够定位格式问题，又不会把整段识别原文（可能含发票信息）写进日志
            log.warn("发票识别结果不是合法 JSON：{}", raw.length() > 300 ? raw.substring(0, 300) : raw);
            throw new BusinessException("识别结果无法解析成结构化数据，请重试或手动填写。模型输出："
                    + (raw.length() > 120 ? raw.substring(0, 120) + "…" : raw));
        }
        if (object == null) throw new BusinessException("识别结果为空，请重试");

        Map<String, Object> invoice = new LinkedHashMap<>();
        // 六个字段统一清洗：字符串去空白、金额按元保留两位、日期只认 yyyy-MM-dd、类别落 6 个枚举
        invoice.put("invoiceNo", trimToEmpty(object.getString("invoiceNo")));
        invoice.put("amount", toAmount(object.get("amount")));
        invoice.put("date", normalizeDate(trimToEmpty(object.getString("date"))));
        invoice.put("seller", trimToEmpty(object.getString("seller")));
        invoice.put("category", normalizeCategory(trimToEmpty(object.getString("category"))));
        invoice.put("item", trimToEmpty(object.getString("item")));
        return invoice;
    }

    /** 组装成报销明细行，字段与前端 formData.details 一行完全对应 */
    private Map<String, Object> toDetailRow(Map<String, Object> invoice) {
        Map<String, Object> row = new LinkedHashMap<>();
        String date = text(invoice.get("date"));
        // 键 expenseDate：报销发生日期，识别不出就是空串，让用户在表单里补
        row.put("expenseDate", date.isBlank() ? "" : date);
        // expenseType 直接用归一后的类别，保证和前端「费用类别」下拉的选项值一致
        row.put("expenseType", invoice.get("category"));
        // 键 descript：费用描述，由销售方和项目拼成（见 buildDescription）
        row.put("descript", buildDescription(invoice));
        // detailmoney 是明细金额，单位元，与识别出的 amount 同单位，前端不再换算
        row.put("detailmoney", invoice.get("amount"));
        // 键 invoiceNo：发票号码，空串表示模型没识别出来，不猜数字
        row.put("invoiceNo", invoice.get("invoiceNo"));
        // invoices 是发票张数，一张图固定记 1 张
        row.put("invoices", 1);
        return row;
    }

    /** 费用描述优先用「销售方 + 项目」，都没有就留空让人自己填 */
    private String buildDescription(Map<String, Object> invoice) {
        // 销售方和项目都有就用「销售方 - 项目」，只有一方用那一方，全空返回空串交给用户补
        String seller = text(invoice.get("seller")).trim();
        String item = text(invoice.get("item")).trim();
        if (!seller.isEmpty() && !item.isEmpty()) return seller + " - " + item;
        if (!seller.isEmpty()) return seller;
        if (!item.isEmpty()) return item;
        return "";
    }

    /**
     * 把模型给的金额统一成「元」为单位的两位小数。
     * 兼容 12 / 12.3 / "¥1,234.00" / "123.45元" 等写法：数字直接取，字符串先剔除非数字字符；
     * 识别不出或不是正数一律返回 0，宁可空着也不把错金额算进报销。
     */
    private double toAmount(Object value) {
        if (value instanceof Number number) {
            double amount = number.doubleValue();
            return amount > 0 ? round2(amount) : 0D;
        }
        if (value == null) return 0D;
        // 模型偶尔把金额写成 "123.45元" 或 "1,234.00"
        String text = String.valueOf(value).replaceAll("[^0-9.\\-]", "");
        if (text.isBlank()) return 0D;
        try {
            double amount = Double.parseDouble(text);
            return amount > 0 ? round2(amount) : 0D;
        } catch (Exception ignored) {
            return 0D;
        }
    }

    /** 四舍五入到分：先乘 100 取整再除回，避免 12.300000000000001 这类浮点尾巴。 */
    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    /** 只接受 yyyy-MM-dd，其他格式一律留空（宁可空着也不填错日期） */
    private String normalizeDate(String value) {
        if (value == null) return "";
        String date = value.trim();
        return date.matches("\\d{4}-\\d{2}-\\d{2}") ? date : "";
    }

    /**
     * 费用类别必须落在报销单「费用类别」下拉的 6 个枚举里，否则前端选不中、按类统计也会乱。
     * 先精确匹配；模型常输出「交通费」「住宿（含早餐）」这类带修饰的词，再做一次包含匹配；都不中就留空让人工选。
     */
    private String normalizeCategory(String value) {
        if (value == null || value.isBlank()) return "";
        String category = value.trim();
        for (String allowed : CATEGORIES) {
            if (allowed.equals(category)) return allowed;
        }
        // 模型可能输出 "交通费" 这类带后缀的，做一次包含匹配
        for (String allowed : CATEGORIES) {
            if (category.contains(allowed)) return allowed;
        }
        return "";
    }

    /** 去掉首尾空白；null 统一变成空串，避免后面拼 JSON 或入库时出现 "null" 字样。 */
    private String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    /** 空串转 NULL 入库：前端据此区分「模型没识别出来」和「识别结果本身就是空」。 */
    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** 任意对象转字符串并去空白；null 记空串，供 Map 里的 Object 值安全取用。 */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
