package com.smartpatch.panel.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@TableName("app_user")
@EqualsAndHashCode(callSuper = true)
public class User extends BaseEntity {

    @NotBlank
    private String username;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String password;

    @NotBlank
    private String name;

    private String role;

    private String menuPaths;

    private String email;

    private String phone;

    private Boolean active;

    private Boolean passwordChangeRequired;
}
