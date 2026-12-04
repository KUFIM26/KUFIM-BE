package com.example.kufim.common.controller;

import com.example.kufim.admin.entity.AdminRole;
import com.example.kufim.admin.repository.AdminBoothRepository;
import com.example.kufim.booth.entity.*;
import com.example.kufim.booth.repository.BoothRepository;
import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.common.util.ApiClock;
import com.example.kufim.common.util.EnglishText;
import com.example.kufim.facility.entity.*;
import com.example.kufim.facility.repository.FacilityRepository;
import com.example.kufim.festival.entity.Festival;
import com.example.kufim.festival.service.FestivalAccess;
import com.example.kufim.map.entity.*;
import com.example.kufim.map.repository.MapFloorplanRepository;
import com.example.kufim.map.repository.MapPinRepository;
import com.example.kufim.notice.entity.*;
import com.example.kufim.notice.repository.NoticeRepository;
import com.example.kufim.notification.entity.Notification;
import com.example.kufim.notification.entity.NotificationType;
import com.example.kufim.notification.repository.NotificationRepository;
import com.example.kufim.performance.entity.*;
import com.example.kufim.performance.repository.PerformanceRepository;
import com.example.kufim.security.AdminAccess;
import com.example.kufim.stage.entity.*;
import com.example.kufim.stage.repository.StageRepository;
import com.example.kufim.waiting.entity.WaitingStatus;
import com.example.kufim.waiting.repository.WaitingRepository;
import com.example.kufim.waiting.service.WaitingRealtimePublisher;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 관리자용 축제 콘텐츠 관리 API.
 *
 * <p>목록과 등록은 <code>/admin/festivals/{festivalId}/...</code> 아래에 있고, 권한은 그 축제를
 * 만질 수 있는지로 판단합니다. 요청 본문에 {@code festivalId}를 받지 않습니다. 경로와 본문이
 * 어긋났을 때 무엇이 맞는지 정하는 규칙이 필요해지는데, 그럴 이유가 없습니다.
 *
 * <p>ID로 하나를 고치는 경로는 그대로 두고 권한만 그 대상이 속한 축제 기준으로 봅니다.
 */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminCatalogApiController {
    private final AdminAccess access;
    private final FestivalAccess festivalAccess;
    private final AdminBoothRepository assignments;
    private final StageRepository stages;
    private final PerformanceRepository performances;
    private final BoothRepository booths;
    private final FacilityRepository facilities;
    private final NoticeRepository notices;
    private final NotificationRepository notifications;
    private final MapFloorplanRepository floorplans;
    private final MapPinRepository pins;
    private final WaitingRepository waitings;
    private final WaitingRealtimePublisher realtime;
    private final ObjectMapper json;

    public record PinInput(@NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal xPercent,
                           @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal yPercent) {}
    // `...En` 필드는 모두 선택입니다. 보내지 않으면 기존 값을 유지하고, 빈 문자열이면 지웁니다.
    public record PerformanceInput(Long stageId, String title, String titleEn, PerformanceType type,
            String description, String descriptionEn, String additionalDescription, String castMembers, String setlist,
            OffsetDateTime startAt, OffsetDateTime endAt, Integer displayOrder) {}
    public record BoothInput(String name, String nameEn, OrganizerType organizerType, BoothPeriod period,
            String place, String placeEn, String description, String descriptionEn, String operatingHours,
            Boolean waitingEnabled, @Valid PinInput pin) {}
    public record FacilityInput(FacilityType type, String name, String nameEn, String description,
            String place, String placeEn, String operatingHours, @Valid PinInput pin) {}
    public record NoticeInput(String title, String titleEn, String content, String contentEn, NoticeCategory category) {}
    public record StageInput(String name, String nameEn, String description, Integer displayOrder) {}
    public record EntryInput(@NotNull EntryStatus entryStatus) {}

    // ------------------------------------------------------------ 무대 프로그램

    @GetMapping("/festivals/{festivalId}/performances")
    @Operation(summary = "무대 프로그램 목록", tags = "관리자 · 무대 프로그램")
    @Transactional(readOnly = true)
    public ApiResponse<List<Map<String, Object>>> performances(@PathVariable long festivalId,
            @RequestParam(required = false) LocalDate date, @RequestParam(required = false) Long stageId) {
        festivalAccess.admin(festivalId);
        return ApiResponse.ok(performances.findAllByFestivalIdAndDeletedFalseOrderByStartAtAsc(festivalId).stream()
                .filter(p -> date == null || p.getStartAt().toLocalDate().equals(date))
                .filter(p -> stageId == null || p.getStage().getId().equals(stageId))
                .map(this::performanceView).toList());
    }
    @PostMapping("/festivals/{festivalId}/performances")
    @Operation(summary = "무대 프로그램 등록", description = "그 축제의 무대 stageId를 지정합니다.", tags = "관리자 · 무대 프로그램")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> createPerformance(@PathVariable long festivalId,
            @RequestBody PerformanceInput input) {
        var festival = festivalAccess.admin(festivalId);
        if (input.stageId() == null || blank(input.title()) || input.title().length() > 15
                || input.type() == null || input.startAt() == null || input.endAt() == null) throw invalid();
        var stage = stages.findById(input.stageId()).orElseThrow(() -> missing("무대"));
        if (!stage.getFestival().getId().equals(festival.getId())) throw invalid();
        checkTime(input.startAt(), input.endAt());
        checkPerformanceEnglish(input);
        var p = performances.save(Performance.builder().festival(festival).stage(stage).title(input.title())
                .titleEn(EnglishText.of(input.titleEn())).descriptionEn(EnglishText.of(input.descriptionEn()))
                .type(input.type()).description(input.description()).additionalDescription(input.additionalDescription())
                .castMembers(input.castMembers()).setlist(input.setlist()).startAt(local(input.startAt())).endAt(local(input.endAt()))
                .displayOrder(input.displayOrder() == null ? 0 : input.displayOrder()).build());
        return ResponseEntity.status(201).body(ApiResponse.ok(performanceView(p)));
    }
    @PatchMapping("/performances/{id}")
    @Operation(summary = "무대 프로그램 수정", tags = "관리자 · 무대 프로그램")
    @Transactional
    public ApiResponse<Map<String, Object>> editPerformance(@PathVariable long id, @RequestBody PerformanceInput input) {
        var p = performances.findByIdAndDeletedFalse(id).orElseThrow(() -> missing("공연"));
        access.festival(p.getFestival().getId());
        var stage = input.stageId() == null ? null : stages.findById(input.stageId()).orElseThrow(() -> missing("무대"));
        if (stage != null && !stage.getFestival().getId().equals(p.getFestival().getId())) throw invalid();
        if (input.title() != null && (blank(input.title()) || input.title().length() > 15)) throw invalid();
        checkPerformanceEnglish(input);
        var start = input.startAt() == null ? p.getStartAt() : local(input.startAt());
        var end = input.endAt() == null ? p.getEndAt() : local(input.endAt());
        if (!end.isAfter(start)) throw invalid();
        p.edit(stage, input.title(), input.titleEn(), input.type(), input.description(), input.descriptionEn(),
                input.additionalDescription(), input.castMembers(), input.setlist(), start, end, input.displayOrder());
        return ApiResponse.ok(performanceView(p));
    }
    @DeleteMapping("/performances/{id}")
    @Operation(summary = "무대 프로그램 삭제", tags = "관리자 · 무대 프로그램")
    @Transactional
    public ResponseEntity<Void> deletePerformance(@PathVariable long id) {
        var p = performances.findByIdAndDeletedFalse(id).orElseThrow(() -> missing("공연"));
        access.festival(p.getFestival().getId());
        p.delete();
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------ 부스

    @GetMapping("/festivals/{festivalId}/booths")
    @Operation(summary = "부스 프로그램 목록", description = "부스 담당자는 자기에게 배정된 부스만 받습니다.", tags = "관리자 · 부스 프로그램")
    @Transactional(readOnly = true)
    public ApiResponse<List<Map<String, Object>>> booths(@PathVariable long festivalId) {
        var actor = access.current();
        boolean boothAdmin = actor.getRole() == AdminRole.BOOTH_ADMIN;
        if (!boothAdmin) festivalAccess.admin(festivalId);
        var allowed = assignments.findByAdminAccountId(actor.getId()).stream()
                .map(a -> a.getBooth().getId()).collect(java.util.stream.Collectors.toSet());
        var rows = booths.findAllByFestivalIdAndDeletedFalseOrderByIdAsc(festivalId).stream()
                .filter(b -> !boothAdmin || allowed.contains(b.getId())).map(this::boothView).toList();
        // 배정이 전혀 없는 부스 담당자가 다른 축제를 넘겨봐도 빈 목록만 받습니다.
        return ApiResponse.ok(rows);
    }
    @PostMapping("/festivals/{festivalId}/booths")
    @Operation(summary = "부스 프로그램 등록", tags = "관리자 · 부스 프로그램")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> createBooth(@PathVariable long festivalId,
            @RequestBody @Valid BoothInput input) {
        var festival = festivalAccess.admin(festivalId);
        if (blank(input.name()) || blank(input.place()) || input.organizerType() == null || input.period() == null) throw invalid();
        checkBoothEnglish(input);
        var b = booths.save(Booth.builder().festival(festival).name(input.name()).nameEn(EnglishText.of(input.nameEn()))
                .organizerType(input.organizerType()).period(input.period())
                .place(input.place()).placeEn(EnglishText.of(input.placeEn()))
                .description(input.description()).descriptionEn(EnglishText.of(input.descriptionEn()))
                .operatingHours(input.operatingHours())
                .waitingEnabled(Boolean.TRUE.equals(input.waitingEnabled())).boothCode(code()).qrIssuedAt(ApiClock.now()).build());
        if (input.pin() != null) setPin(MapTargetType.BOOTH, b.getId(), festivalId, input.pin());
        return ResponseEntity.status(201).body(ApiResponse.ok(boothView(b)));
    }
    @PatchMapping("/booths/{id}")
    @Operation(summary = "부스 프로그램 수정", description = "pin 생략 시 기존 위치 유지, pin:null이면 위치 해제", tags = "관리자 · 부스 프로그램")
    @Transactional
    public ApiResponse<Map<String, Object>> editBooth(@PathVariable long id, @RequestBody JsonNode body) {
        BoothInput input = json.treeToValue(body, BoothInput.class);
        var b = booths.findByIdAndDeletedFalse(id).orElseThrow(() -> missing("부스"));
        access.festival(b.getFestival().getId());
        if (input.name() != null && blank(input.name()) || input.place() != null && blank(input.place())) throw invalid();
        checkBoothEnglish(input);
        b.edit(input.name(), input.nameEn(), input.organizerType(), input.period(), input.place(), input.placeEn(),
                input.description(), input.descriptionEn(), input.operatingHours(), input.waitingEnabled());
        if (body.has("pin") && body.get("pin").isNull()) pins.findByTargetTypeAndTargetId(MapTargetType.BOOTH, id).ifPresent(pins::delete);
        else if (input.pin() != null) setPin(MapTargetType.BOOTH, id, b.getFestival().getId(), input.pin());
        return ApiResponse.ok(boothView(b));
    }
    @DeleteMapping("/booths/{id}")
    @Operation(summary = "부스 프로그램 삭제", tags = "관리자 · 부스 프로그램")
    @Transactional
    public ResponseEntity<Void> deleteBooth(@PathVariable long id) {
        var b = booths.findByIdAndDeletedFalse(id).orElseThrow(() -> missing("부스"));
        access.festival(b.getFestival().getId());
        if (waitings.countByBoothIdAndStatus(id, WaitingStatus.WAITING) + waitings.countByBoothIdAndStatus(id, WaitingStatus.CALLED) > 0)
            throw new ContractException(HttpStatus.CONFLICT, "W001", "활성 대기표가 있어 삭제할 수 없습니다.");
        b.delete(); pins.findByTargetTypeAndTargetId(MapTargetType.BOOTH, id).ifPresent(pins::delete);
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------ 시설

    @GetMapping("/festivals/{festivalId}/facilities")
    @Transactional(readOnly = true)
    public ApiResponse<List<Map<String, Object>>> facilities(@PathVariable long festivalId) {
        festivalAccess.admin(festivalId);
        return ApiResponse.ok(facilities.findAllByFestivalIdAndDeletedFalseOrderByIdAsc(festivalId).stream()
                .map(this::facilityView).toList());
    }
    @PostMapping("/festivals/{festivalId}/facilities")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> createFacility(@PathVariable long festivalId,
            @RequestBody @Valid FacilityInput input) {
        var festival = festivalAccess.admin(festivalId);
        if (input.type() == null || blank(input.name()) || blank(input.place())) throw invalid();
        checkFacilityEnglish(input);
        var f = facilities.save(Facility.builder().festival(festival).type(input.type())
                .name(input.name()).nameEn(EnglishText.of(input.nameEn()))
                .description(input.description())
                .place(input.place()).placeEn(EnglishText.of(input.placeEn()))
                .operatingHours(input.operatingHours()).build());
        if (input.pin() != null) setPin(MapTargetType.FACILITY, f.getId(), festivalId, input.pin());
        return ResponseEntity.status(201).body(ApiResponse.ok(facilityView(f)));
    }
    @PatchMapping("/facilities/{id}")
    @Transactional
    public ApiResponse<Map<String, Object>> editFacility(@PathVariable long id, @RequestBody JsonNode body) {
        FacilityInput input = json.treeToValue(body, FacilityInput.class);
        var f = facilities.findByIdAndDeletedFalse(id).orElseThrow(() -> missing("시설"));
        access.festival(f.getFestival().getId());
        checkFacilityEnglish(input);
        f.edit(input.type(), input.name(), input.nameEn(), input.description(), input.place(), input.placeEn(),
                input.operatingHours());
        if (body.has("pin") && body.get("pin").isNull()) pins.findByTargetTypeAndTargetId(MapTargetType.FACILITY, id).ifPresent(pins::delete);
        else if (input.pin() != null) setPin(MapTargetType.FACILITY, id, f.getFestival().getId(), input.pin());
        return ApiResponse.ok(facilityView(f));
    }
    @DeleteMapping("/facilities/{id}")
    @Transactional
    public ResponseEntity<Void> deleteFacility(@PathVariable long id) {
        var f = facilities.findByIdAndDeletedFalse(id).orElseThrow(() -> missing("시설"));
        access.festival(f.getFestival().getId());
        f.delete();
        pins.findByTargetTypeAndTargetId(MapTargetType.FACILITY, id).ifPresent(pins::delete);
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------ 공지

    @GetMapping("/festivals/{festivalId}/notices")
    @Transactional(readOnly = true)
    public ApiResponse<List<Map<String, Object>>> notices(@PathVariable long festivalId) {
        festivalAccess.admin(festivalId);
        return ApiResponse.ok(notices.findAllByFestivalIdAndDeletedFalseOrderByPublishedAtDesc(festivalId)
                .stream().map(this::noticeView).toList());
    }
    @PostMapping("/festivals/{festivalId}/notices")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> createNotice(@PathVariable long festivalId,
            @RequestBody NoticeInput input) {
        var festival = festivalAccess.admin(festivalId);
        var actor = access.current();
        if (blank(input.title()) || input.title().length() > 25 || blank(input.content()) || input.category() == null) throw invalid();
        checkNoticeEnglish(input);
        var n = notices.save(Notice.builder().festival(festival)
                .title(input.title()).titleEn(EnglishText.of(input.titleEn()))
                .content(input.content()).contentEn(EnglishText.of(input.contentEn()))
                .category(input.category()).publishedAt(ApiClock.now()).createdBy(actor).build());
        notifications.save(Notification.builder().festival(festival).type(NotificationType.NOTICE).notice(n)
                .title(n.getTitle()).body(n.getContent()).build());
        realtime.notice(festivalId, "NOTICE_PUBLISHED", n.getId());
        return ResponseEntity.status(201).body(ApiResponse.ok(noticeView(n)));
    }
    @PatchMapping("/notices/{id}")
    @Transactional
    public ApiResponse<Map<String, Object>> editNotice(@PathVariable long id, @RequestBody NoticeInput input) {
        var n = notices.findById(id).filter(row -> !row.isDeleted()).orElseThrow(() -> missing("공지"));
        access.festival(n.getFestival().getId());
        if (input.title() != null && (blank(input.title()) || input.title().length() > 25)) throw invalid();
        checkNoticeEnglish(input);
        n.edit(input.category(), input.title(), input.titleEn(), input.content(), input.contentEn());
        notifications.findByNoticeId(id).ifPresent(notification -> notification.updateContent(n.getTitle(), n.getContent()));
        realtime.notice(n.getFestival().getId(), "NOTICE_UPDATED", n.getId());
        return ApiResponse.ok(noticeView(n));
    }
    @DeleteMapping("/notices/{id}")
    @Transactional
    public ResponseEntity<Void> deleteNotice(@PathVariable long id) {
        var n = notices.findById(id).filter(row -> !row.isDeleted()).orElseThrow(() -> missing("공지"));
        access.festival(n.getFestival().getId());
        n.delete();
        realtime.notice(n.getFestival().getId(), "NOTICE_REMOVED", id);
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------ 무대

    @GetMapping("/festivals/{festivalId}/stages")
    @Operation(summary = "무대 목록", tags = "관리자 · 무대")
    @Transactional(readOnly = true)
    public ApiResponse<List<Map<String, Object>>> stages(@PathVariable long festivalId) {
        festivalAccess.admin(festivalId);
        return ApiResponse.ok(stages.findAllByFestivalIdOrderByDisplayOrderAscIdAsc(festivalId).stream()
                .map(this::stageView).toList());
    }
    @PostMapping("/festivals/{festivalId}/stages")
    @Operation(summary = "무대 등록", description = "공연 장소인 무대 자체를 등록합니다. 프로그램 등록은 performances를 씁니다.", tags = "관리자 · 무대")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> createStage(@PathVariable long festivalId,
            @RequestBody StageInput input) {
        var festival = festivalAccess.admin(festivalId);
        if (blank(input.name())) throw invalid();
        EnglishText.checkLength(input.nameEn(), 40, "무대 이름");
        var stage = stages.save(Stage.builder().festival(festival).name(input.name())
                .nameEn(EnglishText.of(input.nameEn())).description(input.description())
                .displayOrder(input.displayOrder() == null ? 0 : input.displayOrder()).build());
        return ResponseEntity.status(201).body(ApiResponse.ok(stageView(stage)));
    }
    @PatchMapping("/stages/{id}")
    @Operation(summary = "무대 수정", tags = "관리자 · 무대")
    @Transactional
    public ApiResponse<Map<String, Object>> editStage(@PathVariable long id, @RequestBody StageInput input) {
        var s = stages.findById(id).orElseThrow(() -> missing("무대"));
        access.festival(s.getFestival().getId());
        EnglishText.checkLength(input.nameEn(), 40, "무대 이름");
        s.edit(input.name(), input.nameEn(), input.description(), input.displayOrder());
        return ApiResponse.ok(stageView(s));
    }
    @PatchMapping("/stages/{id}/entry-status")
    @Operation(summary = "무대 입장 상태 변경", tags = "관리자 · 무대")
    @Transactional
    public ApiResponse<Map<String, Object>> entry(@PathVariable long id, @RequestBody @Valid EntryInput input) {
        var s = stages.findById(id).orElseThrow(() -> missing("무대"));
        access.festival(s.getFestival().getId());
        s.entry(input.entryStatus());
        return ApiResponse.ok(stageView(s));
    }
    @DeleteMapping("/stages/{id}")
    @Operation(summary = "무대 삭제", tags = "관리자 · 무대")
    @Transactional
    public ResponseEntity<Void> deleteStage(@PathVariable long id) {
        var stage = stages.findById(id).orElseThrow(() -> missing("무대"));
        access.festival(stage.getFestival().getId());
        if (performances.existsByStageIdAndDeletedFalse(id))
            throw new ContractException(HttpStatus.CONFLICT,"ST01","연결된 공연이 있어 무대를 삭제할 수 없습니다.");
        stages.delete(stage);
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------ 내부

    private void setPin(MapTargetType type, long targetId, long festivalId, PinInput input) {
        if (input.xPercent() == null || input.yPercent() == null || input.xPercent().compareTo(BigDecimal.ZERO) < 0
                || input.xPercent().compareTo(BigDecimal.valueOf(100)) > 0 || input.yPercent().compareTo(BigDecimal.ZERO) < 0
                || input.yPercent().compareTo(BigDecimal.valueOf(100)) > 0) throw invalid();
        var current = pins.findByTargetTypeAndTargetId(type, targetId);
        if (current.isPresent()) current.get().move(input.xPercent(), input.yPercent());
        else {
            var floor = floorplans.findTopByFestivalIdOrderByIdDesc(festivalId)
                    .orElseThrow(() -> new ContractException(HttpStatus.NOT_FOUND,"M003","등록된 도면이 없습니다."));
            pins.save(MapPin.builder().floorplan(floor).targetType(type).targetId(targetId)
                    .xPercent(input.xPercent()).yPercent(input.yPercent()).build());
        }
    }
    private Map<String, Object> performanceView(Performance p) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("performanceId", p.getId()); view.put("festivalId", p.getFestival().getId()); view.put("stageId", p.getStage().getId());
        view.put("title", p.getTitle()); view.put("titleEn", p.getTitleEn()); view.put("type", p.getType());
        view.put("description", p.getDescription()); view.put("descriptionEn", p.getDescriptionEn());
        view.put("additionalDescription", p.getAdditionalDescription()); view.put("castMembers", p.getCastMembers()); view.put("setlist", p.getSetlist());
        view.put("startAt", ApiClock.offset(p.getStartAt())); view.put("endAt", ApiClock.offset(p.getEndAt())); view.put("displayOrder", p.getDisplayOrder());
        return view;
    }
    private Map<String, Object> boothView(Booth b) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("boothId", b.getId()); view.put("festivalId", b.getFestival().getId());
        view.put("name", b.getName()); view.put("nameEn", b.getNameEn());
        view.put("organizerType", b.getOrganizerType()); view.put("period", b.getPeriod());
        view.put("place", b.getPlace()); view.put("placeEn", b.getPlaceEn());
        view.put("description", b.getDescription()); view.put("descriptionEn", b.getDescriptionEn());
        view.put("operatingHours", b.getOperatingHours());
        view.put("waitingEnabled", b.isWaitingEnabled()); view.put("acceptingStatus", b.getAcceptingStatus());
        view.put("pin", pins.findByTargetTypeAndTargetId(MapTargetType.BOOTH, b.getId())
                .map(p -> Map.of("xPercent", p.getXPercent(), "yPercent", p.getYPercent())).orElse(null));
        return view;
    }
    private Map<String, Object> facilityView(Facility f) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("facilityId", f.getId()); view.put("festivalId", f.getFestival().getId()); view.put("type", f.getType());
        view.put("name", f.getName()); view.put("nameEn", f.getNameEn()); view.put("description", f.getDescription());
        view.put("place", f.getPlace()); view.put("placeEn", f.getPlaceEn());
        view.put("operatingHours", f.getOperatingHours());
        view.put("pin", pins.findByTargetTypeAndTargetId(MapTargetType.FACILITY, f.getId())
                .map(p -> Map.of("xPercent", p.getXPercent(), "yPercent", p.getYPercent())).orElse(null));
        return view;
    }
    private Map<String, Object> noticeView(Notice n) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("noticeId", n.getId()); view.put("festivalId", n.getFestival().getId());
        view.put("title", n.getTitle()); view.put("titleEn", n.getTitleEn());
        view.put("content", n.getContent()); view.put("contentEn", n.getContentEn());
        view.put("category", n.getCategory()); view.put("publishedAt", ApiClock.offset(n.getPublishedAt()));
        return view;
    }
    private Map<String, Object> stageView(Stage s) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("stageId", s.getId()); view.put("festivalId", s.getFestival().getId());
        view.put("name", s.getName()); view.put("nameEn", s.getNameEn());
        view.put("description", s.getDescription()); view.put("entryStatus", s.getEntryStatus()); view.put("displayOrder", s.getDisplayOrder());
        return view;
    }
    private void checkPerformanceEnglish(PerformanceInput input) {
        EnglishText.checkLength(input.titleEn(), 40, "공연 제목");
        EnglishText.checkLength(input.descriptionEn(), 1000, "공연 설명");
    }
    private void checkBoothEnglish(BoothInput input) {
        EnglishText.checkLength(input.nameEn(), 40, "부스 이름");
        EnglishText.checkLength(input.placeEn(), 60, "부스 장소");
        EnglishText.checkLength(input.descriptionEn(), 1000, "부스 설명");
    }
    private void checkFacilityEnglish(FacilityInput input) {
        EnglishText.checkLength(input.nameEn(), 40, "시설 이름");
        EnglishText.checkLength(input.placeEn(), 60, "시설 장소");
    }
    private void checkNoticeEnglish(NoticeInput input) {
        EnglishText.checkLength(input.titleEn(), 60, "공지 제목");
        EnglishText.checkLength(input.contentEn(), 2000, "공지 내용");
    }
    private LocalDateTime local(OffsetDateTime time) { return time.atZoneSameInstant(ZoneId.of("Asia/Seoul")).toLocalDateTime(); }
    private void checkTime(OffsetDateTime start, OffsetDateTime end) { if (!end.isAfter(start)) throw invalid(); }
    private String code() { return UUID.randomUUID().toString().replace("-", "").substring(0, 12); }
    private boolean blank(String value) { return value == null || value.isBlank(); }
    private ContractException invalid() { return new ContractException(HttpStatus.BAD_REQUEST,"C001","입력값을 확인해 주세요."); }
    private ContractException missing(String name) { return new ContractException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND",name + "을(를) 찾을 수 없습니다."); }
}
