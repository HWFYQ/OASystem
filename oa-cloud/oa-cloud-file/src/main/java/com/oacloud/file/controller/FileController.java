package com.oacloud.file.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.file.dto.FileShareRequest;
import com.oacloud.file.entity.FileList;
import com.oacloud.file.entity.FilePath;
import com.oacloud.file.entity.Rel;
import com.oacloud.file.mapper.RelMapper;
import com.oacloud.file.service.FileListService;
import com.oacloud.file.service.FilePathService;
import com.oacloud.file.service.OfficePreviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * 文件管理 Controller - 适配新精简表
 * 路径保持 /api/file 不变
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "文件管理", description = "文件CRUD、上传下载、回收站")
// @RestController：返回 JSON；@RequestMapping 支持两个前缀（兼容旧路径 /api/file/file）
@RestController
@RequestMapping({"/api/file", "/api/file/file"})
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
// @Validated：开启方法级参数校验
@Validated
public class FileController {

    /** 文件业务接口 */
    private final FileListService fileListService;
    /** 文件夹业务接口 */
    private final FilePathService filePathService;
    /** 通用关系表 Mapper（分享/收藏关系） */
    private final RelMapper relMapper;
    /** 权限守卫：分享前校验 file:share 权限 */
    private final PermissionGuard permissionGuard;
    /** Office 文档预览服务（转 PDF） */
    private final OfficePreviewService officePreviewService;

    /** 磁盘存储目录（相对路径，随服务工作目录解析） */
    private static final String UPLOAD_DIR = "./data/files";

    @Operation(summary = "分页查询文件列表")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") Long current,
                                                   @RequestParam(defaultValue = "10") Long size,
                                                   @RequestParam(required = false) Long userId,
                                                   @RequestParam(required = false) Long parentPathId,
                                                   @RequestParam(required = false) String fileName,
                                                   @RequestParam(required = false) Boolean trash) {
        IPage<Map<String, Object>> page = fileListService.getFilePage(current, size, userId, parentPathId, fileName, trash);
        return R.ok(PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize()));
    }

    @Operation(summary = "获取文件列表（按用户）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> getFileList(@RequestParam Long userId) {
        return R.ok(fileListService.getFilesByUser(userId));
    }

    @Operation(summary = "根据ID获取文件详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> getById(@PathVariable Long id) {
        FileList file = fileListService.getById(id);
        if (file == null) {
            return R.fail("文件不存在");
        }
        Map<String, Object> map = new HashMap<>();
        map.put("fileId", file.getFileId());
        map.put("fileName", file.getFileName());
        map.put("filePath", file.getFilePath());
        map.put("fileShuffix", file.getFileShuffix());
        map.put("fileSize", file.getFileSize());
        map.put("fileType", file.getFileType());
        map.put("fileUploadTime", file.getUploadTime());
        map.put("fileUser", file.getUserId());
        map.put("fileIsshare", 0L);
        map.put("fileIstrash", file.getIsDeleted() != null && file.getIsDeleted() == 1 ? 1L : 0L);
        map.put("fileParentPath", file.getPathId());
        map.put("content", null);
        map.put("model", file.getModel());
        map.put("modelId", file.getModelId());
        return R.ok(map);
    }

    @Operation(summary = "新增文件记录")
    @PostMapping
    public R<Void> add(@RequestBody FileList file) {
        if (file.getUploadTime() == null) file.setUploadTime(LocalDateTime.now());
        if (file.getIsDeleted() == null) file.setIsDeleted(0);
        return fileListService.save(file) ? R.ok() : R.fail("新增文件失败");
    }

    @Operation(summary = "更新文件")
    @PutMapping
    public R<Void> update(@RequestBody FileList file) {
        return fileListService.updateById(file) ? R.ok() : R.fail("更新文件失败");
    }

    @Operation(summary = "删除文件（永久删除）")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        return fileListService.removeById(id) ? R.ok() : R.fail("删除文件失败");
    }

    /**
     * 上传文件：磁盘 UUID 存储落盘 + 文件表记录落库（大小统一存字节数字符串）
     */
    @Operation(summary = "上传文件")
    @PostMapping("/upload")
    public R<Map<String, Object>> upload(@RequestParam("file") MultipartFile file,
                                         @RequestHeader("X-User-Id") Long requesterId,
                                         @RequestParam(required = false) Long parentPathId) {
        if (file.isEmpty()) {
            return R.fail("文件为空");
        }
        try {
            File dir = new File(UPLOAD_DIR);
            if (!dir.exists()) dir.mkdirs();

            String original = file.getOriginalFilename();
            String suffix = "";
            String name = original;
            if (original != null && original.contains(".")) {
                suffix = original.substring(original.lastIndexOf("."));
                name = original.substring(0, original.lastIndexOf("."));
            }
            // 磁盘存储名 = UUID + 原扩展名（防重名，防路径穿越）
            String stored = UUID.randomUUID() + suffix;
            Path target = Paths.get(UPLOAD_DIR, stored);
            // 复制输入流到目标路径（已存在则替换）
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);

            FileList fl = new FileList();
            fl.setFileName(name);
            fl.setFilePath(target.toAbsolutePath().toString());
            fl.setFileShuffix(suffix);
            // fileSize 字段改为 VARCHAR(兼容旧SQL格式化字符串如 "190 KB")：
            // 新上传统一存纯字节数的字符串，前端 formatSize 能双格式识别
            fl.setFileSize(String.valueOf(file.getSize()));
            fl.setFileType(file.getContentType());
            fl.setUploadTime(LocalDateTime.now());
            fl.setUserId(requesterId);
            fl.setPathId(parentPathId);
            fl.setIsDeleted(0);
            fileListService.save(fl);

            Map<String, Object> res = new HashMap<>();
            res.put("fileId", fl.getFileId());
            res.put("fileName", fl.getFileName());
            res.put("fileSize", fl.getFileSize());
            res.put("filePath", fl.getFilePath());
            return R.ok(res);
        } catch (IOException e) {
            return R.fail("上传失败: " + e.getMessage());
        }
    }

    @Operation(summary = "下载文件")
    @GetMapping("/download/{id}")
    public ResponseEntity<Resource> download(@PathVariable Long id) {
        FileList file = fileListService.getById(id);
        if (file == null || file.getFilePath() == null) {
            return ResponseEntity.notFound().build();
        }
        File f = new File(file.getFilePath());
        if (!f.exists()) {
            return ResponseEntity.notFound().build();
        }
        // 以文件系统资源包装磁盘文件返回
        Resource resource = new FileSystemResource(f);
        // 文件名按 RFC 5987 编码（支持中文文件名，浏览器按原文件名保存）
        String encodedName = URLEncoder.encode(file.getFileName() + (file.getFileShuffix() != null ? file.getFileShuffix() : ""), StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName)
                .body(resource);
    }

    @Operation(summary = "在线预览文件")
    @GetMapping("/preview/{id}")
    public ResponseEntity<Resource> preview(@PathVariable Long id) {
        FileList file = fileListService.getById(id);
        if (file == null || file.getFilePath() == null || !new File(file.getFilePath()).exists()) {
            return ResponseEntity.notFound().build();
        }
        String suffix = file.getFileShuffix() == null ? "" : file.getFileShuffix();
        File source = new File(file.getFilePath());

        // Office 文档统一转 PDF 预览
        if (officePreviewService.isOffice(suffix)) {
            return officePreviewService.previewAsPdf(source, file.getFileName());
        }

        // 文本类直接内联返回
        if (officePreviewService.isText(suffix)) {
            return officePreviewService.previewText(source, file.getFileName());
        }

        // 图片/PDF 等浏览器可直接渲染的类型按原文件返回（inline = 浏览器内联展示而非下载）

        // 图片/PDF 等浏览器可直接渲染的类型按原文件返回
        MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
        try {
            String detected = Files.probeContentType(Paths.get(file.getFilePath()));
            if (detected != null) mediaType = MediaType.parseMediaType(detected);
        } catch (IOException ignored) {
            // 无法识别时按二进制流返回。
        }
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(new FileSystemResource(file.getFilePath()));
    }

    @Operation(summary = "重命名文件")
    @PutMapping("/{id}/rename")
    public R<Void> rename(@PathVariable Long id, @RequestBody Map<String, String> payload) {
        String name = payload.get("name");
        if (name == null || name.trim().isEmpty()) return R.fail("文件名称不能为空");
        FileList file = fileListService.getById(id);
        if (file == null) return R.fail("文件不存在");
        file.setFileName(name.trim());
        return fileListService.updateById(file) ? R.ok() : R.fail("重命名失败");
    }

    @Operation(summary = "移入回收站")
    @PutMapping("/{id}/trash")
    public R<Void> moveToTrash(@PathVariable Long id) {
        return fileListService.moveToTrash(id) ? R.ok() : R.fail("移入回收站失败");
    }

    @Operation(summary = "从回收站恢复")
    @PutMapping("/{id}/restore")
    public R<Void> restore(@PathVariable Long id) {
        return fileListService.restoreFromTrash(id) ? R.ok() : R.fail("恢复失败");
    }

    @Operation(summary = "清空回收站")
    @DeleteMapping("/trash/clear")
    public R<Void> clearTrash(@RequestParam Long userId) {
        return fileListService.clearTrash(userId) ? R.ok() : R.fail("清空回收站失败");
    }

    /**
     * 分享文件或文件夹：校验权限与归属 → 组 rel_type（FILE/FOLDER_SHARE_USER/DEPT）→
     * 同目标先删旧分享再插新记录（保证分享权限以最新一次为准）。
     */
    @Operation(summary = "分享文件或文件夹")
    @PostMapping("/share")
    public R<Void> share(@RequestBody FileShareRequest request,
                         @RequestHeader("X-User-Id") Long requesterId) {
        // 分享属于敏感操作，必须有 file:share 权限（实习生身份会被 PermissionGuard 拒绝）
        permissionGuard.require(requesterId, "file:share");
        request.setOwnerId(requesterId);
        if (request.getResourceIds() == null || request.getResourceIds().isEmpty()
                || request.getTargetIds() == null || request.getTargetIds().isEmpty()) {
            return R.fail("请选择要分享的内容和接收对象");
        }
        String resourceType = "FOLDER".equalsIgnoreCase(request.getResourceType()) ? "FOLDER" : "FILE";
        String shareMode = "DEPT".equalsIgnoreCase(request.getShareMode()) ? "DEPT" : "USER";
        String relType = resourceType + "_SHARE_" + shareMode;
        String permission = normalizePermission(request.getPermission());

        for (Long resourceId : request.getResourceIds()) {
            if (!resourceExists(resourceType, resourceId, request.getOwnerId())) {
                return R.fail("分享内容不存在或无权操作");
            }
            for (Long targetId : request.getTargetIds()) {
                if (targetId == null) continue;
                relMapper.delete(new LambdaQueryWrapper<Rel>()
                        .eq(Rel::getRelType, relType)
                        .eq(Rel::getSourceId, resourceId)
                        .eq(Rel::getTargetId, targetId));
                Rel relation = new Rel();
                relation.setRelType(relType);
                relation.setSourceId(resourceId);
                relation.setTargetId(targetId);
                relation.setReadFlag(0);
                relation.setStarFlag(0);
                relation.setTrashFlag(0);
                relation.setStatusKey(permission);
                relation.setSortValue(0);
                Map<String, Object> extra = new HashMap<>();
                extra.put("inherit", Boolean.TRUE.equals(request.getInherit()));
                if (request.getRemark() != null && !request.getRemark().trim().isEmpty()) {
                    extra.put("remark", request.getRemark().trim());
                }
                relation.setExtra(extra);
                relation.setCreateTime(LocalDateTime.now());
                relMapper.insert(relation);
            }
        }
        return R.ok();
    }

    @Operation(summary = "收到的共享内容")
    @GetMapping("/shared")
    public R<List<Map<String, Object>>> shared(@RequestParam Long userId) {
        Map<String, Map<String, Object>> unique = new LinkedHashMap<>();
        for (Map<String, Object> row : relMapper.selectSharedResources(userId)) {
            String key = row.get("resourceType") + ":" + row.get("resourceId");
            unique.putIfAbsent(key, row);
        }
        return R.ok(new ArrayList<>(unique.values()));
    }

    @Operation(summary = "收藏文件")
    @PutMapping("/{id}/favorite")
    public R<Void> favorite(@PathVariable Long id, @RequestParam Long userId) {
        if (fileListService.getById(id) == null) return R.fail("文件不存在");
        Long count = relMapper.selectCount(new LambdaQueryWrapper<Rel>()
                .eq(Rel::getRelType, "FILE_FAVORITE").eq(Rel::getSourceId, id).eq(Rel::getTargetId, userId));
        if (count == 0) {
            Rel relation = new Rel();
            relation.setRelType("FILE_FAVORITE");
            relation.setSourceId(id);
            relation.setTargetId(userId);
            relation.setReadFlag(1);
            relation.setStarFlag(1);
            relation.setTrashFlag(0);
            relation.setSortValue(0);
            relation.setCreateTime(LocalDateTime.now());
            relMapper.insert(relation);
        }
        return R.ok();
    }

    @Operation(summary = "取消收藏文件")
    @DeleteMapping("/{id}/favorite")
    public R<Void> unfavorite(@PathVariable Long id, @RequestParam Long userId) {
        relMapper.delete(new LambdaQueryWrapper<Rel>()
                .eq(Rel::getRelType, "FILE_FAVORITE").eq(Rel::getSourceId, id).eq(Rel::getTargetId, userId));
        return R.ok();
    }

    @Operation(summary = "我的收藏文件ID")
    @GetMapping("/favorites")
    public R<List<Long>> favorites(@RequestParam Long userId) {
        List<Rel> relations = relMapper.selectList(new LambdaQueryWrapper<Rel>()
                .eq(Rel::getRelType, "FILE_FAVORITE").eq(Rel::getTargetId, userId));
        List<Long> ids = new ArrayList<>();
        for (Rel relation : relations) ids.add(relation.getSourceId());
        return R.ok(ids);
    }

    @Operation(summary = "获取用户文件夹路径")
    @GetMapping("/paths")
    public R<List<Map<String, Object>>> getPaths(@RequestParam(required = false) Long userId,
                                                 @RequestParam(required = false) Long parentId) {
        return R.ok(filePathService.getPathsByUser(userId, parentId));
    }

    @Operation(summary = "新增文件夹")
    @PostMapping("/path")
    public R<Void> addPath(@RequestBody FilePath path) {
        if (path.getPathName() == null || path.getPathName().trim().isEmpty()) return R.fail("文件夹名称不能为空");
        path.setPathName(path.getPathName().trim());
        if (path.getParentId() == null) path.setParentId(0L);
        if (path.getCreateTime() == null) path.setCreateTime(LocalDateTime.now());
        if (path.getIsDeleted() == null) path.setIsDeleted(0);
        if (path.getDepth() == null) path.setDepth(1);
        return filePathService.save(path) ? R.ok() : R.fail("新增文件夹失败");
    }

    @Operation(summary = "重命名文件夹")
    @PutMapping("/path/{id}/rename")
    public R<Void> renamePath(@PathVariable Long id, @RequestBody Map<String, String> payload) {
        String name = payload.get("name");
        if (name == null || name.trim().isEmpty()) return R.fail("文件夹名称不能为空");
        FilePath path = filePathService.getById(id);
        if (path == null) return R.fail("文件夹不存在");
        path.setPathName(name.trim());
        return filePathService.updateById(path) ? R.ok() : R.fail("重命名失败");
    }

    @Operation(summary = "删除文件夹")
    @DeleteMapping("/path/{id}")
    public R<Void> deletePath(@PathVariable Long id) {
        FilePath p = filePathService.getById(id);
        if (p == null) return R.fail("文件夹不存在");
        p.setIsDeleted(1);
        return filePathService.updateById(p) ? R.ok() : R.fail("删除文件夹失败");
    }

    /** 校验分享资源存在且属于分享发起人（文件夹/文件分别校验） */
    private boolean resourceExists(String resourceType, Long resourceId, Long ownerId) {
        if (resourceId == null) return false;
        if ("FOLDER".equals(resourceType)) {
            FilePath path = filePathService.getById(resourceId);
            return path != null && (ownerId == null || ownerId.equals(path.getPathUser()));
        }
        FileList file = fileListService.getById(resourceId);
        return file != null && (ownerId == null || ownerId.equals(file.getUserId()));
    }

    /** 权限码归一化：EDIT/MANAGE 大写保留，其余一律按只读 VIEW 处理（最小权限原则） */
    private String normalizePermission(String permission) {
        if ("EDIT".equalsIgnoreCase(permission) || "MANAGE".equalsIgnoreCase(permission)) {
            return permission.toUpperCase();
        }
        return "VIEW";
    }
}
