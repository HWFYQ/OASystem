package com.oacloud.file.entity;

import lombok.Data;

import java.io.Serializable;

/**
 * 笔记目录 DTO（兼容旧前端参数；实际存 aoa_dict dict_model='note_catalog'）
 */
@Data
public class Catalog implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 目录ID（= aoa_dict.dict_key 转数字） */
    private Long catalogId;

    /** 目录名称（= dict_value） */
    private String catalogName;

    /** 父目录ID（= extra.parentId，根目录为 0） */
    private Long parentId;

    /** 目录所有者用户ID（= extra.userId） */
    private Long cataUserId;
}
