package com.example.kufim.waiting.controller;

import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.booth.repository.BoothRepository;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.festival.entity.Feature;
import com.example.kufim.festival.service.FestivalAccess;
import com.example.kufim.waiting.dto.WaitingCreateRequest;
import com.example.kufim.waiting.service.WaitingWorkflowService;
import com.example.kufim.waiting.service.ClientToken;
import com.example.kufim.security.RequestRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PublicWaitingApiController {
    private final WaitingWorkflowService service;
    private final FestivalAccess festivalAccess;
    private final BoothRepository booths;
    private final RequestRateLimiter limiter;
    @Value("${app.rate-limit.waiting-per-ip-per-minute:60}") private int waitingPerIp;

    @GetMapping("/booths/{boothId}/waiting-status")
    public ApiResponse<Map<String, Object>> status(@PathVariable long boothId,
            @RequestHeader(value = "X-Client-Token", required = false) String token) {
        festivalAccess.visitor(festivalOf(boothId), Feature.WAITING);
        return ApiResponse.ok(service.status(boothId, token));
    }

    @PostMapping("/booths/{boothId}/waitings")
    public ResponseEntity<ApiResponse<Map<String, Object>>> register(@PathVariable long boothId,
            @RequestHeader(value = "X-Client-Token", required = false) String token,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody WaitingCreateRequest request, HttpServletRequest http) {
        // 끝난 축제에는 대기표를 내주지 않습니다. 부를 사람이 없습니다.
        festivalAccess.open(festivalOf(boothId), Feature.WAITING);
        String validToken = ClientToken.require(token);
        limiter.check("waiting-token", validToken, 10, "C004");
        limiter.check("waiting-ip", http.getRemoteAddr(), waitingPerIp, "C004");
        return ResponseEntity.status(201).body(ApiResponse.ok(service.register(boothId, token, key, request)));
    }

    @GetMapping("/festivals/{festivalId}/waitings/me")
    public ApiResponse<List<Map<String, Object>>> mine(@PathVariable long festivalId,
            @RequestHeader(value = "X-Client-Token", required = false) String token) {
        festivalAccess.visitor(festivalId, Feature.WAITING);
        return ApiResponse.ok(service.mine(festivalId, token));
    }

    /** 부스가 속한 축제. 부스가 없으면 웨이팅 쪽 코드로 404를 돌려줍니다. */
    private long festivalOf(long boothId) {
        return booths.findByIdAndDeletedFalse(boothId)
                .orElseThrow(() -> new ContractException(HttpStatus.NOT_FOUND, "B001", "부스를 찾을 수 없습니다."))
                .getFestival().getId();
    }

    @GetMapping("/waitings/{waitingId}")
    public ApiResponse<Map<String, Object>> one(@PathVariable String waitingId,
            @RequestHeader(value = "X-Client-Token", required = false) String token) {
        return ApiResponse.ok(service.owned(waitingId, token));
    }

    @DeleteMapping("/waitings/{waitingId}")
    public ResponseEntity<Void> cancel(@PathVariable String waitingId,
            @RequestHeader(value = "X-Client-Token", required = false) String token) {
        ClientToken.require(token);
        service.autoCancel(waitingId);
        service.cancelOwned(waitingId, token);
        return ResponseEntity.noContent().build();
    }
}
