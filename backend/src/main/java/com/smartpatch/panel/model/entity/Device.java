package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("devices")
@EqualsAndHashCode(callSuper = true)
public class Device extends BaseEntity {

    private Long rackId;

    private String sourceType;

    private String customerId;

    private String profileStatus;

    private String deviceType;

    private String vendor;

    private String model;

    private Long modelId;

    /**
     * Rack placement form field. The DTU controller relationship is kept in
     * dtu_panels and is not a column on devices.
     */
    @TableField(exist = false)
    private Long dtuControllerId;

    private String serialNo;

    @NotBlank
    @Size(max = 32)
    private String deviceId;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String ipAddress;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String snmpVersion;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String snmpCommunity;

    private Integer startU;

    private Integer uHeight;

    private Integer depthMm;

    private String status;

    private String remark;
}
