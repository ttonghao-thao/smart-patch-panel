package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("racks")
@EqualsAndHashCode(callSuper = true)
public class Rack extends BaseEntity {

    private Long roomId;

    @NotBlank
    private String code;

    @NotBlank
    private String name;

    private Integer capacityU;

    private String status;

    private String rackSide;

    private Integer displayOrder;

    private Integer widthMm;

    private Integer depthMm;

    private Integer heightMm;

    private String remark;
}
