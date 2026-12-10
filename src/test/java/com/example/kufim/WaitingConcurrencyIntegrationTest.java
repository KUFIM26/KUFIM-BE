package com.example.kufim;

import com.example.kufim.booth.entity.Booth;
import com.example.kufim.booth.repository.BoothRepository;
import com.example.kufim.festival.entity.Festival;
import com.example.kufim.festival.repository.FestivalRepository;
import com.example.kufim.school.entity.School;
import com.example.kufim.school.repository.SchoolRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 웨이팅 동시 등록 검증.
 *
 * <p>6.3절의 불변식 세 가지는 <b>동시 요청에서만</b> 깨진다. 순차 호출로는
 * 아무것도 증명하지 못하므로, 같은 부스에 여러 스레드가 동시에 등록을 걸어
 * 다음을 확인한다.
 *
 * <ul>
 *   <li>한 부스에서 같은 대기번호가 두 번 발급되지 않는다 — 부스 행 비관적 잠금 +
 *       {@code uk_waiting_booth_number}</li>
 *   <li>한 이용자 토큰은 활성 대기표를 하나만 갖는다 — {@code active_waiting} 기본키</li>
 *   <li>같은 재시도 키로 동시에 들어와도 대기표는 하나다 —
 *       {@code waiting_idempotency} 기본키</li>
 * </ul>
 *
 * <p>요청이 실패하는 것 자체는 결함이 아니다. 잠금 경합으로 거부되는 것은 정상이다.
 * 검증하는 것은 <b>성공한 요청들이 서로 모순되지 않는다</b>는 점이다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WaitingConcurrencyIntegrationTest {

    private static final int THREADS = 12;
    private static final Pattern NUMBER = Pattern.compile("\"waitingNumber\":(\\d+)");
    private static final Pattern ID = Pattern.compile("\"waitingId\":\"([0-9a-f-]{36})\"");

    @LocalServerPort int port;
    @Autowired SchoolRepository schools;
    @Autowired FestivalRepository festivals;
    @Autowired BoothRepository booths;
    @Autowired JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newHttpClient();
    private long boothId;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        var school = schools.saveAndFlush(School.builder().slug("conc-" + tag).name("동시성 검증 대학교").build());
        var festival = festivals.saveAndFlush(Festival.builder().school(school).slug("f-" + tag)
                .name("동시성 검증 축제").isPublic(true)
                .startAt(LocalDateTime.now().minusDays(1)).endAt(LocalDateTime.now().plusDays(1)).build());
        boothId = booths.saveAndFlush(Booth.builder().festival(festival).name("동시성 부스")
                .place("광장").waitingEnabled(true).build()).getId();
    }

    @Test
    void 서로_다른_이용자가_동시에_등록해도_대기번호가_겹치지_않는다() throws Exception {
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) tokens.add(UUID.randomUUID().toString());

        var responses = allAtOnce(tokens.stream()
                .map(token -> (Task) () -> register(token, null)).toList());

        List<Integer> issued = new ArrayList<>();
        for (var response : responses)
            if (response.statusCode() == 201) issued.add(number(response.body()));

        // 잠금 경합으로 일부가 거부될 수 있으나, 전부 거부되면 검증이 무의미하다.
        assertThat(issued).as("동시 등록 중 성공 건").isNotEmpty();
        assertThat(new HashSet<>(issued)).as("발급된 대기번호에 중복이 없다").hasSameSizeAs(issued);

        Integer rows = jdbc.queryForObject(
                "select count(*) from waiting where booth_id = ?", Integer.class, boothId);
        assertThat(rows).as("저장된 대기표 수가 성공 건수와 같다").isEqualTo(issued.size());

        Integer distinct = jdbc.queryForObject(
                "select count(distinct waiting_number) from waiting where booth_id = ?", Integer.class, boothId);
        assertThat(distinct).as("DB에 저장된 대기번호도 중복이 없다").isEqualTo(issued.size());

        Integer seq = jdbc.queryForObject(
                "select waiting_seq from booth where id = ?", Integer.class, boothId);
        assertThat(seq).as("발급 최고치가 성공 건수보다 작지 않다").isGreaterThanOrEqualTo(issued.size());
    }

    @Test
    void 같은_이용자가_동시에_여러_번_등록해도_대기표는_하나다() throws Exception {
        String token = UUID.randomUUID().toString();

        var responses = allAtOnce(java.util.stream.IntStream.range(0, THREADS)
                .mapToObj(i -> (Task) () -> register(token, null)).toList());

        long created = responses.stream().filter(r -> r.statusCode() == 201).count();
        assertThat(created).as("성공은 정확히 한 건").isEqualTo(1);

        // 나머지는 거부된다. 거부 이유는 두 가지뿐이어야 한다.
        //   W001 — 활성 대기표가 이미 있다 (active_waiting 기본키)
        //   C004 — 같은 IP에서 몰아친 요청을 요청 제한이 끊었다
        // C004는 결함이 아니라 요청 제한이 제대로 동작한 결과다. 중요한 것은
        // 거부된 요청이 대기표를 만들지 않았다는 점이며, 아래 DB 확인이 그것을 본다.
        assertThat(responses.stream().filter(r -> r.statusCode() != 201))
                .as("거부 이유는 활성 대기표 중복 또는 요청 제한뿐")
                .allSatisfy(r -> assertThat(r.body())
                        .matches(body -> body.contains("\"code\":\"W001\"")
                                || body.contains("\"code\":\"C004\""),
                                "W001 또는 C004"));

        Integer active = jdbc.queryForObject(
                "select count(*) from active_waiting where client_token = ?", Integer.class, token);
        assertThat(active).as("활성 표식은 한 행").isEqualTo(1);

        Integer rows = jdbc.queryForObject(
                "select count(*) from waiting where client_token = ?", Integer.class, token);
        assertThat(rows).as("저장된 대기표도 한 건").isEqualTo(1);
    }

    @Test
    void 같은_재시도_키로_동시에_들어와도_대기표는_하나다() throws Exception {
        String token = UUID.randomUUID().toString();
        String key = "retry-" + UUID.randomUUID();

        var responses = allAtOnce(java.util.stream.IntStream.range(0, THREADS)
                .mapToObj(i -> (Task) () -> register(token, key)).toList());

        // 요청 제한(429)에 걸린 응답은 서버가 본문을 보기 전에 끊은 것이므로 제외한다.
        var answered = responses.stream().filter(r -> r.statusCode() != 429).toList();
        assertThat(answered).as("요청 제한에 걸리지 않은 응답이 있다").isNotEmpty();

        Set<String> ids = new HashSet<>();
        for (var response : answered) {
            Matcher found = ID.matcher(response.body());
            if (found.find()) ids.add(found.group(1));
        }

        assertThat(ids).as("응답에 나타난 대기표가 하나뿐").hasSize(1);

        Integer rows = jdbc.queryForObject(
                "select count(*) from waiting where client_token = ?", Integer.class, token);
        assertThat(rows).as("저장된 대기표도 한 건").isEqualTo(1);
    }

    // --- 도우미 ---

    private interface Task { HttpResponse<String> run() throws Exception; }

    /** 모든 작업을 걸어 두고 한 신호에 동시에 출발시킨다. 순차 실행이면 경합이 생기지 않는다. */
    private List<HttpResponse<String>> allAtOnce(List<Task> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch go = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        try {
            for (Task task : tasks)
                futures.add(pool.submit(() -> {
                    go.await();
                    return task.run();
                }));
            go.countDown();
            List<HttpResponse<String>> results = new ArrayList<>();
            for (var future : futures) results.add(future.get(30, TimeUnit.SECONDS));
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private HttpResponse<String> register(String token, String key) throws Exception {
        var request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/booths/" + boothId + "/waitings"))
                .header("Content-Type", "application/json")
                .header("X-Client-Token", token);
        if (key != null) request.header("Idempotency-Key", key);
        return client.send(request.POST(HttpRequest.BodyPublishers.ofString(
                        "{\"studentNumber\":\"202300012\",\"phoneNumber\":\"01012345678\","
                                + "\"partySize\":2,\"privacyConsent\":true}")).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private int number(String body) {
        Matcher found = NUMBER.matcher(body);
        assertThat(found.find()).as("응답에 대기번호가 있다").isTrue();
        return Integer.parseInt(found.group(1));
    }
}
