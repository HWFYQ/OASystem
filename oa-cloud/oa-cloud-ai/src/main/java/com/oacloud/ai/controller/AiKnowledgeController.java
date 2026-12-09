package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiKnowledgeService;
import com.oacloud.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * 制度知识库：文档管理与检索问答。
 *
 * <p>它解决的是"AI 不知道公司内部制度"的问题：先把制度文档入库，入库时切成小块（chunk）并算成向量
 * （把一段话变成一串数字，语义相近的话数字也相近），用户提问时先按向量找出最相关的几块，
 * 再把这几块原文塞进提示词交给模型回答——这就是 RAG（检索增强生成），答案里能标出引用的是哪份文档。</p>
 *
 * <p>本类只接收请求、转交 Service；切块规则、向量化、检索排序都在 {@code AiKnowledgeService} 里。</p>
 */
@RestController
@RequestMapping("/api/ai/knowledge")
@RequiredArgsConstructor
public class AiKnowledgeController {

    /** 知识库服务：文档增删、切块向量化、检索问答、RAG 配置 */
    private final AiKnowledgeService aiKnowledgeService;

    /** 知识库状态：可用性、文档数、当前检索模式（向量检索 / 关键词兜底），前端据此决定是否提示"需先建索引"。 */
    @GetMapping("/status")
    public R<Map<String, Object>> status(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiKnowledgeService.status(userId));
    }

    /** 文档列表（管理页表格），每项含标题、分类、分块数、是否已完成向量化。 */
    @GetMapping("/docs")
    public R<List<Map<String, Object>>> docs(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiKnowledgeService.listDocs(userId));
    }

    /**
     * 新增文档（直接粘贴正文，不传文件）。
     * 请求体键：title（标题，必填）、content（正文）、category（分类，可选）。
     * 会写库：文档表 + 分块表，并尝试逐块算向量（向量模型没配时只存文本，检索降级为关键词匹配）。
     */
    @PostMapping("/docs")
    public R<Map<String, Object>> addDoc(@RequestBody Map<String, Object> request,
                                         @RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiKnowledgeService.addDoc(userId, request));
    }

    /**
     * 上传文档文件入库（docx/pdf/txt/md，最大 10MB）。
     *
     * <p>{@code @RequestParam("file") MultipartFile file}：这是 multipart/form-data 表单上传的文件字段，
     * 字段名必须叫 file；另外两个 @RequestParam 是同一表单里的普通文本字段，required = false 表示可不传。</p>
     */
    @PostMapping("/docs/upload")
    public R<Map<String, Object>> uploadDoc(@RequestParam("file") MultipartFile file,
                                            @RequestParam(value = "title", required = false) String title,
                                            @RequestParam(value = "category", required = false) String category,
                                            @RequestHeader("X-User-Id") Long userId) {
        // 空文件与大文件在入口就挡掉，不让它们进入解析流程（解析失败会更难排查）
        // 这里抛 IllegalArgumentException 而不是 BusinessException，是历史写法，效果上同样会变成错误响应
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("请选择要上传的文件");
        if (file.getSize() > 10 * 1024 * 1024L) throw new IllegalArgumentException("文件不能超过 10MB");
        // try-with-resources：括号里的流用完自动 close，避免文件句柄泄漏；var 让编译器自己推断类型（InputStream）
        try (var in = file.getInputStream()) {
            // 传进去的是"原文件名 + 输入流"，Service 按扩展名选解析器（docx 走 POI、pdf 走 PDFBox 等），
            // 解析出纯文本后再切块入库；返回 {docId, chunkCount, vectorized}
            return R.ok(aiKnowledgeService.uploadDoc(userId, file.getOriginalFilename(), in, title, category));
        } catch (IllegalArgumentException e) {
            // 自己抛的校验错误原样往上抛，保留原始提示文案
            throw e;
        } catch (Exception e) {
            // 读流出错（文件损坏、磁盘异常）统一包装一句人能看懂的提示
            throw new IllegalArgumentException("读取上传文件失败：" + e.getMessage());
        }
    }

    /** 删除文档及其分块（连分块一起删，否则检索会命中已删文档的残片）。 */
    @DeleteMapping("/docs/{docId}")
    public R<Void> deleteDoc(@PathVariable Long docId, @RequestHeader("X-User-Id") Long userId) {
        // 注意这里的参数顺序是"文档在前、用户在后的"（本模块其它方法多为 user 在前），以方法签名为准
        aiKnowledgeService.deleteDoc(docId, userId);
        return R.ok();
    }

    /**
     * 全库重建向量索引（换了向量模型、或早期文档没算过向量时用）。
     * 已建过的会跳过，所以可以重复点；文档多时耗时较长，前端需做进度提示。
     */
    @PostMapping("/reindex-all")
    public R<Map<String, Object>> reindexAll(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiKnowledgeService.reindexAll(userId));
    }

    /** 单篇重跑切块与向量化（改了切块大小或单篇导入失败时用）。 */
    @PostMapping("/docs/{docId}/reindex")
    public R<Map<String, Object>> reindex(@PathVariable Long docId, @RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiKnowledgeService.reindex(docId, userId));
    }

    /**
     * 只解析文件不入库，供聊天附件使用（用户把文件拖进对话框，让 AI 就这份文件回答，但不需要沉淀成知识库文档）。
     */
    @PostMapping("/parse")
    public R<Map<String, Object>> parseOnly(@RequestParam("file") MultipartFile file,
                                            @RequestHeader("X-User-Id") Long userId) {
        // 与上传一样先挡空文件和超大文件
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("请选择要解析的文件");
        if (file.getSize() > 10 * 1024 * 1024L) throw new IllegalArgumentException("文件不能超过 10MB");
        try (var in = file.getInputStream()) {
            // parseText 只做"文件 → 纯文本"，不写任何表
            String content = aiKnowledgeService.parseText(userId, file.getOriginalFilename(), in);
            // 返回三个键：fileName 原文件名、charCount 正文字数（前端提示会不会超出模型上下文）、content 正文
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            result.put("fileName", file.getOriginalFilename());
            result.put("charCount", content.length());
            result.put("content", content);
            return R.ok(result);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("读取上传文件失败：" + e.getMessage());
        }
    }

    /**
     * 知识库问答：请求体键 question（问题原文，可带 conversationId 复用上下文）。
     * 返回 {answer 答案, references 引用片段[{docTitle, snippet, score}], durationMs}；
     * 会调一次模型，但不写知识库文档（只记问答日志）。
     */
    @PostMapping("/ask")
    public R<Map<String, Object>> ask(@RequestBody Map<String, Object> request,
                                      @RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiKnowledgeService.ask(userId, request));
    }

    /** 读取 RAG 配置（向量模型地址/模型名/切块大小/topK 等），密钥脱敏只回显"是否已配置"。 */
    @GetMapping("/config")
    public R<Map<String, Object>> config(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiKnowledgeService.ragConfig(userId));
    }

    /** 保存 RAG 配置（需管理权限）：写库后新的导入/检索立即按新配置执行，已入库的旧向量需重建索引才会一致。 */
    @PutMapping("/config")
    public R<Map<String, Object>> saveConfig(@RequestBody Map<String, Object> request,
                                             @RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiKnowledgeService.saveRagConfig(userId, request));
    }
}
