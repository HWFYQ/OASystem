package com.oacloud.system.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.dto.EmployeeOverview;
import com.oacloud.system.dto.EmployeeStructureNode;
import com.oacloud.system.entity.Dept;
import com.oacloud.system.entity.Employee;
import com.oacloud.system.entity.Position;
import com.oacloud.system.entity.User;
import com.oacloud.system.mapper.DeptMapper;
import com.oacloud.system.mapper.EmployeeMapper;
import com.oacloud.system.mapper.PositionMapper;
import com.oacloud.system.mapper.UserMapper;
import com.oacloud.system.service.EmployeeService;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EmployeeServiceImpl implements EmployeeService {

    private static final String PENDING = "PENDING";
    private final EmployeeMapper employeeMapper;
    private final UserMapper userMapper;
    private final DeptMapper deptMapper;
    private final PositionMapper positionMapper;
    private final PermissionGuard permissionGuard;

    @Override
    public PageResult<Employee> getPage(Page<Employee> page, String status, String keyword, Long requesterId) {
        assertHrOrAdmin(requesterId);
        String normalizedStatus = normalizeStatus(status);
        var result = employeeMapper.selectEmployeePage(page, normalizedStatus,
                StrUtil.isBlank(keyword) ? null : keyword.trim());
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public List<EmployeeStructureNode> getOrganizationTree(String status, Long requesterId) {
        assertHrOrAdmin(requesterId);
        String normalizedStatus = normalizeStatus(status);
        List<Dept> departments = deptMapper.selectList(new LambdaQueryWrapper<Dept>()
                .orderByAsc(Dept::getDeptId));
        Map<Long, EmployeeStructureNode> departmentNodes = new LinkedHashMap<>();
        for (Dept department : departments) {
            EmployeeStructureNode node = new EmployeeStructureNode();
            node.setId("dept-" + department.getDeptId());
            node.setNodeType("DEPT");
            node.setDeptId(department.getDeptId());
            node.setName(department.getDeptName());
            departmentNodes.put(department.getDeptId(), node);
        }

        List<EmployeeStructureNode> roots = new ArrayList<>();
        for (Dept department : departments) {
            EmployeeStructureNode node = departmentNodes.get(department.getDeptId());
            EmployeeStructureNode parent = departmentNodes.get(department.getParentId());
            if (parent == null || department.getParentId() == null || department.getParentId() == 0) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }

        EmployeeStructureNode unassigned = null;
        for (Employee employee : employeeMapper.selectOrganizationEmployees(normalizedStatus)) {
            EmployeeStructureNode member = new EmployeeStructureNode();
            member.setId("employee-" + employee.getEmployeeId());
            member.setNodeType("EMPLOYEE");
            member.setEmployeeId(employee.getEmployeeId());
            member.setUserId(employee.getUserId());
            member.setDeptId(employee.getDeptId());
            member.setName(employee.getRealName());
            member.setEmployeeNo(employee.getEmployeeNo());
            member.setPositionName(employee.getPositionName());

            EmployeeStructureNode department = departmentNodes.get(employee.getDeptId());
            if (department == null) {
                if (unassigned == null) {
                    unassigned = new EmployeeStructureNode();
                    unassigned.setId("dept-unassigned");
                    unassigned.setNodeType("DEPT");
                    unassigned.setName("未分配部门");
                }
                unassigned.getChildren().add(member);
            } else {
                department.getChildren().add(member);
            }
        }
        if (unassigned != null) roots.add(unassigned);

        countMembers(roots);
        return roots;
    }

    /**
     * 自底向上汇总每个部门的直属人数与含子部门的总人数，前端只做渲染。
     */
    private void countMembers(List<EmployeeStructureNode> nodes) {
        for (EmployeeStructureNode node : nodes) {
            countMembers(node.getChildren());
            if ("EMPLOYEE".equals(node.getNodeType())) {
                continue;
            }
            int direct = 0;
            int total = 0;
            for (EmployeeStructureNode child : node.getChildren()) {
                if ("EMPLOYEE".equals(child.getNodeType())) {
                    direct++;
                    total++;
                } else {
                    total += child.getEmployeeCount() == null ? 0 : child.getEmployeeCount();
                }
            }
            node.setDirectEmployeeCount(direct);
            node.setEmployeeCount(total);
        }
    }

    @Override
    public EmployeeOverview getOverview(Long requesterId) {
        assertHrOrAdmin(requesterId);
        return employeeMapper.selectOverview();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int importEmployees(MultipartFile file, Long submitterId) {
        assertHrDirector(submitterId);
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择员工信息 Excel 文件");
        }
        String fileName = Optional.ofNullable(file.getOriginalFilename()).orElse("").toLowerCase(Locale.ROOT);
        if (!fileName.endsWith(".xlsx") && !fileName.endsWith(".xls")) {
            throw new BusinessException("仅支持 .xlsx 或 .xls 格式");
        }

        Map<String, Dept> departments = deptMapper.selectList(null).stream()
                .collect(Collectors.toMap(d -> d.getDeptName().trim(), Function.identity(), (a, b) -> a));
        Map<String, Position> positions = positionMapper.selectList(null).stream()
                .collect(Collectors.toMap(p -> positionKey(p.getDeptId(), p.getName()), Function.identity(), (a, b) -> a));

        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getNumberOfSheets() == 0 ? null : workbook.getSheetAt(0);
            if (sheet == null || sheet.getPhysicalNumberOfRows() < 2) {
                throw new BusinessException("Excel 中没有可导入的员工数据");
            }
            DataFormatter formatter = new DataFormatter();
            Map<String, Integer> columns = readHeaders(sheet.getRow(sheet.getFirstRowNum()), formatter);
            requireHeaders(columns);

            int imported = 0;
            Set<String> numbersInFile = new HashSet<>();
            Set<String> usernamesInFile = new HashSet<>();
            for (int rowIndex = sheet.getFirstRowNum() + 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
                Row row = sheet.getRow(rowIndex);
                if (row == null || isEmptyRow(row, formatter)) continue;
                int displayRow = rowIndex + 1;
                String employeeNo = value(row, columns, "工号", formatter);
                String username = optionalValue(row, columns, "用户名", formatter);
                String realName = value(row, columns, "姓名", formatter);
                String deptName = value(row, columns, "部门", formatter);
                String positionName = value(row, columns, "职位", formatter);
                String mobile = value(row, columns, "手机号", formatter);
                String companyEmail = value(row, columns, "公司邮箱", formatter);
                String personalMail = optionalValue(row, columns, "个人邮箱", formatter);
                String gender = value(row, columns, "性别", formatter);
                LocalDate birthDate = readDate(row, columns, "出生日期", formatter, displayRow);
                String homeAddress = value(row, columns, "家庭住址", formatter);
                String idCard = value(row, columns, "身份证号", formatter);
                String employmentType = normalizeEmploymentType(optionalValue(row, columns, "用工类型", formatter));
                LocalDate employmentEnd = readOptionalDate(row, columns, "合同到期时间", formatter, displayRow);
                validateRow(displayRow, employeeNo, realName, gender, deptName, positionName, mobile, companyEmail,
                        homeAddress, idCard);
                if ("INTERN".equals(employmentType) && employmentEnd == null) {
                    throw new BusinessException("第 " + displayRow + " 行实习生必须填写合同到期时间");
                }

                if (!numbersInFile.add(employeeNo) || employeeMapper.selectByEmployeeNo(employeeNo) != null) {
                    throw new BusinessException("第 " + displayRow + " 行工号 " + employeeNo + " 已存在");
                }
                // 用户名列选填；填了就必须全局唯一，不能与员工档案或登录账号重名
                if (username != null) {
                    username = username.trim();
                    if (username.length() > 50) {
                        throw new BusinessException("第 " + displayRow + " 行用户名过长");
                    }
                    if (!usernamesInFile.add(username.toLowerCase(Locale.ROOT))) {
                        throw new BusinessException("第 " + displayRow + " 行用户名 " + username + " 在文件中重复");
                    }
                    if (employeeMapper.selectByUsername(username) != null) {
                        throw new BusinessException("第 " + displayRow + " 行用户名 " + username + " 已存在于员工档案");
                    }
                    if (userMapper.selectByUserName(username) != null) {
                        throw new BusinessException("第 " + displayRow + " 行用户名 " + username + " 已被登录账号占用");
                    }
                }
                Dept dept = departments.get(deptName);
                if (dept == null) throw new BusinessException("第 " + displayRow + " 行部门不存在: " + deptName);
                Position position = positions.get(positionKey(dept.getDeptId(), positionName));
                if (position == null) {
                    throw new BusinessException("第 " + displayRow + " 行职位不属于所填部门: " + positionName);
                }

                Employee employee = new Employee();
                employee.setEmployeeNo(employeeNo);
                employee.setUsername(username);
                employee.setRealName(realName);
                employee.setGender(normalizeGender(gender));
                employee.setBirthDate(birthDate);
                employee.setMobile(mobile);
                employee.setCompanyEmail(companyEmail);
                employee.setPersonalMail(personalMail);
                employee.setHomeAddress(homeAddress);
                employee.setIdCard(idCard);
                employee.setSource("HR_IMPORT");
                employee.setDeptId(dept.getDeptId());
                employee.setPositionId(position.getPositionId());
                employee.setHireDate(readDate(row, columns, "入职日期", formatter, displayRow));
                employee.setEmploymentType(employmentType);
                employee.setEmploymentStatus("PRE_ENTRY");
                // 兼容账号注册时的生效日期字段，业务上的员工入职日期统一来自 hire_date。
                employee.setEmploymentStart(employee.getHireDate());
                employee.setEmploymentEnd(employmentEnd);
                employee.setStatus(PENDING);
                employee.setSubmittedBy(submitterId);
                employee.setSubmitTime(LocalDateTime.now());
                employeeMapper.insert(employee);
                imported++;
            }
            if (imported == 0) throw new BusinessException("Excel 中没有可导入的员工数据");
            return imported;
        } catch (BusinessException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BusinessException("Excel 读取失败: " + e.getMessage());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean review(Long employeeId, boolean approved, String remark, Long reviewerId) {
        assertAdmin(reviewerId);
        Employee employee = employeeMapper.selectById(employeeId);
        if (employee == null) throw new BusinessException("员工信息不存在");
        if (!PENDING.equals(employee.getStatus())) throw new BusinessException("该员工信息已经审核");
        if (!approved && StrUtil.isBlank(remark)) throw new BusinessException("驳回时请填写审核意见");

        Employee update = new Employee();
        update.setEmployeeId(employeeId);
        update.setStatus(approved ? "APPROVED" : "REJECTED");
        update.setEmploymentStatus(approved ? "ACTIVE" : "PRE_ENTRY");
        update.setReviewedBy(reviewerId);
        update.setReviewTime(LocalDateTime.now());
        update.setReviewRemark(StrUtil.isBlank(remark) ? null : remark.trim());
        return employeeMapper.updateById(update) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean withdraw(Long employeeId, Long requesterId) {
        assertHrDirector(requesterId);
        Employee employee = employeeMapper.selectById(employeeId);
        if (employee == null) throw new BusinessException("员工信息不存在");
        if (!PENDING.equals(employee.getStatus())) throw new BusinessException("仅待审核的员工信息可以撤销");
        if (!requesterId.equals(employee.getSubmittedBy())) {
            throw new BusinessException("只能撤销本人上传的员工信息");
        }
        return employeeMapper.deleteById(employeeId) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteEmployee(Long employeeId, Long requesterId) {
        permissionGuard.require(requesterId, "system:employee:delete");
        Employee employee = employeeMapper.selectById(employeeId);
        if (employee == null) throw new BusinessException("员工信息不存在");
        // 判定要落到 aoa_user 上，不能只看 username 字段非空：
        // 账号早就被删了、档案里还留着用户名的情况很常见，
        // 按老写法这种档案永远删不掉，删除按钮就成了一颗点不动的死按钮。
        boolean hasLinkedAccount =
                (StrUtil.isNotBlank(employee.getUsername())
                        && userMapper.selectByUserName(employee.getUsername()) != null)
                || (StrUtil.isNotBlank(employee.getEmployeeNo())
                        && userMapper.selectByEmployeeNo(employee.getEmployeeNo()) != null);
        if (hasLinkedAccount) {
            String account = StrUtil.blankToDefault(employee.getUsername(), employee.getEmployeeNo());
            throw new BusinessException("该员工已关联登录账号「" + account
                    + "」，请先在「用户管理」里停用或删除该账号，再删除员工档案");
        }
        return employeeMapper.deleteById(employeeId) > 0;
    }

    @Override
    public Workbook createTemplate() {
        Workbook workbook = new XSSFWorkbook();
        Sheet sheet = workbook.createSheet("员工信息");
        String[] headers = {"工号", "用户名", "姓名", "性别", "出生日期", "手机号", "公司邮箱", "个人邮箱", "家庭住址", "身份证号", "部门", "职位", "入职日期", "用工类型", "合同到期时间"};
        String[] example = {"E10001", "zhangsan", "张三", "男", "1998-05-20", "13800138000", "zhangsan@company.com", "", "上海市浦东新区示例路1号", "310101199805200011", "研发部", "研发工程师", "2026-09-09", "实习生", "2027-01-31"};
        Row header = sheet.createRow(0);
        Row data = sheet.createRow(1);
        CellStyle headerStyle = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        headerStyle.setFont(font);
        headerStyle.setFillForegroundColor(IndexedColors.LIGHT_CORNFLOWER_BLUE.getIndex());
        headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        for (int i = 0; i < headers.length; i++) {
            Cell cell = header.createCell(i);
            cell.setCellValue(headers[i]);
            cell.setCellStyle(headerStyle);
            data.createCell(i).setCellValue(example[i]);
            sheet.setColumnWidth(i, i == 5 ? 28 * 256 : 16 * 256);
        }
        sheet.createFreezePane(0, 1);
        return workbook;
    }

    private Map<String, Integer> readHeaders(Row row, DataFormatter formatter) {
        if (row == null) throw new BusinessException("Excel 第一行必须是表头");
        Map<String, Integer> result = new HashMap<>();
        for (Cell cell : row) {
            String header = formatter.formatCellValue(cell).trim();
            if ("员工工号".equals(header)) header = "工号";
            if ("员工姓名".equals(header)) header = "姓名";
            // 兼容旧模板中的“邮箱”列，统一映射为公司邮箱
            if ("邮箱".equals(header)) header = "公司邮箱";
            result.put(header, cell.getColumnIndex());
        }
        return result;
    }

    private void requireHeaders(Map<String, Integer> columns) {
        for (String header : List.of("工号", "姓名", "性别", "出生日期", "手机号", "公司邮箱", "家庭住址",
                "身份证号", "部门", "职位", "入职日期", "合同到期时间")) {
            if (!columns.containsKey(header)) throw new BusinessException("Excel 缺少必填列: " + header);
        }
    }

    private void validateRow(int row, String no, String name, String gender, String dept, String position,
                             String mobile, String companyEmail, String homeAddress, String idCard) {
        if (!no.matches("^[A-Za-z0-9_\\-]{2,30}$")) throw new BusinessException("第 " + row + " 行工号格式不正确");
        if (StrUtil.isBlank(name) || name.length() > 50) throw new BusinessException("第 " + row + " 行姓名不能为空");
        if (!Set.of("男", "女", "MALE", "FEMALE", "1", "0").contains(gender.toUpperCase(Locale.ROOT))) {
            throw new BusinessException("第 " + row + " 行性别必须填写男或女");
        }
        if (StrUtil.isBlank(dept) || StrUtil.isBlank(position)) throw new BusinessException("第 " + row + " 行部门和职位不能为空");
        if (!mobile.matches("^1[3-9]\\d{9}$")) throw new BusinessException("第 " + row + " 行手机号格式不正确");
        if (!companyEmail.matches("^[A-Za-z0-9+._%\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")) {
            throw new BusinessException("第 " + row + " 行公司邮箱格式不正确");
        }
        if (StrUtil.isBlank(homeAddress) || homeAddress.length() > 255) throw new BusinessException("第 " + row + " 行家庭住址不能为空");
        if (!idCard.matches("^(\\d{15}|\\d{17}[0-9Xx])$")) throw new BusinessException("第 " + row + " 行身份证号格式不正确");
    }

    private String normalizeGender(String value) {
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "男", "MALE", "1" -> "男";
            case "女", "FEMALE", "0" -> "女";
            default -> value;
        };
    }

    private LocalDate readDate(Row row, Map<String, Integer> columns, String header,
                               DataFormatter formatter, int displayRow) {
        Cell cell = row.getCell(columns.get(header));
        if (cell != null && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate();
        }
        String raw = cell == null ? "" : formatter.formatCellValue(cell).trim();
        for (DateTimeFormatter pattern : List.of(DateTimeFormatter.ISO_LOCAL_DATE,
                DateTimeFormatter.ofPattern("yyyy/M/d"), DateTimeFormatter.ofPattern("yyyy.M.d"))) {
            try { return LocalDate.parse(raw, pattern); } catch (DateTimeParseException ignored) { }
        }
        throw new BusinessException("第 " + displayRow + " 行" + header + "格式应为 yyyy-MM-dd");
    }

    private LocalDate readOptionalDate(Row row, Map<String, Integer> columns, String header,
                                       DataFormatter formatter, int displayRow) {
        Integer column = columns.get(header);
        if (column == null) return null;
        Cell cell = row.getCell(column);
        if (cell == null || StrUtil.isBlank(formatter.formatCellValue(cell))) return null;
        if (DateUtil.isCellDateFormatted(cell)) return cell.getLocalDateTimeCellValue().toLocalDate();
        String raw = formatter.formatCellValue(cell).trim();
        for (DateTimeFormatter pattern : List.of(DateTimeFormatter.ISO_LOCAL_DATE,
                DateTimeFormatter.ofPattern("yyyy/M/d"), DateTimeFormatter.ofPattern("yyyy.M.d"))) {
            try { return LocalDate.parse(raw, pattern); } catch (DateTimeParseException ignored) { }
        }
        throw new BusinessException("第 " + displayRow + " 行" + header + "格式应为 yyyy-MM-dd");
    }

    private String normalizeEmploymentType(String value) {
        if (StrUtil.isBlank(value)) return "REGULAR";
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "实习生", "INTERN" -> "INTERN";
            case "试用期", "PROBATION" -> "PROBATION";
            case "正式员工", "正式", "REGULAR" -> "REGULAR";
            case "外包", "外包人员", "OUTSOURCED" -> "OUTSOURCED";
            default -> throw new BusinessException("不支持的用工类型: " + value);
        };
    }

    private String value(Row row, Map<String, Integer> columns, String header, DataFormatter formatter) {
        String result = optionalValue(row, columns, header, formatter);
        return result == null ? "" : result;
    }

    private String optionalValue(Row row, Map<String, Integer> columns, String header, DataFormatter formatter) {
        Integer index = columns.get(header);
        if (index == null) return null;
        Cell cell = row.getCell(index);
        String result = cell == null ? "" : formatter.formatCellValue(cell).trim();
        return StrUtil.isBlank(result) ? null : result;
    }

    private boolean isEmptyRow(Row row, DataFormatter formatter) {
        for (Cell cell : row) if (StrUtil.isNotBlank(formatter.formatCellValue(cell))) return false;
        return true;
    }

    private String positionKey(Long deptId, String name) {
        return deptId + "::" + (name == null ? "" : name.trim());
    }

    private void assertHrOrAdmin(Long userId) {
        permissionGuard.require(userId, "system:employee:read");
    }

    private String normalizeStatus(String status) {
        String normalizedStatus = StrUtil.isBlank(status) ? null : status.trim().toUpperCase(Locale.ROOT);
        if (normalizedStatus != null && !Set.of(PENDING, "APPROVED", "REJECTED").contains(normalizedStatus)) {
            throw new BusinessException("员工信息状态无效");
        }
        return normalizedStatus;
    }

    private void assertHrDirector(Long userId) {
        permissionGuard.require(userId, "system:employee:import");
    }

    private void assertAdmin(Long userId) {
        permissionGuard.require(userId, "system:employee:review");
    }
}
