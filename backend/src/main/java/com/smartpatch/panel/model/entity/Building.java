package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("buildings")
@EqualsAndHashCode(callSuper = true)
public class Building extends BaseEntity {

    private String code;

    @NotBlank
    private String name;

    @NotNull
    @Min(1)
    private Integer floorCount;

    private String address;

    private String remark;
}
