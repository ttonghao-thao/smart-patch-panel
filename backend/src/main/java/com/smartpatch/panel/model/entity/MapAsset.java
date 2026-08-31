package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("map_assets")
@EqualsAndHashCode(callSuper = true)
public class MapAsset extends BaseEntity {

    private Long floorId;

    private String fileName;

    private String fileUrl;

    private String contentType;

    private Long fileSize;

    private String assetType;

    private String sourceType;

    private Long sourceJobId;

    private Long sourceSheetId;

    private Integer versionNo;

    private Boolean isActive;

    private String renderUrl;

    private String checksumSha256;
}
