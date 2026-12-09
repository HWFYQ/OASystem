package com.oacloud.im.controller;

import com.oacloud.common.result.R;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * IM 聊天文件上传 Controller
 *
 * <p>聊天图片/文件先传到这里拿 URL，再把 URL 作为消息内容发送。
 * 磁盘按「天分目录 + UUID 随机名」存储，避免重名与单目录过大；回显走 WebMvcConfig 的静态资源映射。</p>
 */
// @RestController：返回 JSON；@RequestMapping：统一路径前缀
@RestController
@RequestMapping("/api/im")
public class ImFileController {

    /**
     * 上传聊天文件
     *
     * @param file 表单文件（@RequestParam 绑定 multipart 中的 file 字段）
     * @return url（消息可直接引用）、原始文件名、大小、推断的消息类型（2 图片 / 3 文件）
     */
    // @PostMapping：映射 HTTP POST 请求（multipart/form-data）
    @PostMapping("/file/upload")
    public R<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) throws IOException {
        // 空文件直接拒绝
        if (file.isEmpty()) {
            return R.fail("文件为空");
        }
        String original = file.getOriginalFilename();
        // 保留原始扩展名，用于类型判断与浏览器识别
        String ext = "";
        if (original != null && original.contains(".")) {
            ext = original.substring(original.lastIndexOf('.'));
        }
        // 存储名：日期分目录 + UUID 随机文件名（防重名、防路径穿越）
        String day = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String fileName = UUID.randomUUID().toString().replace("-", "") + ext;
        // 必须用绝对路径：相对路径会被 transferTo 解析到 Tomcat 工作目录，与 mkdirs() 创建的位置不一致
        File dir = new File(new File("upload/im").getAbsolutePath(), day);
        if (!dir.exists()) dir.mkdirs();
        File dest = new File(dir, fileName);
        file.transferTo(dest);

        Map<String, Object> map = new HashMap<>();
        map.put("url", "/im/upload/im/" + day + "/" + fileName);
        map.put("fileName", original);
        map.put("fileSize", file.getSize());
        // 按扩展名推断消息类型：图片消息(2) / 文件消息(3)
        map.put("messageType", isImage(ext) ? 2 : 3);
        return R.ok(map);
    }

    /** 按扩展名判断是否图片 */
    private boolean isImage(String ext) {
        if (ext == null) return false;
        String e = ext.toLowerCase();
        return e.endsWith(".jpg") || e.endsWith(".jpeg") || e.endsWith(".png") || e.endsWith(".gif") || e.endsWith(".webp") || e.endsWith(".bmp");
    }
}
