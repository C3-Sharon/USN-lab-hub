package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AssetCategoryCreateDTO {
    @NotBlank
    @Pattern(regexp = "[A-Z][A-Z0-9_]{1,31}", message = "分类编码必须是大写字母开头的大写字母、数字或下划线")
    private String code;

    @NotBlank
    @Size(min = 2, max = 60)
    private String name;

    private Long parentId;

    @Min(0)
    @Max(9999)
    private Integer sortOrder = 0;
}
