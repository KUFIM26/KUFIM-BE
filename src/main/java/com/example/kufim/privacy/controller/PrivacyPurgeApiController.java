package com.example.kufim.privacy.controller;

import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.common.util.ApiClock;
import com.example.kufim.festival.service.FestivalAccess;
import com.example.kufim.lostitem.service.LostItemService;
import com.example.kufim.privacy.entity.PrivacyPurgeLog;
import com.example.kufim.privacy.entity.PurgeTargetType;
import com.example.kufim.privacy.repository.PrivacyPurgeLogRepository;
import com.example.kufim.security.AdminAccess;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/festivals/{festivalId}/privacy")
@RequiredArgsConstructor
public class PrivacyPurgeApiController {
    private final AdminAccess access;
    private final FestivalAccess festivalAccess;
    private final JdbcTemplate jdbc;
    private final PrivacyPurgeLogRepository logs;
    private final LostItemService lostItems;

    public record PurgeRequest(OffsetDateTime beforeAt, String confirmation) {}

    @PostMapping("/purge")
    @Transactional
    public ApiResponse<Map<String, Object>> purge(@PathVariable long festivalId, @RequestBody PurgeRequest request) {
        festivalAccess.admin(festivalId);
        var actor = access.current();
        if (request.beforeAt() == null || !"DELETE_PERSONAL_DATA".equals(request.confirmation()) ||
                !request.beforeAt().isBefore(ApiClock.offset(ApiClock.now())))
            throw new ContractException(HttpStatus.BAD_REQUEST,"C001","파기 기준 시각과 확인 문구를 확인해 주세요.");
        var before = request.beforeAt().atZoneSameInstant(ZoneId.of("Asia/Seoul")).toLocalDateTime();
        // 축제 단위로만 지웁니다. 다른 학교 축제의 기록까지 한 번에 지워지면 되돌릴 수 없습니다.
        var ids = jdbc.queryForList("select w.id from waiting w join booth b on b.id = w.booth_id"
                + " where b.festival_id = ? and w.status not in ('WAITING','CALLED') and w.closed_at < ?"
                + " and w.student_number <> '000000000'", Long.class, festivalId, before);
        for (var id : ids) {
            jdbc.update("delete from waiting_idempotency where waiting_id=?", id);
            jdbc.update("delete from notification_read where notification_id in (select id from notification where waiting_id=?)", id);
            jdbc.update("update notification set recipient_client_token='00000000-0000-0000-0000-000000000000' where waiting_id=?", id);
            jdbc.update("update waiting set student_number='000000000', phone_number='00000000000', client_token='00000000-0000-0000-0000-000000000000' where id=?", id);
        }
        var reportIds = jdbc.queryForList("select id from report where festival_id = ?"
                + " and status in ('COMPLETED','CANCELED') and completed_at < ? and phone_number <> '00000000000'",
                Long.class, festivalId, before);
        for (var id : reportIds) {
            jdbc.update("update notification set recipient_client_token='00000000-0000-0000-0000-000000000000' where report_id=?", id);
            jdbc.update("update report set reporter_name='파기됨', phone_number='00000000000', client_token='00000000-0000-0000-0000-000000000000' where id=?", id);
        }
        // 습득물은 수령인 이름을 지우고 연락처와 사진까지 함께 없앱니다.
        int purgedLostItemCount = lostItems.purgePersonalData(festivalId, before);
        for (var target : new PurgeTargetType[]{PurgeTargetType.STUDENT_NUMBER, PurgeTargetType.PHONE_NUMBER, PurgeTargetType.CLIENT_TOKEN})
            logs.save(PrivacyPurgeLog.builder().executedBy(actor).targetType(target).targetCount(ids.size())
                    .executedAt(ApiClock.now()).note("beforeAt=" + request.beforeAt()).build());
        return ApiResponse.ok(Map.of("purgedWaitingCount", ids.size(), "purgedReportCount", reportIds.size(),
                "purgedLostItemCount", purgedLostItemCount,
                "executedAt", ApiClock.offset(ApiClock.now()), "executedBy", actor.getId()));
    }
}
