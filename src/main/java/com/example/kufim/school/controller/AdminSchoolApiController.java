package com.example.kufim.school.controller;

import com.example.kufim.admin.repository.AdminSchoolRepository;
import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.common.util.EnglishText;
import com.example.kufim.common.util.Slug;
import com.example.kufim.festival.repository.FestivalRepository;
import com.example.kufim.school.entity.School;
import com.example.kufim.school.repository.SchoolRepository;
import com.example.kufim.festival.service.FestivalViews;
import com.example.kufim.security.AdminAccess;
import io.swagger.v3.oas.annotations.Operation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * 학교 관리. 학교를 만들고 지우는 것은 총괄 관리자만 할 수 있습니다.
 *
 * <p>목록은 로그인한 관리자에게 자기가 접근할 수 있는 학교만 돌려줍니다. 다른 학교의 이름이
 * 보이는 것만으로도 운영 중인 학교가 몇 곳인지 알려 주게 되기 때문입니다.
 */
@RestController
@RequestMapping("/api/v1/admin/schools")
@RequiredArgsConstructor
public class AdminSchoolApiController {
    private final AdminAccess access;
    private final SchoolRepository schools;
    private final FestivalRepository festivals;
    private final AdminSchoolRepository assignments;
    private final FestivalViews views;

    public record SchoolInput(String slug, String name, String nameEn, String logoUrl) {}

    @GetMapping
    @Operation(summary = "학교 목록", tags = "관리자 · 학교")
    @Transactional(readOnly = true)
    public ApiResponse<List<Map<String, Object>>> list() {
        var actor = access.current();
        return ApiResponse.ok(schools.findAllByOrderByNameAsc().stream()
                .filter(s -> access.canSchool(actor, s.getId())).map(this::view).toList());
    }

    @PostMapping
    @Operation(summary = "학교 등록", tags = "관리자 · 학교")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(@RequestBody SchoolInput input) {
        access.superAdmin();
        String slug = Slug.requireSchool(input.slug());
        if (input.name() == null || input.name().isBlank())
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "학교 이름을 입력해 주세요.");
        if (schools.existsBySlug(slug)) throw duplicate();
        var school = schools.save(School.builder().slug(slug).name(input.name().trim())
                .nameEn(EnglishText.of(input.nameEn())).logoUrl(EnglishText.of(input.logoUrl())).build());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(view(school)));
    }

    @PatchMapping("/{schoolId}")
    @Operation(summary = "학교 수정", description = "공개된 적 있는 축제를 가진 학교는 주소를 바꿀 수 없습니다.", tags = "관리자 · 학교")
    @Transactional
    public ApiResponse<Map<String, Object>> edit(@PathVariable long schoolId, @RequestBody SchoolInput input) {
        access.superAdmin();
        var school = schools.findById(schoolId).orElseThrow(this::missing);
        String slug = null;
        if (input.slug() != null) {
            slug = Slug.requireSchool(input.slug());
            if (!slug.equals(school.getSlug())) {
                if (locked(schoolId))
                    throw new ContractException(HttpStatus.CONFLICT, "S002",
                            "공개된 축제가 있어 학교 주소를 바꿀 수 없습니다.");
                if (schools.existsBySlug(slug)) throw duplicate();
            }
        }
        if (input.name() != null && input.name().isBlank())
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "학교 이름을 입력해 주세요.");
        school.edit(slug, input.name() == null ? null : input.name().trim(), input.nameEn(), input.logoUrl());
        return ApiResponse.ok(view(school));
    }

    @DeleteMapping("/{schoolId}")
    @Operation(summary = "학교 삭제", description = "소속 축제가 하나라도 있으면 지울 수 없습니다.", tags = "관리자 · 학교")
    @Transactional
    public ResponseEntity<Void> delete(@PathVariable long schoolId) {
        access.superAdmin();
        var school = schools.findById(schoolId).orElseThrow(this::missing);
        if (festivals.countBySchoolId(schoolId) > 0)
            throw new ContractException(HttpStatus.CONFLICT, "S003", "소속 축제가 있어 학교를 삭제할 수 없습니다.");
        assignments.findBySchoolId(schoolId).forEach(assignments::delete);
        schools.delete(school);
        return ResponseEntity.noContent().build();
    }

    private boolean locked(long schoolId) { return festivals.existsBySchoolIdAndEverPublishedTrue(schoolId); }

    private Map<String, Object> view(School school) {
        Map<String, Object> result = new LinkedHashMap<>(views.school(school));
        result.put("festivalCount", festivals.countBySchoolId(school.getId()));
        result.put("slugLocked", locked(school.getId()));
        return result;
    }
    private ContractException duplicate() {
        return new ContractException(HttpStatus.CONFLICT, "S001", "이미 사용 중인 학교 주소입니다.");
    }
    private ContractException missing() {
        return new ContractException(HttpStatus.NOT_FOUND, "C001", "학교를 찾을 수 없습니다.");
    }
}
