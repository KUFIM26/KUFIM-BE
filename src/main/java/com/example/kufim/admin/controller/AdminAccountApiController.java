package com.example.kufim.admin.controller;

import com.example.kufim.admin.entity.AdminAccount;
import com.example.kufim.admin.entity.AdminBooth;
import com.example.kufim.admin.entity.AdminFestival;
import com.example.kufim.admin.entity.AdminRole;
import com.example.kufim.admin.entity.AdminSchool;
import com.example.kufim.admin.repository.AdminAccountRepository;
import com.example.kufim.admin.repository.AdminBoothRepository;
import com.example.kufim.admin.repository.AdminFestivalRepository;
import com.example.kufim.admin.repository.AdminSchoolRepository;
import com.example.kufim.booth.repository.BoothRepository;
import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.festival.repository.FestivalRepository;
import com.example.kufim.school.repository.SchoolRepository;
import com.example.kufim.security.AdminAccess;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * 관리자 계정 관리.
 *
 * <p>누가 누구를 만들 수 있는지는 "내 범위 안의 아래 단계"로 정해집니다. 학교 관리자는 자기 학교
 * 축제의 축제 관리자와 부스 담당자를 만들 수 있고, 다른 학교의 계정은 보이지도 않습니다. 범위를
 * 벗어난 역할이나 배정을 요청하면 403 {@code A006}입니다.
 *
 * <p>비밀번호는 만들 때 함께 받습니다. 예전에는 임시값으로 만들고 비활성으로 두었다가 따로
 * 재설정해야 해서, 계정을 만든 사람이 두 단계를 기억하고 있어야 했습니다.
 */
@RestController
@RequestMapping("/api/v1/admin/accounts")
@RequiredArgsConstructor
public class AdminAccountApiController {
    private static final int MIN_PASSWORD = 12;

    private final AdminAccess access;
    private final AdminAccountRepository accounts;
    private final AdminBoothRepository boothAssignments;
    private final AdminSchoolRepository schoolAssignments;
    private final AdminFestivalRepository festivalAssignments;
    private final BoothRepository booths;
    private final SchoolRepository schools;
    private final FestivalRepository festivals;
    private final PasswordEncoder passwords;

    public record Create(@NotBlank String loginId, @NotBlank String name, @NotNull AdminRole role,
            @NotBlank String password, List<Long> managedSchoolIds, List<Long> managedFestivalIds,
            List<Long> managedBoothIds) {}
    public record Change(String name, AdminRole role, Boolean active, List<Long> managedSchoolIds,
            List<Long> managedFestivalIds, List<Long> managedBoothIds) {}
    public record PasswordReset(@NotBlank String newPassword) {}

    @GetMapping
    @Operation(summary = "관리자 계정 목록", description = "내가 관리할 수 있는 계정만 돌려줍니다.", tags = "관리자 · 계정")
    @Transactional(readOnly = true)
    public ApiResponse<List<Map<String, Object>>> list() {
        var actor = requireManager();
        return ApiResponse.ok(accounts.findAll().stream()
                .filter(target -> manageable(actor, target)).map(this::view).toList());
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ApiResponse<Map<String, Object>> one(@PathVariable long id) {
        return ApiResponse.ok(view(requireManageable(id)));
    }

    @PostMapping
    @Operation(summary = "관리자 계정 등록", description = "비밀번호를 함께 주면 바로 쓸 수 있는 상태로 만들어집니다.", tags = "관리자 · 계정")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(@RequestBody @Valid Create input) {
        var actor = requireManager();
        requireRole(actor, input.role());
        if (accounts.findByLoginId(input.loginId()).isPresent()) throw invalid("이미 사용 중인 로그인 ID입니다.");
        if (input.password().length() < MIN_PASSWORD) throw invalid("비밀번호는 12자 이상이어야 합니다.");
        var account = accounts.save(AdminAccount.builder().loginId(input.loginId().trim()).name(input.name().trim())
                .role(input.role()).passwordHash(passwords.encode(input.password())).active(true).build());
        assign(actor, account, input.managedSchoolIds(), input.managedFestivalIds(), input.managedBoothIds());
        return ResponseEntity.status(201).body(ApiResponse.ok(view(account)));
    }

    @PatchMapping("/{id}")
    @Operation(summary = "관리자 계정 수정", tags = "관리자 · 계정")
    @Transactional
    public ApiResponse<Map<String, Object>> change(@PathVariable long id, @RequestBody Change input) {
        var actor = requireManager();
        var account = requireManageable(id);
        if (input.role() != null) requireRole(actor, input.role());
        account.change(input.name() == null ? null : input.name().trim(), input.role(), input.active());
        if (input.role() != null || input.active() != null) account.forceLogout();
        boolean reassign = input.managedSchoolIds() != null || input.managedFestivalIds() != null
                || input.managedBoothIds() != null;
        if (reassign) {
            schoolAssignments.deleteByAdminAccountId(id);
            festivalAssignments.deleteByAdminAccountId(id);
            boothAssignments.deleteByAdminAccountId(id);
            schoolAssignments.flush();
            festivalAssignments.flush();
            boothAssignments.flush();
            assign(actor, account, input.managedSchoolIds(), input.managedFestivalIds(), input.managedBoothIds());
        }
        return ApiResponse.ok(view(account));
    }

    @PostMapping("/{id}/reset-password")
    @Transactional
    public ResponseEntity<Void> reset(@PathVariable long id, @RequestBody @Valid PasswordReset input) {
        var account = requireManageable(id);
        if (input.newPassword().length() < MIN_PASSWORD) throw invalid("비밀번호는 12자 이상이어야 합니다.");
        account.resetPassword(passwords.encode(input.newPassword()));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/force-logout")
    @Transactional
    public ResponseEntity<Void> forceLogout(@PathVariable long id) {
        requireManageable(id).forceLogout();
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "관리자 계정 비활성화", description = "기록을 남기기 위해 지우지 않고 끕니다.", tags = "관리자 · 계정")
    @Transactional
    public ResponseEntity<Void> deactivate(@PathVariable long id) {
        var account = requireManageable(id);
        account.change(null, null, false);
        account.forceLogout();
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------ 범위 규칙

    /**
     * 이 계정을 관리할 수 있는가.
     *
     * <p>자기 자신은 범위 밖입니다. 자기 역할을 올리거나 자기를 끄는 길을 열어 두지 않습니다.
     */
    private boolean manageable(AdminAccount actor, AdminAccount target) {
        if (actor.getRole() == AdminRole.SUPER_ADMIN) return !actor.getId().equals(target.getId());
        if (actor.getId().equals(target.getId())) return false;
        return switch (target.getRole()) {
            case SUPER_ADMIN, SCHOOL_ADMIN -> false;
            case FESTIVAL_ADMIN -> actor.getRole() == AdminRole.SCHOOL_ADMIN
                    && festivalAssignments.findByAdminAccountId(target.getId()).stream()
                            .allMatch(a -> access.canFestival(actor, a.getFestival().getId()))
                    && !festivalAssignments.findByAdminAccountId(target.getId()).isEmpty();
            case BOOTH_ADMIN -> (actor.getRole() == AdminRole.SCHOOL_ADMIN || actor.getRole() == AdminRole.FESTIVAL_ADMIN)
                    && !boothAssignments.findByAdminAccountId(target.getId()).isEmpty()
                    && boothAssignments.findByAdminAccountId(target.getId()).stream()
                            .allMatch(a -> access.canFestival(actor, a.getBooth().getFestival().getId()));
        };
    }

    /**
     * 계정 관리 화면 자체에 들어올 수 있는가.
     *
     * <p>부스 담당자는 어떤 계정도 관리하지 않습니다. 걸러진 빈 목록을 돌려주면 "계정이 하나도
     * 없다"로 읽혀 화면이 빈 표를 그리므로, 들어오는 단계에서 막습니다.
     */
    private AdminAccount requireManager() {
        var actor = access.current();
        if (actor.getRole() == AdminRole.BOOTH_ADMIN)
            throw new ContractException(HttpStatus.FORBIDDEN, "A003", "계정을 관리할 권한이 없습니다.");
        return actor;
    }

    private AdminAccount requireManageable(long id) {
        var actor = requireManager();
        var target = accounts.findById(id).orElseThrow(this::missing);
        if (!manageable(actor, target)) throw outOfScope();
        return target;
    }

    /** 만들거나 바꿀 수 있는 역할인지. 자기와 같은 단계 이상은 만들 수 없습니다. */
    private void requireRole(AdminAccount actor, AdminRole role) {
        boolean allowed = switch (actor.getRole()) {
            case SUPER_ADMIN -> true;
            case SCHOOL_ADMIN -> role == AdminRole.FESTIVAL_ADMIN || role == AdminRole.BOOTH_ADMIN;
            case FESTIVAL_ADMIN -> role == AdminRole.BOOTH_ADMIN;
            case BOOTH_ADMIN -> false;
        };
        if (!allowed) throw outOfScope();
    }

    private void assign(AdminAccount actor, AdminAccount account, List<Long> schoolIds, List<Long> festivalIds,
            List<Long> boothIds) {
        if (account.getRole() == AdminRole.SCHOOL_ADMIN) {
            for (long schoolId : unique(schoolIds)) {
                if (!access.canSchool(actor, schoolId)) throw outOfScope();
                var school = schools.findById(schoolId).orElseThrow(() -> invalid("학교를 찾을 수 없습니다."));
                schoolAssignments.save(AdminSchool.builder().adminAccount(account).school(school).build());
            }
        } else if (account.getRole() == AdminRole.FESTIVAL_ADMIN) {
            for (long festivalId : unique(festivalIds)) {
                if (!access.canFestival(actor, festivalId)) throw outOfScope();
                var festival = festivals.findById(festivalId).orElseThrow(() -> invalid("축제를 찾을 수 없습니다."));
                festivalAssignments.save(AdminFestival.builder().adminAccount(account).festival(festival).build());
            }
        } else if (account.getRole() == AdminRole.BOOTH_ADMIN) {
            for (long boothId : unique(boothIds)) {
                var booth = booths.findByIdAndDeletedFalse(boothId).orElseThrow(() -> invalid("부스를 찾을 수 없습니다."));
                if (!access.canFestival(actor, booth.getFestival().getId())) throw outOfScope();
                boothAssignments.save(AdminBooth.builder().adminAccount(account).booth(booth).build());
            }
        }
        // 총괄 관리자는 전체가 범위라 배정을 두지 않습니다.
    }

    private Collection<Long> unique(List<Long> ids) {
        return ids == null ? List.of() : new LinkedHashSet<>(ids);
    }

    private Map<String, Object> view(AdminAccount account) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("accountId", account.getId());
        result.put("loginId", account.getLoginId());
        result.put("name", account.getName());
        result.put("role", account.getRole());
        result.put("active", account.isActive());
        result.put("managedSchoolIds", schoolAssignments.findByAdminAccountId(account.getId()).stream()
                .map(a -> a.getSchool().getId()).toList());
        result.put("managedFestivalIds", festivalAssignments.findByAdminAccountId(account.getId()).stream()
                .map(a -> a.getFestival().getId()).toList());
        result.put("managedBoothIds", boothAssignments.findByAdminAccountId(account.getId()).stream()
                .map(a -> a.getBooth().getId()).toList());
        return result;
    }

    private ContractException outOfScope() {
        return new ContractException(HttpStatus.FORBIDDEN, "A006", "관리할 수 없는 계정 또는 배정입니다.");
    }
    private ContractException missing() {
        return new ContractException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "계정을 찾을 수 없습니다.");
    }
    private ContractException invalid(String message) {
        return new ContractException(HttpStatus.BAD_REQUEST, "C001", message);
    }
}
