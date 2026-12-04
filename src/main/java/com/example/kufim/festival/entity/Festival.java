package com.example.kufim.festival.entity;

import com.example.kufim.common.entity.BaseEntity;
import com.example.kufim.common.util.ApiClock;
import com.example.kufim.common.util.EnglishText;
import com.example.kufim.school.entity.School;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.Set;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 축제 데이터. API에서는 엔터티 대신 응답 객체를 씁니다.
 *
 * <p>진행 상태(예정·진행 중·종료)는 저장하지 않습니다. 운영진이 상태를 바꿔 주기를 기대하면
 * 축제가 끝나도 "진행 중"으로 남습니다. 기간과 현재 시각으로 계산하면 손댈 일이 없습니다.
 *
 * <p>공개 여부는 {@code isPublic} 한 값입니다. {@code everPublished}는 한 번 공개되면 다시
 * 내려가지 않는 표시로, 슬러그 변경을 막는 데 씁니다.
 */
@Entity
@Table(name = "festival", uniqueConstraints = {
        @UniqueConstraint(name = "uk_festival_slug", columnNames = {"school_id", "slug"})})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class Festival extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    @NotNull
    private School school;

    @Column(name = "slug", nullable = false, length = 40)
    @NotBlank
    @Size(max = 40)
    private String slug;

    @Column(name = "name", nullable = false, length = 100)
    @NotBlank
    @Size(max = 100)
    private String name;

    /** 영어 축제 이름. 번역 결과가 길면 비어 있을 수 있어 한국어 원문을 대신 보여 줍니다. */
    @Column(name = "name_en", length = 40)
    @Size(max = 40)
    private String nameEn;

    @Column(name = "description", nullable = true, columnDefinition = "TEXT")
    private String description;

    @Column(name = "location", length = 200)
    private String location;

    @Column(name = "start_at", nullable = false)
    @NotNull
    private LocalDateTime startAt;

    @Column(name = "end_at", nullable = false)
    @NotNull
    private LocalDateTime endAt;

    @Column(name = "is_public", nullable = false)
    @Builder.Default
    private boolean isPublic = false;

    @Column(name = "ever_published", nullable = false)
    @Builder.Default
    private boolean everPublished = false;

    @Column(name = "slogan", length = 200)
    @Size(max = 200)
    private String slogan;

    @Column(name = "slogan_en", length = 200)
    @Size(max = 200)
    private String sloganEn;

    @Column(name = "control_room_phone", length = 20)
    @Size(max = 20)
    private String controlRoomPhone;

    @Column(name = "logo_url", length = 500)
    @Size(max = 500)
    private String logoUrl;

    /** `#RRGGBB`. 없으면 프런트가 기본 색을 씁니다. */
    @Column(name = "primary_color", length = 7)
    @Size(max = 7)
    private String primaryColor;

    @Column(name = "hero_image_url", length = 500)
    @Size(max = 500)
    private String heroImageUrl;

    @Column(name = "features", nullable = false, length = 200)
    @NotBlank
    @Builder.Default
    private String features = Feature.ALL;

    public Set<Feature> featureSet() { return Feature.parse(features); }

    public boolean has(Feature feature) { return featureSet().contains(feature); }

    /** 종료된 축제는 읽기만 됩니다. 웨이팅 등록과 신고 접수는 거부합니다. */
    public boolean ended() { return ApiClock.now().isAfter(endAt); }

    /** 일괄 번역이 빈 영어 칸을 채울 때만 씁니다. */
    public void applyNameEn(String value) { this.nameEn = value; }
    public void applySloganEn(String value) { this.sloganEn = value; }

    /** 공개로 바꾸는 순간 everPublished가 올라가고 다시 내려가지 않습니다. */
    public void publish(boolean value) {
        this.isPublic = value;
        if (value) this.everPublished = true;
    }

    /** null인 값은 그대로 둡니다. 기간 검증과 슬러그 잠금은 호출하는 쪽에서 합니다. */
    public void edit(String slug, String name, String nameEn, String description, String location,
            LocalDateTime startAt, LocalDateTime endAt, String slogan, String sloganEn,
            String controlRoomPhone, String logoUrl, String primaryColor, String heroImageUrl, String features) {
        if (slug != null) this.slug = slug;
        if (name != null) this.name = name;
        this.nameEn = EnglishText.apply(this.nameEn, nameEn);
        if (description != null) this.description = description;
        if (location != null) this.location = location;
        if (startAt != null) this.startAt = startAt;
        if (endAt != null) this.endAt = endAt;
        if (slogan != null) this.slogan = slogan.isBlank() ? null : slogan;
        this.sloganEn = EnglishText.apply(this.sloganEn, sloganEn);
        if (controlRoomPhone != null) this.controlRoomPhone = controlRoomPhone.isBlank() ? null : controlRoomPhone.trim();
        if (logoUrl != null) this.logoUrl = logoUrl.isBlank() ? null : logoUrl.trim();
        if (primaryColor != null) this.primaryColor = primaryColor.isBlank() ? null : primaryColor.trim();
        if (heroImageUrl != null) this.heroImageUrl = heroImageUrl.isBlank() ? null : heroImageUrl.trim();
        if (features != null) this.features = features;
    }
}
