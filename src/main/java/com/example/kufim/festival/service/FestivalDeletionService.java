package com.example.kufim.festival.service;

import com.example.kufim.festival.repository.FestivalRepository;
import com.example.kufim.lostitem.service.LostItemImageStore;
import jakarta.persistence.EntityManager;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 축제를 지우면서 딸린 데이터를 함께 지웁니다.
 *
 * <p>외래 키가 걸려 있어 순서가 틀리면 중간에 실패합니다. JPA로 엔터티를 하나씩 지우면
 * 지우는 순서를 코드가 아니라 영속성 컨텍스트가 정하게 되어 순서를 보장할 수 없으므로,
 * 여기서는 테이블 단위 삭제문을 명시한 순서로 실행합니다.
 *
 * <p><b>웨이팅 전화번호·학번과 신고 전화번호도 함께 지워집니다.</b> 되돌릴 수 없으므로,
 * 공개된 적이 있거나 방문자 기록이 있는 축제는 호출하는 쪽에서 이름 확인을 받습니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FestivalDeletionService {
    private final EntityManager em;
    private final FestivalRepository festivals;
    private final LostItemImageStore images;

    @Transactional
    public void delete(long festivalId) {
        var festival = festivals.findById(festivalId).orElseThrow(FestivalAccess::notFound);

        // 디스크에 있는 습득물 사진은 DB 밖이므로 키를 먼저 모아 둡니다.
        @SuppressWarnings("unchecked")
        List<String> imageKeys = em.createNativeQuery(
                        "SELECT image_key FROM lost_item WHERE festival_id = :id AND image_key IS NOT NULL")
                .setParameter("id", festivalId).getResultList();

        String stagesOf = "SELECT id FROM stage WHERE festival_id = :id";
        String boothsOf = "SELECT id FROM booth WHERE festival_id = :id";
        String waitingsOf = "SELECT id FROM waiting WHERE booth_id IN (" + boothsOf + ")";
        String reportsOf = "SELECT id FROM report WHERE festival_id = :id";
        String floorplansOf = "SELECT id FROM map_floorplan WHERE festival_id = :id";

        // 구역이 "가장 최근 혼잡도"를 가리키고 있어 먼저 끊어야 혼잡도 기록을 지울 수 있습니다.
        run("UPDATE stage_zone SET latest_congestion_log_id = NULL WHERE stage_id IN (" + stagesOf + ")", festivalId);
        run("DELETE FROM congestion_log WHERE stage_zone_id IN (SELECT id FROM stage_zone WHERE stage_id IN (" + stagesOf + "))", festivalId);
        run("DELETE FROM stage_zone WHERE stage_id IN (" + stagesOf + ")", festivalId);

        run("DELETE FROM sms_send_log WHERE waiting_id IN (" + waitingsOf + ") OR report_id IN (" + reportsOf + ")", festivalId);
        run("DELETE FROM notification_read WHERE notification_id IN (SELECT id FROM notification WHERE festival_id = :id)", festivalId);
        run("DELETE FROM notification WHERE festival_id = :id", festivalId);
        run("DELETE FROM lost_item WHERE festival_id = :id", festivalId);

        run("DELETE FROM active_waiting WHERE waiting_id IN (" + waitingsOf + ")", festivalId);
        run("DELETE FROM waiting_event WHERE waiting_id IN (" + waitingsOf + ")", festivalId);
        run("DELETE FROM waiting_idempotency WHERE waiting_id IN (" + waitingsOf + ")", festivalId);
        run("DELETE FROM waiting_call_idempotency WHERE waiting_id IN (" + waitingsOf + ")", festivalId);
        run("DELETE FROM waiting WHERE booth_id IN (" + boothsOf + ")", festivalId);

        run("DELETE FROM admin_booth WHERE booth_id IN (" + boothsOf + ")", festivalId);
        run("DELETE FROM booth WHERE festival_id = :id", festivalId);
        run("DELETE FROM report WHERE festival_id = :id", festivalId);

        run("DELETE FROM map_pin WHERE floorplan_id IN (" + floorplansOf + ")", festivalId);
        run("DELETE FROM map_floorplan WHERE festival_id = :id", festivalId);
        run("DELETE FROM notice WHERE festival_id = :id", festivalId);
        run("DELETE FROM performance WHERE festival_id = :id", festivalId);
        run("DELETE FROM stage WHERE festival_id = :id", festivalId);
        run("DELETE FROM facility WHERE festival_id = :id", festivalId);
        run("DELETE FROM admin_festival WHERE festival_id = :id", festivalId);

        em.flush();
        em.clear();
        festivals.deleteById(festivalId);

        for (String key : imageKeys) images.delete(key);
        log.warn("축제 삭제 festivalId={} name={} 사진 {}건", festivalId, festival.getName(), imageKeys.size());
    }

    private void run(String sql, long festivalId) {
        em.createNativeQuery(sql).setParameter("id", festivalId).executeUpdate();
    }
}
