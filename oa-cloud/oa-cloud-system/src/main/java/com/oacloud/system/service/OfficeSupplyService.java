package com.oacloud.system.service;

import com.oacloud.common.result.PageResult;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

public interface OfficeSupplyService {
    List<Map<String, Object>> categories(Long requesterId);
    PageResult<Map<String, Object>> page(long current, long size, Long categoryId, String name,
                                         String code, String managementType, Long requesterId);
    Map<String, Object> create(Map<String, Object> payload, Long requesterId);
    Map<String, Object> update(Long id, Map<String, Object> payload, Long requesterId);
    void delete(Long id, Long requesterId);
    void batchDelete(List<Long> ids, Long requesterId);
    void stockIn(Long id, int quantity, String remark, Long requesterId);
    int importFile(MultipartFile file, Long requesterId);
    byte[] export(Long categoryId, String name, String code, String managementType, Long requesterId);
}
