package com.oacloud.system.controller;

import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.system.service.OfficeSupplyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@Tag(name = "办公用品类别")
@RestController
@RequestMapping("/api/system/office-supplies")
@RequiredArgsConstructor
public class OfficeSupplyController {
    private final OfficeSupplyService officeSupplyService;

    @GetMapping("/categories")
    public R<List<Map<String,Object>>> categories(@RequestHeader("X-User-Id") Long requesterId) { return R.ok(officeSupplyService.categories(requesterId)); }
    @GetMapping("/page")
    public R<PageResult<Map<String,Object>>> page(@RequestParam(defaultValue="1") long current,@RequestParam(defaultValue="20") long size,
                                                   @RequestParam(required=false) Long categoryId,@RequestParam(required=false) String name,
                                                   @RequestParam(required=false) String code,@RequestParam(required=false) String managementType,
                                                   @RequestHeader("X-User-Id") Long requesterId) { return R.ok(officeSupplyService.page(current,size,categoryId,name,code,managementType,requesterId)); }
    @PostMapping
    public R<Map<String,Object>> create(@RequestBody Map<String,Object> payload,@RequestHeader("X-User-Id") Long requesterId) { return R.ok(officeSupplyService.create(payload,requesterId)); }
    @PutMapping("/{id}")
    public R<Map<String,Object>> update(@PathVariable Long id,@RequestBody Map<String,Object> payload,@RequestHeader("X-User-Id") Long requesterId) { return R.ok(officeSupplyService.update(id,payload,requesterId)); }
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id,@RequestHeader("X-User-Id") Long requesterId) { officeSupplyService.delete(id,requesterId); return R.ok(); }
    @PostMapping("/batch-delete")
    public R<Void> batchDelete(@RequestBody List<Long> ids,@RequestHeader("X-User-Id") Long requesterId) { officeSupplyService.batchDelete(ids,requesterId); return R.ok(); }
    @PostMapping("/{id}/stock-in")
    public R<Void> stockIn(@PathVariable Long id,@RequestBody Map<String,Object> body,@RequestHeader("X-User-Id") Long requesterId) {
        Object quantity=body==null?null:body.get("quantity");
        int amount;
        try { amount=quantity instanceof Number?((Number)quantity).intValue():Integer.parseInt(String.valueOf(quantity)); }
        catch (Exception ex) { throw new com.oacloud.common.exception.BusinessException("入库数量必须是整数"); }
        officeSupplyService.stockIn(id,amount,body==null?null:String.valueOf(body.get("remark")),requesterId); return R.ok();
    }
    @PostMapping("/import")
    public R<Map<String,Object>> importFile(@RequestPart("file") MultipartFile file,@RequestHeader("X-User-Id") Long requesterId) { return R.ok(Map.of("count",officeSupplyService.importFile(file,requesterId))); }
    @GetMapping("/export")
    public void export(@RequestParam(required=false) Long categoryId,@RequestParam(required=false) String name,@RequestParam(required=false) String code,
                       @RequestParam(required=false) String managementType,@RequestHeader("X-User-Id") Long requesterId,HttpServletResponse response) throws IOException {
        byte[] content=officeSupplyService.export(categoryId,name,code,managementType,requesterId); String nameValue="办公用品-"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))+".csv";
        response.setContentType("text/csv;charset=UTF-8"); response.setHeader("Content-Disposition","attachment; filename*=UTF-8''"+ URLEncoder.encode(nameValue, StandardCharsets.UTF_8).replace("+","%20")); response.setContentLength(content.length); response.getOutputStream().write(content);
    }
}
