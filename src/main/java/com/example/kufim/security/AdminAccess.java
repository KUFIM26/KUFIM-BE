package com.example.kufim.security;

import com.example.kufim.admin.entity.AdminAccount;
import com.example.kufim.admin.entity.AdminRole;
import com.example.kufim.admin.repository.AdminAccountRepository;
import com.example.kufim.admin.repository.AdminBoothRepository;
import com.example.kufim.admin.repository.AdminFestivalRepository;
import com.example.kufim.admin.repository.AdminSchoolRepository;
import com.example.kufim.booth.repository.BoothRepository;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.festival.entity.Festival;
import com.example.kufim.festival.repository.FestivalRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * 관리자의 담당 범위를 확인합니다.
 *
 * <p>권한은 네 단계이고 위 단계가 아래 단계를 포함합니다. 그래서 검사는 "이 축제를 만질 수
 * 있는가"처럼 대상 기준으로 묻고, 역할 이름을 직접 비교하는 곳은 이 클래스 안에만 둡니다.
 */
@Service
@RequiredArgsConstructor
public class AdminAccess {
    private final AdminAccountRepository accounts;
    private final AdminBoothRepository boothAssignments;
    private final AdminSchoolRepository schoolAssignments;
    private final AdminFestivalRepository festivalAssignments;
    private final FestivalRepository festivals;
    private final BoothRepository booths;
    private final HttpServletRequest request;

    public AdminAccount current() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal()))
            throw new ContractException(HttpStatus.UNAUTHORIZED, "A004", "관리자 세션이 필요합니다.");
        var account = accounts.findByLoginId(auth.getName()).filter(AdminAccount::isActive)
                .orElseThrow(() -> new ContractException(HttpStatus.UNAUTHORIZED, "A004", "관리자 세션이 만료되었습니다."));
        var session = request.getSession(false);
        if (session == null || !Integer.valueOf(account.getSessionVersion()).equals(session.getAttribute("adminSessionVersion")))
            throw new ContractException(HttpStatus.UNAUTHORIZED, "A004", "관리자 세션이 만료되었습니다.");
        return account;
    }

    /** 로그인만 확인합니다. 범위는 호출하는 쪽에서 거릅니다. */
    public AdminAccount loggedIn() { return current(); }

    public AdminAccount superAdmin() {
        var account = current();
        if (account.getRole() != AdminRole.SUPER_ADMIN)
            throw new ContractException(HttpStatus.FORBIDDEN, "A003", "총괄 관리자 권한이 필요합니다.");
        return account;
    }

    /** 학교를 관리할 수 있는지. 총괄 관리자와 그 학교의 학교 관리자가 통과합니다. */
    public AdminAccount school(long schoolId) {
        var account = current();
        if (!canSchool(account, schoolId))
            throw new ContractException(HttpStatus.FORBIDDEN, "A003", "이 학교에 대한 권한이 없습니다.");
        return account;
    }

    /** 축제를 관리할 수 있는지. 총괄·해당 학교 관리자·해당 축제 관리자가 통과합니다. */
    public AdminAccount festival(long festivalId) {
        var account = current();
        if (!canFestival(account, festivalId))
            throw new ContractException(HttpStatus.FORBIDDEN, "A003", "이 축제에 대한 권한이 없습니다.");
        return account;
    }

    /** 축제를 소유한 학교까지 바꿀 수 있는지. 축제 생성·설정 변경·삭제에 씁니다. */
    public AdminAccount festivalOwner(long festivalId) {
        var festival = festivals.findById(festivalId)
                .orElseThrow(() -> new ContractException(HttpStatus.NOT_FOUND, "C001", "축제를 찾을 수 없습니다."));
        return school(festival.getSchool().getId());
    }

    public AdminAccount booth(long boothId) {
        var account = current();
        if (boothAssignments.existsByAdminAccountIdAndBoothId(account.getId(), boothId)) return account;
        var booth = booths.findByIdAndDeletedFalse(boothId);
        if (booth.isPresent() && canFestival(account, booth.get().getFestival().getId())) return account;
        throw new ContractException(HttpStatus.FORBIDDEN, "A003", "담당 부스에 대한 권한이 없습니다.");
    }

    public boolean canSchool(AdminAccount account, long schoolId) {
        return switch (account.getRole()) {
            case SUPER_ADMIN -> true;
            case SCHOOL_ADMIN -> schoolAssignments.existsByAdminAccountIdAndSchoolId(account.getId(), schoolId);
            default -> false;
        };
    }

    public boolean canFestival(AdminAccount account, long festivalId) {
        return switch (account.getRole()) {
            case SUPER_ADMIN -> true;
            case SCHOOL_ADMIN -> festivals.findById(festivalId)
                    .map(f -> schoolAssignments.existsByAdminAccountIdAndSchoolId(account.getId(), f.getSchool().getId()))
                    .orElse(false);
            case FESTIVAL_ADMIN -> festivalAssignments.existsByAdminAccountIdAndFestivalId(account.getId(), festivalId);
            case BOOTH_ADMIN -> false;
        };
    }

    /** 관리자 화면 목록에 보일 축제. 부스 담당자는 자기 부스가 속한 축제만 봅니다. */
    public List<Festival> visibleFestivals(AdminAccount account) {
        return switch (account.getRole()) {
            case SUPER_ADMIN -> festivals.findAllByOrderByStartAtDesc();
            case SCHOOL_ADMIN -> {
                Set<Long> schoolIds = schoolAssignments.findByAdminAccountId(account.getId()).stream()
                        .map(a -> a.getSchool().getId()).collect(java.util.stream.Collectors.toSet());
                yield festivals.findAllByOrderByStartAtDesc().stream()
                        .filter(f -> schoolIds.contains(f.getSchool().getId())).toList();
            }
            case FESTIVAL_ADMIN -> festivalAssignments.findByAdminAccountId(account.getId()).stream()
                    .map(com.example.kufim.admin.entity.AdminFestival::getFestival)
                    .sorted(java.util.Comparator.comparing(Festival::getStartAt).reversed()).toList();
            case BOOTH_ADMIN -> {
                Set<Long> seen = new LinkedHashSet<>();
                yield boothAssignments.findByAdminAccountId(account.getId()).stream()
                        .map(a -> a.getBooth().getFestival()).filter(f -> seen.add(f.getId()))
                        .sorted(java.util.Comparator.comparing(Festival::getStartAt).reversed()).toList();
            }
        };
    }

    /** 비공개 축제를 방문자 API에서 보여 줄지. 로그인하지 않았으면 false입니다. */
    public boolean maySeeHiddenFestival(long festivalId) {
        try {
            return canFestival(current(), festivalId);
        } catch (ContractException ignored) {
            return false;
        }
    }
}
