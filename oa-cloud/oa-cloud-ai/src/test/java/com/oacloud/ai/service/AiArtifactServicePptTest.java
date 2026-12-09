package com.oacloud.ai.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** PPT 产物生成回归：用内存 H2 存 BLOB，再用 POI 把生成的文件打开，验证封面加内容页的结构，以及空大纲、超页数被拒。 */
class AiArtifactServicePptTest {
    private AiArtifactService service;
    private JdbcTemplate jdbc;

    @BeforeEach void setup() {
        // 每个用例一个独立内存库；DB_CLOSE_DELAY=-1 表示连接关掉后库还在，避免用例互相污染
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE aoa_ai_execution(execution_id VARCHAR(36) PRIMARY KEY, user_id BIGINT, status VARCHAR(20))");
        jdbc.execute("CREATE TABLE aoa_ai_artifact(artifact_id VARCHAR(36) PRIMARY KEY, execution_id VARCHAR(36), "
                + "user_id BIGINT, file_name VARCHAR(160), media_type VARCHAR(120), file_size INT, file_bytes BLOB, preview_html TEXT, create_time TIMESTAMP)");
        var permissions = mock(PermissionGuard.class);
        // 权限守卫默认放行，本用例只关心生成的文件内容
        when(permissions.isAccountActive(anyLong())).thenReturn(true);
        service = new AiArtifactService(jdbc, permissions);
    }

    /** 造一条 RUNNING 状态的执行单，返回其 id（产物必须挂在一个执行单上） */
    private String running() {
        // 产物只能挂到执行中的任务上，所以先造一条 RUNNING 执行单
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO aoa_ai_execution VALUES(?,?,?)", id, 1L, "RUNNING");
        return id;
    }

    @Test void generatesValidPptxWithSlides() throws Exception {
        String id = running();
        // 模拟模型给出的大纲：两页，第一页两条要点
        var slides = List.of(
                Map.<String, Object>of("title", "季度经营汇报", "bullets", List.of("合同额 1200 万", "回款率 92%")),
                Map.<String, Object>of("title", "风险提示", "bullets", List.of("逾期应收 3 笔")));
        var result = service.create(1L, id, "季度汇报", "pptx", "", null, slides);

        assertEquals("季度汇报.pptx", result.get("fileName"));
        var row = jdbc.queryForMap("SELECT file_bytes, media_type FROM aoa_ai_artifact WHERE artifact_id=?", result.get("artifactId"));
        assertTrue(row.get("media_type").toString().contains("presentationml"));
        try (var show = new XMLSlideShow(new ByteArrayInputStream((byte[]) row.get("file_bytes")))) {
            assertEquals(3, show.getSlides().size()); // 1 封面 + 2 内容页
            String allText = show.getSlides().stream()
                    .flatMap(s -> s.getShapes().stream())
                    .filter(sh -> sh instanceof org.apache.poi.xslf.usermodel.XSLFTextBox)
                    .map(sh -> ((org.apache.poi.xslf.usermodel.XSLFTextBox) sh).getText())
                    .reduce("", String::concat);
            assertTrue(allText.contains("季度经营汇报"));
            assertTrue(allText.contains("回款率 92%"));
            assertTrue(allText.contains("风险提示"));
        }
    }

    @Test void rejectsEmptyOrInvalidPpt() {
        String id = running();
        assertThrows(BusinessException.class,
                () -> service.create(1L, id, "空PPT", "pptx", "", null, List.of()));
        // 单份 PPT 上限 50 页，造 51 页验证边界被拒
        var tooMany = java.util.stream.IntStream.range(0, 51)
                .<Map<String, Object>>mapToObj(i -> Map.of("title", "第" + i + "页"))
                .toList();
        assertThrows(BusinessException.class,
                () -> service.create(1L, id, "超页PPT", "pptx", "", null, tooMany));
    }
}
