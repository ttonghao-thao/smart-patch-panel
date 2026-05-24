package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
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

    @NotBlank
    private String name;

    private String pointType;

    private BigDecimal xPercent;

    private BigDecimal yPercent;

    private String status;

    private String remark;
}
