package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("floors")
@EqualsAndHashCode(callSuper = true)
public class Floor extends BaseEntity {

    private Long buildingId;

    @NotBlank
    private String name;

    @NotNull
    private Integer floorNo;

    private String remark;
}
