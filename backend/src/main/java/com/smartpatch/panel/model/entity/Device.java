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

    @NotBlank
    @Size(max = 32)
    private String name;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String deviceAlias;

    private String deviceType;

    private String vendor;

    private String model;

    private Long modelId;

    private String serialNo;

    @NotBlank
    @Size(max = 32)
    private String assetNo;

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
