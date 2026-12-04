package com.example.kufim.waiting.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record WaitingCreateRequest(
        // 학교마다 학번 자릿수가 달라 9자리 고정을 풀었습니다. 숫자만, 1~20자.
        @NotNull @Pattern(regexp = "[0-9]{1,20}", message = "학번은 숫자 1~20자여야 합니다.") String studentNumber,
        @NotNull @Pattern(regexp = "[0-9]{11}", message = "전화번호는 숫자 11자리여야 합니다.") String phoneNumber,
        @NotNull @Min(1) @Max(6) Integer partySize,
        Boolean privacyConsent) {}
