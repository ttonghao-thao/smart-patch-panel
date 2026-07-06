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

    private String deviceAlias;

    private String deviceType;

    private String vendor;

    private String model;

    private Long modelId;

    private String serialNo;

    private String assetNo;

    private String ipAddress;

    private String snmpVersion;

    private String snmpCommunity;

    private Integer startU;

    private Integer uHeight;

    private Integer depthMm;

    private String status;

    private String remark;
}
