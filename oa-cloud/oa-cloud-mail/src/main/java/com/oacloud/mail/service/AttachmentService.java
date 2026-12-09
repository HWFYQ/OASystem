package com.oacloud.mail.service;

import java.util.List;
import java.util.Map;

/**
 * 附件业务逻辑：把 content.attach_ids 里存的纯 ID 组装成前端可直接展示的附件对象。
 */
public interface AttachmentService {

    /**
     * @param rawIds content.attach_ids（可能是 Integer/Long/String 混合）
     * @return 附件列表：id/name/size/suffix/type/previewable/downloadUrl/previewUrl
     */
    List<Map<String, Object>> buildAttachments(List<?> rawIds);
}
