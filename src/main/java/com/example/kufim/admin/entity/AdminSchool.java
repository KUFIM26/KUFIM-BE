package com.example.kufim.admin.entity;

import com.example.kufim.common.entity.BaseEntity;
import com.example.kufim.school.entity.School;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 학교 관리자의 담당 학교. */
@Entity
@Table(name = "admin_school", uniqueConstraints = {
        @UniqueConstraint(name = "uk_admin_school", columnNames = {"admin_account_id", "school_id"})})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AdminSchool extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "admin_account_id", nullable = false)
    @NotNull
    private AdminAccount adminAccount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    @NotNull
    private School school;
}
