package com.oacloud.ai.service;

import com.oacloud.common.security.PermissionGuard;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * 文档解析服务的单元测试：验证"文本类文件直接抽取、图片类走视觉识别"这条分流是否成立。
 *
 * <p>测试不连真实 MySQL：用 H2 内存库（{@code jdbc:h2:mem:...}，MODE=MySQL 让语法尽量贴近线上），
 * 每个用例新建一个随机库名，互不干扰；权限校验与视觉服务用 Mockito 假对象替换，
 * 这样既能验证落库逻辑，又不会被真实的权限/模型调用干扰。</p>
 */
class AiDocumentParseServiceTest {
    private AiDocumentParseService service;
    private JdbcTemplate jdbc;
    private AiVisionService vision;

    /** 每个用例前重建环境：内存库建好 aoa_ai_document 表、权限永远放行、视觉服务是假的。 */
    @BeforeEach void setup() {
        // UUID 拼进库名 = 每次都是全新的空库，避免上一个用例插入的数据影响这一个
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        // 只建本测试要用到的那张表，字段与线上 aoa_ai_document 保持一致
        jdbc.execute("CREATE TABLE aoa_ai_document(document_id VARCHAR(36) PRIMARY KEY, user_id BIGINT, "
                + "file_name VARCHAR(200), file_type VARCHAR(20), extract_mode VARCHAR(20), extracted_text TEXT, "
                + "char_count INT, create_time TIMESTAMP)");
        // doNothing().when(...)：让权限校验什么都不做（相当于"这个用户有权限"），测试不关心权限逻辑
        var permissions = mock(PermissionGuard.class);
        doNothing().when(permissions).require(anyLong(), any(String.class));
        vision = mock(AiVisionService.class);
        service = new AiDocumentParseService(jdbc, permissions, vision);
    }

    /** docx 属于文本类文件：应走 POI 抽文字（extractMode=TEXT），全程不能调用视觉模型。 */
    @Test void extractsTextFromDocx() throws Exception {
        // 用 POI 造一个只有段落的 docx（内存里生成，不落磁盘）
        var doc = new org.apache.poi.xwpf.usermodel.XWPFDocument();
        doc.createParagraph().createRun().setText("合同编号：HT2026001");
        doc.createParagraph().createRun().setText("金额：12000元");
        var out = new ByteArrayOutputStream();
        doc.write(out);
        doc.close();

        // content 走 base64（与前端上传同一协议），fileName 的扩展名决定分流到哪种解析器
        var result = service.parse(1L, Map.of("fileName", "合同.docx",
                "content", Base64.getEncoder().encodeToString(out.toByteArray())));
        assertEquals("docx", result.get("fileType"));
        assertEquals("TEXT", result.get("extractMode"));
        assertTrue(String.valueOf(result.get("text")).contains("HT2026001"));
        assertTrue(String.valueOf(result.get("text")).contains("12000"));
        // 关键断言：文本类文件绝不能触发视觉模型（那是要花钱的）
        verifyNoInteractions(vision);
    }

    /** 图片属于视觉类：文本抽不出来，必须降级到视觉模型识别（extractMode=VISION）。 */
    @Test void fallsBackToVisionForImage() {
        // 打桩：视觉服务无论收到什么用户/参数/图片，都返回这段文字
        when(vision.recognizeText(anyLong(), any(), any())).thenReturn("发票金额：500元");
        // content 带 data:image/png;base64, 前缀，与浏览器 FileReader 读出来的一致
        var result = service.parse(1L, Map.of("fileName", "invoice.png",
                "content", "data:image/png;base64," + Base64.getEncoder().encodeToString(new byte[]{1, 2, 3})));
        assertEquals("image", result.get("fileType"));
        assertEquals("VISION", result.get("extractMode"));
        assertEquals("发票金额：500元", result.get("text"));
        // verify：确认真的调了一次视觉服务（不是走的别的分支）
        verify(vision).recognizeText(anyLong(), any(), any());
    }

    /** 按 documentId 回读已解析内容：本人能读，换成别人的 userId 必须抛业务异常（防越权）。 */
    @Test void readsByDocumentId() {
        // 手工插一条记录：values 顺序必须与建表时字段顺序一致
        jdbc.update("INSERT INTO aoa_ai_document VALUES(?,?,?,?,?,?,?,NOW())",
                "d1", 1L, "x.txt", "txt", "TEXT", "hello", 5);
        assertEquals("hello", service.contentOf(1L, "d1"));
        // 用 2L 去读 1L 的文档，应被权限校验拦下并抛 BusinessException
        assertThrows(com.oacloud.common.exception.BusinessException.class, () -> service.contentOf(2L, "d1"));
    }
}
