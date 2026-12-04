package com.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 标签新增/编辑请求 DTO。
 *
 * <p>标签名称业务唯一，use_count 由打标/解绑维护，不在此传入。</p>
 */
@Data
public class TagSaveDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 标签ID，编辑时必填，新增时为空 */
    private Long id;

    /** 标签名称，唯一 */
    @NotBlank(message = "标签名称不能为空")
    @Size(max = 50, message = "标签名称长度不能超过50")
    private String tagName;

    /** 标签描述 */
    @Size(max = 255, message = "描述长度不能超过255")
    private String description;
}
