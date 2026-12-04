package com.example.kufim.school.entity;

import com.example.kufim.common.entity.BaseEntity;
import com.example.kufim.common.util.EnglishText;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 학교. 축제의 상위 단위입니다.
 *
 * <p>슬러그는 주소에 그대로 들어갑니다(<code>/konkuk/2026-fall</code>). 한 번이라도 공개된 축제를
 * 가진 학교는 슬러그를 바꿀 수 없습니다. 이미 인쇄된 QR과 공유된 링크가 끊기기 때문입니다.
 */
@Entity
@Table(name = "school")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class School extends BaseEntity {

    @Column(name = "slug", nullable = false, length = 40, unique = true)
    @NotBlank
    @Size(max = 40)
    private String slug;

    @Column(name = "name", nullable = false, length = 100)
    @NotBlank
    @Size(max = 100)
    private String name;

    @Column(name = "name_en", length = 100)
    @Size(max = 100)
    private String nameEn;

    @Column(name = "logo_url", length = 500)
    @Size(max = 500)
    private String logoUrl;

    /** 일괄 번역이 빈 영어 칸을 채울 때만 씁니다. */
    public void applyNameEn(String value) { this.nameEn = value; }

    /** null인 값은 그대로 둡니다. 슬러그 잠금은 호출하는 쪽에서 확인합니다. */
    public void edit(String slug, String name, String nameEn, String logoUrl) {
        if (slug != null) this.slug = slug;
        if (name != null) this.name = name;
        this.nameEn = EnglishText.apply(this.nameEn, nameEn);
        if (logoUrl != null) this.logoUrl = logoUrl.isBlank() ? null : logoUrl.trim();
    }
}
