package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("links")
@EqualsAndHashCode(callSuper = true)
public class Link extends BaseEntity {

    @NotBlank
    private String cableCode;

    @NotBlank
    private String sourceType;

    private Long sourceId;

    private String sourceLabel;

    @NotBlank
    private String targetType;

    private Long targetId;

    private String targetLabel;

    private String status;

    private String remark;
}
