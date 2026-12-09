package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmHtml;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 需求导入导出（xlsx）。
 *
 * <ul>
 *   <li>导出：按列表同样的筛选条件导出，正文转纯文本，状态/类型输出中文便于阅读；</li>
 *   <li>导入：新建一律为草稿，状态不跟着表走（状态必须走评审→开发→提测→验收的状态机）；</li>
 *   <li>模板：只有表头与示例行，供业务先下载再填。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmRequirementExcelService {

    private static final String[] HEAD =
            {"需求编号", "标题", "所属项目", "迭代", "类型", "优先级", "来源", "状态", "负责人", "计划完成", "描述", "验收标准"};

    private static final Map<String, String> TYPE = Map.of(
            "功能", "FUNC", "性能", "PERF", "技术", "TECH", "接口", "INTERFACE");
    private static final Map<String, String> PRIORITY = Map.of(
            "高", "HIGH", "中", "MEDIUM", "低", "LOW");
    private static final Map<String, String> SOURCE = Map.of(
            "客户提出", "CUSTOMER", "内部规划", "INTERNAL", "竞品对标", "COMPETITOR", "监管要求", "REGULATION");
    private static final Map<String, String> STATUS = Map.of(
            "草稿", "DRAFT", "评审中", "REVIEWING", "已批准", "APPROVED", "开发中", "DEV",
            "测试中", "TESTING", "待验收", "ACCEPTING", "已完成", "DONE", "已拒绝", "REJECTED", "已关闭", "CLOSED");

    private final JdbcTemplate jdbcTemplate;
    private final RdmDevService devService;

    /* ============================== 导出 ============================== */

    public byte[] export(String scope, Long projectId, String status, String keyword, Long userId) {
        List<Map<String, Object>> rows = queryRows(scope, projectId, status, keyword, userId);
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("需求");
            CellStyle headStyle = headStyle(wb);
            Row head = sheet.createRow(0);
            for (int i = 0; i < HEAD.length; i++) {
                Cell c = head.createCell(i);
                c.setCellValue(HEAD[i]);
                c.setCellStyle(headStyle);
                sheet.setColumnWidth(i, i == 1 || i == 10 || i == 11 ? 8000 : 4200);
            }
            for (int r = 0; r < rows.size(); r++) {
                Map<String, Object> row = rows.get(r);
                Row xr = sheet.createRow(r + 1);
                xr.createCell(0).setCellValue(str(row.get("req_code")));
                xr.createCell(1).setCellValue(str(row.get("title")));
                xr.createCell(2).setCellValue(str(row.get("project_name")));
                xr.createCell(3).setCellValue(str(row.get("iter_name")));
                xr.createCell(4).setCellValue(cn(TYPE, row.get("req_type")));
                xr.createCell(5).setCellValue(cn(PRIORITY, row.get("priority")));
                xr.createCell(6).setCellValue(cn(SOURCE, row.get("source")));
                xr.createCell(7).setCellValue(cn(STATUS, row.get("status")));
                xr.createCell(8).setCellValue(str(row.get("owner_name")));
                xr.createCell(9).setCellValue(str(row.get("plan_finish")));
                xr.createCell(10).setCellValue(RdmHtml.plainText(str(row.get("description"))));
                xr.createCell(11).setCellValue(RdmHtml.plainText(str(row.get("criteria"))));
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BusinessException("导出失败：" + e.getMessage());
        }
    }

    /** 空白模板：表头 + 一行示例 */
    public byte[] template() {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("需求导入模板");
            CellStyle headStyle = headStyle(wb);
            Row head = sheet.createRow(0);
            for (int i = 0; i < HEAD.length; i++) {
                Cell c = head.createCell(i);
                c.setCellValue(HEAD[i]);
                c.setCellStyle(headStyle);
                sheet.setColumnWidth(i, i == 1 || i == 10 || i == 11 ? 8000 : 4200);
            }
            Row demo = sheet.createRow(1);
            demo.createCell(1).setCellValue("示例：单点登录对接");
            demo.createCell(2).setCellValue("（填项目名，须与系统内一致）");
            demo.createCell(3).setCellValue("（选填，须与系统内一致）");
            demo.createCell(4).setCellValue("功能");
            demo.createCell(5).setCellValue("中");
            demo.createCell(6).setCellValue("内部");
            demo.createCell(7).setCellValue("（导入后统一为草稿，此列仅供查看）");
            demo.createCell(8).setCellValue("（选填，须与系统内一致）");
            demo.createCell(9).setCellValue("2026-12-31");
            demo.createCell(10).setCellValue("需求背景与描述");
            demo.createCell(11).setCellValue("验收标准，可多行");
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BusinessException("模板生成失败：" + e.getMessage());
        }
    }

    /* ============================== 导入 ============================== */

    /**
     * 导入需求：整批解析，逐行校验，成功的插入，失败的汇总原因一起返回。
     * 不做部分回滚的假象——成功的落库，失败的行让用户改完再传，避免"全部回滚"把已经对的也丢掉。
     */
    public Map<String, Object> importFile(MultipartFile file, Long userId, Long defaultProjectId) {
        if (file == null || file.isEmpty()) throw new BusinessException("请选择要导入的文件");
        List<Map<String, Object>> errors = new ArrayList<>();
        int ok = 0;
        try (Workbook wb = new XSSFWorkbook(file.getInputStream())) {
            Sheet sheet = wb.getSheetAt(0);
            if (sheet == null) throw new BusinessException("工作表为空");
            Row head = sheet.getRow(0);
            if (head == null) throw new BusinessException("缺少表头行");
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row xr = sheet.getRow(r);
                if (xr == null || blankRow(xr)) continue;
                int rowNo = r + 1;
                try {
                    Map<String, Object> p = new LinkedHashMap<>();
                    String title = cell(xr, 1);
                    if (title.isBlank()) throw new BusinessException("标题为空");
                    String projectName = cell(xr, 2);
                    Long projectId = defaultProjectId;
                    if (!projectName.isBlank()) {
                        projectId = projectIdByName(projectName);
                        if (projectId == null) throw new BusinessException("项目「" + projectName + "」不存在");
                    }
                    if (projectId == null) throw new BusinessException("未指定项目，也无法按项目名匹配");
                    String iterName = cell(xr, 3);
                    if (!iterName.isBlank()) {
                        Long iterId = iterationIdByName(projectId, iterName);
                        if (iterId == null) throw new BusinessException("迭代「" + iterName + "」不存在");
                        p.put("iterationId", iterId);
                    }
                    p.put("projectId", projectId);
                    p.put("title", title);
                    p.put("reqType", code(TYPE, cell(xr, 4), "FUNC"));
                    p.put("priority", code(PRIORITY, cell(xr, 5), "MEDIUM"));
                    p.put("source", code(SOURCE, cell(xr, 6), "INTERNAL"));
                    String ownerName = cell(xr, 8);
                    if (!ownerName.isBlank()) {
                        Long ownerId = userIdByName(ownerName);
                        if (ownerId == null) throw new BusinessException("负责人「" + ownerName + "」不存在");
                        p.put("ownerId", ownerId);
                    }
                    String planFinish = cell(xr, 9);
                    if (!planFinish.isBlank()) {
                        p.put("planFinish", normalizeDate(planFinish));
                    }
                    p.put("description", RdmHtml.sanitize(cell(xr, 10)));
                    p.put("criteria", RdmHtml.sanitize(cell(xr, 11)));
                    devService.createRequirement(userId, p);
                    ok++;
                } catch (Exception e) {
                    errors.add(Map.of("row", rowNo, "title", cell(xr, 1), "reason", e.getMessage()));
                }
            }
        } catch (IOException e) {
            throw new BusinessException("文件解析失败，请确认是 xlsx 格式：" + e.getMessage());
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", ok);
        res.put("fail", errors.size());
        res.put("errors", errors);
        return res;
    }

    /* ============================== 内部 ============================== */

    private List<Map<String, Object>> queryRows(String scope, Long projectId, String status, String keyword, Long userId) {
        StringBuilder sql = new StringBuilder("""
                SELECT r.*, u.user_realname AS owner_name, i.iter_name, p.project_name
                FROM rdm_requirement r
                LEFT JOIN aoa_user u ON u.user_id = r.owner_id
                LEFT JOIN rdm_iteration i ON i.iteration_id = r.iteration_id
                LEFT JOIN rdm_project p ON p.project_id = r.project_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND r.project_id = ?"); args.add(projectId); }
        if (status != null && !status.isBlank()) { sql.append(" AND r.status = ?"); args.add(status); }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (r.title LIKE ? OR r.req_code LIKE ?)");
            args.add("%" + keyword + "%"); args.add("%" + keyword + "%");
        }
        if (scope != null && userId != null) {
            switch (scope) {
                case "mine" -> { sql.append(" AND r.owner_id = ?"); args.add(userId); }
                case "created" -> { sql.append(" AND r.create_by = ?"); args.add(userId); }
                case "review" -> sql.append(" AND EXISTS (SELECT 1 FROM rdm_requirement_review v " +
                        "WHERE v.requirement_id = r.requirement_id AND v.reviewer_id = " + userId +
                        " AND v.status = 'PENDING' AND v.round = r.review_round)");
                case "test" -> { sql.append(" AND r.status = 'TESTING' AND r.tester_id = ?"); args.add(userId); }
                case "accept" -> { sql.append(" AND r.status = 'ACCEPTING' AND r.create_by = ?"); args.add(userId); }
                default -> { }
            }
        }
        sql.append(" ORDER BY r.requirement_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    private Long projectIdByName(String name) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT project_id FROM rdm_project WHERE project_name = ? OR project_code = ? LIMIT 1",
                    Long.class, name, name);
        } catch (Exception e) {
            return null;
        }
    }

    private Long iterationIdByName(Long projectId, String name) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT iteration_id FROM rdm_iteration WHERE project_id = ? AND iter_name = ? LIMIT 1",
                    Long.class, projectId, name);
        } catch (Exception e) {
            return null;
        }
    }

    private Long userIdByName(String name) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT user_id FROM aoa_user WHERE user_realname = ? LIMIT 1", Long.class, name);
        } catch (Exception e) {
            return null;
        }
    }

    /** 日期单元格可能是日期类型也可能是文本，统一成 yyyy-MM-dd */
    private String normalizeDate(String raw) {
        String s = raw.trim().replace('/', '-').replace('.', '-');
        if (s.matches("\\d{4}-\\d{1,2}-\\d{1,2}")) {
            String[] p = s.split("-");
            return String.format("%s-%02d-%02d", p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]));
        }
        throw new BusinessException("计划完成日期格式不正确：" + raw);
    }

    private String cell(Row row, int idx) {
        if (row == null) return "";
        Cell c = row.getCell(idx);
        if (c == null) return "";
        String value = switch (c.getCellType()) {
            case STRING -> c.getStringCellValue();
            case NUMERIC -> {
                if (org.apache.poi.ss.usermodel.DateUtil.isCellDateFormatted(c)) {
                    yield new java.text.SimpleDateFormat("yyyy-MM-dd").format(c.getDateCellValue());
                }
                double d = c.getNumericCellValue();
                yield Math.abs(d - Math.rint(d)) < 1e-9 ? String.valueOf((long) d) : String.valueOf(d);
            }
            case BOOLEAN -> String.valueOf(c.getBooleanCellValue());
            case FORMULA -> {
                try {
                    yield c.getStringCellValue();
                } catch (Exception e) {
                    yield "";
                }
            }
            default -> "";
        };
        return value.trim();
    }

    private boolean blankRow(Row row) {
        for (int i = 0; i < HEAD.length; i++) {
            if (!cell(row, i).isBlank()) return false;
        }
        return true;
    }

    /** 中文值 → 码值；已填英文码时原样接受 */
    private String code(Map<String, String> dict, String value, String def) {
        if (value == null || value.isBlank()) return def;
        String v = value.trim();
        String mapped = dict.get(v);
        if (mapped != null) return mapped;
        if (dict.containsValue(v.toUpperCase())) return v.toUpperCase();
        throw new BusinessException("取值不合法：" + value);
    }

    /** 码值 → 中文，未收录时原样输出 */
    private String cn(Map<String, String> dict, Object value) {
        String v = str(value);
        if (v == null || v.isEmpty()) return "";
        for (Map.Entry<String, String> e : dict.entrySet()) {
            if (e.getValue().equalsIgnoreCase(v)) return e.getKey();
        }
        return v;
    }

    private CellStyle headStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        return style;
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
