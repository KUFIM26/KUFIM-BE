package com.example.kufim.map.controller;

import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.common.util.EnglishText;
import com.example.kufim.festival.service.FestivalAccess;
import com.example.kufim.map.entity.MapFloorplan;
import com.example.kufim.map.repository.MapFloorplanRepository;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 축제 지도 도면. 축제당 하나이므로 단수 경로입니다.
 *
 * <p>목록을 두고 "가장 ID가 큰 것"을 쓰던 방식은 교체할 때마다 쓰이지 않는 행이 쌓이고, 어느
 * 것이 지금 쓰이는 도면인지 조회 쪽 구현을 봐야 알 수 있었습니다. PUT 하나로 없으면 만들고
 * 있으면 바꿉니다.
 */
@RestController
@RequestMapping("/api/v1/admin/festivals/{festivalId}/map/floorplan")
@RequiredArgsConstructor
public class AdminFloorplanApiController {
    private final FestivalAccess festivalAccess;
    private final MapFloorplanRepository floorplans;

    // imageUrlEn은 글자만 영어로 바꾼 같은 크기의 도면입니다. 핀 좌표는 퍼센트라 한국어 도면과 공유합니다.
    public record FloorplanInput(@NotBlank @Size(max = 500) String imageUrl,
            @Size(max = 500) String imageUrlEn, @Min(1) int width, @Min(1) int height) {}

    public record FloorplanView(long floorplanId, long festivalId, String imageUrl, String imageUrlEn, int width, int height) {
        static FloorplanView from(MapFloorplan floorplan) {
            return new FloorplanView(floorplan.getId(), floorplan.getFestival().getId(),
                    floorplan.getImageUrl(), floorplan.getImageUrlEn(), floorplan.getWidth(), floorplan.getHeight());
        }
    }

    @GetMapping
    @Transactional(readOnly = true)
    @Operation(summary = "지도 도면 조회", tags = "관리자 · 지도")
    public ApiResponse<FloorplanView> one(@PathVariable long festivalId) {
        festivalAccess.admin(festivalId);
        return ApiResponse.ok(FloorplanView.from(floorplans.findTopByFestivalIdOrderByIdDesc(festivalId)
                .orElseThrow(() -> new ContractException(HttpStatus.NOT_FOUND, "M003", "등록된 도면이 없습니다."))));
    }

    @PutMapping
    @Transactional
    @Operation(summary = "지도 도면 등록·교체",
            description = "없으면 만들고 있으면 바꿉니다. 핀은 퍼센트 좌표라 유지되므로 같은 범위를 담은 이미지로 교체해야 위치가 맞습니다.",
            tags = "관리자 · 지도")
    public ApiResponse<FloorplanView> put(@PathVariable long festivalId, @Valid @RequestBody FloorplanInput input) {
        var festival = festivalAccess.admin(festivalId);
        var existing = floorplans.findTopByFestivalIdOrderByIdDesc(festivalId);
        if (existing.isPresent()) {
            existing.get().replace(input.imageUrl().trim(), input.imageUrlEn(), input.width(), input.height());
            return ApiResponse.ok(FloorplanView.from(existing.get()));
        }
        var created = floorplans.save(MapFloorplan.builder().festival(festival)
                .imageUrl(input.imageUrl().trim()).imageUrlEn(EnglishText.of(input.imageUrlEn()))
                .width(input.width()).height(input.height()).build());
        return ApiResponse.ok(FloorplanView.from(created));
    }
}
