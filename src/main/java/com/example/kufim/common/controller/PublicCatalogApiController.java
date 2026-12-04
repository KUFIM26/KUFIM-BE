package com.example.kufim.common.controller;

import com.example.kufim.booth.entity.*;
import com.example.kufim.booth.repository.BoothRepository;
import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.common.util.ApiClock;
import com.example.kufim.facility.entity.*;
import com.example.kufim.facility.repository.FacilityRepository;
import com.example.kufim.festival.entity.Feature;
import com.example.kufim.festival.entity.Festival;
import com.example.kufim.festival.repository.FestivalRepository;
import com.example.kufim.festival.service.FestivalAccess;
import com.example.kufim.festival.service.FestivalViews;
import com.example.kufim.map.entity.*;
import com.example.kufim.map.repository.MapFloorplanRepository;
import com.example.kufim.map.repository.MapPinRepository;
import com.example.kufim.notice.entity.*;
import com.example.kufim.notice.repository.NoticeRepository;
import com.example.kufim.notification.repository.NotificationReadRepository;
import com.example.kufim.notification.repository.NotificationRepository;
import com.example.kufim.performance.entity.*;
import com.example.kufim.performance.repository.PerformanceRepository;
import com.example.kufim.school.repository.SchoolRepository;
import com.example.kufim.stage.entity.Stage;
import com.example.kufim.stage.controller.CongestionApiController;
import com.example.kufim.stage.repository.StageRepository;
import com.example.kufim.stage.repository.StageZoneRepository;
import com.example.kufim.waiting.entity.WaitingStatus;
import com.example.kufim.waiting.repository.WaitingRepository;
import com.example.kufim.waiting.service.ClientToken;
import com.example.kufim.waiting.service.WaitingWorkflowService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * 방문자용 조회 API.
 *
 * <p>목록은 모두 <code>/festivals/{festivalId}/...</code> 아래에 있습니다. 축제가 하나뿐이라고
 * 보고 "ID가 가장 큰 축제"를 쓰던 방식은 축제를 하나 더 만들면 모든 화면이 섞여 버립니다.
 *
 * <p>ID로 하나를 집어 오는 경로(<code>/booths/{id}</code> 등)는 그대로 둡니다. ID만으로 축제가
 * 정해지므로 경로에 축제를 또 적을 필요가 없고, 이미 공유된 링크도 살아 있습니다. 대신 그 대상이
 * 비공개 축제에 속하면 404로 돌려줍니다.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PublicCatalogApiController {
    private final SchoolRepository schools;
    private final FestivalRepository festivals;
    private final FestivalAccess festivalAccess;
    private final FestivalViews views;
    private final PerformanceRepository performances;
    private final BoothRepository booths;
    private final FacilityRepository facilities;
    private final StageRepository stages;
    private final StageZoneRepository stageZones;
    private final MapFloorplanRepository floorplans;
    private final MapPinRepository pins;
    private final NoticeRepository notices;
    private final NotificationRepository notifications;
    private final NotificationReadRepository reads;
    private final WaitingRepository waitings;
    private final WaitingWorkflowService waitingWorkflow;

    // ------------------------------------------------------------ 학교와 축제

    @GetMapping("/festivals")
    public ApiResponse<List<Map<String, Object>>> festivals() {
        return ApiResponse.ok(festivals.findByIsPublicTrueOrderByStartAtDesc().stream().map(views::summary).toList());
    }

    @GetMapping("/schools/{schoolSlug}")
    public ApiResponse<Map<String, Object>> school(@PathVariable String schoolSlug) {
        return ApiResponse.ok(views.school(schools.findBySlug(schoolSlug).orElseThrow(() -> missing("학교"))));
    }

    @GetMapping("/schools/{schoolSlug}/festivals")
    public ApiResponse<List<Map<String, Object>>> schoolFestivals(@PathVariable String schoolSlug) {
        var school = schools.findBySlug(schoolSlug).orElseThrow(() -> missing("학교"));
        return ApiResponse.ok(festivals.findBySchoolIdAndIsPublicTrueOrderByStartAtDesc(school.getId())
                .stream().map(views::summary).toList());
    }

    @GetMapping("/schools/{schoolSlug}/festivals/{festivalSlug}")
    public ApiResponse<Map<String, Object>> festivalBySlug(@PathVariable String schoolSlug, @PathVariable String festivalSlug) {
        var school = schools.findBySlug(schoolSlug).orElseThrow(FestivalAccess::notFound);
        var festival = festivals.findBySchoolIdAndSlug(school.getId(), festivalSlug).orElseThrow(FestivalAccess::notFound);
        // 비공개 축제는 권한이 있는 관리자에게만 보입니다. 권한이 없으면 403이 아니라 404입니다.
        if (!festival.isPublic() && !festivalAccess.visitorVisible(festival.getId())) throw FestivalAccess.notFound();
        return ApiResponse.ok(views.detail(festival));
    }

    // ------------------------------------------------------------ 축제 콘텐츠 목록

    @GetMapping("/festivals/{festivalId}/performances")
    public ApiResponse<List<Map<String, Object>>> performances(@PathVariable long festivalId,
            @RequestParam(required = false) LocalDate date,
            @RequestParam(required = false) Long stageId, @RequestParam(required = false) PerformanceType type) {
        festivalAccess.visitor(festivalId);
        return ApiResponse.ok(performances.findAllByFestivalIdAndDeletedFalseOrderByStartAtAsc(festivalId).stream()
                .filter(p -> date == null || p.getStartAt().toLocalDate().equals(date))
                .filter(p -> stageId == null || p.getStage().getId().equals(stageId))
                .filter(p -> type == null || p.getType() == type).map(p -> performanceView(p, false)).toList());
    }

    @GetMapping("/festivals/{festivalId}/performances/now")
    public ApiResponse<Map<String, Object>> now(@PathVariable long festivalId, @RequestParam(required = false) Long stageId) {
        festivalAccess.visitor(festivalId);
        LocalDateTime now = ApiClock.now();
        var all = performances.findAllByFestivalIdAndDeletedFalseOrderByStartAtAsc(festivalId);
        var stageRows = stages.findAllByFestivalIdOrderByDisplayOrderAscIdAsc(festivalId).stream()
                .filter(s -> stageId == null || s.getId().equals(stageId)).map(s -> {
            var forStage = all.stream().filter(p -> p.getStage().getId().equals(s.getId())).toList();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("stageId", s.getId());
            row.put("current", forStage.stream().filter(p -> !p.getStartAt().isAfter(now) && p.getEndAt().isAfter(now))
                    .findFirst().map(p -> performanceView(p, false)).orElse(null));
            row.put("next", forStage.stream().filter(p -> p.getStartAt().isAfter(now)).findFirst()
                    .map(p -> performanceView(p, false)).orElse(null));
            return row;
        }).toList();
        return ApiResponse.ok(Map.of("serverTime", ApiClock.offset(now), "stages", stageRows));
    }

    @GetMapping("/festivals/{festivalId}/booths")
    public ApiResponse<List<Map<String, Object>>> booths(@PathVariable long festivalId,
            @RequestParam(required = false) BoothPeriod period,
            @RequestParam(required = false) OrganizerType organizerType, @RequestParam(defaultValue = "false") boolean waitingOnly,
            @RequestParam(required = false) String sort, @RequestParam(required = false) Integer limit) {
        var festival = festivalAccess.visitor(festivalId);
        if (limit != null && (limit < 1 || limit > 100)) throw invalid();
        boolean waitingUsed = festival.has(Feature.WAITING);
        var source = booths.findAllByFestivalIdAndDeletedFalseOrderByIdAsc(festivalId).stream()
                .filter(b -> period == null || b.getPeriod() == period)
                .filter(b -> organizerType == null || b.getOrganizerType() == organizerType)
                .filter(b -> !waitingOnly || waitingUsed && b.isWaitingEnabled())
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        // 부스별 대기 수와 핀을 한 번씩만 읽습니다(부스마다 조회하지 않음).
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : waitings.countWaitingByBooth()) counts.put((Long) row[0], (Long) row[1]);
        var pinMap = pinsOf(festivalId, MapTargetType.BOOTH);
        if (sort != null) {
            if (!sort.equals("popular")) throw invalid();
            source.removeIf(b -> b.getAcceptingStatus() == AcceptingStatus.CLOSED);
            source.sort(Comparator.<Booth>comparingLong(b -> counts.getOrDefault(b.getId(), 0L))
                    .reversed().thenComparingLong(Booth::getId));
        }
        return ApiResponse.ok(source.stream().limit(limit == null ? Long.MAX_VALUE : limit)
                .map(b -> boothView(b, counts.getOrDefault(b.getId(), 0L), pinMap.get(b.getId()), waitingUsed)).toList());
    }

    @GetMapping("/festivals/{festivalId}/facilities")
    public ApiResponse<List<Map<String, Object>>> facilities(@PathVariable long festivalId,
            @RequestParam(required = false) FacilityType type) {
        festivalAccess.visitor(festivalId);
        var pinMap = pinsOf(festivalId, MapTargetType.FACILITY);
        return ApiResponse.ok(facilities.findAllByFestivalIdAndDeletedFalseOrderByIdAsc(festivalId).stream()
                .filter(f -> type == null || f.getType() == type).map(f -> facilityView(f, pinMap.get(f.getId()))).toList());
    }

    @GetMapping("/festivals/{festivalId}/stages")
    public ApiResponse<List<Map<String, Object>>> stages(@PathVariable long festivalId) {
        var festival = festivalAccess.visitor(festivalId);
        // 혼잡도를 쓰지 않는 축제는 구역을 비워 보냅니다. 화면은 무대만 보여 주면 됩니다.
        var zonesByStage = festival.has(Feature.CONGESTION)
                ? stageZones.findActiveWithLatest().stream()
                        .filter(z -> z.getStage().getFestival().getId().equals(festivalId))
                        .collect(java.util.stream.Collectors.groupingBy(z -> z.getStage().getId(), LinkedHashMap::new,
                                java.util.stream.Collectors.mapping(z -> CongestionApiController.zoneView(z, false),
                                        java.util.stream.Collectors.toList())))
                : Map.<Long, List<Map<String, Object>>>of();
        var serverTime = ApiClock.offset(ApiClock.now());
        return ApiResponse.ok(stages.findAllByFestivalIdOrderByDisplayOrderAscIdAsc(festivalId).stream().map(s -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("stageId", s.getId()); row.put("name", s.getName()); row.put("nameEn", s.getNameEn());
            row.put("entryStatus", s.getEntryStatus());
            row.put("displayOrder", s.getDisplayOrder()); row.put("zones", zonesByStage.getOrDefault(s.getId(), List.of()));
            row.put("serverTime", serverTime);
            return row;
        }).toList());
    }

    @GetMapping("/festivals/{festivalId}/map")
    public ApiResponse<Map<String, Object>> map(@PathVariable long festivalId) {
        festivalAccess.visitor(festivalId);
        var f = floorplans.findTopByFestivalIdOrderByIdDesc(festivalId)
                .orElseThrow(() -> new ContractException(HttpStatus.NOT_FOUND,"M003","등록된 도면이 없습니다."));
        Map<String, Object> floorplan = new LinkedHashMap<>();
        floorplan.put("imageUrl", f.getImageUrl());
        // 글자만 영어로 바꾼 같은 크기의 도면. 없으면 프런트가 한국어 도면을 그대로 씁니다.
        floorplan.put("imageUrlEn", f.getImageUrlEn());
        floorplan.put("width", f.getWidth()); floorplan.put("height", f.getHeight());
        return ApiResponse.ok(Map.of("floorplan", floorplan));
    }

    @GetMapping("/festivals/{festivalId}/map/pins")
    public ApiResponse<List<Map<String, Object>>> pins(@PathVariable long festivalId,
            @RequestParam(required = false) MapTargetType targetType,
            @RequestParam(required = false) BoothPeriod period, @RequestParam(required = false) OrganizerType organizerType,
            @RequestParam(required = false) FacilityType facilityType) {
        festivalAccess.visitor(festivalId);
        var result = new ArrayList<Map<String, Object>>();
        var floorplan = floorplans.findTopByFestivalIdOrderByIdDesc(festivalId);
        if (floorplan.isEmpty()) return ApiResponse.ok(result);
        // 핀마다 대상을 조회하지 않도록 부스·시설·무대를 한 번씩 읽어 둡니다.
        var boothById = booths.findAllByFestivalIdAndDeletedFalseOrderByIdAsc(festivalId).stream()
                .collect(java.util.stream.Collectors.toMap(Booth::getId, b -> b));
        var facilityById = facilities.findAllByFestivalIdAndDeletedFalseOrderByIdAsc(festivalId).stream()
                .collect(java.util.stream.Collectors.toMap(Facility::getId, f -> f));
        var stageById = stages.findAllByFestivalIdOrderByDisplayOrderAscIdAsc(festivalId).stream()
                .collect(java.util.stream.Collectors.toMap(Stage::getId, s -> s));
        for (var pin : pins.findAllByFloorplanId(floorplan.get().getId())) {
            if (targetType != null && pin.getTargetType() != targetType) continue;
            if (pin.getTargetType() == MapTargetType.BOOTH) {
                var b = boothById.get(pin.getTargetId());
                if (b == null || period != null && b.getPeriod() != period || organizerType != null && b.getOrganizerType() != organizerType) continue;
                result.add(pinView(pin, b.getName(), b.getNameEn()));
            } else if (pin.getTargetType() == MapTargetType.FACILITY) {
                var f = facilityById.get(pin.getTargetId());
                if (f == null || facilityType != null && f.getType() != facilityType) continue;
                result.add(pinView(pin, f.getName(), f.getNameEn()));
            } else {
                var s = stageById.get(pin.getTargetId());
                if (s != null) result.add(pinView(pin, s.getName(), s.getNameEn()));
            }
        }
        return ApiResponse.ok(result);
    }

    @GetMapping("/festivals/{festivalId}/notices")
    public ApiResponse<List<Map<String, Object>>> notices(@PathVariable long festivalId,
            @RequestParam(required = false) NoticeCategory category,
            @RequestParam(defaultValue = "false") boolean urgentOnly,
            @RequestHeader(value = "X-Client-Token", required = false) String rawToken) {
        festivalAccess.visitor(festivalId);
        String token = rawToken == null ? null : ClientToken.require(rawToken);
        var list = notices.findAllByFestivalIdAndDeletedFalseAndPublishedAtLessThanEqualOrderByPublishedAtDesc(
                        festivalId, ApiClock.now()).stream()
                .filter(n -> category == null || n.getCategory() == category)
                .filter(n -> !urgentOnly || n.getCategory() == NoticeCategory.URGENT).toList();
        var unread = unreadOf(list, token);
        return ApiResponse.ok(list.stream().map(n -> noticeView(n, unread)).toList());
    }

    // ------------------------------------------------------------ ID로 하나 조회

    @GetMapping("/performances/{id}")
    public ApiResponse<Map<String, Object>> performance(@PathVariable long id) {
        var p = performances.findByIdAndDeletedFalse(id).orElseThrow(() -> missing("공연"));
        requireVisible(p.getFestival());
        return ApiResponse.ok(performanceView(p, true));
    }

    @GetMapping("/booths/{id}")
    public ApiResponse<Map<String, Object>> booth(@PathVariable long id) {
        var b = booths.findByIdAndDeletedFalse(id).orElseThrow(() -> new ContractException(HttpStatus.NOT_FOUND,"B001","부스를 찾을 수 없습니다."));
        var festival = requireVisible(b.getFestival());
        var result = boothView(b, festival.has(Feature.WAITING));
        result.put("description", b.getDescription());
        result.put("descriptionEn", b.getDescriptionEn());
        return ApiResponse.ok(result);
    }

    @GetMapping("/booths/code/{code}")
    public ApiResponse<Map<String, Object>> boothCode(@PathVariable String code,
            @RequestHeader(value = "X-Client-Token", required = false) String token) {
        var b = booths.findByBoothCodeAndDeletedFalse(code).orElseThrow(() -> new ContractException(HttpStatus.NOT_FOUND,"B002","유효하지 않은 QR 코드입니다."));
        var festival = requireVisible(b.getFestival());
        var result = boothView(b, festival.has(Feature.WAITING));
        // 인쇄된 QR에는 축제 구간이 없습니다. 프런트가 어느 축제의 화면으로 가야 할지 알려 줍니다.
        result.put("festivalId", festival.getId());
        result.put("schoolSlug", festival.getSchool().getSlug());
        result.put("festivalSlug", festival.getSlug());
        result.put("myActiveWaitingId", festival.has(Feature.WAITING)
                ? waitingWorkflow.status(b.getId(), token).get("myActiveWaitingId") : null);
        return ApiResponse.ok(result);
    }

    @GetMapping("/facilities/{id}")
    public ApiResponse<Map<String, Object>> facility(@PathVariable long id) {
        var f = facilities.findByIdAndDeletedFalse(id).orElseThrow(() -> missing("시설"));
        requireVisible(f.getFestival());
        return ApiResponse.ok(facilityView(f, pins.findByTargetTypeAndTargetId(MapTargetType.FACILITY, f.getId()).orElse(null)));
    }

    @GetMapping("/notices/{id}")
    public ApiResponse<Map<String, Object>> notice(@PathVariable long id,
            @RequestHeader(value = "X-Client-Token", required = false) String rawToken) {
        String token = rawToken == null ? null : ClientToken.require(rawToken);
        var n = notices.findByIdAndDeletedFalseAndPublishedAtLessThanEqual(id, ApiClock.now()).orElseThrow(() -> missing("공지"));
        requireVisible(n.getFestival());
        return ApiResponse.ok(noticeView(n, unreadOf(List.of(n), token)));
    }

    // ------------------------------------------------------------ 내부

    /** 비공개 축제의 콘텐츠는 방문자에게 없는 것과 같습니다. */
    private Festival requireVisible(Festival festival) {
        if (!festival.isPublic() && !festivalAccess.visitorVisible(festival.getId())) throw FestivalAccess.notFound();
        return festival;
    }

    private Map<String, Object> performanceView(Performance p, boolean detail) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("performanceId", p.getId()); result.put("title", p.getTitle()); result.put("titleEn", p.getTitleEn());
        result.put("type", p.getType()); result.put("stageId", p.getStage().getId());
        result.put("stageName", p.getStage().getName()); result.put("stageNameEn", p.getStage().getNameEn());
        result.put("place", p.getStage().getName());
        result.put("startAt", ApiClock.offset(p.getStartAt())); result.put("endAt", ApiClock.offset(p.getEndAt()));
        var now = ApiClock.now(); result.put("status", p.getEndAt().isBefore(now) ? "PAST" : p.getStartAt().isAfter(now) ? "NEXT" : "NOW");
        if (detail) {
            result.put("description", p.getDescription()); result.put("descriptionEn", p.getDescriptionEn());
            result.put("additionalDescription", p.getAdditionalDescription());
            result.put("castMembers", p.getCastMembers()); result.put("setlist", p.getSetlist());
        }
        return result;
    }
    private Map<String, Object> boothView(Booth b, boolean waitingUsed) {
        return boothView(b, waitings.countByBoothIdAndStatus(b.getId(), WaitingStatus.WAITING),
                pins.findByTargetTypeAndTargetId(MapTargetType.BOOTH, b.getId()).orElse(null), waitingUsed);
    }
    /** 목록 화면에서 대기 팀 수·예상 시간을 함께 보여 주도록 포함합니다(웨이팅을 쓰지 않으면 null). */
    private Map<String, Object> boothView(Booth b, long waitingCount, MapPin pin, boolean waitingUsed) {
        boolean waiting = waitingUsed && b.isWaitingEnabled();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("boothId", b.getId()); result.put("name", b.getName()); result.put("nameEn", b.getNameEn());
        result.put("organizerType", b.getOrganizerType()); result.put("period", b.getPeriod());
        result.put("place", b.getPlace()); result.put("placeEn", b.getPlaceEn());
        result.put("operatingHours", b.getOperatingHours());
        result.put("waitingEnabled", waiting); result.put("waitingStatus", waiting ? b.getAcceptingStatus().name() : "DISABLED");
        result.put("waitingTeamCount", waiting ? waitingCount : null);
        result.put("estimatedWaitMinutes", waiting ? waitingCount * b.getEstimateMinutesPerTeam() : null);
        result.put("pin", pinPosition(pin));
        return result;
    }
    private Map<String, Object> facilityView(Facility f, MapPin pin) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("facilityId", f.getId()); result.put("type", f.getType());
        result.put("name", f.getName()); result.put("nameEn", f.getNameEn());
        result.put("description", f.getDescription());
        result.put("place", f.getPlace()); result.put("placeEn", f.getPlaceEn());
        result.put("operatingHours", f.getOperatingHours());
        result.put("pin", pinPosition(pin));
        return result;
    }
    private Map<String, Object> pinPosition(MapPin p) {
        return p == null ? null : Map.of("xPercent", p.getXPercent(), "yPercent", p.getYPercent());
    }
    private Map<Long, MapPin> pinsOf(long festivalId, MapTargetType type) {
        Map<Long, MapPin> result = new HashMap<>();
        var floorplan = floorplans.findTopByFestivalIdOrderByIdDesc(festivalId);
        if (floorplan.isEmpty()) return result;
        for (var p : pins.findAllByFloorplanId(floorplan.get().getId()))
            if (p.getTargetType() == type) result.put(p.getTargetId(), p);
        return result;
    }
    /** 공지별 읽음 여부를 두 번의 조회로 구합니다. 토큰이 없으면 null. */
    private Map<Long, Boolean> unreadOf(List<Notice> list, String token) {
        if (token == null || list.isEmpty()) return null;
        var notificationByNotice = notifications.findByNoticeIdIn(list.stream().map(Notice::getId).toList()).stream()
                .collect(java.util.stream.Collectors.toMap(a -> a.getNotice().getId(), a -> a.getId(), (x, y) -> x));
        var read = notificationByNotice.isEmpty() ? java.util.Set.<Long>of()
                : reads.findByClientTokenAndNotificationIdIn(token, notificationByNotice.values()).stream()
                        .map(r -> r.getNotification().getId()).collect(java.util.stream.Collectors.toSet());
        Map<Long, Boolean> result = new HashMap<>();
        for (var n : list) {
            Long notificationId = notificationByNotice.get(n.getId());
            result.put(n.getId(), notificationId != null && !read.contains(notificationId));
        }
        return result;
    }
    private Map<String, Object> pinView(MapPin p, String name, String nameEn) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pinId", p.getId()); result.put("targetType", p.getTargetType()); result.put("targetId", p.getTargetId());
        result.put("name", name); result.put("nameEn", nameEn);
        result.put("xPercent", p.getXPercent()); result.put("yPercent", p.getYPercent());
        return result;
    }
    private Map<String, Object> noticeView(Notice n, Map<Long, Boolean> unread) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("noticeId", n.getId()); result.put("title", n.getTitle()); result.put("titleEn", n.getTitleEn());
        result.put("content", n.getContent()); result.put("contentEn", n.getContentEn());
        result.put("category", n.getCategory()); result.put("publishedAt", ApiClock.offset(n.getPublishedAt()));
        result.put("unread", unread == null ? null : unread.getOrDefault(n.getId(), false));
        return result;
    }
    private ContractException missing(String what) { return new ContractException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND",what + "을(를) 찾을 수 없습니다."); }
    private ContractException invalid() { return new ContractException(HttpStatus.BAD_REQUEST,"C001","입력값을 확인해 주세요."); }
}
