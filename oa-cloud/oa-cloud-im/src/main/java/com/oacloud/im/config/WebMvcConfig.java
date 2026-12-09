package com.oacloud.im.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.File;

/**
 * IM 静态资源映射配置
 *
 * <p>把 /upload/im/** 的 HTTP 请求映射到磁盘 upload/im 目录，
 * 让聊天图片/文件可直接通过 URL 访问（即 IM 服务的文件回显通道）。</p>
 */
// @Configuration：Spring 配置类，实现 WebMvcConfigurer 定制 MVC 行为
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    /** 注册资源处理器：URL 前缀 /upload/im/** → 磁盘目录 upload/im（绝对路径） */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 解析相对路径为绝对路径，避免工作目录不同导致映射失效
        String uploadPath = new File("upload/im").getAbsolutePath();
        registry.addResourceHandler("/upload/im/**")
                .addResourceLocations("file:" + uploadPath + "/");
    }
}
