package com.example.kufim.festival.service;

import com.example.kufim.common.exception.ContractException;
import com.example.kufim.festival.entity.Feature;
import com.example.kufim.festival.entity.Festival;
import com.example.kufim.festival.repository.FestivalRepository;
import com.example.kufim.security.AdminAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 축제 경로(<code>/festivals/{festivalId}/...</code>)로 들어온 요청에서 축제를 찾고 규칙을 겁니다.
 *
 * <p>세 가지를 한곳에서 처리합니다.
 * <ul>
 *   <li>비공개 축제는 방문자에게 <b>404</b>입니다. 403으로 돌려주면 비공개 축제가 있다는 사실이 드러납니다.</li>
 *   <li>꺼 둔 기능은 403 {@code F002}입니다.</li>
 *   <li>끝난 축제는 읽기만 됩니다. 접수·등록은 409 {@code F003}입니다.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class FestivalAccess {
    private final FestivalRepository festivals;
    private final AdminAccess access;

    /** 방문자가 볼 수 있는 축제. 없거나 비공개면 404입니다. */
    @Transactional(readOnly = true)
    public Festival visitor(long festivalId) {
        var festival = festivals.findById(festivalId).orElseThrow(FestivalAccess::notFound);
        if (!festival.isPublic() && !access.maySeeHiddenFestival(festivalId)) throw notFound();
        return festival;
    }

    /** 방문자가 볼 수 있고 그 기능이 켜져 있는 축제. */
    @Transactional(readOnly = true)
    public Festival visitor(long festivalId, Feature required) {
        var festival = visitor(festivalId);
        if (!festival.has(required)) throw required.unavailable();
        return festival;
    }

    /** 접수·등록처럼 쓰기가 일어나는 요청. 끝난 축제는 거부합니다. */
    @Transactional(readOnly = true)
    public Festival open(long festivalId, Feature required) {
        var festival = visitor(festivalId, required);
        if (festival.ended())
            throw new ContractException(HttpStatus.CONFLICT, "F003", "종료된 축제입니다.");
        return festival;
    }

    /** 관리자 요청. 권한과 기능 사용 여부를 함께 확인합니다. */
    @Transactional(readOnly = true)
    public Festival admin(long festivalId, Feature required) {
        access.festival(festivalId);
        var festival = festivals.findById(festivalId).orElseThrow(FestivalAccess::notFound);
        if (required != null && !festival.has(required)) throw required.unavailable();
        return festival;
    }

    /** 권한만 확인하고 기능 제한은 두지 않는 관리자 요청(부스·공지처럼 항상 쓰는 것). */
    @Transactional(readOnly = true)
    public Festival admin(long festivalId) { return admin(festivalId, null); }

    /** 비공개 축제를 이 요청자에게 보여 줘도 되는지. 로그인하지 않았으면 false입니다. */
    public boolean visitorVisible(long festivalId) { return access.maySeeHiddenFestival(festivalId); }

    public static ContractException notFound() {
        return new ContractException(HttpStatus.NOT_FOUND, "C001", "축제를 찾을 수 없습니다.");
    }
}
