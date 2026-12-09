package com.oacloud.ai.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * AI 文档解析：上传 PDF/Word/Excel/图片，提取结构化文字落 aoa_ai_document，供对话按 documentId 引用。
 *
 * <p>分流策略（尽量用便宜的文本提取，视觉模型只兜底）：
 * <ul>
 *   <li>文本型 PDF / docx / xlsx → POI / PDFBox 直接提取文字（不走模型）；</li>
 *   <li>图片、扫描件（PDF 无文本层）→ 复用现有视觉模型识别。</li>
 * </ul>
 * 这样做的好处：GLM-4-Flash 是纯文本模型看不了图片，通过这套分流它只接文字，模型配置不用改。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiDocumentParseService {

    /** 直接查库：读解析配置、写解析记录 */
    private final JdbcTemplate jdbc;
    /** 权限校验：文档解析按 ai:chat 校验 */
    private final PermissionGuard permissions;
    /** 视觉服务：图片/扫描件走 OCR 式识别，PDF/Word 走文本抽取 */
    private final AiVisionService vision;

    // 上传上限 10MB：文件走 base64 传输，再大前端编码和请求体都吃不消
    private static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    // 抽取文字上限 10 万字：足够模型引用，避免超长 prompt 挤占上下文
    private static final int MAX_TEXT_CHARS = 100000;
    // 视觉兜底时用的抽取提示词：只依据文档真实内容按「字段：值」输出，明确禁止编造
    private static final String DOC_SYSTEM = """
            你是文档信息抽取助手。从给定文档文字中提取关键信息，按「字段：值」逐项列出；
            若是合同/发票/表单，列出金额、日期、主体、单号等；若是普通文档，输出结构化摘要与关键要点。
            只使用文档中真实出现的信息，不得编造。
            """;

    /** 上传解析：入参 fileName + base64（可带 data URI），返回 documentId 与提取文字。 */
    public Map<String, Object> parse(Long userId, Map<String, Object> params) {
        // 权限点沿用图像识别的 ai:vision:recognize：能识别图片的人就能传文档
        permissions.require(userId, "ai:vision:recognize");
        // Objects.toString(值, 默认值)：取到 null 就换成空串，后面 fileName.isBlank() 才不会空指针；strip() 去掉首尾空格
        String fileName = Objects.toString(params == null ? null : params.get("fileName"), "").strip();
        if (fileName.isBlank()) throw new BusinessException("请提供文件名");
        // content 是 base64，允许带 data:...;base64, 前缀；fileName 决定走哪条解析分支
        String base64 = Objects.toString(params.get("content"), "").strip();
        if (base64.isBlank()) throw new BusinessException("文件内容不能为空");

        // 先解码再按字节数校验：base64 字符串比原文件大约多三分之一，不能用字符串长度判断 10MB
        byte[] bytes = decodeBase64(base64);
        if (bytes.length > MAX_FILE_BYTES) throw new BusinessException("文件不能超过10MB");
        // 按扩展名分派：pdf/docx/xlsx 走本地提取，png/jpg 等图片直接走视觉模型
        String ext = extension(fileName);
        // 左边是新变量、右边调的是同名私有方法 fileType(ext)：把扩展名归成 pdf/docx/xlsx/image 四类
        String fileType = fileType(ext);

        String extracted;
        String mode;
        if ("image".equals(fileType)) {
            // 图片没有文本层，直接交给视觉模型识别，提示词里说明文字来自图片
            extracted = vision.recognizeText(userId, base64, DOC_SYSTEM + "\n文档文字如下（来自图片识别）：");
            mode = "VISION";
        } else {
            // 文本型文件先用 POI/PDFBox 提取；结果为空说明是扫描件，再转视觉兜底
            String raw = extractText(fileType, bytes);
            if (raw == null || raw.strip().isEmpty()) {
                // 扫描件 PDF 没有文本层：转 data URI 走视觉模型兜底
                String imageData = "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes);
                extracted = vision.recognizeText(userId, imageData, DOC_SYSTEM);
                mode = "VISION";
            } else {
                extracted = raw;
                mode = "TEXT";
            }
        }
        // 文本提取和视觉识别都可能拿不到字（空白文件、模糊图片），统一转成可重试的业务提示
        if (extracted == null || extracted.isBlank()) throw new BusinessException("未能从文档中识别到文字");
        // 提取文本超长只截断、不报错，保留前 10 万字够模型一轮引用
        if (extracted.length() > MAX_TEXT_CHARS) extracted = extracted.substring(0, MAX_TEXT_CHARS);

        // 文档主键用 UUID 字符串：随机不可猜，避免别人按顺序猜 ID 去读别人的文档
        String id = UUID.randomUUID().toString();
        // ? 依次是 document_id、user_id、file_name、file_type、extract_mode、extracted_text、char_count
        jdbc.update("INSERT INTO aoa_ai_document(document_id,user_id,file_name,file_type,extract_mode,extracted_text,char_count) "
                        + "VALUES(?,?,?,?,?,?,?)",
                // 文件名最多存 200 字符，和表字段长度对齐，避免插入失败
                id, userId, fileName.substring(0, Math.min(200, fileName.length())), fileType, mode, extracted, extracted.length());
        // 返回 documentId 供后续对话按 ID 引用，同时把文字回传给前端预览
        // 键的含义：documentId 文档编号、fileName 文件名、fileType 内部类型、extractMode 提取方式（TEXT/VISION）、
        // charCount 字数、text 提取出的正文（前端预览用，后续对话只需传 documentId）
        return Map.of("documentId", id, "fileName", fileName, "fileType", fileType,
                "extractMode", mode, "charCount", extracted.length(), "text", extracted);
    }

    /**
     * 供对话工具按 ID 读取已解析的文字。
     *
     * @param userId 当前登录用户，用于校验文档归属
     * @param documentId 上传解析时返回的文档 ID
     * @return 当时提取的文字；文档不存在或不属于该用户时抛业务异常
     */
    public String contentOf(Long userId, String documentId) {
        if (documentId == null || documentId.isBlank()) throw new BusinessException("请先上传文档并引用文档ID");
        // ? 依次是 document_id、user_id：必须带用户条件，不能只凭猜到的 ID 读到别人的文档
        List<String> rows = jdbc.queryForList(
                "SELECT extracted_text FROM aoa_ai_document WHERE document_id=? AND user_id=?",
                String.class, documentId, userId);
        // 查不到行说明 ID 不存在或属于其他用户，统一提示，不向调用方暴露文档是否存在
        if (rows.isEmpty()) throw new BusinessException("文档不存在或不属于当前用户");
        return rows.get(0);
    }

    /** 解码 base64 文件内容，兼容 data URI 前缀；非法 base64 转成业务提示。 */
    private byte[] decodeBase64(String value) {
        String data = value;
        // data URI 形如 data:application/pdf;base64,xxxx，逗号前是头，去掉后才是真正的数据
        int comma = data.indexOf(',');
        // 头长度限制 100 字符，防止把普通 base64 里的逗号误当前缀
        if (data.startsWith("data:") && comma > 0 && comma < 100) data = data.substring(comma + 1);
        try {
            return Base64.getDecoder().decode(data);
        } catch (Exception e) {
            throw new BusinessException("文件内容不是有效的 base64 编码");
        }
    }

    /** 取小写扩展名做类型分派；没有点号返回空串，后面会被判为不支持。 */
    private String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** 扩展名 → 内部类型：pdf/docx/xlsx 原样，图片统一 image，旧版 Office 明确报错。 */
    private String fileType(String ext) {
        return switch (ext) {
            case "pdf" -> "pdf";
            case "docx" -> "docx";
            case "xlsx" -> "xlsx";
            // 图片统一归为 image，交给视觉模型识别
            case "png", "jpg", "jpeg", "bmp", "gif", "webp" -> "image";
            // 旧版 .doc/.xls 是二进制格式，解析方式不同，直接提示另存为新格式
            case "doc" -> throw new BusinessException("暂不支持旧版 .doc，请另存为 .docx");
            case "xls" -> throw new BusinessException("暂不支持旧版 .xls，请另存为 .xlsx");
            // 未识别的扩展名直接拒绝，避免把可执行文件等当文档解析
            default -> throw new BusinessException("不支持的文件格式：" + ext);
        };
    }

    /** 文本型文件直接用 POI / PDFBox 提取文字，不消耗模型 token。 */
    private String extractText(String fileType, byte[] bytes) {
        try {
            switch (fileType) {
                case "pdf" -> {
                    // PDFBox 只抽文本层：有文字返回内容，扫描件返回空串，由上层转视觉兜底
                    try (var doc = Loader.loadPDF(bytes)) {
                        return new PDFTextStripper().getText(doc);
                    }
                }
                case "docx" -> {
                    // docx 先抽段落再抽表格，单元格用 Tab 分隔，模型更容易分列
                    try (var doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
                        StringBuilder sb = new StringBuilder();
                        doc.getParagraphs().forEach(p -> sb.append(p.getText()).append('\n'));
                        doc.getTables().forEach(t -> t.getRows().forEach(r ->
                                r.getTableCells().forEach(c -> sb.append(c.getText()).append('\t'))));
                        return sb.toString();
                    }
                }
                case "xlsx" -> {
                    // xlsx 逐工作表逐行导出，表名写成 === 表名 === 做分隔
                    try (var wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
                        StringBuilder sb = new StringBuilder();
                        for (int s = 0; s < wb.getNumberOfSheets(); s++) {
                            var sheet = wb.getSheetAt(s);
                            sb.append("=== ").append(sheet.getSheetName()).append(" ===\n");
                            sheet.forEach(row -> {
                                for (int c = 0; c < row.getLastCellNum(); c++) {
                                    var cell = row.getCell(c);
                                    sb.append(cell == null ? "" : cell.toString()).append('\t');
                                }
                                sb.append('\n');
                            });
                        }
                        return sb.toString();
                    }
                }
                default -> throw new BusinessException("不支持的文本文件类型");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            // 解析失败返回 null 而不是抛异常：上层看到 null 会转视觉模型兜底
            log.warn("文档文字提取失败 type={}", fileType, e);
            return null;
        }
    }
}
