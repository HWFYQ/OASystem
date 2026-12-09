package com.oacloud.address.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.address.entity.Address;
import com.oacloud.address.entity.Contact;
import com.oacloud.address.entity.Rel;
import com.oacloud.address.mapper.ContactMapper;
import com.oacloud.address.mapper.RelMapper;
import com.oacloud.address.service.AddressService;
import com.oacloud.common.result.PageResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 通讯录业务实现：联系人 CRUD + 通讯录分享流程（发起 PENDING → 接受/拒绝 → 取消）。
 * 展示字段（A-Z 分组、手机号兼容字段）统一在后端组装。
 */
// @Service：注册为业务 Bean；@RequiredArgsConstructor：构造器注入 final 字段
@Service
@RequiredArgsConstructor
public class AddressServiceImpl implements AddressService {

    /** 联系人表 Mapper */
    private final ContactMapper contactMapper;

    /** 通用关系表 Mapper（分享关系存 aoa_rel） */
    private final RelMapper relMapper;

    /** 分享关系类型常量（rel_type 字段值） */
    private static final String CONTACT_SHARE = "CONTACT_SHARE";

    /**
     * 分页查询通讯录：按创建人过滤，姓名/公司/手机/邮箱模糊搜索，按拼音排序。
     */
    @Override
    public PageResult<Map<String, Object>> getAddressPage(Page<Address> page, Long userId, String keyword) {
        QueryWrapper<Contact> qw = new QueryWrapper<>();
        // 只查当前用户自己创建的联系人
        if (userId != null) qw.eq("user_id", userId);
        // and(w -> ...)：括号包住多字段 OR 模糊搜索
        if (keyword != null && !keyword.isEmpty()) {
            qw.and(w -> w.like("name", keyword).or().like("company", keyword)
                    .or().like("mobile", keyword).or().like("email", keyword));
        }
        // 按拼音升序，前端 A-Z 分组直接可用
        qw.orderByAsc("pinyin");
        Page<Contact> p = new Page<>(page.getCurrent(), page.getSize());
        Page<Contact> resultPage = contactMapper.selectPage(p, qw);

        List<Map<String, Object>> records = new ArrayList<>();
        for (Contact c : resultPage.getRecords()) records.add(toMap(c));
        return PageResult.of(records, resultPage.getTotal(), resultPage.getCurrent(), resultPage.getSize());
    }

    /** 某用户的通讯录列表（按拼音排序，供 Feign 调用） */
    @Override
    public List<Map<String, Object>> getAddressList(Long userId) {
        QueryWrapper<Contact> qw = new QueryWrapper<>();
        qw.eq("user_id", userId).orderByAsc("pinyin");
        List<Contact> list = contactMapper.selectList(qw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Contact c : list) result.add(toMap(c));
        return result;
    }

    /** 通讯录详情（不存在返回空 Map） */
    @Override
    public Map<String, Object> getAddressDetail(Long directorId) {
        Contact c = contactMapper.selectById(directorId);
        if (c == null) return new HashMap<>();
        return toMap(c);
    }

    /**
     * 新增联系人：旧 DTO 字段（director*）转实体 Contact 后落库。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addAddress(Address address) {
        Contact c = new Contact();
        c.setName(address.getDirectorName());
        if (address.getDirectorPhone() != null) c.setMobile(String.valueOf(address.getDirectorPhone()));
        if (address.getDirectorNumber() != null) c.setTelephone(String.valueOf(address.getDirectorNumber()));
        c.setAddress(address.getDirectorAddress());
        c.setCompany(address.getDirectorCompany());
        c.setCompanyId(address.getDirectorCompanyId());
        c.setEmail(address.getDirectorEmail());
        c.setPosition(address.getPosition());
        c.setUserId(address.getDirectorUserId());
        c.setPinyin(address.getPinyin());
        c.setRemark(address.getRemark());
        c.setCreateTime(LocalDateTime.now());
        return contactMapper.insert(c) > 0;
    }

    /**
     * 更新联系人：按传入字段增量更新（null 不覆盖，companyId 允许传 null 解除关联）。
     */
    @Override
    public boolean updateAddress(Address address) {
        Contact c = contactMapper.selectById(address.getDirectorId());
        if (c == null) return false;
        if (address.getDirectorName() != null) c.setName(address.getDirectorName());
        if (address.getDirectorPhone() != null) c.setMobile(String.valueOf(address.getDirectorPhone()));
        if (address.getDirectorNumber() != null) c.setTelephone(String.valueOf(address.getDirectorNumber()));
        if (address.getDirectorAddress() != null) c.setAddress(address.getDirectorAddress());
        if (address.getDirectorCompany() != null) c.setCompany(address.getDirectorCompany());
        c.setCompanyId(address.getDirectorCompanyId());
        if (address.getDirectorEmail() != null) c.setEmail(address.getDirectorEmail());
        if (address.getPosition() != null) c.setPosition(address.getPosition());
        if (address.getDirectorUserId() != null) c.setUserId(address.getDirectorUserId());
        if (address.getPinyin() != null) c.setPinyin(address.getPinyin());
        if (address.getRemark() != null) c.setRemark(address.getRemark());
        return contactMapper.updateById(c) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteAddress(Long directorId) {
        // 同时删除分享记录
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.eq("rel_type", CONTACT_SHARE).eq("source_id", directorId);
        relMapper.delete(qw);
        return contactMapper.deleteById(directorId) > 0;
    }

    /**
     * 分享通讯录给用户：联系人不存在/分享给创建者本人时拒绝；
     * 已存在相同分享关系则幂等返回；否则插入 PENDING 状态的分享记录。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> shareAddress(Long directorId, Long userId, Long shareUserId, String catelogName) {
        Contact contact = contactMapper.selectById(directorId);
        // 校验：联系人存在、被分享人非空、且不是联系人创建者本人
        if (contact == null || shareUserId == null || Objects.equals(contact.getUserId(), shareUserId)) {
            return null;
        }

        // 幂等：同一联系人分享给同一用户只保留一条记录
        QueryWrapper<Rel> existingQuery = new QueryWrapper<>();
        existingQuery.eq("rel_type", CONTACT_SHARE).eq("source_id", directorId).eq("target_id", shareUserId);
        Rel existing = relMapper.selectOne(existingQuery);
        if (existing != null) {
            return toShareResult(existing);
        }

        Rel r = new Rel();
        r.setRelType(CONTACT_SHARE);
        r.setSourceId(directorId);
        r.setTargetId(shareUserId);
        r.setStatusKey("PENDING");
        Map<String, Object> extra = new HashMap<>();
        if (catelogName != null) extra.put("catelogName", catelogName);
        if (userId != null) extra.put("shareUserId", userId);
        r.setExtra(extra);
        r.setReadFlag(0);
        r.setStarFlag(0);
        r.setTrashFlag(0);
        r.setCreateTime(LocalDateTime.now());
        relMapper.insert(r);

        return toShareResult(r);
    }

    /** 分享关系 -> 结果 Map（directorUsersId 即关系记录ID） */
    private Map<String, Object> toShareResult(Rel relation) {
        Map<String, Object> res = new HashMap<>();
        res.put("directorUsersId", relation.getRelId());
        res.put("directorId", relation.getSourceId());
        res.put("shareUserId", relation.getTargetId());
        res.put("status", relation.getStatusKey());
        return res;
    }

    /** 获取分享给某用户的通讯录列表（含分组名与处理状态） */
    @Override
    public List<Map<String, Object>> getSharedToUser(Long shareUserId) {
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.eq("rel_type", CONTACT_SHARE).eq("target_id", shareUserId);
        List<Rel> rels = relMapper.selectList(qw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Rel r : rels) {
            Contact c = contactMapper.selectById(r.getSourceId());
            if (c == null) continue;
            Map<String, Object> m = toMap(c);
            m.put("directorUsersId", r.getRelId());
            m.put("shareUserId", r.getTargetId());
            m.put("status", r.getStatusKey());
            m.put("handleTime", r.getCreateTime());
            if (r.getExtra() != null) m.put("catelogName", r.getExtra().get("catelogName"));
            result.add(m);
        }
        return result;
    }

    /** 获取某联系人的分享记录（含分组名、发起人） */
    @Override
    public List<Map<String, Object>> getShareRecords(Long directorId) {
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.eq("rel_type", CONTACT_SHARE).eq("source_id", directorId);
        List<Rel> rels = relMapper.selectList(qw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Rel r : rels) {
            Map<String, Object> m = new HashMap<>();
            m.put("directorUsersId", r.getRelId());
            m.put("directorId", r.getSourceId());
            m.put("shareUserId", r.getTargetId());
            m.put("status", r.getStatusKey());
            m.put("shareTime", r.getCreateTime());
            if (r.getExtra() != null) {
                m.put("catelogName", r.getExtra().get("catelogName"));
                m.put("userId", r.getExtra().get("shareUserId"));
            }
            result.add(m);
        }
        return result;
    }

    /** 更新分享处理状态：isHandle=1 接受，否则拒绝 */
    @Override
    public boolean updateShareHandle(Long directorUsersId, Integer isHandle) {
        Rel r = relMapper.selectById(directorUsersId);
        if (r == null) return false;
        // isHandle == 1 -> ACCEPTED；否则 REJECTED
        r.setStatusKey((isHandle != null && isHandle == 1) ? "ACCEPTED" : "REJECTED");
        return relMapper.updateById(r) > 0;
    }

    /** 取消分享（按关系记录ID物理删除） */
    @Override
    public boolean cancelShare(Long directorUsersId) {
        return relMapper.deleteById(directorUsersId) > 0;
    }

    /** 取消分享（按联系人ID + 被分享用户ID 定位记录删除，查询参数兼容入口） */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancelShareByUser(Long directorId, Long shareUserId) {
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.eq("rel_type", CONTACT_SHARE).eq("source_id", directorId).eq("target_id", shareUserId);
        return relMapper.delete(qw) > 0;
    }

    /** 全量分享记录：SQL 联查 + 后端拼中文名标签（ownerLabel/targetLabel） */
    @Override
    public List<Map<String, Object>> getAllShareRecords(Long userId) {
        List<Map<String, Object>> rows = relMapper.listAllShareRecords(userId);
        if (rows == null || rows.isEmpty()) return new ArrayList<>();
        // 后端查询返回 relId/directorId/targetUserId 已是别名；
        // 前端展示需要 owner=分享人+target=被分享人 合并中文名显示（realName 优先，否则 userName）
        for (Map<String, Object> r : rows) {
            Object ownReal = r.get("ownerRealName");
            Object ownName = r.get("ownerUserName");
            Object tgtReal = r.get("targetRealName");
            Object tgtName = r.get("targetUserName");
            r.put("ownerLabel", ownReal != null && !String.valueOf(ownReal).isEmpty() ? ownReal : ownName);
            r.put("targetLabel", tgtReal != null && !String.valueOf(tgtReal).isEmpty() ? tgtReal : tgtName);
        }
        return rows;
    }

    // ===== helpers =====

    /**
     * 联系人实体 -> 前端兼容 Map：输出旧字段名（director*），补 A-Z 首字母分组 key。
     */
    private Map<String, Object> toMap(Contact c) {
        Map<String, Object> m = new HashMap<>();
        m.put("directorId", c.getContactId());
        m.put("directorName", c.getName());
        m.put("directorCompany", c.getCompany());
        m.put("companyId", c.getCompanyId());
        m.put("directorAddress", c.getAddress());
        m.put("directorEmail", c.getEmail());
        m.put("remark", c.getRemark());
        m.put("pinyin", c.getPinyin());
        m.put("directorUserId", c.getUserId());
        m.put("position", c.getPosition());
        // 兼容：directorPhone = mobile, directorNumber = telephone（Long 化）
        try {
            m.put("directorPhone", c.getMobile() != null ? Long.valueOf(c.getMobile().replaceAll("\\D", "")) : null);
        } catch (Exception e) { m.put("directorPhone", null); }
        try {
            m.put("directorNumber", c.getTelephone() != null ? Long.valueOf(c.getTelephone().replaceAll("\\D", "")) : null);
        } catch (Exception e) { m.put("directorNumber", null); }
        m.put("mobile", c.getMobile());
        m.put("telephone", c.getTelephone());
        m.put("qq", c.getQq());
        m.put("createTime", c.getCreateTime());
        // A-Z 首字母分组 key
        if (c.getPinyin() != null && !c.getPinyin().isEmpty()) {
            m.put("letter", String.valueOf(Character.toUpperCase(c.getPinyin().charAt(0))));
        } else {
            m.put("letter", "#");
        }
        return m;
    }
}
