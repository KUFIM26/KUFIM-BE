package com.example.kufim.common.util;

import com.example.kufim.common.exception.ContractException;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/**
 * 주소에 들어가는 슬러그 규칙.
 *
 * <p>소문자·숫자와 가운데 붙임표만 허용합니다. 대문자나 밑줄을 받으면 같은 축제를 가리키는
 * 주소가 여럿 생기고, 인쇄된 QR과 공유된 링크가 어느 쪽인지 알 수 없게 됩니다.
 */
public final class Slug {
    private static final Pattern PATTERN = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");
    /** 학교 슬러그로 쓸 수 없는 값. 프런트의 다른 경로와 부딪힙니다. */
    private static final Set<String> RESERVED = Set.of("admin", "w", "api", "ws", "assets");

    private Slug() {}

    public static String require(String value, String field) {
        String slug = value == null ? "" : value.trim();
        if (slug.length() < 2 || slug.length() > 40 || !PATTERN.matcher(slug).matches())
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001",
                    "%s는 소문자·숫자·붙임표만 쓸 수 있고 2~40자여야 합니다.".formatted(field));
        return slug;
    }

    public static String requireSchool(String value) {
        String slug = require(value, "학교 주소");
        if (RESERVED.contains(slug))
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "'%s'는 학교 주소로 쓸 수 없습니다.".formatted(slug));
        return slug;
    }

    public static String requireFestival(String value) { return require(value, "축제 주소"); }
}
