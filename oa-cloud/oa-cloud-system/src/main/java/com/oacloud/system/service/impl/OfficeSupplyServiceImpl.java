package com.oacloud.system.service.impl;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.service.AuditService;
import com.oacloud.system.service.OfficeSupplyService;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class OfficeSupplyServiceImpl implements OfficeSupplyService {
    private static final int MAX_PAGE_SIZE = 100;
    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;
    private final AuditService auditService;

    @Override
    public List<Map<String, Object>> categories(Long requesterId) {
        permissionGuard.require(requesterId, "office:supply:read");
        return jdbcTemplate.queryForList("SELECT c.category_id AS categoryId, c.category_name AS categoryName, " +
                "c.category_code AS categoryCode, c.sort_order AS sortOrder, c.enabled, " +
                "COUNT(s.supply_id) AS itemCount FROM aoa_office_supply_category c " +
                "LEFT JOIN aoa_office_supply s ON s.category_id=c.category_id AND s.is_deleted=0 " +
                "WHERE c.enabled=1 GROUP BY c.category_id,c.category_name,c.category_code,c.sort_order,c.enabled " +
                "ORDER BY c.sort_order, c.category_id");
    }

    @Override
    public PageResult<Map<String, Object>> page(long current, long size, Long categoryId, String name,
                                                 String code, String managementType, Long requesterId) {
        permissionGuard.require(requesterId, "office:supply:read");
        long normalizedCurrent = Math.max(1, current);
        long normalizedSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        QueryParts query = query(categoryId, name, code, managementType, false);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM aoa_office_supply s " + query.where(),
                Long.class, query.args().toArray());
        List<Object> pageArgs = new ArrayList<>(query.args());
        pageArgs.add((normalizedCurrent - 1) * normalizedSize);
        pageArgs.add(normalizedSize);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(selectSql() + query.where() +
                " ORDER BY s.stock_quantity <= s.minimum_stock DESC, s.supply_id DESC LIMIT ?, ?", pageArgs.toArray());
        return PageResult.of(records, total == null ? 0L : total, normalizedCurrent, normalizedSize);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Map<String, Object> payload, Long requesterId) {
        permissionGuard.require(requesterId, "office:supply:create");
        String supplyName = requiredText(payload, "supplyName", "物品名称");
        String supplyCode = requiredText(payload, "supplyCode", "物品编码");
        Long categoryId = requiredLong(payload, "categoryId", "类别");
        validateNumbers(payload);
        if (exists("SELECT COUNT(*) FROM aoa_office_supply WHERE supply_code=?", supplyCode)) {
            throw new BusinessException("物品编码已存在");
        }
        jdbcTemplate.update("INSERT INTO aoa_office_supply (supply_name,supply_code,category_id,management_type," +
                        "specification,unit,reference_price,stock_quantity,minimum_stock,converted_asset,image_url,remark,create_by,update_by) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)", supplyName, supplyCode, categoryId,
                management(payload), text(payload, "specification"), textOrDefault(payload, "unit", "件"),
                decimal(payload, "referencePrice"), integer(payload, "stockQuantity"), integer(payload, "minimumStock"),
                boolInt(payload, "convertedAsset"), text(payload, "imageUrl"), text(payload, "remark"), requesterId, requesterId);
        Long id = jdbcTemplate.queryForObject("SELECT supply_id FROM aoa_office_supply WHERE supply_code=?", Long.class, supplyCode);
        log(requesterId, "新增办公用品", "create", id);
        return find(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> update(Long id, Map<String, Object> payload, Long requesterId) {
        permissionGuard.require(requesterId, "office:supply:update");
        requireSupply(id);
        String supplyName = requiredText(payload, "supplyName", "物品名称");
        Long categoryId = requiredLong(payload, "categoryId", "类别");
        validateNumbers(payload);
        String code = text(payload, "supplyCode");
        if (code != null && exists("SELECT COUNT(*) FROM aoa_office_supply WHERE supply_code=? AND supply_id<>?", code, id)) {
            throw new BusinessException("物品编码已存在");
        }
        jdbcTemplate.update("UPDATE aoa_office_supply SET supply_name=?, supply_code=COALESCE(NULLIF(?,''),supply_code)," +
                        "category_id=?, management_type=?, specification=?, unit=?, reference_price=?, minimum_stock=?," +
                        "converted_asset=?, image_url=?, remark=?, update_by=? WHERE supply_id=? AND is_deleted=0",
                supplyName, code, categoryId, management(payload), text(payload, "specification"), textOrDefault(payload, "unit", "件"),
                decimal(payload, "referencePrice"), integer(payload, "minimumStock"), boolInt(payload, "convertedAsset"),
                text(payload, "imageUrl"), text(payload, "remark"), requesterId, id);
        log(requesterId, "编辑办公用品", "update", id);
        return find(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Long requesterId) {
        permissionGuard.require(requesterId, "office:supply:delete");
        requireSupply(id);
        jdbcTemplate.update("UPDATE aoa_office_supply SET is_deleted=1, update_by=? WHERE supply_id=?", requesterId, id);
        log(requesterId, "删除办公用品", "delete", id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchDelete(List<Long> ids, Long requesterId) {
        permissionGuard.require(requesterId, "office:supply:delete");
        if (ids == null || ids.isEmpty()) throw new BusinessException("请选择要删除的物品");
        for (Long id : ids) if (id != null) jdbcTemplate.update("UPDATE aoa_office_supply SET is_deleted=1, update_by=? WHERE supply_id=?", requesterId, id);
        log(requesterId, "批量删除办公用品", "batch-delete", ids.size());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void stockIn(Long id, int quantity, String remark, Long requesterId) {
        permissionGuard.require(requesterId, "office:supply:stock");
        if (quantity <= 0 || quantity > 1_000_000) throw new BusinessException("入库数量需在 1-1000000 之间");
        requireSupply(id);
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT stock_quantity FROM aoa_office_supply WHERE supply_id=? AND is_deleted=0 FOR UPDATE", id);
        int before = ((Number) row.get("stock_quantity")).intValue();
        int after = before + quantity;
        jdbcTemplate.update("UPDATE aoa_office_supply SET stock_quantity=?, update_by=? WHERE supply_id=?", after, requesterId, id);
        jdbcTemplate.update("INSERT INTO aoa_office_supply_stock_log (supply_id,change_type,quantity,before_quantity,after_quantity,remark,operator_id) VALUES (?,?,?,?,?,?,?)",
                id, "INBOUND", quantity, before, after, trim(remark), requesterId);
        log(requesterId, "办公用品入库", "stock", id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int importFile(MultipartFile file, Long requesterId) {
        permissionGuard.require(requesterId, "office:supply:import");
        if (file == null || file.isEmpty()) throw new BusinessException("请选择导入文件");
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getNumberOfSheets() == 0 ? null : workbook.getSheetAt(0);
            if (sheet == null) throw new BusinessException("导入文件为空");
            DataFormatter formatter = new DataFormatter();
            Map<String, Integer> headers = headers(sheet.getRow(sheet.getFirstRowNum()), formatter);
            if (!headers.containsKey("物品名称") || !headers.containsKey("物品编码") || !headers.containsKey("类别")) {
                throw new BusinessException("导入文件必须包含：物品名称、物品编码、类别");
            }
            int count = 0;
            for (int i = sheet.getFirstRowNum() + 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i); if (row == null) continue;
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("supplyName", cell(row, headers, "物品名称", formatter));
                data.put("supplyCode", cell(row, headers, "物品编码", formatter));
                String category = cell(row, headers, "类别", formatter);
                Long categoryId = jdbcTemplate.query("SELECT category_id FROM aoa_office_supply_category WHERE category_name=? OR category_code=?", rs -> rs.next() ? rs.getLong(1) : null, category, category);
                if (categoryId == null) throw new BusinessException("第" + (i + 1) + "行类别不存在：" + category);
                data.put("categoryId", categoryId); data.put("managementType", cell(row, headers, "管理类型", formatter));
                data.put("specification", cell(row, headers, "规格型号", formatter)); data.put("unit", cell(row, headers, "计量单位", formatter));
                data.put("referencePrice", cell(row, headers, "参考单价", formatter)); data.put("stockQuantity", cell(row, headers, "库存数量", formatter));
                data.put("minimumStock", cell(row, headers, "最低库存", formatter)); data.put("convertedAsset", "是".equals(cell(row, headers, "已转固", formatter)));
                data.put("remark", cell(row, headers, "备注", formatter));
                upsertImported(data, requesterId); count++;
            }
            log(requesterId, "导入办公用品", "import", count);
            return count;
        } catch (IOException e) { throw new BusinessException("导入文件读取失败"); }
    }

    @Override
    public byte[] export(Long categoryId, String name, String code, String managementType, Long requesterId) {
        permissionGuard.require(requesterId, "office:supply:export");
        QueryParts query = query(categoryId, name, code, managementType, false);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(selectSql() + query.where() + " ORDER BY s.supply_id DESC LIMIT 10000", query.args().toArray());
        StringBuilder csv = new StringBuilder("\uFEFF物品名称,物品编码,类别,管理类型,规格型号,计量单位,参考单价,库存数量,最低库存,已转固,备注\r\n");
        for (Map<String, Object> row : rows) csv.append(csv(row.get("supplyName"))).append(',').append(csv(row.get("supplyCode"))).append(',')
                .append(csv(row.get("categoryName"))).append(',').append(csv("ASSET".equals(row.get("managementType")) ? "固定资产" : "低值易耗品"))
                .append(',').append(csv(row.get("specification"))).append(',').append(csv(row.get("unit"))).append(',').append(csv(row.get("referencePrice")))
                .append(',').append(csv(row.get("stockQuantity"))).append(',').append(csv(row.get("minimumStock"))).append(',')
                .append(csv(((Number) row.get("convertedAsset")).intValue() == 1 ? "是" : "否")).append(',').append(csv(row.get("remark"))).append("\r\n");
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void upsertImported(Map<String, Object> data, Long requesterId) {
        String code = requiredText(data, "supplyCode", "物品编码");
        if (exists("SELECT COUNT(*) FROM aoa_office_supply WHERE supply_code=?", code)) update(findId(code), data, requesterId);
        else create(data, requesterId);
    }
    private Map<String, Object> find(Long id) { return jdbcTemplate.queryForMap(selectSql() + " WHERE s.supply_id=? AND s.is_deleted=0", id); }
    private Long findId(String code) { return jdbcTemplate.queryForObject("SELECT supply_id FROM aoa_office_supply WHERE supply_code=?", Long.class, code); }
    private void requireSupply(Long id) { if (id == null || !exists("SELECT COUNT(*) FROM aoa_office_supply WHERE supply_id=? AND is_deleted=0", id)) throw new BusinessException("办公用品不存在"); }
    private boolean exists(String sql, Object... args) { Integer count = jdbcTemplate.queryForObject(sql, Integer.class, args); return count != null && count > 0; }
    private String selectSql() { return "SELECT s.supply_id AS supplyId,s.supply_name AS supplyName,s.supply_code AS supplyCode,s.category_id AS categoryId,c.category_name AS categoryName,s.management_type AS managementType,s.specification,s.unit,s.reference_price AS referencePrice,s.stock_quantity AS stockQuantity,s.minimum_stock AS minimumStock,s.converted_asset AS convertedAsset,s.image_url AS imageUrl,s.remark,s.create_time AS createTime,s.update_time AS updateTime FROM aoa_office_supply s JOIN aoa_office_supply_category c ON c.category_id=s.category_id"; }
    private QueryParts query(Long categoryId, String name, String code, String managementType, boolean includeDeleted) { StringBuilder where = new StringBuilder(" WHERE "); List<String> clauses = new ArrayList<>(); List<Object> args = new ArrayList<>(); if (!includeDeleted) clauses.add("s.is_deleted=0"); if (categoryId != null) { clauses.add("s.category_id=?"); args.add(categoryId); } if (trim(name) != null) { clauses.add("s.supply_name LIKE ?"); args.add("%" + trim(name) + "%"); } if (trim(code) != null) { clauses.add("s.supply_code LIKE ?"); args.add("%" + trim(code) + "%"); } if (trim(managementType) != null) { clauses.add("s.management_type=?"); args.add(managementType.toUpperCase(Locale.ROOT)); } where.append(String.join(" AND ", clauses)); return new QueryParts(where.toString(), args); }
    private record QueryParts(String where, List<Object> args) {}
    private String requiredText(Map<String,Object> p,String k,String label){String v=trim(text(p,k));if(v==null)throw new BusinessException(label+"不能为空");return v;}
    private Long requiredLong(Map<String,Object> p,String k,String label){Object v=p==null?null:p.get(k);try{Long n=v instanceof Number?((Number)v).longValue():Long.valueOf(String.valueOf(v));if(n<=0)throw new Exception();return n;}catch(Exception e){throw new BusinessException(label+"无效");}}
    private void validateNumbers(Map<String,Object> p){ if(integer(p,"stockQuantity")<0||integer(p,"minimumStock")<0||decimal(p,"referencePrice").compareTo(BigDecimal.ZERO)<0)throw new BusinessException("库存、最低库存和参考单价不能为负数"); }
    private String management(Map<String,Object> p){String t=text(p,"managementType");return "ASSET".equalsIgnoreCase(t)?"ASSET":"CONSUMABLE";}
    private int integer(Map<String,Object> p,String k){Object v=p==null?null:p.get(k);if(v==null||String.valueOf(v).isBlank())return 0;try{return Integer.parseInt(String.valueOf(v));}catch(Exception e){throw new BusinessException(k+"必须是整数");}}
    private BigDecimal decimal(Map<String,Object> p,String k){Object v=p==null?null:p.get(k);if(v==null||String.valueOf(v).isBlank())return BigDecimal.ZERO;try{return new BigDecimal(String.valueOf(v));}catch(Exception e){throw new BusinessException(k+"必须是数字");}}
    private int boolInt(Map<String,Object> p,String k){Object v=p==null?null:p.get(k);return Boolean.TRUE.equals(v)||"true".equalsIgnoreCase(String.valueOf(v))||"1".equals(String.valueOf(v))||"是".equals(String.valueOf(v))?1:0;}
    private String text(Map<String,Object> p,String k){Object v=p==null?null:p.get(k);return v==null?null:String.valueOf(v);}
    private String textOrDefault(Map<String,Object> p,String k,String d){String v=trim(text(p,k));return v==null?d:v;}
    private String trim(String v){return v==null||v.isBlank()?null:v.trim();}
    private void log(Long userId,String title,String model,Object id){auditService.logOperation(userId,null,title,"office-supply",model,null,null,null,1,"{\"target\":\""+id+"\"}");}
    private Map<String,Integer> headers(Row row,DataFormatter f){Map<String,Integer> m=new HashMap<>();if(row!=null)for(int i=0;i<row.getLastCellNum();i++)m.put(f.formatCellValue(row.getCell(i)).trim(),i);return m;}
    private String cell(Row row,Map<String,Integer> h,String key,DataFormatter f){Integer i=h.get(key);return i==null?null:f.formatCellValue(row.getCell(i)).trim();}
    private String csv(Object value){String s=value==null?"":String.valueOf(value);return "\""+s.replace("\"","\"\"")+"\"";}
}
