package com.example.kufim.admin.entity;

/**
 * 관리자 권한. 위에서 아래로 범위가 좁아집니다.
 *
 * <ul>
 *   <li>{@code SUPER_ADMIN} — 전체. 학교를 만들고 지웁니다.</li>
 *   <li>{@code SCHOOL_ADMIN} — 배정된 학교. 그 학교의 축제를 만들고 공개합니다.</li>
 *   <li>{@code FESTIVAL_ADMIN} — 배정된 축제의 콘텐츠.</li>
 *   <li>{@code BOOTH_ADMIN} — 배정된 부스의 웨이팅.</li>
 * </ul>
 */
public enum AdminRole {
    SUPER_ADMIN, SCHOOL_ADMIN, FESTIVAL_ADMIN, BOOTH_ADMIN
}
