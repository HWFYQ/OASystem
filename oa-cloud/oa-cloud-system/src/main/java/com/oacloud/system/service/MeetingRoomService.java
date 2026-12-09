package com.oacloud.system.service;

import com.oacloud.common.result.PageResult;

import java.util.List;
import java.util.Map;

public interface MeetingRoomService {
    List<Map<String, Object>> list(Long requesterId);

    PageResult<Map<String, Object>> page(long current, long size, String roomName, String roomType,
                                          String availableStatus, Long requesterId);

    Map<String, Object> create(Map<String, Object> payload, Long requesterId);

    Map<String, Object> update(Long id, Map<String, Object> payload, Long requesterId);

    void delete(Long id, Long requesterId);

    void batchDelete(List<Long> ids, Long requesterId);

    byte[] export(String roomName, String roomType, String availableStatus, Long requesterId);

    /**
     * 会议室的设备台账。
     */
    List<Map<String, Object>> listDevices(Long roomId, Long requesterId);

    /**
     * 整份覆盖保存某会议室的设备台账。
     */
    List<Map<String, Object>> saveDevices(Long roomId, List<Map<String, Object>> devices, Long requesterId);

    /**
     * 按设备类型汇总「配备 / 正常 / 异常」，供会议管理总览的就绪状态看板。
     */
    List<Map<String, Object>> deviceSummary(Long requesterId);
}
