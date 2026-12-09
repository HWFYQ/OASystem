package com.oacloud.address.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.address.entity.Address;
import com.oacloud.address.entity.Contact;
import com.oacloud.common.result.PageResult;

import java.util.List;
import java.util.Map;

/**
 * 通讯录业务接口
 *
 * <p>覆盖联系人 CRUD、通讯录分享（发起/接受/取消）与分享记录查询。</p>
 */
public interface AddressService {

    /** 分页查询通讯录（userId+keyword 过滤，展示字段后端组装） */
    PageResult<Map<String, Object>> getAddressPage(Page<Address> page, Long userId, String keyword);

    /** 某用户的通讯录列表（Feign 供其他微服务调用） */
    List<Map<String, Object>> getAddressList(Long userId);

    /** 通讯录详情 */
    Map<String, Object> getAddressDetail(Long directorId);

    /** 新增联系人 */
    boolean addAddress(Address address);

    /** 更新联系人 */
    boolean updateAddress(Address address);

    /** 删除联系人（同时删除分享记录） */
    boolean deleteAddress(Long directorId);

    /**
     * 分享通讯录给用户
     * @param directorId  联系人ID
     * @param userId      联系人创建者（校验用）
     * @param shareUserId 被分享用户ID
     * @param catelogName 分组名（可空）
     * @return 分享结果（失败返回 null）
     */
    Map<String, Object> shareAddress(Long directorId, Long userId, Long shareUserId, String catelogName);

    /** 分享给某用户的通讯录列表 */
    List<Map<String, Object>> getSharedToUser(Long shareUserId);

    /** 某联系人的分享记录 */
    List<Map<String, Object>> getShareRecords(Long directorId);

    /** 更新分享处理状态（接受/拒绝） */
    boolean updateShareHandle(Long directorUsersId, Integer isHandle);

    /** 取消分享（按关系记录ID） */
    boolean cancelShare(Long directorUsersId);

    /** 按通讯录ID + 被分享用户ID 取消分享（前端查询参数兼容） */
    boolean cancelShareByUser(Long directorId, Long shareUserId);

    /**
     * 全量通讯录分享记录（侧边栏"通讯录/分享记录"页面使用）
     * @param userId 可选：非空时仅返回 userId 作为联系人 owner 发起的分享
     * @return 所有分享记录，含联系人名称、分享人/被分享人名称和状态
     */
    List<Map<String, Object>> getAllShareRecords(Long userId);
}
