package com.oacloud.rdm.sheet.metadata;

import com.oacloud.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 自建表的 xlsx 写入与读取。
 *
 * <p>只做"表格 ↔ 内存里的字符串"这一层，不认识字段、不认识权限——
 * 哪些列能导出、哪些值能写库，由 {@link SheetNativeTableService} 决定。
 * 分开的好处是：换 POI 版本或改列宽样式，不会碰到业务规则。</p>
 *
 * <h3>两个刻意的取舍</h3>
 * <p><b>日期写成文本</b>：Excel 的日期序列号带 1900 闰年 bug 和本地时区，导出去再导回来
 * 经常差一天。写成 {@code yyyy-MM-dd} 文本，肉眼和机器看到的是同一个值。</p>
 * <p><b>读回来一律当字符串</b>：数值单元格可能是 100 也可能是 100.00，统一按显示值取文本，
 * 类型转换交给字段配置（NUMBER / DATE 各自解析），不在这一层猜。</p>
 */
@Slf4j
@Service
public class SheetExcelService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 生成 xlsx。
     *
     * @param sheetName 工作表名（Excel 限 31 字符且不允许 []:*?/\，这里会清洗）
     * @param headers   表头，顺序即列顺序
     * @param rows      数据行，元素个数可以少于表头（缺的留空）
     */
    public byte[] write(String sheetName, List<String> headers, List<List<Object>> rows) {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(safeSheetName(sheetName));
            CellStyle headStyle = headStyle(wb);
            CellStyle textStyle = textStyle(wb);
            CellStyle dateStyle = textStyle;   // 日期也按文本写，见类注释

            Row head = sheet.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                Cell c = head.createCell(i);
                c.setCellValue(headers.get(i));
                c.setCellStyle(headStyle);
                // 列宽按表头长度粗估，太窄的表头会被截断
                int width = Math.max(12, Math.min(40, headers.get(i).length() * 3 + 6));
                sheet.setColumnWidth(i, width * 256);
            }
            sheet.createFreezePane(0, 1);
            if (!headers.isEmpty()) {
                sheet.setAutoFilter(new CellRangeAddress(0, 0, 0, headers.size() - 1));
            }

            int rowIndex = 1;
            for (List<Object> data : rows) {
                Row row = sheet.createRow(rowIndex++);
                for (int i = 0; i < headers.size(); i++) {
                    Object v = i < data.size() ? data.get(i) : null;
                    Cell cell = row.createCell(i);
                    if (v == null) continue;
                    if (v instanceof BigDecimal || v instanceof Number) {
                        // 数字保持数字：导出后要能直接求和，不能变成文本
                        cell.setCellValue(((Number) v).doubleValue());
                    } else if (v instanceof LocalDate d) {
                        cell.setCellValue(d.format(DATE_FMT));
                        cell.setCellStyle(dateStyle);
                    } else if (v instanceof LocalDateTime dt) {
                        cell.setCellValue(dt.format(DATETIME_FMT));
                        cell.setCellStyle(dateStyle);
                    } else if (v instanceof java.sql.Date d) {
                        cell.setCellValue(d.toLocalDate().format(DATE_FMT));
                        cell.setCellStyle(dateStyle);
                    } else if (v instanceof java.sql.Timestamp ts) {
                        cell.setCellValue(ts.toLocalDateTime().format(DATETIME_FMT));
                        cell.setCellStyle(dateStyle);
                    } else {
                        cell.setCellValue(String.valueOf(v));
                        cell.setCellStyle(textStyle);
                    }
                }
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BusinessException("生成 Excel 失败：" + e.getMessage());
        }
    }

    /**
     * 读取上传的 xlsx/xls：返回所有行（含表头），单元格统一成字符串。
     *
     * <p>空行直接丢掉——用户在 Excel 里按了 Ctrl+End 留下的空白行不该变成"第 57 行导入失败"。</p>
     */
    public List<List<String>> read(InputStream in) {
        List<List<String>> all = new ArrayList<>();
        try (Workbook wb = org.apache.poi.ss.usermodel.WorkbookFactory.create(in)) {
            Sheet sheet = wb.getSheetAt(0);
            if (sheet == null) throw new BusinessException("文件里没有工作表");
            int lastCol = 0;
            for (Row row : sheet) {
                lastCol = Math.max(lastCol, row.getLastCellNum());
                List<String> cells = new ArrayList<>();
                boolean empty = true;
                for (int i = 0; i < row.getLastCellNum(); i++) {
                    String v = text(row.getCell(i));
                    cells.add(v);
                    if (!v.isEmpty()) empty = false;
                }
                if (!empty) all.add(cells);
            }
            log.info("[sheet] 导入文件解析 行数={} 最大列数={}", all.size(), lastCol);
            return all;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("读取 Excel 失败，请确认是 .xlsx 或 .xls 文件：" + e.getMessage());
        }
    }

    private String text(Cell cell) {
        if (cell == null) return "";
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return switch (type) {
            case STRING -> cell.getStringCellValue().trim();
            case NUMERIC -> {
                if (DateUtil.isCellDateFormatted(cell)) {
                    LocalDateTime dt = cell.getLocalDateTimeCellValue();
                    yield dt.toLocalTime().toSecondOfDay() == 0
                            ? dt.toLocalDate().format(DATE_FMT)
                            : dt.format(DATETIME_FMT);
                }
                // 100.0 显示成 "100"：整数不该拖个小数点进库
                double d = cell.getNumericCellValue();
                yield d == Math.floor(d) && !Double.isInfinite(d)
                        ? String.valueOf((long) d)
                        : BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
            }
            case BOOLEAN -> cell.getBooleanCellValue() ? "TRUE" : "FALSE";
            case BLANK -> "";
            default -> "";
        };
    }

    private CellStyle headStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setBorderBottom(org.apache.poi.ss.usermodel.BorderStyle.THIN);
        return style;
    }

    private CellStyle textStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        // 强制文本格式：以 0 开头的编号（如工号 0012）不会被 Excel 吞掉前导零
        style.setDataFormat(wb.createDataFormat().getFormat("@"));
        return style;
    }

    private String safeSheetName(String raw) {
        String name = raw == null || raw.isBlank() ? "数据" : raw.trim();
        name = name.replaceAll("[\\[\\]:*?/\\\\]", "_");
        return name.length() > 31 ? name.substring(0, 31) : name;
    }
}
