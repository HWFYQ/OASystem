package com.oacloud.address.controller;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.oacloud.address.entity.Company;
import com.oacloud.address.entity.Contact;
import com.oacloud.address.mapper.CompanyMapper;
import com.oacloud.address.mapper.ContactMapper;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 通讯录公司 Controller
 * 外部合作公司（软件开发公司、贸易公司等）的维护；联系人通过 company_id 关联公司
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "通讯录公司", description = "公司列表、新增、修改、删除（删除时联系人自动解除关联）")
// @RestController：返回 JSON；@RequestMapping：路径前缀 /api/company
@RestController
@RequestMapping("/api/company")
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class CompanyController {

    /** 公司表 Mapper（直接操作 Mapper，无独立 Service 层） */
    private final CompanyMapper companyMapper;

    /** 联系人表 Mapper：用于统计联系人数与解除关联 */
    private final ContactMapper contactMapper;

    @Operation(summary = "公司列表（keyword 模糊匹配公司名/类型，附带每家公司联系人数）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) String keyword) {
        LambdaQueryWrapper<Company> qw = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            qw.and(w -> w.like(Company::getCompanyName, keyword)
                    .or().like(Company::getIndustry, keyword));
        }
        qw.orderByAsc(Company::getCompanyName);
        List<Company> companies = companyMapper.selectList(qw);
        // 统计每家公司的联系人数量（前端左栏分组展示用）
        List<Map<String, Object>> rows = companies.stream().map(c -> {
            Map<String, Object> m = new HashMap<>();
            m.put("companyId", c.getCompanyId());
            m.put("companyName", c.getCompanyName());
            m.put("industry", c.getIndustry());
            m.put("address", c.getAddress());
            m.put("remark", c.getRemark());
            m.put("createTime", c.getCreateTime());
            Long cnt = contactMapper.selectCount(
                    new LambdaQueryWrapper<Contact>().eq(Contact::getCompanyId, c.getCompanyId()));
            m.put("contactCount", cnt == null ? 0 : cnt);
            return m;
        }).toList();
        return R.ok(rows);
    }

    @Operation(summary = "新增公司")
    @PostMapping
    public R<Long> add(@RequestBody Company company) {
        if (!StringUtils.hasText(company.getCompanyName())) {
            return R.fail("公司名称不能为空");
        }
        // 重名直接返回已有公司（前端「输入新公司自动建档」场景幂等）
        Company exist = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getCompanyName, company.getCompanyName().trim()));
        if (exist != null) return R.ok(exist.getCompanyId());
        company.setCompanyName(company.getCompanyName().trim());
        if (company.getCreateTime() == null) company.setCreateTime(LocalDateTime.now());
        companyMapper.insert(company);
        return R.ok(company.getCompanyId());
    }

    @Operation(summary = "修改公司（名称/类型/地址/备注）")
    @PutMapping
    public R<Void> update(@RequestBody Company company) {
        if (company.getCompanyId() == null || !StringUtils.hasText(company.getCompanyName())) {
            return R.fail("参数不完整");
        }
        Company db = companyMapper.selectById(company.getCompanyId());
        if (db == null) return R.fail("公司不存在");
        String newName = company.getCompanyName().trim();
        // 改名需同步联系人上的 company 冗余字段
        if (!newName.equals(db.getCompanyName())) {
            Company dup = companyMapper.selectOne(
                    new LambdaQueryWrapper<Company>().eq(Company::getCompanyName, newName));
            if (dup != null) return R.fail("已存在同名公司");
            contactMapper.update(null, new UpdateWrapper<Contact>()
                    .eq("company_id", company.getCompanyId())
                    .set("company", newName));
        }
        db.setCompanyName(newName);
        db.setIndustry(company.getIndustry());
        db.setAddress(company.getAddress());
        db.setRemark(company.getRemark());
        return companyMapper.updateById(db) > 0 ? R.ok() : R.fail("修改失败");
    }

    @Operation(summary = "删除公司（联系人保留，自动解除关联）")
    @DeleteMapping("/{companyId}")
    public R<Void> delete(@PathVariable("companyId") Long companyId) {
        contactMapper.update(null, new UpdateWrapper<Contact>()
                .eq("company_id", companyId)
                .set("company_id", null));
        return companyMapper.deleteById(companyId) > 0 ? R.ok() : R.fail("删除失败");
    }
}
