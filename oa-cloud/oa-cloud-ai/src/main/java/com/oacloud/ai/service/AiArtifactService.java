package com.oacloud.ai.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextRun;
import org.apache.poi.sl.usermodel.ShapeType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 【演示功能6·AI草稿】AI 生成的文件产物（通知/邮件/汇报/表格草稿）：
 * 校验后在 aoa_ai_artifact 落库，供前端预览与下载（.txt/.md/.csv/.docx/.xlsx/.pptx）。
 *
 * 安全设计（防止 AI 产出被滥用）：
 *   1) 格式白名单，只允许 6 种，不能生成 exe/html 之类可执行内容；
 *   2) 正文/表格有长度上限，防止一次塞满数据库；
 *   3) xlsx 单元格一律写成字符串，防止以 "=" 开头的内容变成公式执行（CSV 注入）；
 *   4) csv 对 = + @ - 开头的单元格加单引号前缀，同样是为了防公式注入。
 */
@Service
@RequiredArgsConstructor
public class AiArtifactService {
    /** 直接读写产物表 aoa_ai_artifact（二进制内容与元数据都落在这里） */
    private final JdbcTemplate jdbc;
    /** 权限校验：下载/预览时按 ai:chat 校验并核对产物归属 */
    private final PermissionGuard permissions;

    /**
     * 生成并落库一个文件产物。
     *
     * @param executionId 所属执行单，必须是 RUNNING 状态才允许继续产出
     * @param format      文件格式（txt/md/csv/docx/xlsx）
     * @param content     文本类格式的正文
     * @param rows        表格类格式（csv/xlsx）的行列数据
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Long userId, String executionId, String name, String format,
                                      String content, List<List<String>> rows) {
        return create(userId, executionId, name, format, content, rows, List.of());
    }

    /** Excel 专用入口：可指定工作表名，其余格式忽略该参数。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Long userId, String executionId, String name, String format,
                                      String content, List<List<String>> rows, String sheetName) {
        // 这次没有幻灯片数据，slides 传空列表；工作表名按需包成列表，其余参数原样透传
        return create(userId, executionId, name, format, content, rows, List.of(),
                // 表名为 null 时给空列表（doCreate 会用默认名「数据」），有值就包成单元素列表
                sheetName == null ? List.of() : List.of(sheetName));
    }

    /**
     * PPT 专用入口：slides 为 [{title, bullets:[...]}] 的结构化列表，由工具侧传入。
     * 模型只负责产出结构化内容，真正的 pptx 二进制由这里的 POI 渲染，避免让模型吐文件字节。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Long userId, String executionId, String name, String format,
                                      String content, List<List<String>> rows, List<Map<String, Object>> slides) {
        return create(userId, executionId, name, format, content, rows, slides, List.of());
    }

    /** 对话产物最全的重载：收齐 slides/sheetNames 后统一交给 doCreate，并开启「执行单必须 RUNNING」校验。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Long userId, String executionId, String name, String format,
                                      String content, List<List<String>> rows, List<Map<String, Object>> slides,
                                      List<String> sheetNames) {
        return doCreate(userId, executionId, name, format, content, rows, slides, sheetNames, true);
    }

    /**
     * 定时任务专用产物入口：定时任务没有对话执行单，executionId 用 runId 派生，
     * 跳过「执行单必须 RUNNING」的校验，其余格式/大小/渲染校验与对话产物完全一致。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createForSchedule(Long userId, Long runId, String name,
                                                  List<Map<String, Object>> slides) {
        // 参数依次是：用户、伪执行编号 "SCHEDULE-"+运行编号、名称、格式固定 pptx、正文空、行数据 null、幻灯片、空表名、跳过执行单校验
        return doCreate(userId, "SCHEDULE-" + runId, name, "pptx", "", null, slides, List.of(), false);
    }

    /**
     * 业务页面直接导出：周报页这类"点按钮就要文件"的场景没有对话执行单，
     * 用 PAGE- 前缀派生一个伪执行编号并跳过执行状态校验；正文长度、格式、渲染、
     * 归属校验全部沿用对话产物那一套，不额外开一条生成路径。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createForPage(Long userId, String name, String format, String content) {
        // 36 进制把毫秒时戳压成短串，这里只需要一个同一用户也不会重复的伪执行编号
        String scope = "PAGE-" + userId + "-" + Long.toString(System.currentTimeMillis(), 36);
        return doCreate(userId, scope, name, format, content, null, null, List.of(), false);
    }

    /**
     * 产物生成的唯一实现：权限/执行单校验 → 格式与规模校验 → 按格式渲染成字节 → 生成预览 HTML → 落库。
     *
     * <p>产物类型：txt/md 走纯文本，csv/xlsx 走二维行数据，docx 把 Markdown 行转成 Word 段落，pptx 走 POI 渲染。
     * 存储位置：文件字节直接写 aoa_ai_artifact.file_bytes（不落磁盘、不依赖对象存储），
     * 下载时按 artifact_id + user_id 取回；预览 HTML 存在同一行，前端不必再解析文件。</p>
     *
     * <p>权限：入口统一 requireUser（需要 ai:chat 且账号启用），读写 SQL 都带 user_id，别人的产物查不到也下不了。</p>
     *
     * <p>预览转义：previewHtml 对每段文本做 HTML 实体转义，模型写出的 &lt;script&gt; 只会显示成文字。</p>
     */
    private Map<String, Object> doCreate(Long userId, String executionId, String name, String format,
                                         String content, List<List<String>> rows, List<Map<String, Object>> slides,
                                         List<String> sheetNames, boolean checkExecution) {
        requireUser(userId);
        if (checkExecution) {
            // FOR UPDATE 加行锁：防止同一执行单被并发请求同时通过状态校验、超额生成文件
            var executions = jdbc.queryForList("SELECT status FROM aoa_ai_execution WHERE execution_id=? AND user_id=? FOR UPDATE", executionId, userId);
            if (executions.isEmpty() || !"RUNNING".equals(executions.get(0).get("status")))
                throw new BusinessException("执行已结束，不可继续生成文件");
            // 单次执行最多 3 个产物，避免模型循环生成拖垮库
            if (jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_artifact WHERE execution_id=?", Integer.class, executionId) >= 3)
                throw new BusinessException("每次执行最多生成3个文件");
        }
        // 格式先转小写再比白名单，兼容前端传 PPTX、Txt 这类大小写
        String type = Objects.toString(format, "").toLowerCase(Locale.ROOT);
        if (!Set.of("txt", "md", "csv", "docx", "xlsx", "pptx").contains(type))
            throw new BusinessException("支持 txt、md、csv、docx、xlsx、pptx 文件，不支持伪造其他格式");
        String text = Objects.toString(content, "");
        // 正文上限 10 万字符，超长直接拒绝，避免一次请求把 TEXT 字段和内存撑爆
        if (text.length() > 100000) throw new BusinessException("文件正文不能超过100000字符");
        List<List<String>> cells = rows == null ? List.of() : rows;
        // 表格三项上限：总行数、单行列数、单元格长度，以及所有单元格字符总和
        long size = 0;
        if (cells.size() > 1000) throw new BusinessException("表格不能超过1000行");
        for (List<String> row : cells) {
            if (row == null || row.size() > 30) throw new BusinessException("表格每行最多30列");
            for (String cell : row) {
                if (cell != null && cell.length() > 10000) throw new BusinessException("单元格内容过长");
                size += cell == null ? 0 : cell.length();
            }
        }
        if (size > 200000) throw new BusinessException("表格总内容过长");
        // PPT 校验幻灯片结构，防止模型传入空或畸形数据
        // 统一把 null 归一成空列表，下面按页遍历时不用反复判空
        List<Map<String, Object>> pptSlides = slides == null ? List.of() : slides;
        if ("pptx".equals(type)) {
            // 一页都没有的 PPT 没有意义，直接拒绝
            if (pptSlides.isEmpty()) throw new BusinessException("PPT 内容不能为空");
            // 50 页上限：再多渲染耗时和文件体积都不可控
            if (pptSlides.size() > 50) throw new BusinessException("PPT 最多50页");
            for (Map<String, Object> slide : pptSlides) {
                // 页对象为 null 说明模型传了脏数据（如 [null]），拒绝而不是跳过
                if (slide == null) throw new BusinessException("PPT 页内容不能为空");
                // 每页标题：缺省按空串处理，超长交给下面的长度校验
                String title = Objects.toString(slide.get("title"), "");
                // 标题 200 字上限，与模板占位区能放下的字数对齐
                if (title.length() > 200) throw new BusinessException("PPT 标题不能超过200字");
                // bullets 允许是数组，也允许缺失（只有标题的过渡页）
                Object bulletsObj = slide.get("bullets");
                if (bulletsObj instanceof List<?> bullets) {
                    // 每页最多 20 条要点：再多排版会溢出
                    if (bullets.size() > 20) throw new BusinessException("每页要点最多20条");
                    for (Object bullet : bullets)
                        // 单条要点 500 字上限，超了在页面上就会被截断，不如直接报错让模型压缩
                        if (bullet != null && String.valueOf(bullet).length() > 500)
                            throw new BusinessException("单条要点不能超过500字");
                }
            }
        }
        // 表格格式校验 rows，PPT 校验 slides，文本格式校验 content，内容不能都为空
        if ("pptx".equals(type) ? pptSlides.isEmpty()
                : (Set.of("xlsx", "csv").contains(type) ? cells.isEmpty() : text.isBlank()))
            throw new BusinessException("文件内容不能为空");
        // 文件名清洗：去掉路径分隔符和 Windows 非法字符、控制字符，防止目录穿越
        String base = Objects.toString(name, "办公文件").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (base.isBlank()) base = "办公文件";
        // 去掉用户可能自带的扩展名，统一由 format 决定最终后缀
        base = base.replaceFirst("(?i)\\.(txt|md|csv|docx|xlsx|pptx)$", "");
        if (base.length() > 110) base = base.substring(0, 110);
        String fileName = base + "." + type;
        byte[] bytes;
        // 按格式分别生成文件内容，全部在内存里完成，最后统一转成 byte[]
        try (var output = new ByteArrayOutputStream()) {
            switch (type) {
                case "docx" -> {
                    // 识别 Markdown 标记转 Word 样式：# 一级 / ## 二级 / - 列表；其余为正文
                    try (var document = new XWPFDocument()) {
                        // 按行切分（\\R 兼容 \r\n、\n、\r），-1 保留末尾空行，避免最后一行被吞
                        for (String line : text.split("\\R", -1)) {
                            // 每行建一个段落：Word 的样式（标题/列表）都挂在段落上
                            var p = document.createParagraph();
                            // 待写入的正文，命中标记后会把前缀去掉
                            String lineText = line;
                            if (line.startsWith("## ")) {
                                // "## x" → 二级标题，去掉前 3 个字符再写入
                                p.setStyle("Heading2");
                                lineText = line.substring(3);
                            } else if (line.startsWith("# ")) {
                                // "# x" → 一级标题，去掉前 2 个字符
                                p.setStyle("Heading1");
                                lineText = line.substring(2);
                            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                                // "- x" / "* x" → 列表段落，前缀换成圆点符号
                                p.setStyle("ListParagraph");
                                lineText = "• " + line.substring(2);
                            }
                            // 段落里放一个 run（文字片段）并写入文本，空行就是空 run
                            p.createRun().setText(lineText);
                        }
                        // 内存里写完再一次性输出到 ByteArrayOutputStream
                        document.write(output);
                    }
                }
                case "xlsx" -> {
                    try (var workbook = new XSSFWorkbook()) {
                        // Excel 工作表名最多 31 个字符，且不能含 / \ * ? 等字符，先清洗再截断
                        String sheetName = sheetNames.isEmpty() ? "数据"
                                : sheetNames.get(0).replaceAll("[\\\\/*?:\\p{Cntrl}]", "_").substring(0, Math.min(31, sheetNames.get(0).length()));
                        // 建工作表：名字清洗后为空也兜底成"数据"（Excel 不接受空表名）
                        var sheet = workbook.createSheet(sheetName.isBlank() ? "数据" : sheetName);
                        // 表头样式：单独建一个可复用的 CellStyle，避免每个单元格都新建
                        var headerStyle = workbook.createCellStyle();
                        // 表头字体：加粗，和正文区分
                        var headerFont = workbook.createFont();
                        headerFont.setBold(true);
                        headerStyle.setFont(headerFont);
                        // 表头底色：浅蓝，与后台列表的头部色接近
                        headerStyle.setFillForegroundColor(org.apache.poi.ss.usermodel.IndexedColors.LIGHT_BLUE.getIndex());
                        // 填充模式必须是 SOLID_FOREGROUND，前景色才会生效
                        headerStyle.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND);
                        // 外层循环行：cells 第一行是表头
                        for (int r = 0; r < cells.size(); r++) {
                            var row = sheet.createRow(r);
                            // 内层循环列：按第一行的长度建单元格
                            for (int c = 0; c < cells.get(r).size(); c++) {
                                var cell = row.createCell(c);
                                // Always strings: model/user content must never become executable formulas.
                                cell.setCellValue(Objects.toString(cells.get(r).get(c), ""));
                                if (r == 0) cell.setCellStyle(headerStyle);
                                // Excel 列宽以 1/256 个字符为单位，24*256 约等于 24 个字符宽
                                sheet.setColumnWidth(c, 24 * 256);
                            }
                        }
                        // 冻结首行当表头：向下滚动时表头始终可见（0 列冻结、1 行冻结）
                        if (!cells.isEmpty()) sheet.createFreezePane(0, 1);
                        workbook.write(output);
                    }
                }
                // pptx 交给 renderPpt 用 POI 逐页绘制，不再走文本/表格分支
                case "pptx" -> renderPpt(output, pptSlides);
                case "csv" -> {
                    // 先写 BOM，Excel 打开 UTF-8 CSV 才不会中文乱码
                    output.write(new byte[]{(byte) 0xef, (byte) 0xbb, (byte) 0xbf});
                    for (List<String> row : cells) {
                        List<String> escaped = new ArrayList<>();
                        for (String cell : row) {
                            String value = Objects.toString(cell, "");
                            // 公式注入防护：= + @ - 开头或制表符/回车开头的值，前面加单引号强制当文本
                            String leading = value.stripLeading();
                            if (!leading.isEmpty() && "=+@-".indexOf(leading.charAt(0)) >= 0
                                    || value.startsWith("\t") || value.startsWith("\r")) value = "'" + value;
                            // CSV 转义：双引号包裹，内部双引号翻倍
                            escaped.add("\"" + value.replace("\"", "\"\"") + "\"");
                        }
                        output.write((String.join(",", escaped) + "\r\n").getBytes(StandardCharsets.UTF_8));
                    }
                }
                // txt/md 直接按 UTF-8 写正文，不做额外排版
                default -> output.write(text.getBytes(StandardCharsets.UTF_8));
            }
            bytes = output.toByteArray();
        // POI 渲染或 IO 异常统一转成中文业务提示，不把底层堆栈暴露给前端
        } catch (Exception e) { throw new BusinessException("文件生成失败，请重新生成"); }
        // 单文件 5MB 上限：字节直接存库，过大的产物会拖慢下载并撑大表
        if (bytes.length > 5 * 1024 * 1024) throw new BusinessException("单文件不能超过5MB");
        String id = UUID.randomUUID().toString();
        String preview = previewHtml(type, text, cells, pptSlides);
        // 文件字节直接存库（file_bytes 字段），省去对象存储依赖，适合演示规模
        // ? 依次对应 artifact_id、execution_id、user_id、file_name、media_type、file_size、file_bytes、preview_html
        jdbc.update("INSERT INTO aoa_ai_artifact(artifact_id,execution_id,user_id,file_name,media_type,file_size,file_bytes,preview_html) VALUES(?,?,?,?,?,?,?,?)",
                id, executionId, userId, fileName, mediaType(type), bytes.length, bytes, preview);
        // 返回给前端三要素：产物编号（预览/下载用）、最终文件名、字节数
        return Map.of("artifactId", id, "fileName", fileName, "size", bytes.length);
    }

    /** PPT 主题配色：深蓝主色 + 浅灰底，章节交替强调色 */
    private static final Color PPT_PRIMARY = new Color(0x1D, 0x3A, 0x6B);   // 主色：标题栏色块、封面底色
    private static final Color PPT_ACCENT = new Color(0x2E, 0x7B, 0xE0);    // 强调色：要点编号、分隔线
    private static final Color PPT_TEXT = new Color(0x33, 0x42, 0x5A);      // 正文文字色
    private static final Color PPT_MUTED = new Color(0x8C, 0x99, 0xAD);     // 次要文字色：页脚页码
    private static final Color PPT_BG = new Color(0xF5, 0xF7, 0xFA);        // 页面背景色

    /**
     * 用 POI 渲染带基础排版的 PPT：封面页 + 内容页（标题栏色块 + 编号要点 + 页脚页码）。
     * 全部文字来自模型产出的结构化 slides，不执行任何宏或外部内容。
     */
    private void renderPpt(ByteArrayOutputStream output, List<Map<String, Object>> slides) throws Exception {
        try (var show = new XMLSlideShow()) {
            // 画布固定 914400×514350，比例即 16:9，下面所有坐标都相对这个画布取值
            show.setPageSize(new java.awt.Dimension(914400, 514350)); // 16:9
            int total = slides.size();

            // ── 封面页：整页主色 + 大标题 + 副标题 ──
            var cover = show.createSlide();
            fillBackground(cover, PPT_PRIMARY);
            // 封面标题 34 磅、副标题 17 磅，均用白字；字号按 16:9 画布定，保证投屏时看得清
            String coverTitle = Objects.toString(slides.get(0).get("title"), "汇报");
            addText(cover, 60, 150, 620, 110, coverTitle, 34d, true, Color.WHITE);
            addText(cover, 62, 268, 620, 44, "工作汇报 · 自动生成", 17d, false, new Color(0xC7, 0xD8, 0xF0));
            // 标题下方的强调色短横线：x=62、y=250、宽 150、高 4
            addRect(cover, 62, 250, 150, 4, PPT_ACCENT);

            // ── 内容页：每一条 slide 都生成一页正文，封面不占用数据页 ──
            for (int i = 0; i < total; i++) {
                Map<String, Object> slideData = slides.get(i);
                var slide = show.createSlide();
                fillBackground(slide, PPT_BG);

                // 顶部标题栏色块
                addRect(slide, 0, 0, 914400, 96000, PPT_PRIMARY);
                String title = Objects.toString(slideData.get("title"), "未命名");
                // 标题文字 24 磅加粗白字，宽度 780 留出右侧边距，过长的标题由 PPT 自动换行
                addText(slide, 54, 18, 780, 58, title, 24d, true, Color.WHITE);
                // 标题栏下的强调细线
                addRect(slide, 0, 96000, 914400, 5000, PPT_ACCENT);

                // 要点：编号 + 文字，逐条独立段落
                Object bulletsObj = slideData.get("bullets");
                if (bulletsObj instanceof List<?> bullets && !bullets.isEmpty()) {
                    // 正文框从 (60,125000) 开始、尺寸 800000×320000，给顶部标题栏和底部页脚留出空间
                    XSLFTextBox body = slide.createTextBox();
                    body.setAnchor(new Rectangle2D.Double(60, 125000, 800000, 320000));
                    int idx = 1;
                    for (Object b : bullets) {
                        XSLFTextParagraph p = body.addNewTextParagraph();
                        p.setSpaceAfter(14d);
                        XSLFTextRun num = p.addNewTextRun();
                        num.setText(idx++ + ".  ");
                        num.setFontSize(17d);
                        num.setBold(true);
                        num.setFontColor(PPT_ACCENT);
                        XSLFTextRun text = p.addNewTextRun();
                        // 单条要点最多 120 字，超出截断加省略号，否则文本框装不下会溢出到页脚
                        String value = Objects.toString(b, "");
                        text.setText(value.length() > 120 ? value.substring(0, 120) + "…" : value);
                        text.setFontSize(16d);
                        text.setFontColor(PPT_TEXT);
                    }
                }

                // 页脚：页码 + 提示
                addText(slide, 60, 470000, 400000, 28000, "OA 智能助手", 10d, false, PPT_MUTED);
                // 分母用 total+1，把封面也算进总页数；分子是内容页序号
                addText(slide, 780000, 470000, 100000, 28000, (i + 1) + " / " + (total + 1), 10d, false, PPT_MUTED);
            }
            show.write(output);
        }
    }

    /** 用一块铺满整页的矩形盖住默认白底，保证每页背景色一致，不依赖幻灯片母版。 */
    private void fillBackground(org.apache.poi.xslf.usermodel.XSLFSlide slide, Color color) {
        addRect(slide, 0, 0, 914400, 514350, color);
    }

    /** POI 5.2.5：createAutoShape() 无参，再设 shapeType 与 anchor */
    private void addRect(org.apache.poi.xslf.usermodel.XSLFSlide slide,
                         double x, double y, double w, double h, Color color) {
        // x/y 为左上角、w/h 为宽高，数值与画布 914400×514350 同尺度；填充和边框用同一颜色
        XSLFAutoShape shape = slide.createAutoShape();
        shape.setShapeType(ShapeType.RECT);
        shape.setAnchor(new Rectangle2D.Double(x, y, w, h));
        shape.setFillColor(color);
        shape.setLineColor(color);
    }

    /** 在指定位置画一个文本框，写入单行文字并设置字号、是否加粗和颜色。 */
    private void addText(org.apache.poi.xslf.usermodel.XSLFSlide slide, double x, double y, double w, double h,
                         String text, double fontSize, boolean bold, Color color) {
        // 参数按顺序是 x/y 左上角、w/h 宽高、文字、字号（磅）、是否加粗、颜色；坐标与画布同尺度
        XSLFTextBox box = slide.createTextBox();
        box.setAnchor(new Rectangle2D.Double(x, y, w, h));
        XSLFTextParagraph p = box.addNewTextParagraph();
        XSLFTextRun r = p.addNewTextRun();
        r.setText(text);
        r.setFontSize(fontSize);
        r.setBold(bold);
        r.setFontColor(color);
    }

    /**
     * 生成在线预览 HTML：docx 按标题层级渲染、xlsx/csv 渲染成表格、pptx 渲染成幻灯片大纲。
     * 所有内容都经过 HTML 转义，防止模型/用户内容注入脚本。
     */
    private String previewHtml(String type, String text, List<List<String>> cells, List<Map<String, Object>> slides) {
        StringBuilder sb = new StringBuilder("<div class='ai-preview'>");
        // 统一先拼一个容器 div，前端直接 innerHTML 渲染；所有动态文本都经过 esc()，不拼原始 HTML
        switch (type) {
            case "docx", "txt", "md" -> {
                // 按换行拆行，Markdown 的 #/##/- 前缀转成标题与列表样式，其余行按普通段落输出
                for (String line : text.split("\\R", -1)) {
                    String v = esc(line);
                    // "## x" → 三级标题 h3（Word 里对应 Heading2，网页预览降一级显示）
                    if (line.startsWith("## ")) sb.append("<h3>").append(esc(line.substring(3))).append("</h3>");
                    // "# x" → 二级标题 h2（Word 里对应 Heading1）
                    else if (line.startsWith("# ")) sb.append("<h2>").append(esc(line.substring(2))).append("</h2>");
                    // "- x" / "* x" → 圆点列表项
                    else if (line.startsWith("- ") || line.startsWith("* "))
                        sb.append("<p class='bullet'>• ").append(esc(line.substring(2))).append("</p>");
                    // 其余行按普通段落输出，v 是已经转义过的原文
                    else sb.append("<p>").append(v).append("</p>");
                }
            }
            case "xlsx", "csv" -> {
                // 第一行当表头、其余当数据体；行数据可能来自模型或业务查询，逐格转义后再拼
                if (!cells.isEmpty()) {
                    sb.append("<table><thead><tr>");
                    cells.get(0).forEach(c -> sb.append("<th>").append(esc(Objects.toString(c, ""))).append("</th>"));
                    sb.append("</tr></thead><tbody>");
                    for (int r = 1; r < cells.size(); r++) {
                        sb.append("<tr>");
                        cells.get(r).forEach(c -> sb.append("<td>").append(esc(Objects.toString(c, ""))).append("</td>"));
                        sb.append("</tr>");
                    }
                    sb.append("</tbody></table>");
                }
            }
            case "pptx" -> {
                // 预览只输出每页标题+要点大纲，真正的配色和坐标要下载 pptx 才能看到
                for (int i = 0; i < slides.size(); i++) {
                    var s = slides.get(i);
                    sb.append("<section class='slide'><h3>").append(i + 1).append(". ")
                            .append(esc(Objects.toString(s.get("title"), ""))).append("</h3><ul>");
                    if (s.get("bullets") instanceof List<?> bullets)
                        for (Object b : bullets) sb.append("<li>").append(esc(Objects.toString(b, ""))).append("</li>");
                    sb.append("</ul></section>");
                }
            }
            default -> sb.append("<p>此格式不支持在线预览，请下载查看。</p>");
        }
        return sb.append("</div>").toString();
    }

    /** 把文本中的 & < > " ' 转成 HTML 实体，预览里模型写出的标签只会显示成文字。 */
    private static String esc(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    /** 列出某次执行产出的文件（不含文件字节，只给元信息，避免列表接口返回大量二进制）。 */
    public List<Map<String, Object>> list(Long userId, String executionId) {
        // 不带 file_bytes：列表只要元信息，ORDER BY 保证同一次执行的产物顺序稳定
        return jdbc.queryForList("SELECT artifact_id AS artifactId,file_name AS fileName,file_size AS size, "
                + "preview_html AS previewHtml FROM aoa_ai_artifact "
                + "WHERE execution_id=? AND user_id=? ORDER BY create_time,artifact_id", executionId, userId);
    }

    /** 在线预览：只返回文件名与预览 HTML（已转义），查询带 user_id 实现越权隔离。 */
    public Map<String, Object> preview(Long userId, String id) {
        requireUser(userId);
        // ? 依次是 artifact_id、user_id：两个条件同时匹配，越权访问会变成查不到而不是报权限错误
        var rows = jdbc.queryForList("SELECT file_name,preview_html FROM aoa_ai_artifact WHERE artifact_id=? AND user_id=?", id, userId);
        if (rows.isEmpty()) throw new BusinessException("文件不存在或无权查看");
        return rows.get(0);
    }

    /** 下载文件：查询条件带上 user_id，天然实现"只能下自己的文件"，越权查不到就报错。 */
    public Map<String, Object> download(Long userId, String id) {
        requireUser(userId);
        // 下载多取 media_type，Controller 用它写响应头；查询同样带 user_id 做归属隔离
        var rows = jdbc.queryForList("SELECT file_name,media_type,file_bytes FROM aoa_ai_artifact WHERE artifact_id=? AND user_id=?", id, userId);
        if (rows.isEmpty()) throw new BusinessException("文件不存在或无权下载");
        return rows.get(0);
    }

    /** 统一前置校验：要有 ai:chat 权限，且账号处于启用状态（被禁用的人不能用 AI）。 */
    private void requireUser(Long userId) {
        permissions.require(userId, "ai:chat");
        if (!permissions.isAccountActive(userId)) throw new BusinessException("当前账号不可使用AI助手");
    }

    /** 格式到 MIME 类型的映射，下载时写进 Content-Type，浏览器才知道怎么处理。 */
    private String mediaType(String type) {
        // 下载接口把结果写进 Content-Type；未知格式兜底 text/plain，浏览器按纯文本打开
        return switch (type) {
            // Word：OOXML 文档标准 MIME，下载后由 Word/WPS 打开
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            // Excel：OOXML 工作簿标准 MIME
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            // PPT：OOXML 演示文稿标准 MIME
            case "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            // 逗号分隔文本
            case "csv" -> "text/csv";
            // Markdown 文本
            case "md" -> "text/markdown";
            // 兜底：txt 及其它未知格式按纯文本处理
            default -> "text/plain";
        };
    }
}