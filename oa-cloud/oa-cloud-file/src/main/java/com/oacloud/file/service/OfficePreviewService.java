package com.oacloud.file.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Office / 文本 / 通用文档在线预览服务。
 * Office 文档通过调用 LibreOffice / OpenOffice 转换为 PDF 后返回。
 */
@Service
public class OfficePreviewService {

    /** Office 文档后缀集合（这些类型转 PDF 预览） */
    private static final Set<String> OFFICE_SUFFIX = Set.of(
            ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".odt", ".ods", ".odp"
    );

    /** 纯文本后缀集合（直接内联返回） */
    private static final Set<String> TEXT_SUFFIX = Set.of(
            ".txt", ".md", ".csv", ".json", ".xml", ".log", ".ini", ".properties", ".yml", ".yaml"
    );

    /** LibreOffice 可执行文件路径；留空默认使用 soffice/soffice.exe，需系统 PATH 可访问。 */
    // @Value：从配置文件注入（缺省空串）
    @Value("${libreoffice.path:}")
    private String libreOfficePath;

    /** 转换超时秒数（防止 LibreOffice 卡死拖垮请求线程） */
    @Value("${libreoffice.timeout:60}")
    private long timeoutSeconds;

    /** 判断后缀是否为 Office 文档（大小写不敏感） */
    public boolean isOffice(String suffix) {
        String s = (suffix == null ? "" : suffix).toLowerCase(Locale.ROOT);
        return OFFICE_SUFFIX.contains(s);
    }

    /** 判断后缀是否为纯文本 */
    public boolean isText(String suffix) {
        String s = (suffix == null ? "" : suffix).toLowerCase(Locale.ROOT);
        return TEXT_SUFFIX.contains(s);
    }

    /**
     * 将 Office 文档转换为 PDF 并返回响应。
     * 若转换失败，返回一个提示 HTML，前端可正常展示“请下载查看”。
     */
    public ResponseEntity<Resource> previewAsPdf(File sourceFile, String fileName) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("oa-preview-");
            String command = resolveCommand();
            ProcessBuilder pb = new ProcessBuilder(
                    command,
                    "--headless",
                    "--convert-to", "pdf",
                    "--outdir", tempDir.toString(),
                    sourceFile.getAbsolutePath()
            );
            pb.redirectErrorStream(true);
            Process process = pb.start();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return fallbackHtml("文档转换超时，请下载后查看", tempDir);
            }
            if (process.exitValue() != 0) {
                return fallbackHtml("文档预览转换失败，请下载后查看", tempDir);
            }
            Path pdf = findPdf(tempDir);
            if (pdf == null) {
                return fallbackHtml("文档预览生成失败，请下载后查看", tempDir);
            }
            // 先把 PDF 读入内存再清理临时目录，避免响应时文件已被删除。
            byte[] bytes = Files.readAllBytes(pdf);
            cleanup(tempDir);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                    .body(new ByteArrayResource(bytes));
        } catch (Exception e) {
            return fallbackHtml("文档预览失败，请下载后查看：" + e.getMessage(), tempDir);
        } finally {
            cleanup(tempDir);
        }
    }

    /**
     * 将文本文件以 text/plain 内联返回，浏览器可直接预览。
     */
    public ResponseEntity<Resource> previewText(File file, String fileName) {
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_PLAIN)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(new FileSystemResource(file));
    }

    private String resolveCommand() {
        if (libreOfficePath != null && !libreOfficePath.isBlank()) {
            return libreOfficePath;
        }
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        return os.contains("win") ? "soffice.exe" : "soffice";
    }

    private Path findPdf(Path dir) throws IOException {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(p -> p.toString().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                    .findFirst()
                    .orElse(null);
        }
    }

    private ResponseEntity<Resource> fallbackHtml(String message, Path tempDir) {
        String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head>" +
                "<body style=\"font-family:sans-serif;padding:40px;color:#606266\">" +
                "<h3>文档暂无法在线预览</h3><p>" + escapeHtml(message) + "</p>" +
                "</body></html>";
        try {
            Path dir = tempDir != null ? tempDir : Files.createTempDirectory("oa-preview-fallback-");
            Path htmlFile = dir.resolve("fallback.html");
            Files.write(htmlFile, html.getBytes(StandardCharsets.UTF_8));
            return ResponseEntity.ok()
                    .contentType(MediaType.TEXT_HTML)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                    .body(new FileSystemResource(htmlFile.toFile()));
        } catch (IOException e) {
            return ResponseEntity.status(500).build();
        }
    }

    private String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private void cleanup(Path tempDir) {
        if (tempDir == null) return;
        try (Stream<Path> stream = Files.list(tempDir)) {
            stream.forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
            Files.deleteIfExists(tempDir);
        } catch (IOException ignored) {
        }
    }
}
