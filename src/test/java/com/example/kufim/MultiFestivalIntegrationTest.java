package com.example.kufim;

import com.example.kufim.admin.entity.AdminAccount;
import com.example.kufim.admin.entity.AdminBooth;
import com.example.kufim.admin.entity.AdminFestival;
import com.example.kufim.admin.entity.AdminRole;
import com.example.kufim.admin.entity.AdminSchool;
import com.example.kufim.admin.repository.AdminAccountRepository;
import com.example.kufim.admin.repository.AdminBoothRepository;
import com.example.kufim.admin.repository.AdminFestivalRepository;
import com.example.kufim.admin.repository.AdminSchoolRepository;
import com.example.kufim.booth.entity.Booth;
import com.example.kufim.booth.repository.BoothRepository;
import com.example.kufim.festival.entity.Festival;
import com.example.kufim.festival.repository.FestivalRepository;
import com.example.kufim.school.entity.School;
import com.example.kufim.school.repository.SchoolRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 학교 1:N 축제 구조.
 *
 * <p>여기서 못 박는 것은 네 가지입니다.
 * <ul>
 *   <li>새 축제는 비공개로 태어나고, 비공개 축제는 방문자에게 <b>404</b>입니다. 403으로 돌려주면
 *       준비 중인 축제가 있다는 사실이 주소를 찍어 보는 것만으로 드러납니다.</li>
 *   <li>한 번 공개하면 주소를 바꿀 수 없습니다. 인쇄된 QR과 공유된 링크가 그 주소를 봅니다.</li>
 *   <li>꺼 둔 기능은 403 {@code F002}, 끝난 축제의 접수는 409 {@code F003}입니다.</li>
 *   <li>역할마다 보이는 축제가 다릅니다. 다른 학교의 축제는 목록에 이름조차 나오지 않습니다.</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MultiFestivalIntegrationTest {
    @LocalServerPort int port;
    @Autowired SchoolRepository schools;
    @Autowired FestivalRepository festivals;
    @Autowired BoothRepository booths;
    @Autowired AdminAccountRepository accounts;
    @Autowired AdminSchoolRepository schoolAssignments;
    @Autowired AdminFestivalRepository festivalAssignments;
    @Autowired AdminBoothRepository boothAssignments;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;

    private final HttpClient client = HttpClient.newHttpClient();

    record Session(List<String> cookies, String csrf) {}

    private long schoolA;
    private long schoolB;
    private long festivalA1;
    private long festivalB1;

    @BeforeAll
    void fixture() {
        var a = schools.saveAndFlush(School.builder().slug("alpha-univ").name("알파대학교").build());
        var b = schools.saveAndFlush(School.builder().slug("beta-univ").name("베타대학교").build());
        schoolA = a.getId();
        schoolB = b.getId();
        var f1 = festivals.saveAndFlush(Festival.builder().school(a).slug("2026-fall")
                .name("알파 가을축제").isPublic(true).everPublished(true)
                .startAt(LocalDateTime.now().minusDays(1)).endAt(LocalDateTime.now().plusDays(10)).build());
        var f2 = festivals.saveAndFlush(Festival.builder().school(b).slug("2026-fall")
                .name("베타 가을축제").isPublic(true).everPublished(true)
                .startAt(LocalDateTime.now().minusDays(1)).endAt(LocalDateTime.now().plusDays(10)).build());
        festivalA1 = f1.getId();
        festivalB1 = f2.getId();
        var booth = booths.saveAndFlush(Booth.builder().festival(f1).name("알파 부스").place("광장").build());

        account("multi-super", AdminRole.SUPER_ADMIN);
        var schoolAdmin = account("multi-school", AdminRole.SCHOOL_ADMIN);
        schoolAssignments.saveAndFlush(AdminSchool.builder().adminAccount(schoolAdmin).school(a).build());
        var festivalAdmin = account("multi-festival", AdminRole.FESTIVAL_ADMIN);
        festivalAssignments.saveAndFlush(AdminFestival.builder().adminAccount(festivalAdmin).festival(f1).build());
        var boothAdmin = account("multi-booth", AdminRole.BOOTH_ADMIN);
        boothAssignments.saveAndFlush(AdminBooth.builder().adminAccount(boothAdmin).booth(booth).build());
    }

    @Test
    void schoolSlugIsCheckedCreatedOnceAndLockedAfterAFestivalGoesPublic() throws Exception {
        var superAdmin = login("multi-super");

        // 대문자·밑줄·한 글자는 받지 않습니다. 같은 학교를 가리키는 주소가 여럿 생깁니다.
        assertThat(error(post("/api/v1/admin/schools", "{\"slug\":\"Gamma\",\"name\":\"감마\"}", superAdmin), 400)).isEqualTo("C001");
        assertThat(error(post("/api/v1/admin/schools", "{\"slug\":\"g\",\"name\":\"감마\"}", superAdmin), 400)).isEqualTo("C001");
        // 프런트의 다른 경로와 부딪히는 값은 예약어입니다.
        assertThat(error(post("/api/v1/admin/schools", "{\"slug\":\"admin\",\"name\":\"감마\"}", superAdmin), 400)).isEqualTo("C001");
        assertThat(error(post("/api/v1/admin/schools", "{\"slug\":\"gamma-univ\",\"name\":\"  \"}", superAdmin), 400)).isEqualTo("C001");

        var created = data(post("/api/v1/admin/schools",
                "{\"slug\":\"gamma-univ\",\"name\":\"감마대학교\",\"nameEn\":\"Gamma University\"}", superAdmin), 201);
        long gamma = created.path("schoolId").asLong();
        assertThat(created.path("festivalCount").asInt()).isZero();
        assertThat(created.path("slugLocked").asBoolean()).isFalse();
        assertThat(error(post("/api/v1/admin/schools", "{\"slug\":\"gamma-univ\",\"name\":\"또 감마\"}", superAdmin), 409))
                .isEqualTo("S001");

        // 공개된 축제가 없는 동안에는 주소를 고칠 수 있습니다.
        assertThat(data(send("PATCH", "/api/v1/admin/schools/" + gamma, "{\"slug\":\"gamma\"}", superAdmin), 200)
                .path("slug").asString()).isEqualTo("gamma");

        // 알파대학교는 공개된 축제를 가지고 있어 주소가 잠깁니다.
        assertThat(data(send("GET", "/api/v1/admin/schools", null, superAdmin), 200).toString()).contains("알파대학교");
        assertThat(error(send("PATCH", "/api/v1/admin/schools/" + schoolA, "{\"slug\":\"alpha\"}", superAdmin), 409))
                .isEqualTo("S002");
        // 소속 축제가 있으면 지울 수 없습니다. 축제를 지우는 쪽이 먼저입니다.
        assertThat(error(send("DELETE", "/api/v1/admin/schools/" + schoolA, null, superAdmin), 409)).isEqualTo("S003");
        assertThat(send("DELETE", "/api/v1/admin/schools/" + gamma, null, superAdmin).statusCode()).isEqualTo(204);

        // 학교를 만들고 지우는 것은 총괄 관리자만 합니다.
        assertThat(error(post("/api/v1/admin/schools", "{\"slug\":\"delta-univ\",\"name\":\"델타\"}",
                login("multi-school")), 403)).isEqualTo("A003");
    }

    @Test
    void newFestivalIsHiddenUntilPublishedAndItsSlugLocksOnFirstPublish() throws Exception {
        var superAdmin = login("multi-super");
        var created = data(post("/api/v1/admin/schools/" + schoolA + "/festivals",
                "{\"slug\":\"2027-spring\",\"name\":\"알파 봄축제\",\"primaryColor\":\"#2E7D32\","
                + "\"startAt\":\"2027-05-01T09:00:00+09:00\",\"endAt\":\"2027-05-03T23:00:00+09:00\"}", superAdmin), 201);
        long id = created.path("festivalId").asLong();
        assertThat(created.path("isPublic").asBoolean()).isFalse();
        assertThat(created.path("everPublished").asBoolean()).isFalse();
        assertThat(created.path("school").path("slug").asString()).isEqualTo("alpha-univ");
        // 기능을 고르지 않으면 전부 켜진 채로 시작합니다.
        assertThat(created.path("features").size()).isEqualTo(5);

        // 비공개 축제는 방문자에게 없는 축제입니다. 403이 아니라 404여야 합니다.
        assertThat(get("/api/v1/festivals").body()).doesNotContain("알파 봄축제");
        assertThat(error(get("/api/v1/schools/alpha-univ/festivals/2027-spring"), 404)).isEqualTo("C001");
        assertThat(error(get("/api/v1/festivals/" + id + "/booths"), 404)).isEqualTo("C001");

        assertThat(error(send("PATCH", "/api/v1/admin/festivals/" + id, "{\"primaryColor\":\"초록\"}", superAdmin), 400))
                .isEqualTo("C001");
        assertThat(error(post("/api/v1/admin/schools/" + schoolA + "/festivals",
                "{\"slug\":\"2027-spring\",\"name\":\"겹치는 주소\","
                + "\"startAt\":\"2027-05-01T09:00:00+09:00\",\"endAt\":\"2027-05-03T23:00:00+09:00\"}", superAdmin), 409))
                .isEqualTo("F001");
        // 다른 학교에서는 같은 주소를 쓸 수 있습니다. 유일성은 학교 안에서만입니다.
        assertThat(data(post("/api/v1/admin/schools/" + schoolB + "/festivals",
                "{\"slug\":\"2027-spring\",\"name\":\"베타 봄축제\","
                + "\"startAt\":\"2027-05-01T09:00:00+09:00\",\"endAt\":\"2027-05-03T23:00:00+09:00\"}", superAdmin), 201)
                .path("slug").asString()).isEqualTo("2027-spring");

        // 공개 전에는 주소를 고칠 수 있습니다.
        assertThat(data(send("PATCH", "/api/v1/admin/festivals/" + id, "{\"slug\":\"2027-may\"}", superAdmin), 200)
                .path("slug").asString()).isEqualTo("2027-may");

        var published = data(send("PATCH", "/api/v1/admin/festivals/" + id, "{\"isPublic\":true}", superAdmin), 200);
        assertThat(published.path("isPublic").asBoolean()).isTrue();
        assertThat(published.path("everPublished").asBoolean()).isTrue();
        assertThat(data(get("/api/v1/schools/alpha-univ/festivals/2027-may"), 200).path("name").asString())
                .isEqualTo("알파 봄축제");

        // 다시 내려도 공개 이력은 남습니다. 주소는 영구히 잠깁니다.
        var hidden = data(send("PATCH", "/api/v1/admin/festivals/" + id, "{\"isPublic\":false}", superAdmin), 200);
        assertThat(hidden.path("isPublic").asBoolean()).isFalse();
        assertThat(hidden.path("everPublished").asBoolean()).isTrue();
        assertThat(error(send("PATCH", "/api/v1/admin/festivals/" + id, "{\"slug\":\"2027-june\"}", superAdmin), 409))
                .isEqualTo("F004");
    }

    @Test
    void featureOffIsForbiddenAndEndedFestivalRefusesNewSubmissions() throws Exception {
        var superAdmin = login("multi-super");
        long waitingOnly = data(post("/api/v1/admin/schools/" + schoolA + "/festivals",
                "{\"slug\":\"feature-off\",\"name\":\"기능 축제\",\"features\":[\"WAITING\"],\"isPublic\":true,"
                + "\"startAt\":\"2026-11-01T09:00:00+09:00\",\"endAt\":\"2027-11-03T23:00:00+09:00\"}", superAdmin), 201)
                .path("festivalId").asLong();
        data(send("PATCH", "/api/v1/admin/festivals/" + waitingOnly, "{\"isPublic\":true}", superAdmin), 200);

        // 꺼 둔 기능은 403입니다. 방문자가 보기에 그 축제에 없는 기능입니다.
        assertThat(error(get("/api/v1/festivals/" + waitingOnly + "/lost-items"), 403)).isEqualTo("F002");
        assertThat(error(report(waitingOnly), 403)).isEqualTo("F002");
        // 켜져 있는 기능은 그대로 됩니다.
        assertThat(get("/api/v1/festivals/" + waitingOnly + "/booths").statusCode()).isEqualTo(200);

        // 끝난 축제는 읽기만 됩니다. 접수를 받아도 부를 사람이 없습니다.
        long ended = data(post("/api/v1/admin/schools/" + schoolA + "/festivals",
                "{\"slug\":\"already-over\",\"name\":\"끝난 축제\","
                + "\"startAt\":\"2026-05-01T09:00:00+09:00\",\"endAt\":\"2026-05-03T23:00:00+09:00\"}", superAdmin), 201)
                .path("festivalId").asLong();
        data(send("PATCH", "/api/v1/admin/festivals/" + ended, "{\"isPublic\":true}", superAdmin), 200);
        assertThat(get("/api/v1/festivals/" + ended + "/notices").statusCode()).isEqualTo(200);
        assertThat(error(report(ended), 409)).isEqualTo("F003");
    }

    @Test
    void deletingAFestivalWithVisitorTracesNeedsItsExactName() throws Exception {
        var superAdmin = login("multi-super");
        long real = data(post("/api/v1/admin/schools/" + schoolB + "/festivals",
                "{\"slug\":\"to-delete\",\"name\":\"지울 축제\","
                + "\"startAt\":\"2026-11-01T09:00:00+09:00\",\"endAt\":\"2027-11-03T23:00:00+09:00\"}", superAdmin), 201)
                .path("festivalId").asLong();
        data(send("PATCH", "/api/v1/admin/festivals/" + real, "{\"isPublic\":true}", superAdmin), 200);
        long boothId = data(post("/api/v1/admin/festivals/" + real + "/booths",
                "{\"name\":\"지울 부스\",\"organizerType\":\"CLUB\",\"period\":\"DAY\",\"place\":\"광장\"}", superAdmin), 201)
                .path("boothId").asLong();

        // 공개된 적이 있으면 이름을 그대로 입력해야 지워집니다.
        assertThat(error(send("DELETE", "/api/v1/admin/festivals/" + real, null, superAdmin), 409)).isEqualTo("F005");
        assertThat(error(send("DELETE", "/api/v1/admin/festivals/" + real + "?confirmName=" + urlArg("지울 축제들"),
                null, superAdmin), 409)).isEqualTo("F005");
        assertThat(send("DELETE", "/api/v1/admin/festivals/" + real + "?confirmName=" + urlArg("지울 축제"),
                null, superAdmin).statusCode()).isEqualTo(204);
        // 하위 콘텐츠도 함께 사라집니다.
        assertThat(get("/api/v1/booths/" + boothId).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/api/v1/admin/festivals/" + real, null, superAdmin).statusCode()).isEqualTo(404);

        // 공개된 적도 없고 방문자 기록도 없으면 확인 입력 없이 지웁니다.
        long draft = data(post("/api/v1/admin/schools/" + schoolB + "/festivals",
                "{\"slug\":\"draft-only\",\"name\":\"초안 축제\","
                + "\"startAt\":\"2027-11-01T09:00:00+09:00\",\"endAt\":\"2027-11-03T23:00:00+09:00\"}", superAdmin), 201)
                .path("festivalId").asLong();
        assertThat(send("DELETE", "/api/v1/admin/festivals/" + draft, null, superAdmin).statusCode()).isEqualTo(204);
    }

    @Test
    void eachRoleSeesOnlyTheFestivalsItManages() throws Exception {
        assertThat(data(send("GET", "/api/v1/admin/festivals", null, login("multi-super")), 200).toString())
                .contains("알파 가을축제", "베타 가을축제");

        var schoolAdmin = login("multi-school");
        var schoolView = data(send("GET", "/api/v1/admin/festivals", null, schoolAdmin), 200);
        assertThat(schoolView.toString()).contains("알파 가을축제").doesNotContain("베타 가을축제");
        // 다른 학교의 축제는 ID를 알아도 만질 수 없습니다.
        assertThat(error(send("GET", "/api/v1/admin/festivals/" + festivalB1, null, schoolAdmin), 403)).isEqualTo("A003");
        assertThat(error(send("PATCH", "/api/v1/admin/festivals/" + festivalB1, "{\"name\":\"가로채기\"}", schoolAdmin), 403))
                .isEqualTo("A003");
        // 학교 목록에도 자기 학교만 나옵니다. 운영 중인 학교 수를 알려 주지 않습니다.
        assertThat(data(send("GET", "/api/v1/admin/schools", null, schoolAdmin), 200).toString())
                .contains("알파대학교").doesNotContain("베타대학교");

        var festivalAdmin = login("multi-festival");
        assertThat(festivalIds(festivalAdmin)).containsExactly(festivalA1);
        // 축제 관리자는 학교를 바꿀 수 없습니다.
        assertThat(error(post("/api/v1/admin/schools/" + schoolA + "/festivals",
                "{\"slug\":\"not-mine\",\"name\":\"권한 밖\","
                + "\"startAt\":\"2027-05-01T09:00:00+09:00\",\"endAt\":\"2027-05-03T23:00:00+09:00\"}", festivalAdmin), 403))
                .isEqualTo("A003");

        // 부스 담당자는 자기 부스가 속한 축제만 봅니다.
        var boothAdmin = login("multi-booth");
        assertThat(festivalIds(boothAdmin)).containsExactly(festivalA1);
        assertThat(error(send("GET", "/api/v1/admin/festivals/" + festivalA1, null, boothAdmin), 403)).isEqualTo("A003");
    }

    // ---------------------------------------------------------------- 도우미

    private static String urlArg(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private List<Long> festivalIds(Session session) throws Exception {
        var list = data(send("GET", "/api/v1/admin/festivals", null, session), 200);
        return list.valueStream().map(f -> f.path("festivalId").asLong()).toList();
    }

    private HttpResponse<String> report(long festivalId) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url("/api/v1/festivals/" + festivalId + "/reports")))
                .header("Content-Type", "application/json")
                .header("X-Client-Token", java.util.UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"category":"SAFETY","title":"확인","reporterName":"테스터","phoneNumber":"01000000000",
                         "place":"정문","content":"기능 확인","privacyConsent":true}""")).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private AdminAccount account(String loginId, AdminRole role) {
        return accounts.saveAndFlush(AdminAccount.builder().loginId(loginId)
                .passwordHash(encoder.encode("multi-password-1")).name(loginId).role(role).build());
    }

    private Session login(String loginId) throws Exception {
        var res = client.send(HttpRequest.newBuilder(URI.create(url("/api/v1/admin/auth/login")))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"loginId\":\"%s\",\"password\":\"multi-password-1\"}".formatted(loginId))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).as(res.body()).isEqualTo(200);
        var cookies = res.headers().allValues("Set-Cookie").stream().map(c -> c.split(";", 2)[0]).toList();
        var csrf = cookies.stream().filter(c -> c.startsWith("XSRF-TOKEN=")).map(c -> c.substring(11))
                .findFirst().orElseThrow();
        return new Session(cookies, csrf);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url(path))).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body, Session session) throws Exception {
        return send("POST", path, body, session);
    }

    private HttpResponse<String> send(String method, String path, String body, Session session) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(url(path))).header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (session != null)
            b.header("Cookie", String.join("; ", session.cookies())).header("X-XSRF-TOKEN", session.csrf());
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode data(HttpResponse<String> res, int status) {
        assertThat(res.statusCode()).as(res.body()).isEqualTo(status);
        return json.readTree(res.body()).path("data");
    }

    private String error(HttpResponse<String> res, int status) {
        assertThat(res.statusCode()).as(res.body()).isEqualTo(status);
        return json.readTree(res.body()).path("error").path("code").asString();
    }

    private String url(String path) { return "http://localhost:" + port + path; }
}
