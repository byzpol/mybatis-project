package com.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 分类新增/编辑请求 DTO。
 *
 * <p>新增时 id 为空；编辑时 id 必填。parentId 为 0 表示根节点。
 * 校验注解由全局异常处理器统一转成参数错误返回体。</p>
 */
@Data
public class CategorySaveDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 分类ID，编辑时必填，新增时为空 */
    private Long id;

    /** 分类编码，业务唯一 */
    @NotBlank(message = "分类编码不能为空")
    @Size(max = 64, message = "分类编码长度不能超过64")
    private String categoryCode;

    /** 分类名称 */
    @NotBlank(message = "分类名称不能为空")
    @Size(max = 100, message = "分类名称长度不能超过100")
    private String categoryName;

    /** 父级ID，根节点传 0 */
    @NotNull(message = "父级ID不能为空，根节点传0")
    private Long parentId;

    /** 排序号，未传时默认 0 */
    private Integer sortNo;

    /** 分类描述 */
    @Size(max = 255, message = "描述长度不能超过255")
    private String description;
}
