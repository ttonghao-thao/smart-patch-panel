package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("ports")
@EqualsAndHashCode(callSuper = true)
public class Port extends BaseEntity {

    private Long deviceId;

    private Integer portId;

    @NotBlank
    private String portName;

    private Long modelPortId;

    private String portType;

    private String speed;

    private String status;

    private String remark;
}
