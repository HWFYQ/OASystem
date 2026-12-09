package com.oacloud.api.file;

import com.oacloud.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 文件笔记服务 Feign 接口
 *
 * <p>供其它微服务查询用户网盘文件与个人笔记列表（如工作台聚合展示）。</p>
 */
// @FeignClient：声明式远程调用客户端
//   name = 目标服务名 oa-cloud-file（Nacos 服务发现）
//   path = 目标服务 context-path /file
@FeignClient(name = "oa-cloud-file", path = "/file")
public interface FileClient {

    /**
     * 获取文件列表
     *
     * @param userId 用户ID（@RequestParam 绑定为查询参数 ?userId=xxx）
     * @return 该用户的网盘文件列表
     */
    @GetMapping("/api/file/list")
    R<List<Map<String, Object>>> getFileList(@RequestParam("userId") Long userId);

    /**
     * 获取笔记列表
     */
    @GetMapping("/api/note/list")
    R<List<Map<String, Object>>> getNoteList(@RequestParam("userId") Long userId);
}
