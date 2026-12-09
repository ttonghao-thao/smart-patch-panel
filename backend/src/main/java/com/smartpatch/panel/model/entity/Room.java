package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("rooms")
@EqualsAndHashCode(callSuper = true)
public class Room extends BaseEntity {

    private Long floorId;

    private String code;

    @NotBlank
    private String name;

    private String roomType;
    private String classificationCode;

    private Boolean normalRoom;

    private Boolean wiringRoom;

    private String remark;
}
