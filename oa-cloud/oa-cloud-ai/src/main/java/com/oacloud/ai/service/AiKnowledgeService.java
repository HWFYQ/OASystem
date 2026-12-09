package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.ai.rag.EmbeddingService;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 制度知识库（RAG）：文档入库 → 分块 → 向量化 → 检索 → 依据片段作答。
 *
 * <p>检索有两种模式，由 Embedding 是否配置自动决定：
 * <ul>
 *   <li><b>VECTOR</b>：配置了 embedding 服务，用余弦相似度召回（对话模型无 embedding 接口，需另配）</li>
 *   <li><b>KEYWORD</b>：未配置 embedding，用中文二元切分做关键词打分兜底，保证功能可用</li>
 * </ul>
 * 两种模式都会把命中的片段交给模型，并要求模型标注出处。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiKnowledgeService {

    /** 文档标题的最大字符数，与 aoa_ai_knowledge 的 title 字段长度对齐 */
    private static final int MAX_TITLE = 200;
    /** 单篇文档入库的最大字符数：再长的正文分块后也只会喂给模型片段，超出部分直接截断 */
    private static final int MAX_CONTENT = 200_000;
    /** 用户提问的最大字符数：超长问题多半是误粘贴全文，截断避免撑爆提示词 */
    private static final int MAX_QUESTION = 500;
    /** 相似度最低门槛：低于它的片段视为不相关，不进入提示词（也避免除零与噪声） */
    private static final double MIN_SCORE = 0.0001;

    /** 知识库问答的系统提示词：要求模型只依据检索到的片段作答并标注编号，避免编造制度条款 */
    private static final String SYSTEM_PROMPT =
            "你是公司制度问答助手，必须严格依据提供的制度片段作答。"
                    + "规则：1) 不得编造片段以外的规定；2) 先给明确结论，再列出依据并标注片段编号，例如「依据[1]」；"
                    + "3) 片段中没有能回答问题的信息时，直接说明「知识库中未找到相关规定」，不要猜测；"
                    + "4) 输出使用中文，语气正式简洁。";

    /** 知识库配置项的中文名：键是 aoa_system_setting 的 setting_key，值是管理页展示的标签
     * <p>Map.of 是构造不可变 Map 的工厂写法，按「键, 值」成对给出；这里 7 组两两成对，
     * 前 4 组控制问答开关、召回条数与分块，后 3 组是 Embedding 服务的地址/密钥/模型。</p>
     */
    private static final Map<String, String> SETTING_NAMES = Map.of(
            "ai.rag.enabled", "启用制度知识库",
            "ai.rag.topK", "检索返回条数",
            "ai.rag.chunkSize", "分块大小",
            "ai.rag.chunkOverlap", "分块重叠",
            "ai.rag.embeddingBaseUrl", "Embedding 接口地址",
            "ai.rag.embeddingApiKey", "Embedding API Key",
            "ai.rag.embeddingModel", "Embedding 模型");

    /** 直接读写知识库表（aoa_ai_knowledge / aoa_ai_knowledge_chunk） */
    private final JdbcTemplate jdbcTemplate;
    /** 权限校验：问答按 ai:knowledge:ask，管理文档按 ai:knowledge:manage */
    private final PermissionGuard permissionGuard;
    /** 文本向量化：可用走向量检索，不可用自动退回关键词打分 */
    private final EmbeddingService embeddingService;
    /** 一次性文本生成：把命中片段交给模型作答，不挂工具避免嵌套调用 */
    private final AiCompletionService completionService;

    // ==================== 文档管理 ====================

    /** 文档列表（管理员视角，按最新入库倒序）；用于知识库管理页的表格 */
    public List<Map<String, Object>> listDocs(Long userId) {
        permissionGuard.require(userId, "ai:knowledge:manage");
        // 查 aoa_ai_knowledge_doc（文档主表）并左连 aoa_user 取创建人姓名：LEFT JOIN 保证创建人已删除的文档也能列出来
        // d.status 1=可用、d.indexed 1=已建向量；chunk_count/char_count 是入库时统计的分块数与正文字数，供管理页展示
        return jdbcTemplate.queryForList(
                "SELECT d.doc_id AS docId, d.title, d.category, d.status, d.indexed, " +
                        "d.chunk_count AS chunkCount, d.char_count AS charCount, d.remark, " +
                        "d.create_time AS createTime, u.user_name AS createByName " +
                        "FROM aoa_ai_knowledge_doc d LEFT JOIN aoa_user u ON u.user_id = d.create_by " +
                        "ORDER BY d.doc_id DESC");
    }

    /**
     * 粘贴文本入库：校验标题/正文长度 → 写文档表 → 立即分块并向量化。
     * 入库与索引在同一事务里，索引失败会整体回滚，不留"有文档没分块"的脏数据。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> addDoc(Long userId, Map<String, Object> params) {
        permissionGuard.require(userId, "ai:knowledge:manage");
        String title = text(params.get("title"));
        String category = text(params.get("category"));
        String content = text(params.get("content"));
        validateDoc(title, content);

        // 上面 title/category/content 都用 text() 取过 trim，null 变成空串，避免把 null 写进 NOT NULL 列
        // 写 aoa_ai_knowledge_doc：4 个 ? 依次是标题、分类、正文、创建人；status 固定 1（启用），indexed 由随后的 index() 回写
        jdbcTemplate.update(
                "INSERT INTO aoa_ai_knowledge_doc(title, category, content, status, create_by) VALUES (?,?,?,1,?)",
                title, category, content, userId);
        // LAST_INSERT_ID() 取本次自增的 doc_id，紧接着要用它写分块表
        Long docId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return index(docId, content);
    }

    /**
     * 文件上传入库：解析文档正文 → 走 addDoc 相同的分块/向量化管道。
     * 支持 docx（POI）、pdf（PDFBox）、txt/md（直读）；解析失败给出明确原因，不留半截数据。
     */
    public Map<String, Object> uploadDoc(Long userId, String fileName, java.io.InputStream inputStream,
                                         String titleOverride, String categoryOverride) {
        permissionGuard.require(userId, "ai:knowledge:manage");
        String content = extractText(fileName, inputStream);
        // 标题优先用调用方传的 titleOverride，否则取文件名去掉扩展名（最后一个点及其后缀）；分类默认记为「上传文档」
        String title = titleOverride != null && !titleOverride.isBlank() ? titleOverride.trim() : fileName.replaceAll("\\.[^.]+$", "");
        String category = categoryOverride != null && !categoryOverride.isBlank() ? categoryOverride.trim() : "上传文档";
        validateDoc(title, content);
        // 与粘贴入库写同一张 aoa_ai_knowledge_doc、同一套字段：? 依次是标题、分类、正文、创建人，status 固定 1
        jdbcTemplate.update(
                "INSERT INTO aoa_ai_knowledge_doc(title, category, content, status, create_by) VALUES (?,?,?,1,?)",
                title, category, content, userId);
        Long docId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return index(docId, content);
    }

    /**
     * 内部入库：供审批结论回灌等后台流程调用。
     *
     * <p>后台任务没有用户会话，无法走 {@code ai:knowledge:manage} 校验，因此单独开一个
     * 不做权限判断的入口；但长度校验、标题幂等、分块向量化全部复用主链路，
     * 避免出现"后台塞进来的文档检索不到"的两套逻辑。</p>
     *
     * <p>幂等靠标题唯一：同一流程重复回灌时直接跳过，不会在知识库里堆出重复案例。</p>
     *
     * @return 入库结果；标题已存在时返回 {@code skipped=true}
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> ingestInternal(String title, String category, String content, Long createBy) {
        validateDoc(title, content);
        // 先按标题查重：? 是标题，COUNT>0 说明这条流程案例已经回灌过，直接走下面的 skip 分支
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_ai_knowledge_doc WHERE title = ?", Integer.class, title);
        if (exists != null && exists > 0) {
            // skipped=true 表示「这次没写库」而不是失败；title 原样带回，方便后台日志核对是哪一篇
            Map<String, Object> skipped = new LinkedHashMap<>();
            skipped.put("skipped", true);
            skipped.put("title", title);
            return skipped;
        }
        // ? 依次是标题、分类、正文、createBy（回灌发起人，可为 null 表示系统写入）；status 固定 1
        jdbcTemplate.update(
                "INSERT INTO aoa_ai_knowledge_doc(title, category, content, status, create_by) VALUES (?,?,?,1,?)",
                title, category, content, createBy);
        Long docId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        Map<String, Object> result = index(docId, content);
        result.put("skipped", false);
        return result;
    }

    /** 内部删除：按标题前缀批量清理（回灌内容重建时用），不做权限判断 */
    @Transactional(rollbackFor = Exception.class)
    public int deleteByTitlePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) return 0;
        // 标题前缀匹配：? 由 prefix 拼上 % 填入，例如「流程案例-」能命中「流程案例-请假审批」
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT doc_id FROM aoa_ai_knowledge_doc WHERE title LIKE ?", Long.class, prefix + "%");
        for (Long id : ids) {
            // 先删 aoa_ai_knowledge_chunk 分块再删文档，顺序与 deleteDoc 一致，避免留下查不到主人的孤儿片段
            jdbcTemplate.update("DELETE FROM aoa_ai_knowledge_chunk WHERE doc_id = ?", id);
            jdbcTemplate.update("DELETE FROM aoa_ai_knowledge_doc WHERE doc_id = ?", id);
        }
        return ids.size();
    }

    /** 只解析不入库：聊天输入框附件（docx/pdf/txt/md）提取正文，普通用户可用 */
    public String parseText(Long userId, String fileName, java.io.InputStream inputStream) {
        permissionGuard.require(userId, "ai:chat");
        String content = extractText(fileName, inputStream);
        // 与粘贴录入同款上限：正文过长会撑爆对话上下文
        return content.length() > 200000 ? content.substring(0, 200000) : content;
    }

    /** 按扩展名解析出正文文本（docx/pdf/txt/md），公共入口 */
    private static String extractText(String fileName, java.io.InputStream inputStream) {
        if (fileName == null || fileName.isBlank()) throw new IllegalArgumentException("文件名不能为空");
        String lower = fileName.toLowerCase();
        String content;
        // 按扩展名分派解析器：docx 走 POI、pdf 走 PDFBox、txt/md 按 UTF-8 直读，其他格式直接拒绝
        try (inputStream) {
            if (lower.endsWith(".docx")) {
                content = parseDocx(inputStream);
            } else if (lower.endsWith(".pdf")) {
                content = parsePdf(inputStream);
            } else if (lower.endsWith(".txt") || lower.endsWith(".md")) {
                content = new String(inputStream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            } else {
                throw new IllegalArgumentException("暂只支持 docx / pdf / txt / md 文件，其他格式请复制文本后粘贴录入");
            }
        } catch (IllegalArgumentException e) {
            // 格式不支持、文件名为空这类是我们自己抛的，原样上抛，保留具体提示
            throw e;
        } catch (Exception e) {
            // 底层解析异常（文件损坏、加密、编码错）统一包装成中文原因，不把 POI/PDFBox 的栈信息直接给前端
            throw new IllegalArgumentException("文件解析失败：" + (e.getMessage() == null ? "文件可能已损坏" : e.getMessage()));
        }
        // 去掉 \u0000 控制字符再 trim：Word/PDF 里常有不可见字符，混进分块会影响检索与展示
        content = content == null ? "" : content.replaceAll("\\u0000", "").trim();
        // 少于 20 字基本是扫描件/图片型 PDF，提前拦截，免得入库后一条也检索不到
        if (content.length() < 20) throw new IllegalArgumentException("解析出的正文少于 20 字（扫描件/图片型 PDF 无法提取文字，请换文本版文件）");
        return content;
    }

    /** docx 正文提取：POI 已在依赖中（导出附件在用），复用即可 */
    private static String parseDocx(java.io.InputStream in) throws Exception {
        try (var doc = new org.apache.poi.xwpf.usermodel.XWPFDocument(in);
             var extractor = new org.apache.poi.xwpf.extractor.XWPFWordExtractor(doc)) {
            return extractor.getText();
        }
    }

    /** pdf 正文提取：PDFBox；文本型 PDF 可提取，扫描件返回空由上层拦截 */
    private static String parsePdf(java.io.InputStream in) throws Exception {
        try (var document = org.apache.pdfbox.Loader.loadPDF(in.readAllBytes())) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(document);
        }
    }

    /** 删除文档：先删分块再删主表，避免残留孤儿分块被检索到 */
    @Transactional(rollbackFor = Exception.class)
    public void deleteDoc(Long docId, Long userId) {
        permissionGuard.require(userId, "ai:knowledge:manage");
        requireDoc(docId);
        jdbcTemplate.update("DELETE FROM aoa_ai_knowledge_chunk WHERE doc_id = ?", docId);
        jdbcTemplate.update("DELETE FROM aoa_ai_knowledge_doc WHERE doc_id = ?", docId);
    }

    /** 重建索引：配置好 embedding 后对历史文档重新向量化 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> reindex(Long docId, Long userId) {
        permissionGuard.require(userId, "ai:knowledge:manage");
        requireDoc(docId);
        // ? 是要重建的 doc_id；只取正文，标题/分类等元数据不动
        String content = jdbcTemplate.queryForObject(
                "SELECT content FROM aoa_ai_knowledge_doc WHERE doc_id = ?", String.class, docId);
        if (content == null) throw new BusinessException("文档内容为空，无法重建索引");
        // 走与新增相同的 index()：先清旧分块再重新切块向量化，重复点不会产生重复片段
        return index(docId, content);
    }

    /**
     * 批量重建索引：把还没有向量的历史文档一次性补上。
     *
     * <p>存在的意义：embedding 是后配的，配置之前入库的文档只有分块没有向量，
     * 语义检索永远召回不到它们，而逐篇点「重建索引」在几十份制度上不现实。
     * 已经全部带向量的文档直接跳过，重复执行不会做无用功。</p>
     */
    public Map<String, Object> reindexAll(Long userId) {
        // 全量重建索引很重，只允许知识库管理员触发
        permissionGuard.require(userId, "ai:knowledge:manage");
        // 没配 Embedding 就没有向量可建，提前拒绝，免得上百篇文档白跑一遍
        if (!embeddingService.available()) throw new BusinessException("未配置 Embedding 服务，重建索引不会产生向量");

        // 取出所有有效文档（status<>0 表示未被下架/删除），按编号顺序处理保证结果可复现
        List<Long> docIds = jdbcTemplate.queryForList(
                "SELECT doc_id FROM aoa_ai_knowledge_doc WHERE status <> 0 ORDER BY doc_id", Long.class);

        // 统计：rebuilt 重建成功数、skipped 跳过数（无正文/已建好）、failed 失败明细
        int rebuilt = 0, skipped = 0;
        // 失败列表逐条记录文档号与原因，返回给管理员看清哪几篇没建成功
        List<Map<String, Object>> failed = new ArrayList<>();
        for (Long docId : docIds) {
            // 当前文档正文：分块与向量化都基于它
            String content;
            // 尚未写向量的分块数量：为 0 说明这篇已经建过
            Integer missing;
            try {
                // 查正文：? 是 doc_id
                content = jdbcTemplate.queryForObject(
                        "SELECT content FROM aoa_ai_knowledge_doc WHERE doc_id = ?", String.class, docId);
                // 查缺向量的分块数：? 是 doc_id，embedding IS NULL 即还没向量化
                missing = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM aoa_ai_knowledge_chunk WHERE doc_id = ? AND embedding IS NULL",
                        Integer.class, docId);
            } catch (Exception exception) {
                // 单篇读失败不中断整批：记进 failed 后继续下一篇
                failed.add(failure(docId, exception.getMessage()));
                continue;
            }
            // 正文为空（如附件解析失败）没有内容可分块，计入跳过
            if (content == null || content.isBlank()) {
                skipped++;
                continue;
            }
            // 分块存在且都带向量 → 已经建过，跳过；纯文本类文档没有分块也跳过
            if (missing != null && missing == 0) {
                Integer total = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM aoa_ai_knowledge_chunk WHERE doc_id = ?", Integer.class, docId);
                if (total != null && total > 0) {
                    skipped++;
                    continue;
                }
            }
            try {
                index(docId, content);
                rebuilt++;
            } catch (Exception exception) {
                log.warn("文档 {} 重建索引失败", docId, exception);
                failed.add(failure(docId, exception.getMessage()));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", docIds.size());
        result.put("rebuilt", rebuilt);
        result.put("skipped", skipped);
        result.put("failed", failed);
        return result;
    }

    /** 组装单条重建失败信息（文档编号 + 错误原因），供批量重建接口返回。 */
    private Map<String, Object> failure(Long docId, String message) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("docId", docId);
        item.put("error", message == null ? "未知错误" : message);
        return item;
    }

    // ==================== 问答 ====================

    /**
     * 制度问答主流程：检索片段 → 组装带编号的提示词 → 调模型生成带出处的答案。
     * 检索为空时直接返回"未找到相关规定"，不调模型——没有依据的模型只会编造制度。
     */
    public Map<String, Object> ask(Long userId, Map<String, Object> params) {
        permissionGuard.require(userId, "ai:knowledge:ask");
        // 先看总开关：ai.rag.enabled=false 时整个问答入口直接拒绝，不浪费模型调用
        if (!boolSetting("ai.rag.enabled", true)) throw new BusinessException("制度知识库未启用");
        String question = text(params.get("question"));
        if (question.isBlank()) throw new BusinessException("请输入问题");
        // 上限 500 字（MAX_QUESTION）：问题太长会把检索片段挤出上下文窗口
        if (question.length() > MAX_QUESTION) throw new BusinessException("问题不能超过500个字符");

        // topK 从 ai.rag.topK 读取，默认 4 条；retrieve 内部已按分数倒序截断，这里拿到的就是最终片段
        int topK = intSetting("ai.rag.topK", 4);
        List<Map<String, Object>> hits = retrieve(question, topK);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("question", question);
        result.put("citations", toCitations(hits));
        if (hits.isEmpty()) {
            result.put("answer", "知识库中没有找到与该问题相关的制度内容。请联系管理员上传制度文档，或换个说法再试。");
            result.put("mode", "NONE");
            return result;
        }
        // scoreMode 由 retrieve 写入：VECTOR=向量召回、KEYWORD=关键词兜底，前端据此显示当前检索模式
        String mode = hits.get(0).get("scoreMode") == null ? "KEYWORD" : String.valueOf(hits.get(0).get("scoreMode"));
        // 带上系统提示词和编号片段调对话模型；SYSTEM_PROMPT 要求只依据片段作答并标注「依据[1]」
        result.put("answer", completionService.complete(SYSTEM_PROMPT, buildPrompt(question, hits)));
        result.put("mode", mode);
        return result;
    }

    /** 知识库概览：普通用户也能看，用于前端提示「知识库是否可用、当前检索模式」 */
    public Map<String, Object> status(Long userId) {
        permissionGuard.require(userId, "ai:knowledge:ask");
        // 两次 COUNT 分别统计 aoa_ai_knowledge_doc 文档数与 aoa_ai_knowledge_chunk 分块数，空表返回 0
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", boolSetting("ai.rag.enabled", true));
        result.put("docCount", count("SELECT COUNT(*) FROM aoa_ai_knowledge_doc"));
        result.put("chunkCount", count("SELECT COUNT(*) FROM aoa_ai_knowledge_chunk"));
        // mode 反映当前真实能力：只有 embedding 服务可用才是 VECTOR，否则实际走 KEYWORD 兜底
        result.put("mode", embeddingService.available() ? "VECTOR" : "KEYWORD");
        return result;
    }

    /**
     * 供智能体使用：只检索片段，不调用模型生成答案。
     * Agent 循环里已经由模型主导推理，这里再调模型会造成嵌套调用。
     */
    public String searchSnippets(Long userId, String question) {
        return String.valueOf(searchForAgent(userId, question).get("text"));
    }

    /**
     * 供主对话工具使用：检索片段文本 + 命中的文档标题（去重）。
     * 标题随工具轨迹回传，前端据此展示「这条回答引用了哪些制度文档」。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> searchForAgent(Long userId, String question) {
        // 无权限时不抛异常而是返回一段说明文本：工具调用链里「查不了」也要给模型一个可读结果
        if (!permissionGuard.hasPermission(userId, "ai:knowledge:ask")) {
            return Map.of("text", "（当前用户无权访问制度知识库）", "titles", List.of());
        }
        // 未启用同样降级成说明文本，titles 保持空列表让返回结构始终一致
        if (!boolSetting("ai.rag.enabled", true)) {
            return Map.of("text", "（制度知识库未启用）", "titles", List.of());
        }
        // 与问答共用 retrieve，topK 同样取 ai.rag.topK；这里只检索不生成答案
        List<Map<String, Object>> hits = retrieve(question, intSetting("ai.rag.topK", 4));
        if (hits.isEmpty()) {
            return Map.of("text", "知识库中没有找到与该问题相关的内容。", "titles", List.of());
        }
        // stream() 把列表转成流，map 取每条的 title，distinct 按值去重，toList 收集回列表；前端据此展示引用了哪些文档
        List<String> titles = hits.stream()
                .map(hit -> String.valueOf(hit.get("title")))
                .distinct()
                .toList();
        StringBuilder builder = new StringBuilder("知识库命中 ").append(hits.size()).append(" 个片段：\n");
        // 片段拼成「[序号] 来源 + 正文」的纯文本，序号与 citations 对齐，模型可直接写「依据[1]」
        for (int index = 0; index < hits.size(); index++) {
            builder.append("[").append(index + 1).append("] 来源：").append(hits.get(index).get("title"))
                    .append("\n").append(hits.get(index).get("content")).append("\n");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("text", builder.toString());
        result.put("titles", titles);
        return result;
    }

    // ==================== 配置 ====================

    /** 读取 RAG 配置：API Key 只回显末四位（前端能看到"配没配"，但拿不到明文） */
    public Map<String, Object> ragConfig(Long userId) {
        permissionGuard.require(userId, "ai:knowledge:manage");
        // 一次读出 AI 分组全部配置，下面逐项取值，避免每个配置项都单独查一次库
        Map<String, String> settings = settings();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", boolSetting("ai.rag.enabled", true));
        result.put("topK", intSetting("ai.rag.topK", 4));
        result.put("chunkSize", intSetting("ai.rag.chunkSize", 500));
        result.put("chunkOverlap", intSetting("ai.rag.chunkOverlap", 80));
        result.put("embeddingBaseUrl", value(settings, "ai.rag.embeddingBaseUrl"));
        result.put("embeddingModel", value(settings, "ai.rag.embeddingModel"));
        // embeddingConfigured 表示地址/模型/Key 是否齐套；Key 不回明文，只给 ****末四位让管理员确认「配没配」
        result.put("embeddingConfigured", embeddingService.available());
        result.put("embeddingApiKeyHint", hint(value(settings, "ai.rag.embeddingApiKey")));
        return result;
    }

    /**
     * 保存 RAG 配置：逐项"传了才改"，支持部分更新。
     * API Key 特殊处理——clearEmbeddingApiKey=true 表示清空，传新值才覆盖，
     * 只回显 ****xxxx 时前端不会回传明文，因此不能把空值当成"要清空"。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveRagConfig(Long userId, Map<String, Object> params) {
        permissionGuard.require(userId, "ai:knowledge:manage");
        if (params == null) throw new BusinessException("配置不能为空");

        // 下面每个 if 代表一个可单独提交的配置项：params 里没有这个键就跳过，避免前端只改一项时把其余配置清空
        if (params.get("enabled") != null) {
            // 三层转换：String.valueOf 取出原始值 → Boolean.parseBoolean 归一成 true/false → 再转字符串落库
            upsert("ai.rag.enabled", String.valueOf(Boolean.parseBoolean(String.valueOf(params.get("enabled")))), userId);
        }
        // range 做 1-10 区间校验：topK 太大塞进无关片段，太小则召回不足
        if (params.get("topK") != null) {
            upsert("ai.rag.topK", String.valueOf(range(params.get("topK"), 1, 10, "检索返回条数需在 1-10 之间")), userId);
        }
        // 分块大小 100-2000、重叠 0-500：重叠必须小于分块，否则切块会原地打转
        if (params.get("chunkSize") != null) {
            upsert("ai.rag.chunkSize", String.valueOf(range(params.get("chunkSize"), 100, 2000, "分块大小需在 100-2000 之间")), userId);
        }
        if (params.get("chunkOverlap") != null) {
            upsert("ai.rag.chunkOverlap", String.valueOf(range(params.get("chunkOverlap"), 0, 500, "分块重叠需在 0-500 之间")), userId);
        }
        // 地址先规范化（去尾部斜杠、只允许 http/https 且必须有主机名），再落库
        if (params.get("embeddingBaseUrl") != null) {
            upsert("ai.rag.embeddingBaseUrl", normalizeUrl(text(params.get("embeddingBaseUrl"))), userId);
        }
        if (params.get("embeddingModel") != null) {
            String model = text(params.get("embeddingModel"));
            if (model.length() > 100) throw new BusinessException("Embedding 模型名称不能超过 100 个字符");
            upsert("ai.rag.embeddingModel", model, userId);
        }
        // clearEmbeddingApiKey 显式清空；只回显 ****xxxx 时前端不会回传明文，所以空值不能当成「要清空」
        if (Boolean.TRUE.equals(params.get("clearEmbeddingApiKey"))) {
            upsert("ai.rag.embeddingApiKey", "", userId);
        } else if (params.get("embeddingApiKey") != null && !text(params.get("embeddingApiKey")).isBlank()) {
            String key = text(params.get("embeddingApiKey"));
            if (key.length() > 1000) throw new BusinessException("Embedding API Key 长度不能超过 1000 个字符");
            upsert("ai.rag.embeddingApiKey", key, userId);
        }
        // 保存后回读一次，返回结构与管理页读取接口完全一致
        return ragConfig(userId);
    }

    // ==================== 索引 ====================

    /**
     * 重建某文档的分块与向量：先清旧分块（重跑不会产生重复片段），再按配置切块逐条入库。
     *
     * <p>向量化允许部分失败：只要有一个分块没拿到向量，就把整篇标记为"降级"
     * （indexed=0、status=2），检索时自然退回关键词匹配，不会出现"向量检索漏掉这篇"的问题。</p>
     */
    private Map<String, Object> index(Long docId, String content) {
        // chunkSize/overlap 每次从配置读，管理页改完后下一次入库立即生效
        int chunkSize = intSetting("ai.rag.chunkSize", 500);
        int overlap = intSetting("ai.rag.chunkOverlap", 80);
        // 先删该文档的旧分块：重建索引重复点也不会堆出重复片段；? 是 doc_id
        jdbcTemplate.update("DELETE FROM aoa_ai_knowledge_chunk WHERE doc_id = ?", docId);

        List<String> chunks = split(content, chunkSize, overlap);
        boolean embeddingAvailable = embeddingService.available();
        int vectorized = 0;
        for (int index = 0; index < chunks.size(); index++) {
            String chunk = chunks.get(index);
            String vector = null;
            // embedding 可用就调一次 embedding 接口，按单块粒度请求，某块失败只影响这一块
            if (embeddingAvailable) {
                List<Double> values = embeddingService.embed(chunk);
                if (values != null && !values.isEmpty()) {
                    vector = JSON.toJSONString(values);
                    vectorized++;
                }
            }
            // 5 个 ? 依次是 doc_id 所属文档、seq 块序号（从 0 开始）、content 块正文、char_count 字数、embedding 向量 JSON
            // 向量为 null 表示这块没向量化成功，行照写，检索时靠关键词兜底
            jdbcTemplate.update(
                    "INSERT INTO aoa_ai_knowledge_chunk(doc_id, seq, content, char_count, embedding) VALUES (?,?,?,?,?)",
                    docId, index, chunk, chunk.length(), vector);
        }

        // 只要有一块没拿到向量就整篇降级：ok=false 会写成 indexed=0、status=2，检索时自动退回关键词
        boolean ok = !embeddingAvailable || vectorized == chunks.size();
        // remark 记录降级原因：全量成功留空；部分失败、未配 Embedding 各给一句，管理页原样展示
        String remark = embeddingAvailable
                ? (ok ? "" : "部分分块向量化失败，检索已降级为关键词匹配")
                : "未配置 Embedding 服务，使用关键词检索";
        // 6 个 ? 依次是 chunk_count 分块数、char_count 正文字数、indexed（1=已建向量）、
        // status（1=正常、2=降级）、remark 降级说明、doc_id 定位文档
        jdbcTemplate.update(
                "UPDATE aoa_ai_knowledge_doc SET chunk_count = ?, char_count = ?, indexed = ?, status = ?, remark = ? WHERE doc_id = ?",
                // indexed 只有「Embedding 可用且全部成功」才记 1；status 正常记 1，降级记 2
                chunks.size(), content.length(), embeddingAvailable && ok ? 1 : 0, ok ? 1 : 2, remark, docId);

        // 返回三个提示字段给管理页：chunkCount 切了几块、vectorized 是否全量向量化、mode 实际检索模式
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("docId", docId);
        result.put("chunkCount", chunks.size());
        result.put("vectorized", embeddingAvailable && ok);
        result.put("mode", embeddingAvailable && ok ? "VECTOR" : "KEYWORD");
        return result;
    }

    /**
     * 分块算法：先按空行切段落，按 chunkSize 装满一块；换块时保留上一块末尾 overlap 字，
     * 让跨块的句子在两个片段里都能被检索到（否则一句被切断，关键词和向量都可能落空）。
     * 段落本身仍超长（如整篇无换行的表格）时，按 chunkSize-overlap 的步长硬切。
     */
    private List<String> split(String content, int chunkSize, int overlap) {
        // 第一步按换行切段（\n+ 兼容空行），trim 后丢掉空段，尽量以自然段为单位装块
        List<String> paragraphs = Arrays.stream(content.split("\n+"))
                .map(String::trim).filter(item -> !item.isEmpty()).toList();
        List<String> chunks = new ArrayList<>();
        StringBuilder buffer = new StringBuilder();
        for (String paragraph : paragraphs) {
            // 再装就超过 chunkSize 就封块：新块以旧块末尾 overlap 字开头，保证被切断的句子在前后两块都能命中
            if (buffer.length() > 0 && buffer.length() + paragraph.length() > chunkSize) {
                chunks.add(buffer.toString().trim());
                String tail = buffer.length() > overlap ? buffer.substring(buffer.length() - overlap) : buffer.toString();
                buffer = new StringBuilder(tail);
            }
            // 段间补一个 \n，避免两段首尾直接拼成一句、改变原意
            if (buffer.length() > 0) buffer.append("\n");
            buffer.append(paragraph);
        }
        if (buffer.length() > 0) chunks.add(buffer.toString().trim());

        List<String> result = new ArrayList<>();
        // 硬切步长 = chunkSize - overlap；至少 1，防止 overlap>=chunkSize 的配置把循环卡死
        int step = Math.max(1, chunkSize - overlap);
        for (String chunk : chunks) {
            // 不超过 2 倍 chunkSize 的块视为自然段拼出来的正常块，不再二次切分
            if (chunk.length() <= chunkSize * 2) {
                result.add(chunk);
                continue;
            }
            // 超长块（整篇无换行的表格等）按固定步长滑窗切，end 取 chunkSize 与块尾的较小值
            for (int start = 0; start < chunk.length(); start += step) {
                int end = Math.min(start + chunkSize, chunk.length());
                result.add(chunk.substring(start, end));
                if (end == chunk.length()) break;
            }
        }
        return result;
    }

    // ==================== 检索 ====================

    /**
     * 检索主流程：取全部启用文档的分块 → 逐块打分 → 过滤零分 → 按分数倒序取前 topK。
     *
     * <p>模式自动切换：Embedding 可用且问句能向量化就走余弦相似度（VECTOR），
     * 否则退化为中文二元组命中率（KEYWORD）。这样即便没配向量服务，知识库也不是摆设。</p>
     */
    private List<Map<String, Object>> retrieve(String question, int topK) {
        // 取全部启用文档（d.status=1）的分块并联表带出文档标题；停用文档不参与召回
        // 打分在内存里逐块做（库里没有向量索引），所以这里一次全量取回
        List<Map<String, Object>> chunks = jdbcTemplate.queryForList(
                "SELECT c.chunk_id AS chunkId, c.doc_id AS docId, c.seq, c.content, c.embedding, d.title " +
                        "FROM aoa_ai_knowledge_chunk c JOIN aoa_ai_knowledge_doc d ON d.doc_id = c.doc_id " +
                        "WHERE d.status = 1");
        if (chunks.isEmpty()) return List.of();

        // 问句向量只算一次；没配服务或调用失败时 questionVector 为 null，自动落到关键词模式
        List<Double> questionVector = embeddingService.available() ? embeddingService.embed(question) : null;
        boolean vectorMode = questionVector != null && !questionVector.isEmpty();

        List<Map<String, Object>> scored = new ArrayList<>();
        for (Map<String, Object> chunk : chunks) {
            double score;
            if (vectorMode) {
                // 分块自身没有向量（配置 embedding 之前入库的旧数据）就跳过，避免拿 null 比相似度
                List<Double> chunkVector = parseVector(chunk.get("embedding"));
                if (chunkVector == null) continue;
                score = cosine(questionVector, chunkVector);
            } else {
                score = keywordScore(question, String.valueOf(chunk.get("content")));
            }
            // MIN_SCORE=0.0001：过滤余弦为 0、关键词一个二元组都没命中的块，不让噪声进提示词
            if (score <= MIN_SCORE) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("chunkId", chunk.get("chunkId"));
            item.put("docId", chunk.get("docId"));
            item.put("title", chunk.get("title"));
            item.put("content", chunk.get("content"));
            // 分数保留 4 位小数，前端展示和排序都稳定；scoreMode 标明这条是向量召回还是关键词召回
            item.put("score", Math.round(score * 10000.0) / 10000.0);
            item.put("scoreMode", vectorMode ? "VECTOR" : "KEYWORD");
            scored.add(item);
        }
        // 按分数倒序（右减左即降序）；超过 topK 截断，topK 来自 ai.rag.topK 配置，默认 4
        scored.sort((left, right) -> Double.compare(
                ((Number) right.get("score")).doubleValue(), ((Number) left.get("score")).doubleValue()));
        return scored.size() > topK ? scored.subList(0, topK) : scored;
    }

    /** 余弦相似度：只看方向不看长度，天然规避"长文档得分虚高"；任一向量为零时按 0 处理 */
    private double cosine(List<Double> left, List<Double> right) {
        // 与全站搜索共用同一份实现，避免两处算法漂移导致同一对向量得分不同
        return com.oacloud.ai.rag.VectorMath.cosine(left, right);
    }

    /** 反序列化库里的向量（JSON 数组）；格式损坏返回 null，该分块直接跳过不参与打分 */
    private List<Double> parseVector(Object raw) {
        return com.oacloud.ai.rag.VectorMath.parse(raw);
    }

    /** 关键词兜底打分：问句切出的二元组有多少比例出现在片段里（0~1，可跨模式比较排序） */
    private double keywordScore(String question, String content) {
        Set<String> grams = grams(question);
        if (grams.isEmpty()) return 0;
        // 正文先转小写再匹配：grams() 切问句时已统一转成小写
        String lower = content.toLowerCase();
        int hit = 0;
        for (String gram : grams) {
            if (lower.contains(gram)) hit++;
        }
        // 分母是问句二元组总数，命中比例落在 0~1，与余弦分数同一量级，可以直接放在一起排序
        return (double) hit / grams.size();
    }

    /**
     * 中文二元切分：中文没有空格分词，按相邻两字滑窗切 gram，
     * 既不需要引入分词器依赖，又能让"请假规定"与"规定请假流程"这类语序差异仍然命中。
     */
    private Set<String> grams(String text) {
        // 先去空白和标点（\p{Punct}）再转小写，避免「请假，规定」和「请假规定」切出不同二元组
        String cleaned = text.replaceAll("[\\s\\p{Punct}]+", "").toLowerCase();
        Set<String> grams = new LinkedHashSet<>();
        if (cleaned.isEmpty()) return grams;
        // 单字问句（如「假」）没有相邻两字，直接把整字当 gram，否则集合为空永远召不回
        if (cleaned.length() < 2) {
            grams.add(cleaned);
            return grams;
        }
        for (int index = 0; index + 2 <= cleaned.length(); index++) {
            grams.add(cleaned.substring(index, index + 2));
        }
        return grams;
    }

    /** 组装问答提示词：每个片段带 [序号] 与来源标题，模型才能输出「依据[1]」这类可核对的引用 */
    private String buildPrompt(String question, List<Map<String, Object>> hits) {
        StringBuilder builder = new StringBuilder("以下是公司制度知识库中的相关片段：\n\n");
        // [序号] 从 1 开始，与 toCitations 的 index 对齐，模型写「依据[1]」前端才能点到对应片段
        for (int index = 0; index < hits.size(); index++) {
            builder.append("[").append(index + 1).append("] 来源：").append(hits.get(index).get("title"))
                    .append("\n").append(hits.get(index).get("content")).append("\n\n");
        }
        // 片段之间空一行、问题放最后，模型更容易区分「资料」与「要回答的问题」
        builder.append("问题：").append(question);
        return builder.toString();
    }

    /** 把命中片段转成前端引用卡片：截 200 字摘要，避免整段原文撑爆页面 */
    private List<Map<String, Object>> toCitations(List<Map<String, Object>> hits) {
        List<Map<String, Object>> citations = new ArrayList<>();
        for (int index = 0; index < hits.size(); index++) {
            Map<String, Object> hit = hits.get(index);
            String content = String.valueOf(hit.get("content"));
            Map<String, Object> citation = new LinkedHashMap<>();
            // index 从 1 开始，与提示词里的 [序号] 一一对应，前端点引用卡片能直接定位
            citation.put("index", index + 1);
            citation.put("docId", hit.get("docId"));
            citation.put("title", hit.get("title"));
            citation.put("score", hit.get("score"));
            // excerpt 只截前 200 字做预览：完整正文可能上千字，全塞进引用卡片会撑爆页面
            citation.put("excerpt", content.length() > 200 ? content.substring(0, 200) + "…" : content);
            citations.add(citation);
        }
        return citations;
    }

    // ==================== 配置读写 ====================

    /** 一次性读出 AI 分组下的全部配置项，后续 boolSetting/intSetting 都基于这份 map */
    private Map<String, String> settings() {
        // 只查 setting_group='AI' 的配置行（ai.rag.* 与 embedding 相关项都在这个分组），返回 键→值 的 Map
        return jdbcTemplate.query(
                "SELECT setting_key, setting_value FROM aoa_system_setting WHERE setting_group = 'AI'",
                rs -> {
                    Map<String, String> values = new LinkedHashMap<>();
                    while (rs.next()) values.put(rs.getString(1), rs.getString(2));
                    return values;
                });
    }

    /** 布尔配置：未配置或空值时用默认值（知识库默认开启） */
    private boolean boolSetting(String key, boolean fallback) {
        String value = settings().get(key);
        return value == null || value.isBlank() ? fallback : Boolean.parseBoolean(value.trim());
    }

    /** 整数配置：解析失败或未配置都回落默认值，不让一个脏配置把整个检索搞挂 */
    private int intSetting(String key, int fallback) {
        try {
            return Integer.parseInt(settings().get(key));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    /** 字符串配置：缺失时返回空串（而不是 null），避免前端拿到 null 显示成 "null" */
    private String value(Map<String, String> settings, String key) {
        String value = settings.get(key);
        return value == null ? "" : value.trim();
    }

    /** 计数查询的 null 兜底：COUNT 理论不会返回 null，但空表统计口径变化时仍需防御 */
    private int count(String sql) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }

    /** 写配置项：存在则更新、不存在则插入，setting_name 用于管理页展示中文名 */
    private void upsert(String key, String value, Long userId) {
        // ? 依次是 setting_key 配置键、setting_value 配置值、setting_name 中文名（SETTING_NAMES 里取，取不到用键名）、update_by 修改人；
        // ON DUPLICATE KEY UPDATE 表示键已存在时改为更新，实现「有则更新、无则插入」
        jdbcTemplate.update("INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name, remark, update_by) " +
                        "VALUES (?, ?, 'AI', ?, '', ?) ON DUPLICATE KEY UPDATE " +
                        "setting_value = VALUES(setting_value), setting_group = 'AI', update_by = VALUES(update_by)",
                key, value, SETTING_NAMES.getOrDefault(key, key), userId);
    }

    /** 规范化 Embedding 地址：去尾部斜杠 + 必须是 http(s) 且带主机名，防止把内网协议或错协议存进库 */
    private String normalizeUrl(String value) {
        String url = value.trim();
        if (url.isEmpty()) return "";
        // 去掉所有尾部斜杠，后续拼 /embeddings 时才不会出现 //；空串表示「清空地址」，直接放行
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        try {
            URI uri = URI.create(url);
            // 只允许 http/https 且必须解析出主机名，防止误存 ftp:// 或相对路径，等真正调用时才报底层异常
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException exception) {
            throw new BusinessException("Embedding 接口地址必须是有效的 HTTP(S) 地址");
        }
        return url;
    }

    /** 数值区间校验：统一报同一条中文提示，避免前端还要拼错误文案 */
    private int range(Object raw, int min, int max, String message) {
        int value;
        // 非数字（null、空串、中文）解析会抛错，与越界共用同一条 message，前端只需原样展示
        try {
            value = Integer.parseInt(String.valueOf(raw).trim());
        } catch (Exception exception) {
            throw new BusinessException(message);
        }
        // 越界同样拒绝：配置值直接决定切块与召回行为，宁可报错也不静默改成默认值
        if (value < min || value > max) throw new BusinessException(message);
        return value;
    }

    /** API Key 掩码：只回显末四位，既能让管理员确认"是否已配置"，又不把明文吐回前端 */
    private String hint(String secret) {
        if (secret == null || secret.isBlank()) return "";
        String value = secret.trim();
        return value.length() <= 4 ? "****" : "****" + value.substring(value.length() - 4);
    }

    /** 入库前统一校验标题与正文长度，避免超长正文把分块表和上下文都撑爆 */
    private void validateDoc(String title, String content) {
        if (title.isBlank()) throw new BusinessException("文档标题不能为空");
        if (title.length() > MAX_TITLE) throw new BusinessException("文档标题不能超过200个字符");
        if (content.isBlank()) throw new BusinessException("文档内容不能为空");
        if (content.length() > MAX_CONTENT) throw new BusinessException("文档内容过长，请拆分后上传");
    }

    /** 存在性校验：后续操作（删除、重建索引）都先确认文档还在，避免对着空 ID 白跑一遍 */
    private void requireDoc(Long docId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_ai_knowledge_doc WHERE doc_id = ?", Integer.class, docId);
        if (count == null || count == 0) throw new BusinessException("文档不存在");
    }

    /** 统一取字符串：null 转空串并 trim，表单里的标题/分类/正文都先过这一层 */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}