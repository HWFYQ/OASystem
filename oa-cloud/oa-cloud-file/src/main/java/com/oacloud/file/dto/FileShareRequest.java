package com.oacloud.file.dto;

import lombok.Data;

import java.util.List;

/** 文件或文件夹分享请求。 */
@Data
public class FileShareRequest {

    /** FILE 或 FOLDER */
    private String resourceType;

    /** 分享的资源ID列表（文件ID或文件夹ID） */
    private List<Long> resourceIds;

    /** USER 或 DEPT（分享对象类型） */
    private String shareMode;

    /** 接收对象ID列表（用户ID或部门ID） */
    private List<Long> targetIds;

    /** VIEW / EDIT / MANAGE（分享权限，Service 归一化后落库） */
    private String permission;

    /** 文件夹分享时是否对子孙内容继承生效 */
    private Boolean inherit;

    /** 分享备注 */
    private String remark;

    /** 分享发起人（Controller 强制取请求头身份，前端传值无效） */
    private Long ownerId;
}
