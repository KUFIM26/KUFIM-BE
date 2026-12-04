package com.example.kufim.festival.entity;

import com.example.kufim.common.exception.ContractException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;

/**
 * 축제마다 켜고 끄는 기능. 학교마다 쓰는 기능이 달라 축제 단위로 고릅니다.
 *
 * <p>DB에는 쉼표로 이어 붙인 문자열로 둡니다. 다섯 개뿐이고 기능별로 조회할 일이 없어
 * 연결 테이블을 따로 만들지 않았습니다.
 */
public enum Feature {
    WAITING, REPORT, LOST_FOUND, CONGESTION, ENGLISH;

    public static final String ALL = "WAITING,REPORT,LOST_FOUND,CONGESTION,ENGLISH";

    /** 저장된 문자열을 집합으로 읽습니다. 알 수 없는 값은 무시합니다(기능을 지워도 기존 행이 깨지지 않게). */
    public static Set<Feature> parse(String stored) {
        Set<Feature> result = new LinkedHashSet<>();
        if (stored == null) return result;
        for (String piece : stored.split(",")) {
            String name = piece.trim();
            if (name.isEmpty()) continue;
            for (Feature feature : values()) if (feature.name().equals(name)) result.add(feature);
        }
        return result;
    }

    /** 저장할 문자열. 항상 선언 순서로 정렬해 같은 집합이면 같은 문자열이 되게 합니다. */
    public static String join(List<Feature> features) {
        if (features == null) return ALL;
        Set<Feature> unique = new LinkedHashSet<>(features);
        return Arrays.stream(values()).filter(unique::contains).map(Feature::name)
                .reduce((a, b) -> a + "," + b).orElse("");
    }

    public ContractException unavailable() {
        return new ContractException(HttpStatus.FORBIDDEN, "F002", "이 축제에서 사용하지 않는 기능입니다.");
    }
}
