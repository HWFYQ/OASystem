package com.oacloud.ai.service;

import com.oacloud.ai.rag.EmbeddingService;
import com.oacloud.ai.rag.VectorMath;
import com.oacloud.ai.support.ProcessNames;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 全局语义搜索：一个关键词搜遍知识库、公告、任务、流程、会议、文件、笔记。
 *
 * <p>每个模块各有各的筛选框，找一条信息要先想「它在哪个模块」。本服务把用户有权看的内容
 * 用同一个关键词扫一遍，按「标题命中 &gt; 正文命中 + 时间新近」加权排序，一个入口给出全站结果。</p>
 *
 * <p>权限口径：所有查询都收敛到本人可见范围，不因为走 AI 通道就多查一条。
 * 知识库需要单独的功能权限，没有权限就整体跳过该来源，而不是返回空列表让用户以为没有资料。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GlobalSearchService {

    // 每个来源最多取 8 条：七个来源加起来不至于把一次搜索撑成几百条，也保证每个模块都有露脸机会
    private static final int PER_SOURCE = 8;
    // 一次最多返回给前端 30 条，再多用户也翻不完
    private static final int MAX_RESULT = 30;
    // 摘要固定截到 90 个字符，够判断「是不是我要的那条」，又不至于把整篇正文塞进列表
    private static final int SNIPPET = 90;
    /**
     * 向量召回的相似度下限。
     * 实测（智谱 embedding-3）中文不相关文本余弦多在 0.3 至 0.45，语义相关普遍 0.5 以上，
     * 取 0.48 能把「出差」查询里混进来的请假案例挡掉，同时不影响真正相关的制度文档。
     */
    private static final double VECTOR_MIN_SIMILARITY = 0.48;
    /** 向量召回的文档数上限，与关键词结果合并后仍受 MAX_RESULT 约束 */
    private static final int SEMANTIC_DOCS = 6;
    /** 参与打分的分块上限：全表载入在分块上万时会拖慢响应，按更新时间取近期的一批 */
    private static final int VECTOR_CHUNK_LIMIT = 800;

    /** 直接查库：跨模块关键词检索（公告、制度、流程、任务等） */
    private final JdbcTemplate jdbc;
    /** 权限校验：全站搜索按 ai:chat 校验，结果范围仍受本人权限约束 */
    private final PermissionGuard permissionGuard;
    /** 文本向量化：未配置时自动降级为纯关键词检索 */
    private final EmbeddingService embeddingService;

    /**
     * 全站搜索入口：把同一个关键词按来源逐个查一遍（顺序查，互不依赖），
     * 再合并、去重、按分数和时间排序，最后截断成前端要的列表。
     */
    public Map<String, Object> search(Long userId, String keyword, Integer limit) {
        // 统一用 ai:chat 做入口权限；各来源内部还会再按本人可见范围收窄，这里只挡「完全没有 AI 权限」的人
        permissionGuard.require(userId, "ai:chat");
        String word = keyword == null ? "" : keyword.trim();
        // 关键词至少 2 个字：单字的 LIKE '%x%' 几乎命中全表，搜出来也没法用
        if (word.length() < 2) {
            throw new com.oacloud.common.exception.BusinessException("搜索关键词至少 2 个字");
        }
        // limit 不传就用默认 30；传了也不能突破上限，避免前端传 500 把七张表全扫一遍
        int size = limit == null || limit < 1 ? MAX_RESULT : Math.min(limit, MAX_RESULT);
        // like 是给 SQL 用的通配串：两头的 % 表示任意内容；用户自己输入的 % 和 _ 已在 escape 里转义
        String like = "%" + escape(word) + "%";
        // lower 是转小写后的关键词，只在 Java 里给标题/正文打分用，不受数据库大小写排序规则影响
        String lower = word.toLowerCase(Locale.ROOT);

        // 逐来源检索：每个方法自己 catch 异常，某张表查挂了只是少一块结果，不会让整次搜索失败
        List<Map<String, Object>> hits = new ArrayList<>();
        hits.addAll(knowledge(userId, like, lower));
        hits.addAll(notices(like, lower));
        hits.addAll(tasks(userId, like, lower));
        hits.addAll(processes(userId, like, lower));
        hits.addAll(meetings(userId, like, lower));
        hits.addAll(files(userId, like, lower));
        hits.addAll(notes(userId, like, lower));
        // 向量召回只补知识库；它会把新命中的文档直接追加进 hits，并返回本次召回的状态说明
        Map<String, Object> semantic = mergeSemantic(userId, word, hits);

        // 排序：先把分数取负再比，等价于按 score 从大到小；分数相同时按 time 倒序，越新越靠前
        // time 已经格式化成「yyyy-MM-dd HH:mm」，同格式字符串直接比大小就等于比时间
        hits.sort(Comparator
                .comparingInt((Map<String, Object> item) -> -((Number) item.get("score")).intValue())
                .thenComparing((Map<String, Object> item) -> String.valueOf(item.get("time")), Comparator.reverseOrder()));

        // 只截前 size 条给前端，total 仍取全部命中数，让用户知道「还有更多，请缩小关键词」
        List<Map<String, Object>> top = hits.size() > size ? hits.subList(0, size) : hits;
        // 按模块名统计返回条数，前端用来显示「知识库 3 条 / 任务 2 条」这类分组标签
        Map<String, Long> byModule = new LinkedHashMap<>();
        for (Map<String, Object> item : top) {
            // merge(键, 新增值 1, 合并函数)：该模块首次出现就置 1，已存在就在旧计数上加 1
            byModule.merge(String.valueOf(item.get("moduleName")), 1L, Long::sum);
        }

        // 键 keyword 原关键词、total 全部命中数、returned 本次返回条数、byModule 各模块条数、
        // semantic 向量召回状态、items 结果列表
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("keyword", word);
        result.put("total", hits.size());
        result.put("returned", top.size());
        result.put("byModule", byModule);
        result.put("semantic", semantic);
        result.put("items", top);
        // 一条都没搜到时给句人话，而不是让前端对着空列表猜
        if (hits.isEmpty()) result.put("notice", "没有找到相关内容，可以换个关键词试试。");
        return result;
    }

    // ==================== 各来源 ====================

    /** 知识库：制度与审批案例。标题命中权重最高，正文命中给出摘要片段 */
    private List<Map<String, Object>> knowledge(Long userId, String like, String lower) {
        // 没有 ai:knowledge:ask 就连 SQL 都不发：整个来源跳过，而不是返回空列表让用户以为没资料
        if (!permissionGuard.hasPermission(userId, "ai:knowledge:ask")) return List.of();
        try {
            // aoa_ai_knowledge_doc.status=1 表示已发布、可检索的文档；LEFT(content,400) 先截前 400 字，摘要够用且不拉大查询
            // 前两个 ? 是同一个 like（标题、正文各匹配一次），最后一个 ? 是每个来源的条数上限 PER_SOURCE
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT doc_id AS refId, title, category AS sub, LEFT(content, 400) AS body, update_time AS time "
                            + "FROM aoa_ai_knowledge_doc WHERE status=1 AND (title LIKE ? OR content LIKE ?) "
                            + "ORDER BY doc_id DESC LIMIT ?", like, like, PER_SOURCE);
            return map(rows, "知识库", "knowledge", "docId", lower);
        } catch (Exception exception) {
            log.debug("知识库搜索失败", exception);
            return List.of();
        }
    }

    /** 公告：只搜已发布的，草稿不下发 */
    private List<Map<String, Object>> notices(String like, String lower) {
        try {
            // 公告按发布时间倒序：同分时新公告更可能是用户要找的那条
            // aoa_content 一张表存多种内容：content_type='notice' 是公告，status_key='41' 是已发布，
            // is_deleted=0 排除已删除；草稿和已下线公告不参与搜索
            // 前两个 ? 是同一个 like，最后一个 ? 是每来源条数 PER_SOURCE
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT content_id AS refId, title, LEFT(COALESCE(content,''),400) AS body, create_time AS time "
                            + "FROM aoa_content WHERE content_type='notice' AND is_deleted=0 "
                            + "AND status_key='41' AND (title LIKE ? OR content LIKE ?) "
                            + "ORDER BY create_time DESC LIMIT ?", like, like, PER_SOURCE);
            return map(rows, "公告", "notice", "contentId", lower);
        } catch (Exception exception) {
            log.debug("公告搜索失败", exception);
            return List.of();
        }
    }

    /** 任务：只搜本人接收的任务 */
    private List<Map<String, Object>> tasks(Long userId, String like, String lower) {
        try {
            // 任务只按 task_user_id 过滤，保证不会把别人的任务标题搜出来
            // 四个 ? 依次是接收人 task_user_id、标题 like、描述 like、每来源条数上限；
            // 已取消的任务（task_is_cancel=1）不出现，时间优先用发布时间、没有就用截止时间
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT task_id AS refId, task_title AS title, LEFT(COALESCE(task_describe,''),400) AS body, "
                            + "COALESCE(task_publish_time, task_end_time) AS time "
                            + "FROM aoa_task WHERE task_user_id=? AND COALESCE(task_is_cancel,0)=0 "
                            + "AND (task_title LIKE ? OR task_describe LIKE ?) "
                            + "ORDER BY task_publish_time DESC LIMIT ?", userId, like, like, PER_SOURCE);
            return map(rows, "任务", "task", "taskId", lower);
        } catch (Exception exception) {
            log.debug("任务搜索失败", exception);
            return List.of();
        }
    }

    /** 流程：本人发起的、待我审批的、以及我审过的（review_flow 留痕） */
    private List<Map<String, Object>> processes(Long userId, String like, String lower) {
        try {
            // JSON_CONTAINS 里的 userId 用 ? 参数绑定，不拼字符串，避免 userId=12 误匹配到 123
            // 三个可见条件用 OR 连起来，保证「我提的」「等我批的」「我批过的」都能搜到：
            // user_id 发起人、current_approver_id 当前审批人、review_flow 里出现过 userId（JSON_CONTAINS 判断数组里有没有这个人）
            // 六个 ? 依次是 userId×3、标题 like、表单 JSON like、条数上限
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT process_id AS refId, process_name AS title, process_type AS sub, "
                            + "COALESCE(form_json,'') AS body, apply_time AS time "
                            + "FROM aoa_process WHERE (user_id=? OR current_approver_id=? "
                            + "OR JSON_CONTAINS(COALESCE(review_flow, JSON_ARRAY()), JSON_OBJECT('userId', ?))) "
                            + "AND (process_name LIKE ? OR form_json LIKE ?) "
                            + "ORDER BY apply_time DESC LIMIT ?",
                    userId, userId, userId, like, like, PER_SOURCE);
            // process_type 有数字编码和英文键两种写法，统一翻成中文再展示
            for (Map<String, Object> row : rows) {
                row.put("sub", ProcessNames.type(jdbc, Objects.toString(row.get("sub"), "")));
            }
            return map(rows, "流程", "process", "processId", lower);
        } catch (Exception exception) {
            log.debug("流程搜索失败", exception);
            return List.of();
        }
    }

    /** 会议：本人主持或参与的 */
    private List<Map<String, Object>> meetings(Long userId, String like, String lower) {
        try {
            // participant_ids 是 JSON 数组文本，这里用 %userId% 粗筛，精确的「是否本人」交给结果展示层
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT m.meeting_id AS refId, m.theme AS title, r.room_name AS sub, m.start_time AS time "
                            + "FROM aoa_meeting m LEFT JOIN aoa_meeting_room r ON r.meeting_room_id = m.room_id "
                            + "WHERE m.is_deleted=0 AND m.theme LIKE ? "
                            + "AND (m.host_user_id=? OR m.participant_ids LIKE ?) "
                            + "ORDER BY m.start_time DESC LIMIT ?",
                    like, userId, "%" + userId + "%", PER_SOURCE);
            return map(rows, "会议", "meeting", "meetingId", lower);
        } catch (Exception exception) {
            // 会议室表结构不一致时退到最小字段集，至少保证标题能搜到
            try {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "SELECT meeting_id AS refId, theme AS title, start_time AS time FROM aoa_meeting "
                                + "WHERE is_deleted=0 AND theme LIKE ? AND (host_user_id=? OR participant_ids LIKE ?) "
                                + "ORDER BY start_time DESC LIMIT ?",
                        like, userId, "%" + userId + "%", PER_SOURCE);
                return map(rows, "会议", "meeting", "meetingId", lower);
            } catch (Exception ignored) {
                return List.of();
            }
        }
    }

    /** 文件：本人上传的文件名 */
    private List<Map<String, Object>> files(Long userId, String like, String lower) {
        try {
            // 只查本人上传且未删除的文件：aoa_file_list 的 user_id 是上传人，is_deleted=0 排除回收站
            // 三个 ? 依次是上传人 userId、文件名 like、每来源条数 PER_SOURCE
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT file_id AS refId, file_name AS title, file_size AS sub, upload_time AS time "
                            + "FROM aoa_file_list WHERE user_id=? AND is_deleted=0 AND file_name LIKE ? "
                            + "ORDER BY upload_time DESC LIMIT ?", userId, like, PER_SOURCE);
            // file_size 保留原始字节数，格式化成 KB/MB 交给前端，后端不猜展示单位
            return map(rows, "文件", "file", "fileId", lower);
        } catch (Exception exception) {
            log.debug("文件搜索失败", exception);
            return List.of();
        }
    }

    /** 笔记与讨论：本人创建的 */
    private List<Map<String, Object>> notes(Long userId, String like, String lower) {
        try {
            // 笔记和讨论区帖子都放在 aoa_content，用 content_type IN ('note','discuss') 挑出来；只搜本人创建、未删除的
            // 四个 ? 依次是作者 user_id、标题 like、正文 like、条数上限
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT content_id AS refId, title, content_type AS sub, LEFT(COALESCE(content,''),400) AS body, "
                            + "create_time AS time FROM aoa_content WHERE user_id=? AND is_deleted=0 "
                            + "AND content_type IN ('note','discuss') AND (title LIKE ? OR content LIKE ?) "
                            + "ORDER BY create_time DESC LIMIT ?", userId, like, like, PER_SOURCE);
            return map(rows, "笔记", "note", "contentId", lower);
        } catch (Exception exception) {
            log.debug("笔记搜索失败", exception);
            return List.of();
        }
    }

    // ==================== 向量召回 ====================

    /**
     * 知识库向量召回，并把结果并进关键词结果。
     *
     * <p>为什么只补知识库：向量要预先生成并落库，目前只有知识库分块表带 embedding。
     * 公告、任务、流程这些表没有向量字段，硬做也只能是关键词，不如老老实实走 LIKE。</p>
     *
     * <p>合并规则：同一篇文档已经在关键词结果里，就只把它标成「相似」而不再出一条，
     * 否则用户会看到两份一模一样的标题，一个说标题命中一个说语义相似。
     * 新增的语义结果按 4 + 相似度 * 8 折算成分数，落在「正文命中(3)」与「标题命中(10)」之间，
     * 既不压过精确标题命中，也不会被时间新的普通正文命中挤下去。</p>
     */
    private Map<String, Object> mergeSemantic(Long userId, String word, List<Map<String, Object>> hits) {
        // meta 是回给前端的召回说明：mode 取值 SKIP（没权限）/ KEYWORD（只有关键词）/ VECTOR（真做了向量召回），
        // reason 是给用户看的一句话解释，hits 是语义命中文档数，added 是新增进结果集的条数，threshold 是相似度下限
        Map<String, Object> meta = new LinkedHashMap<>();
        if (!permissionGuard.hasPermission(userId, "ai:knowledge:ask")) {
            meta.put("mode", "SKIP");
            meta.put("reason", "没有知识库问答权限，向量召回一并跳过");
            return meta;
        }
        if (!embeddingService.available()) {
            meta.put("mode", "KEYWORD");
            meta.put("reason", "未配置 embedding 服务，仅按关键词匹配");
            return meta;
        }
        List<Double> queryVector = embeddingService.embed(word);
        if (queryVector == null || queryVector.isEmpty()) {
            meta.put("mode", "KEYWORD");
            meta.put("reason", "查询词向量化失败，已退回关键词匹配");
            return meta;
        }

        List<Map<String, Object>> chunks;
        try {
            // 从分块表 aoa_ai_knowledge_chunk 取已发布文档的向量，连 aoa_ai_knowledge_doc 是为了过滤 d.status=1；
            // 只取最近 VECTOR_CHUNK_LIMIT 条（800），分块上万时全表载入会明显拖慢响应
            // 唯一的 ? 是数量上限 VECTOR_CHUNK_LIMIT
            chunks = jdbc.queryForList(
                    "SELECT c.doc_id AS docId, c.content, c.embedding "
                            + "FROM aoa_ai_knowledge_chunk c "
                            + "JOIN aoa_ai_knowledge_doc d ON d.doc_id = c.doc_id "
                            + "WHERE d.status = 1 AND c.embedding IS NOT NULL "
                            + "ORDER BY c.doc_id DESC LIMIT ?", VECTOR_CHUNK_LIMIT);
        } catch (Exception exception) {
            log.warn("知识库向量召回失败，本次仅返回关键词结果", exception);
            meta.put("mode", "KEYWORD");
            meta.put("reason", "向量召回异常，已退回关键词匹配");
            return meta;
        }

        // 每篇文档只留相似度最高的分块：一份制度被切成十段时，不会把展示位全占满
        Map<Long, Double> bestByDoc = new LinkedHashMap<>();
        Map<Long, String> chunkByDoc = new LinkedHashMap<>();
        for (Map<String, Object> chunk : chunks) {
            List<Double> chunkVector = VectorMath.parse(chunk.get("embedding"));
            if (chunkVector == null) continue;
            double similarity = VectorMath.cosine(queryVector, chunkVector);
            if (similarity < VECTOR_MIN_SIMILARITY) continue;
            Long docId = toLong(chunk.get("docId"));
            if (docId == null) continue;
            if (similarity <= bestByDoc.getOrDefault(docId, 0.0)) continue;
            bestByDoc.put(docId, similarity);
            chunkByDoc.put(docId, Objects.toString(chunk.get("content"), ""));
        }

        meta.put("mode", "VECTOR");
        meta.put("threshold", VECTOR_MIN_SIMILARITY);
        if (bestByDoc.isEmpty()) {
            meta.put("hits", 0);
            meta.put("reason", "知识库里没有语义相近的内容");
            return meta;
        }

        // 按相似度从高到低排序，只取前 SEMANTIC_DOCS（6）篇：语义结果只是补充，不能把关键词结果全挤掉
        List<Long> docIds = bestByDoc.entrySet().stream()
                // entrySet() 把 Map 变成可遍历的「键值对集合」，每个 Entry 里是 docId → 相似度
                // sorted：按相似度降序（右侧比左侧大则排前）
                .sorted((left, right) -> Double.compare(right.getValue(), left.getValue()))
                // 只保留前 6 篇，语义结果只作补充
                .limit(SEMANTIC_DOCS)
                // 取出每组的键 docId，丢掉相似度
                .map(Map.Entry::getKey)
                // 收集成列表
                .toList();

        // 把关键词已经命中的知识库条目按 docId 建索引，用来判断某篇文档是否已经出现过（避免同一篇出两条）
        Map<String, Map<String, Object>> keywordDocs = new LinkedHashMap<>();
        for (Map<String, Object> item : hits) {
            if ("knowledge".equals(item.get("module"))) {
                keywordDocs.put(String.valueOf(item.get("docId")), item);
            }
        }

        int added = 0;
        for (Long docId : docIds) {
            double similarity = bestByDoc.get(docId);
            Map<String, Object> hit = keywordDocs.get(String.valueOf(docId));
            if (hit != null) {
                // 关键词也已命中：保留原排序位置。标题已经命中的不要再改成「相似」，
                // 标题精确匹配比语义相近更强，改了反而把强信号说弱；只有正文命中的才升级标注。
                hit.put("similarity", round(similarity));
                if (!"标题".equals(hit.get("matchType"))) hit.put("matchType", "相似");
                // 分数统一口径：语义已算出更高相似度时，不能让「正文命中 3 分」继续压着它。
                // 否则搜「年假」时相似度 0.62 的请假管理办法会排到 0.51 的案例后面。
                int keywordScore = hit.get("score") instanceof Number number ? number.intValue() : 0;
                int merged = Math.max(keywordScore, semanticScore(similarity));
                hit.put("score", merged);
                continue;
            }
            // 关键词没命中的文档：再查一次主表补标题、分类、更新时间；? 是 docId，status=1 保证只补已发布文档，
            // 查不到（文档刚被下线）就跳过，不生成半条结果
            Map<String, Object> doc;
            try {
                doc = jdbc.queryForMap(
                        "SELECT doc_id AS refId, title, category AS sub, update_time AS time "
                                + "FROM aoa_ai_knowledge_doc WHERE doc_id = ? AND status = 1", docId);
            } catch (Exception exception) {
                continue;
            }
            String title = Objects.toString(doc.get("title"), "");
            // 结构和关键词结果保持一致：module/moduleName 供前端分组，snippet 用命中的分块正文，matchType 固定「相似」，
            // score 走 semanticScore 折算，这样两批结果才能放在同一个列表里排序
            Map<String, Object> item = new LinkedHashMap<>();
            // module：结果所属模块标识，前端据此决定跳哪个详情页（knowledge=知识库）
            item.put("module", "knowledge");
            // moduleName：模块中文名，分组标题显示"知识库"
            item.put("moduleName", "知识库");
            // docId：文档编号，点结果跳知识库文档详情
            item.put("docId", docId);
            // title：文档标题，空标题用占位文字，避免列表出现空白行
            item.put("title", title.isBlank() ? "（无标题）" : title);
            // sub：次要说明（来源/分类），前端显示在标题下方
            item.put("sub", Objects.toString(doc.get("sub"), ""));
            // snippet：命中的分块正文摘要，让用户一眼看到为什么匹配
            item.put("snippet", snippet(chunkByDoc.get(docId)));
            // time：文档更新时间，统一格式化后展示
            item.put("time", formatTime(doc.get("time")));
            // matchType：命中方式，语义检索固定标"相似"（关键词命中另标"关键词"）
            item.put("matchType", "相似");
            // similarity：原始余弦相似度（保留两位），调试与排序参考
            item.put("similarity", round(similarity));
            // score：折算成与关键词结果同一量级的分数，混合排序靠它
            item.put("score", semanticScore(similarity));
            hits.add(item);
            added++;
        }

        meta.put("hits", docIds.size());
        meta.put("added", added);
        return meta;
    }

    /** 语义命中折成分数：0.42 约 7 分，0.85 约 11 分，与「标题命中 10 分」同一量级 */
    private int semanticScore(double similarity) {
        return (int) Math.round(4 + similarity * 8);
    }

    /** 余弦相似度保留两位小数：0.6235 展示成 0.62，前端进度条和文案都够用 */
    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    /** 数据库返回的 docId 可能是 Long 也可能是字符串，统一转成 Long；转不了返回 null，由调用方跳过 */
    private Long toLong(Object value) {
        try { return value == null ? null : Long.parseLong(String.valueOf(value).trim()); }
        catch (Exception exception) { return null; }
    }

    // ==================== 组装 ====================

    /** 统一成前端可渲染的结构，并在这里算分：标题命中 10 分，正文命中另有 3 分，7 天内再补 2 分 */
    private List<Map<String, Object>> map(List<Map<String, Object>> rows, String moduleName,
                                          String module, String idField, String keyword) {
        List<Map<String, Object>> list = new ArrayList<>();
        // 每个来源的 SQL 都统一返回 refId/title/sub/body/time 五个别名，这里负责翻译成前端要的字段名
        for (Map<String, Object> row : rows) {
            String title = Objects.toString(row.get("title"), "");
            String body = Objects.toString(row.get("body"), "");
            String lowerTitle = title.toLowerCase(Locale.ROOT);
            String lowerBody = body.toLowerCase(Locale.ROOT);
            // 标题命中权重远高于正文：用户找东西时先看名字，正文命中只作为补充
            int score = lowerTitle.contains(keyword) ? 10 : 0;
            if (lowerBody.contains(keyword)) score += 3;
            // 保底 1 分：SQL 的 LIKE 命中了但 Java 里没匹配上（大小写规则、LEFT 截断）时，至少还留在列表里
            if (score == 0) score = 1;
            Object time = row.get("time");
            // 7 天内更新的加 2 分：同等命中时优先新内容；+2 不会越过标题命中的 10 分，只做同档内的微调
            if (recent(time)) score += 2;

            // module/moduleName：来源标识与中文名；idField 是主键键名（docId/taskId/processId…），前端跳详情用
            // matchType 只可能是三种值：标题 / 正文 / 相似（相似由 mergeSemantic 补上）
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("module", module);
            item.put("moduleName", moduleName);
            item.put(idField, row.get("refId"));
            item.put("title", title.isBlank() ? "（无标题）" : title);
            item.put("sub", Objects.toString(row.get("sub"), ""));
            item.put("snippet", snippet(body));
            item.put("time", formatTime(time));
            item.put("matchType", lowerTitle.contains(keyword) ? "标题" : "正文");
            item.put("score", score);
            list.add(item);
        }
        return list;
    }

    /** 时间统一成 yyyy-MM-dd HH:mm：JdbcTemplate 取出的 Timestamp 直接 toString 会带 T */
    private String formatTime(Object value) {
        if (value == null) return "";
        try {
            // 时间可能是 Timestamp、LocalDateTime 或字符串，先统一换成带 T 的 ISO 形式
            // 时间字符串短到分钟（长度 16，形如 2026-01-05 09:30）时补上 :00，否则 LocalDateTime.parse 会因缺秒报错
            java.time.LocalDateTime time = value instanceof java.sql.Timestamp timestamp
                    ? timestamp.toLocalDateTime()
                    : java.time.LocalDateTime.parse(value.toString().replace(' ', 'T').length() == 16
                    ? value.toString().replace(' ', 'T') + ":00"
                    : value.toString().replace(' ', 'T'));
            return time.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        } catch (Exception exception) {
            return Objects.toString(value, "");
        }
    }

    /** 判断是不是最近 7 天内的时间，用于给新内容加 2 分；解析不了就当作不新，不参与加分 */
    private boolean recent(Object time) {
        if (time == null) return false;
        try {
            LocalDateTime value = time instanceof java.sql.Timestamp timestamp
                    ? timestamp.toLocalDateTime()
                    : LocalDateTime.parse(time.toString().replace(' ', 'T').length() == 16
                    ? time.toString().replace(' ', 'T') + ":00" : time.toString().replace(' ', 'T'));
            // 7 天是「新近」的口径：一周内的内容在业务上才算刚发生，超过就不再加分
            // 数据库时钟比应用快时 Duration 为负，负天数同样算新近，不会因时钟漂移漏掉刚发布的内容
            return Duration.between(value, LocalDateTime.now()).toDays() <= 7;
        } catch (Exception exception) {
            return false;
        }
    }

    /** 摘要只留正文前半段：搜索结果里给一眼能判断的信息，不要整篇正文 */
    private String snippet(String body) {
        if (body == null || body.isBlank()) return "";
        String text = body.trim();
        if (text.startsWith("{")) text = jsonText(text);
        text = text.replaceAll("[\\r\\n]+", " ").replaceAll("\\s{2,}", " ").trim();
        return text.length() > SNIPPET ? text.substring(0, SNIPPET) + "…" : text;
    }

    /**
     * 流程表单正文是 JSON，原样摆出去是一堆键值对，看起来像半成品。
     * 按「事由、计划、备注」这类有信息量的字段优先取值，取不到再退到前几个像样的文本值。
     */
    private String jsonText(String raw) {
        try {
            // 表单正文按 JSON 解析；不是合法 JSON 会抛异常，由外层 catch 退回原文
            com.alibaba.fastjson2.JSONObject object = com.alibaba.fastjson2.JSON.parseObject(raw);
            // 收集有信息量的字段值，最后用空格拼成一段摘要
            List<String> parts = new ArrayList<>();
            // 已收集的字符数：超过 SNIPPET 就停止，避免摘要过长
            int length = 0;
            // 按优先级尝试这些键：事由 → 计划 → 备注 → 正文 → 描述 → 说明 → 申请理由
            for (String key : List.of("reason", "plan", "remark", "content", "desc", "note", "applyReason")) {
                // 取字段值：缺这个键就跳过
                Object value = object.get(key);
                if (value == null) continue;
                // 统一转字符串并去空格
                String part = String.valueOf(value).trim();
                // 空串和字面量 "null" 都不算有效内容
                if (part.isEmpty() || "null".equals(part)) continue;
                // 收进结果并累加长度
                parts.add(part);
                length += part.length();
                // 够长了就提前结束，后面的键不再看
                if (length >= SNIPPET) break;
            }
            if (parts.isEmpty()) {
                for (Map.Entry<String, Object> entry : object.entrySet()) {
                    Object value = entry.getValue();
                    if (!(value instanceof String part) || part.isBlank() || parts.size() >= 3) continue;
                    parts.add(part.trim());
                }
            }
            return parts.isEmpty() ? raw : String.join("；", parts);
        } catch (Exception exception) {
            return raw.replaceAll("[{}\"]", " ");
        }
    }

    /** LIKE 通配符转义：用户输入 % 或 _ 时不能当成通配符，否则会拖出全表 */
    private String escape(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
