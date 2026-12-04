package com.example.kufim.festival.service;

import com.example.kufim.booth.entity.AcceptingStatus;
import com.example.kufim.booth.repository.BoothRepository;
import com.example.kufim.common.util.ApiClock;
import com.example.kufim.festival.entity.Feature;
import com.example.kufim.festival.entity.Festival;
import com.example.kufim.performance.repository.PerformanceRepository;
import com.example.kufim.report.repository.ReportRepository;
import com.example.kufim.school.entity.School;
import com.example.kufim.stage.repository.StageRepository;
import com.example.kufim.waiting.repository.WaitingRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 학교·축제 응답을 한곳에서 만듭니다.
 *
 * <p>방문자용과 관리자용이 거의 같은 모양이어서, 서로 다른 컨트롤러에서 따로 만들면
 * 한쪽에만 필드가 빠지는 일이 생깁니다. 차이는 관리자용에만 붙는 두 필드뿐입니다.
 *
 * <p>값이 {@code null}인 키도 반드시 내려보내므로 {@code Map.of}가 아니라
 * {@link LinkedHashMap}을 씁니다.
 */
@Service
@RequiredArgsConstructor
public class FestivalViews {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final BoothRepository booths;
    private final PerformanceRepository performances;
    private final StageRepository stages;
    private final WaitingRepository waitings;
    private final ReportRepository reports;

    public Map<String, Object> school(School school) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("schoolId", school.getId());
        view.put("slug", school.getSlug());
        view.put("name", school.getName());
        view.put("nameEn", school.getNameEn());
        view.put("logoUrl", school.getLogoUrl());
        return view;
    }

    /** 목록용. 축제를 고르는 화면에 필요한 것만 담습니다. */
    public Map<String, Object> summary(Festival festival) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("festivalId", festival.getId());
        view.put("slug", festival.getSlug());
        view.put("school", school(festival.getSchool()));
        view.put("name", festival.getName());
        view.put("nameEn", festival.getNameEn());
        view.put("location", festival.getLocation());
        view.put("startAt", ApiClock.offset(festival.getStartAt()));
        view.put("endAt", ApiClock.offset(festival.getEndAt()));
        view.put("isPublic", festival.isPublic());
        view.put("slogan", festival.getSlogan());
        view.put("sloganEn", festival.getSloganEn());
        view.put("logoUrl", festival.getLogoUrl());
        view.put("primaryColor", festival.getPrimaryColor());
        view.put("heroImageUrl", festival.getHeroImageUrl());
        return view;
    }

    /** 단건 조회용. 축제 화면 전체가 쓰는 값입니다. */
    public Map<String, Object> detail(Festival festival) {
        Map<String, Object> view = summary(festival);
        view.put("description", festival.getDescription());
        view.put("controlRoomPhone", festival.getControlRoomPhone());
        view.put("features", List.copyOf(festival.featureSet()));
        view.put("serverTime", ApiClock.offset(ApiClock.now()));
        view.put("summary", counts(festival));
        return view;
    }

    /** 관리자용. 비공개 축제도 보이므로 공개 이력과 "실제 축제" 여부를 함께 줍니다. */
    public Map<String, Object> admin(Festival festival) {
        Map<String, Object> view = detail(festival);
        view.put("everPublished", festival.isEverPublished());
        view.put("realFestival", real(festival));
        return view;
    }

    /**
     * 실수로 지우면 안 되는 축제인지. 공개된 적이 있거나 방문자 기록이 하나라도 있으면 참입니다.
     * 삭제할 때 이름을 직접 입력받는 기준으로 씁니다.
     */
    public boolean real(Festival festival) {
        return festival.isEverPublished()
                || waitings.existsByBoothFestivalId(festival.getId())
                || reports.existsByFestivalId(festival.getId());
    }

    private Map<String, Object> counts(Festival festival) {
        var now = ApiClock.now();
        var today = LocalDate.now(KST);
        boolean running = !now.isBefore(festival.getStartAt()) && !now.isAfter(festival.getEndAt());
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("operatingBoothCount", running
                ? booths.findAllByFestivalIdAndDeletedFalseOrderByIdAsc(festival.getId()).stream()
                        .filter(b -> b.getAcceptingStatus() != AcceptingStatus.CLOSED).count()
                : 0L);
        summary.put("todayPerformanceCount", performances
                .findAllByFestivalIdAndDeletedFalseOrderByStartAtAsc(festival.getId()).stream()
                .filter(p -> p.getStartAt().toLocalDate().equals(today)).count());
        summary.put("stageEntrySummary", stages.findAllByFestivalIdOrderByDisplayOrderAscIdAsc(festival.getId()).stream()
                .map(s -> Map.of("stageId", s.getId(), "entryStatus", s.getEntryStatus())).toList());
        return summary;
    }

    /** 축제에서 그 기능을 쓰는지. 방문자 응답에서 꺼진 기능을 숨길 때 씁니다. */
    public boolean uses(Festival festival, Feature feature) { return festival.has(feature); }
}
