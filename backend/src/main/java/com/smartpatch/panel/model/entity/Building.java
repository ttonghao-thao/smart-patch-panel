package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("buildings")
@EqualsAndHashCode(callSuper = true)
public class Building extends BaseEntity {

    @NotBlank
    private String code;

    @NotBlank
    private String name;

    private String address;

    private String remark;
}
