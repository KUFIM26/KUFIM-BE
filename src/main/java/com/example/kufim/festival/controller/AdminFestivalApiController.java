package com.example.kufim.festival.controller;

import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.common.util.EnglishText;
import com.example.kufim.common.util.Slug;
import com.example.kufim.festival.entity.Feature;
import com.example.kufim.festival.entity.Festival;
import com.example.kufim.festival.repository.FestivalRepository;
import com.example.kufim.festival.service.FestivalDeletionService;
import com.example.kufim.festival.service.FestivalViews;
import com.example.kufim.school.repository.SchoolRepository;
import com.example.kufim.security.AdminAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * 축제 관리.
 *
 * <p>새 축제는 항상 비공개로 만들어집니다. 만드는 즉시 방문자에게 보이면 준비가 끝나기 전의
 * 빈 화면이 공개되기 때문입니다. 한 번 공개하면 주소를 바꿀 수 없습니다. 인쇄된 QR과 공유된
 * 링크가 그 주소를 가리키고 있습니다.
 */
@RestController
@RequiredArgsConstructor
public class AdminFestivalApiController {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final Pattern COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");
    private final FestivalRepository festivals;
    private final SchoolRepository schools;
    private final FestivalViews views;
    private final FestivalDeletionService deletion;
    private final AdminAccess access;

    public record FestivalInput(
            String slug,
            String name,
            String nameEn,
            String description,
            String location,
            @Schema(example = "2026-10-08T09:00:00+09:00") OffsetDateTime startAt,
            @Schema(example = "2026-10-09T23:00:00+09:00") OffsetDateTime endAt,
            String slogan,
            String sloganEn,
            String controlRoomPhone,
            String logoUrl,
            @Schema(example = "#2E7D32") String primaryColor,
            String heroImageUrl,
            List<Feature> features,
            Boolean isPublic) {}

    @GetMapping("/api/v1/admin/festivals")
    @Operation(summary = "축제 목록", description = "접근할 수 있는 축제를 비공개까지 모두 돌려줍니다.", tags = "관리자 · 축제")
    @Transactional(readOnly = true)
    public ApiResponse<List<Map<String, Object>>> list(@RequestParam(required = false) Long schoolId) {
        var actor = access.current();
        return ApiResponse.ok(access.visibleFestivals(actor).stream()
                .filter(f -> schoolId == null || f.getSchool().getId().equals(schoolId))
                .map(views::admin).toList());
    }

    @GetMapping("/api/v1/admin/festivals/{festivalId}")
    @Operation(summary = "축제 조회", tags = "관리자 · 축제")
    @Transactional(readOnly = true)
    public ApiResponse<Map<String, Object>> one(@PathVariable long festivalId) {
        access.festival(festivalId);
        return ApiResponse.ok(views.admin(festivals.findById(festivalId).orElseThrow(this::missing)));
    }

    @PostMapping("/api/v1/admin/schools/{schoolId}/festivals")
    @Operation(summary = "축제 등록", description = "비공개로 만들어집니다. 준비가 끝나면 공개로 바꿉니다.", tags = "관리자 · 축제")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(@PathVariable long schoolId,
            @RequestBody FestivalInput input) {
        access.school(schoolId);
        var school = schools.findById(schoolId).orElseThrow(
                () -> new ContractException(HttpStatus.NOT_FOUND, "C001", "학교를 찾을 수 없습니다."));
        String slug = Slug.requireFestival(input.slug());
        if (input.name() == null || input.name().isBlank())
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "축제 이름을 입력해 주세요.");
        if (input.startAt() == null || input.endAt() == null)
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "축제 기간을 입력해 주세요.");
        if (!input.endAt().isAfter(input.startAt()))
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "축제 종료 시각은 시작 시각보다 늦어야 합니다.");
        if (festivals.existsBySchoolIdAndSlug(schoolId, slug)) throw duplicate();
        checkColor(input.primaryColor());
        EnglishText.checkLength(input.nameEn(), 40, "축제 이름");
        var festival = festivals.save(Festival.builder()
                .school(school).slug(slug)
                .name(input.name().trim()).nameEn(EnglishText.of(input.nameEn()))
                .description(input.description()).location(input.location())
                .startAt(input.startAt().atZoneSameInstant(KST).toLocalDateTime())
                .endAt(input.endAt().atZoneSameInstant(KST).toLocalDateTime())
                .slogan(EnglishText.of(input.slogan())).sloganEn(EnglishText.of(input.sloganEn()))
                .controlRoomPhone(EnglishText.of(input.controlRoomPhone()))
                .logoUrl(EnglishText.of(input.logoUrl())).primaryColor(EnglishText.of(input.primaryColor()))
                .heroImageUrl(EnglishText.of(input.heroImageUrl()))
                .features(Feature.join(input.features()))
                .isPublic(false).everPublished(false)
                .build());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(views.admin(festival)));
    }

    @PatchMapping("/api/v1/admin/festivals/{festivalId}")
    @Operation(summary = "축제 수정", description = "보내지 않은 값은 유지합니다. 공개된 적이 있으면 주소를 바꿀 수 없습니다.", tags = "관리자 · 축제")
    @Transactional
    public ApiResponse<Map<String, Object>> edit(@PathVariable long festivalId, @RequestBody FestivalInput input) {
        var festival = festivals.findById(festivalId).orElseThrow(this::missing);
        access.school(festival.getSchool().getId());
        String slug = null;
        if (input.slug() != null) {
            slug = Slug.requireFestival(input.slug());
            if (!slug.equals(festival.getSlug())) {
                if (festival.isEverPublished())
                    throw new ContractException(HttpStatus.CONFLICT, "F004",
                            "공개된 적이 있어 축제 주소를 바꿀 수 없습니다.");
                if (festivals.existsBySchoolIdAndSlug(festival.getSchool().getId(), slug)) throw duplicate();
            }
        }
        if (input.name() != null && input.name().isBlank())
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "축제 이름을 입력해 주세요.");
        var start = input.startAt() == null ? festival.getStartAt() : input.startAt().atZoneSameInstant(KST).toLocalDateTime();
        var end = input.endAt() == null ? festival.getEndAt() : input.endAt().atZoneSameInstant(KST).toLocalDateTime();
        if (!end.isAfter(start))
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "축제 종료 시각은 시작 시각보다 늦어야 합니다.");
        checkColor(input.primaryColor());
        EnglishText.checkLength(input.nameEn(), 40, "축제 이름");
        festival.edit(slug, input.name() == null ? null : input.name().trim(), input.nameEn(), input.description(),
                input.location(), start, end, input.slogan(), input.sloganEn(), input.controlRoomPhone(),
                input.logoUrl(), input.primaryColor(), input.heroImageUrl(),
                input.features() == null ? null : Feature.join(input.features()));
        if (input.isPublic() != null) festival.publish(input.isPublic());
        return ApiResponse.ok(views.admin(festival));
    }

    @DeleteMapping("/api/v1/admin/festivals/{festivalId}")
    @Operation(summary = "축제 삭제",
            description = "하위 콘텐츠를 모두 지웁니다. 웨이팅·신고에 남은 연락처도 함께 지워지며 되돌릴 수 없습니다. "
                    + "공개된 적이 있거나 방문자 기록이 있는 축제는 confirmName에 축제 이름을 정확히 보내야 합니다.",
            tags = "관리자 · 축제")
    @Transactional
    public ResponseEntity<Void> delete(@PathVariable long festivalId,
            @RequestParam(required = false) String confirmName) {
        var festival = festivals.findById(festivalId).orElseThrow(this::missing);
        access.school(festival.getSchool().getId());
        if (views.real(festival) && !festival.getName().equals(confirmName == null ? null : confirmName.trim()))
            throw new ContractException(HttpStatus.CONFLICT, "F005",
                    "축제 이름이 일치하지 않습니다. 지우려면 축제 이름을 그대로 입력해 주세요.");
        deletion.delete(festivalId);
        return ResponseEntity.noContent().build();
    }

    private void checkColor(String value) {
        if (value != null && !value.isBlank() && !COLOR.matcher(value.trim()).matches())
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "대표 색은 #RRGGBB 형식이어야 합니다.");
    }
    private ContractException duplicate() {
        return new ContractException(HttpStatus.CONFLICT, "F001", "이 학교에서 이미 사용 중인 축제 주소입니다.");
    }
    private ContractException missing() {
        return new ContractException(HttpStatus.NOT_FOUND, "C001", "축제를 찾을 수 없습니다.");
    }
}
