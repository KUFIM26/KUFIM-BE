package com.example.kufim.admin.controller;

import com.example.kufim.admin.repository.AdminAccountRepository;
import com.example.kufim.admin.repository.AdminBoothRepository;
import com.example.kufim.admin.repository.AdminFestivalRepository;
import com.example.kufim.admin.repository.AdminSchoolRepository;
import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.common.util.ApiClock;
import com.example.kufim.security.AdminAccess;
import com.example.kufim.security.RequestRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/auth")
@RequiredArgsConstructor
public class AdminAuthApiController {
    private final AuthenticationManager manager;
    private final HttpSessionSecurityContextRepository contexts;
    private final AdminAccountRepository accounts;
    private final AdminBoothRepository assignments;
    private final AdminSchoolRepository schoolAssignments;
    private final AdminFestivalRepository festivalAssignments;
    private final AdminAccess access;
    private final RequestRateLimiter limiter;
    private final org.springframework.security.crypto.password.PasswordEncoder passwords;
    @Value("${app.rate-limit.admin-login-per-minute:5}") private int loginLimit;

    public record LoginRequest(@NotBlank String loginId, @NotBlank String password) {}
    public record PasswordChange(@NotBlank String currentPassword, @NotBlank String newPassword) {}

    @PostMapping("/login")
    @Transactional
    public ApiResponse<Map<String, Object>> login(@Valid @RequestBody LoginRequest input,
            HttpServletRequest request, HttpServletResponse response) {
        limiter.check("admin-login", request.getRemoteAddr(), loginLimit, "A002");
        try {
            var auth = manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(input.loginId(), input.password()));
            var existing = request.getSession(false);
            if (existing != null) request.changeSessionId();
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(auth);
            SecurityContextHolder.setContext(context);
            contexts.saveContext(context, request, response);
            var account = accounts.findByLoginId(auth.getName()).orElseThrow();
            request.getSession(true).setAttribute("adminSessionVersion", account.getSessionVersion());
            account.loggedIn(ApiClock.now());
            var csrf = request.getAttribute("_csrf");
            if (csrf instanceof org.springframework.security.web.csrf.CsrfToken token) token.getToken();
            return ApiResponse.ok(Map.of("account", accountInfo(account), "expiresIn", 1800));
        } catch (AuthenticationException exception) {
            throw new ContractException(HttpStatus.UNAUTHORIZED, "A001", "로그인 정보를 확인해 주세요.");
        }
    }

    /** 본인 비밀번호 변경. 다른 기기의 세션은 끊고 지금 세션은 유지합니다. */
    @PostMapping("/password")
    @Transactional
    public ResponseEntity<Void> changePassword(@Valid @RequestBody PasswordChange input, HttpServletRequest request) {
        var account = access.current();
        limiter.check("admin-password", String.valueOf(account.getId()), loginLimit, "A002");
        if (!passwords.matches(input.currentPassword(), account.getPasswordHash()))
            throw new ContractException(HttpStatus.BAD_REQUEST, "A001", "현재 비밀번호가 맞지 않습니다.");
        if (input.newPassword().length() < 12)
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "새 비밀번호는 12자 이상이어야 합니다.");
        if (input.newPassword().equals(input.currentPassword()))
            throw new ContractException(HttpStatus.BAD_REQUEST, "C001", "현재와 다른 비밀번호를 입력해 주세요.");
        account.resetPassword(passwords.encode(input.newPassword()));
        request.getSession(true).setAttribute("adminSessionVersion", account.getSessionVersion());
        return ResponseEntity.noContent().build();
    }

    // 배정 → 부스 → 축제 → 학교를 타고 들어가므로 세션이 열려 있어야 합니다.
    @GetMapping("/me")
    @Transactional(readOnly = true)
    public ApiResponse<Map<String, Object>> me() { return ApiResponse.ok(accountInfo(access.current())); }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    /**
     * 로그인 후 프런트가 어디로 갈지 정하는 데 쓰는 정보입니다.
     *
     * <p>총괄·학교 관리자는 축제 목록이 길어질 수 있어 여기에 담지 않고 {@code /admin/festivals}에서
     * 받아 갑니다. 축제 관리자와 부스 담당자는 대개 한 축제만 보므로 바로 담아 줍니다.
     */
    private Map<String, Object> accountInfo(com.example.kufim.admin.entity.AdminAccount account) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("accountId", account.getId());
        info.put("name", account.getName());
        info.put("role", account.getRole());
        info.put("schools", schoolAssignments.findByAdminAccountId(account.getId()).stream().map(a -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("schoolId", a.getSchool().getId());
            row.put("slug", a.getSchool().getSlug());
            row.put("name", a.getSchool().getName());
            return row;
        }).toList());
        var festivalRows = new java.util.LinkedHashMap<Long, Map<String, Object>>();
        festivalAssignments.findByAdminAccountId(account.getId())
                .forEach(a -> festivalRows.putIfAbsent(a.getFestival().getId(), festivalRow(a.getFestival())));
        assignments.findByAdminAccountId(account.getId())
                .forEach(a -> festivalRows.putIfAbsent(a.getBooth().getFestival().getId(),
                        festivalRow(a.getBooth().getFestival())));
        info.put("festivals", List.copyOf(festivalRows.values()));
        info.put("managedBoothIds", assignments.findByAdminAccountId(account.getId()).stream()
                .map(a -> a.getBooth().getId()).toList());
        return info;
    }

    private Map<String, Object> festivalRow(com.example.kufim.festival.entity.Festival festival) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("festivalId", festival.getId());
        row.put("slug", festival.getSlug());
        row.put("schoolSlug", festival.getSchool().getSlug());
        row.put("name", festival.getName());
        return row;
    }
}
