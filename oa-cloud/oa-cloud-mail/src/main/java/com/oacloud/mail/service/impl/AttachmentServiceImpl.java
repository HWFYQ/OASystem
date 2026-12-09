package com.oacloud.mail.service.impl;

import com.oacloud.mail.entity.FileList;
import com.oacloud.mail.mapper.FileListMapper;
import com.oacloud.mail.service.AttachmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 附件组装逻辑放在后端：前端只负责展示。
 */
@Service
@RequiredArgsConstructor
public class AttachmentServiceImpl implements AttachmentService {

    /** 文件表 Mapper（附件元信息查询） */
    private final FileListMapper fileListMapper;

    /** 图片后缀集合 */
    private static final Set<String> IMG_SUFFIX = Set.of(".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp");
    private static final Set<String> EXCEL_SUFFIX = Set.of(".xls", ".xlsx", ".csv");
    private static final Set<String> ZIP_SUFFIX = Set.of(".zip", ".rar", ".7z", ".tar", ".gz");
    private static final Set<String> WORD_SUFFIX = Set.of(".doc", ".docx");
    private static final Set<String> PPT_SUFFIX = Set.of(".ppt", ".pptx");
    private static final Set<String> TEXT_SUFFIX = Set.of(".txt", ".md", ".json", ".xml", ".log", ".ini", ".properties");
    private static final Set<String> OFFICE_SUFFIX = Set.of(".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx");
    private static final Set<String> PREVIEWABLE_SUFFIX = Set.of(
            ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp",
            ".pdf",
            ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
            ".txt", ".md", ".csv", ".json", ".xml", ".log", ".ini", ".properties"
    );

    @Override
    public List<Map<String, Object>> buildAttachments(List<?> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) return Collections.emptyList();

        // 1. 归一化 ID（JSON 反序列化后可能是 Integer/Long/String）
        List<Long> ids = new ArrayList<>();
        for (Object o : rawIds) {
            Long id = toLong(o);
            if (id != null) ids.add(id);
        }
        if (ids.isEmpty()) return Collections.emptyList();

        // 2. 批量查文件表
        Map<Long, FileList> fileMap = new HashMap<>();
        try {
            for (FileList f : fileListMapper.selectBatchIds(ids)) {
                if (f != null && f.getFileId() != null) fileMap.put(f.getFileId(), f);
            }
        } catch (Exception ignored) {
            // 文件表不可用时降级为占位附件，不影响邮件详情打开
        }

        // 3. 组装
        List<Map<String, Object>> attachments = new ArrayList<>();
        for (Long id : ids) {
            FileList f = fileMap.get(id);
            Map<String, Object> att = new HashMap<>();
            att.put("id", id);
            att.put("downloadUrl", "/api/file/download/" + id);
            att.put("previewUrl", "/api/file/preview/" + id);
            if (f == null) {
                att.put("name", "附件 " + id);
                att.put("size", "—");
                att.put("suffix", "");
                att.put("type", "doc");
                att.put("previewable", false);
            } else {
                String suffix = f.getFileShuffix() == null ? "" : f.getFileShuffix();
                att.put("name", buildName(f.getFileName(), suffix, id));
                att.put("size", formatSize(f.getFileSize()));
                att.put("sizeBytes", f.getFileSize());
                att.put("suffix", suffix);
                att.put("type", detectType(suffix));
                att.put("previewable", isPreviewable(suffix));
            }
            attachments.add(att);
        }
        return attachments;
    }

    private Long toLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        try {
            String s = String.valueOf(o).trim();
            return s.isEmpty() ? null : Long.valueOf(s);
        } catch (Exception e) {
            return null;
        }
    }

    private String buildName(String fileName, String suffix, Long id) {
        String name = (fileName == null || fileName.isBlank()) ? ("附件 " + id) : fileName.trim();
        if (!suffix.isBlank() && !name.toLowerCase(Locale.ROOT).endsWith(suffix.toLowerCase(Locale.ROOT))) {
            name = name + suffix;
        }
        return name;
    }

    /**
     * file_size 是 VARCHAR：新上传是字节数，旧数据可能是 "190 KB"，两种都兼容。
     */
    private String formatSize(String raw) {
        if (raw == null || raw.isBlank()) return "—";
        String text = raw.trim();
        long bytes;
        try {
            bytes = Long.parseLong(text);
        } catch (NumberFormatException e) {
            return text;
        }
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0);
    }

    private String detectType(String suffix) {
        String s = suffix == null ? "" : suffix.toLowerCase(Locale.ROOT);
        if (IMG_SUFFIX.contains(s)) return "img";
        if (".pdf".equals(s)) return "pdf";
        if (WORD_SUFFIX.contains(s)) return "word";
        if (EXCEL_SUFFIX.contains(s)) return "excel";
        if (PPT_SUFFIX.contains(s)) return "ppt";
        if (ZIP_SUFFIX.contains(s)) return "zip";
        if (TEXT_SUFFIX.contains(s)) return "text";
        return "doc";
    }

    private boolean isPreviewable(String suffix) {
        String s = suffix == null ? "" : suffix.toLowerCase(Locale.ROOT);
        return PREVIEWABLE_SUFFIX.contains(s);
    }
}
