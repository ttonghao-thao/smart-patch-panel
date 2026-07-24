package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableField;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("info_points")
@EqualsAndHashCode(callSuper = true)
public class InfoPoint extends BaseEntity {

    private Long floorId;

    private Long roomId;

    private Long mapAssetId;

    @NotBlank
    private String code;

    private String name;

    @TableField(exist = false)
    private String hostName;

    private String location;

    private String pointType;

    private String importanceLevel;

    private String serviceType;

    private BigDecimal xPercent;

    private BigDecimal yPercent;

    private String status;

    private String remark;

    @TableField(exist = false)
    private String macAddress;

    @TableField(exist = false)
    private String ipAddress;

    @TableField(exist = false)
    private String department;

    @TableField(exist = false)
    private String personName;

    @TableField(exist = false)
    private String phone;

    @TableField(exist = false)
    private String buildingName;

    @TableField(exist = false)
    private String floorName;

    @TableField(exist = false)
    private Integer floorNo;

    @TableField(exist = false)
    private String roomName;

    @TableField(exist = false)
    private String roomCode;

    @TableField(exist = false)
    private String roomType;
}
