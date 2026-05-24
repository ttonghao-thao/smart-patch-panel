package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("devices")
@EqualsAndHashCode(callSuper = true)
public class Device extends BaseEntity {

    private Long rackId;

    @NotBlank
    private String name;

    private String deviceType;

    private String vendor;

    private String model;

    private String ipAddress;

    private Integer startU;

    private Integer uHeight;

    private String status;

    private String remark;
}
