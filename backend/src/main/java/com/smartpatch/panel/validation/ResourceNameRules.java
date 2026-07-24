package com.smartpatch.panel.validation;

import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

public final class ResourceNameRules {

    private static final Pattern ALLOWED_NAME = Pattern.compile("^[\\p{IsHan}A-Za-z0-9 ]+$");

    private ResourceNameRules() {
    }

    public static String validate(String value, String label) {
        if (!StringUtils.hasText(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "不能为空");
        }
        if (!value.equals(value.trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "首尾不能包含空格");
        }
        if (!ALLOWED_NAME.matcher(value).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "只能包含中文、英文、数字和中间空格");
        }
        return value;
    }
}
