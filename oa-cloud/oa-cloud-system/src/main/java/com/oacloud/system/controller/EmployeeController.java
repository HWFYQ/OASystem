package com.oacloud.system.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.system.dto.EmployeeOverview;
import com.oacloud.system.dto.EmployeeStructureNode;
import com.oacloud.system.entity.Employee;
import com.oacloud.system.service.EmployeeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.List;

@Tag(name = "员工信息", description = "人事总监上传、系统管理员审核、员工信息列表")
@RestController
@RequestMapping({"/api/employee", "/api/system/employee"})
@RequiredArgsConstructor
public class EmployeeController {

    private final EmployeeService employeeService;

    @GetMapping("/page")
    public R<PageResult<Employee>> page(@RequestParam(defaultValue = "1") Long current,
                                        @RequestParam(defaultValue = "10") Long size,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) String keyword,
                                        @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(employeeService.getPage(new Page<>(current, size), status, keyword, requesterId));
    }

    @Operation(summary = "员工组织结构")
    @GetMapping("/structure")
    public R<List<EmployeeStructureNode>> structure(@RequestParam(required = false) String status,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(employeeService.getOrganizationTree(status, requesterId));
    }

    @Operation(summary = "员工信息页统计卡片：在册员工 / 覆盖部门 / 待审核")
    @GetMapping("/overview")
    public R<EmployeeOverview> overview(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(employeeService.getOverview(requesterId));
    }

    @Operation(summary = "人事总监导入员工信息并推送管理员")
    @PostMapping("/import")
    public R<Integer> importEmployees(@RequestPart("file") MultipartFile file,
                                      @RequestHeader("X-User-Id") Long submitterId) {
        return R.ok(employeeService.importEmployees(file, submitterId));
    }

    @Operation(summary = "系统管理员审核员工信息")
    @PutMapping("/{id}/review")
    public R<Void> review(@PathVariable Long id,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long reviewerId) {
        boolean approved = Boolean.TRUE.equals(params.get("approved"));
        String remark = params.get("remark") == null ? null : String.valueOf(params.get("remark"));
        return employeeService.review(id, approved, remark, reviewerId) ? R.ok() : R.fail("审核失败");
    }

    @Operation(summary = "人事总监撤销本人上传的待审核员工信息")
    @PutMapping("/{id}/withdraw")
    public R<Void> withdraw(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        return employeeService.withdraw(id, requesterId) ? R.ok() : R.fail("撤销失败");
    }

    @Operation(summary = "删除员工档案")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        return employeeService.deleteEmployee(id, requesterId) ? R.ok() : R.fail("删除失败");
    }

    @Operation(summary = "下载员工导入模板")
    @GetMapping("/template")
    public void template(HttpServletResponse response) throws IOException {
        String fileName = URLEncoder.encode("员工信息导入模板.xlsx", StandardCharsets.UTF_8).replace("+", "%20");
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + fileName);
        try (Workbook workbook = employeeService.createTemplate()) {
            workbook.write(response.getOutputStream());
        }
    }
}
