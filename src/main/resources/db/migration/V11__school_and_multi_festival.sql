-- 학교 1 : N 축제 구조. 지금까지는 축제가 하나뿐이라고 보고 "ID가 가장 큰 축제"를 썼습니다.
--
-- 기존 행을 건국대학교 / 2026-fall 로 옮기는 작업까지 이 파일에서 끝냅니다.
-- H2(테스트)와 MySQL(운영)에서 모두 돌아야 하므로 ADD COLUMN은 한 문장에 하나씩 씁니다.

CREATE TABLE school (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    slug VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL,
    name_en VARCHAR(100),
    logo_url VARCHAR(500)
);

-- 기존 축제가 들어갈 학교. AUTO_INCREMENT가 비어 있으므로 id는 1입니다.
-- 저장된 시각은 실제 KST보다 9시간 앞서 있는 규칙을 따릅니다(JDBC serverTimezone=Asia/Seoul,
-- JVM은 UTC). UTC_TIMESTAMP는 H2에 없어 CURRENT_TIMESTAMP + 9시간으로 같은 값을 만듭니다.
INSERT INTO school (created_at, updated_at, slug, name, name_en)
VALUES (TIMESTAMPADD(HOUR, 9, CURRENT_TIMESTAMP(3)), TIMESTAMPADD(HOUR, 9, CURRENT_TIMESTAMP(3)),
        'konkuk', '건국대학교', 'Konkuk University');

-- school_id는 NOT NULL이어야 하는데 기존 행에 값이 없습니다.
-- 기본값 1(건국대)로 채워 넣은 뒤 기본값을 떼어, 앞으로는 애플리케이션이 반드시 지정하게 합니다.
ALTER TABLE festival ADD COLUMN school_id BIGINT NOT NULL DEFAULT 1;
ALTER TABLE festival ADD COLUMN slug VARCHAR(40) NOT NULL DEFAULT '';
ALTER TABLE festival ADD COLUMN is_public BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE festival ADD COLUMN ever_published BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE festival ADD COLUMN slogan VARCHAR(200);
ALTER TABLE festival ADD COLUMN slogan_en VARCHAR(200);
ALTER TABLE festival ADD COLUMN control_room_phone VARCHAR(20);
ALTER TABLE festival ADD COLUMN logo_url VARCHAR(500);
ALTER TABLE festival ADD COLUMN primary_color VARCHAR(7);
ALTER TABLE festival ADD COLUMN hero_image_url VARCHAR(500);
ALTER TABLE festival ADD COLUMN features VARCHAR(200) NOT NULL
    DEFAULT 'WAITING,REPORT,LOST_FOUND,CONGESTION,ENGLISH';

-- 슬러그는 학교 안에서 유일해야 하므로 우선 ID로 서로 다른 값을 넣습니다.
UPDATE festival SET slug = CONCAT('f-', id) WHERE slug = '';

-- 운영 중인 축제를 2026-fall로 옮깁니다. 비어 있는 테스트 DB에서는 아무 행도 바뀌지 않습니다.
UPDATE festival
SET slug = '2026-fall',
    is_public = TRUE,
    ever_published = TRUE,
    slogan = '건대항쟁의 순간을 직접 체험하세요!',
    slogan_en = 'Step into the moment of the Konkuk uprising!',
    control_room_phone = '02-450-3990',
    updated_at = TIMESTAMPADD(HOUR, 9, CURRENT_TIMESTAMP(3))
WHERE name LIKE '%건대항쟁%';

ALTER TABLE festival ALTER COLUMN school_id DROP DEFAULT;
ALTER TABLE festival ALTER COLUMN slug DROP DEFAULT;

ALTER TABLE festival ADD CONSTRAINT fk_festival_school FOREIGN KEY (school_id) REFERENCES school(id);
ALTER TABLE festival ADD CONSTRAINT uk_festival_slug UNIQUE (school_id, slug);

-- 진행 상태는 저장하지 않고 start_at·end_at과 현재 시각으로 계산합니다.
ALTER TABLE festival DROP COLUMN status;

-- 학교 관리자와 축제 관리자의 담당 범위. 부스 담당은 기존 admin_booth를 그대로 씁니다.
CREATE TABLE admin_school (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    admin_account_id BIGINT NOT NULL,
    school_id BIGINT NOT NULL,
    CONSTRAINT uk_admin_school UNIQUE (admin_account_id, school_id),
    CONSTRAINT fk_admin_school_account FOREIGN KEY (admin_account_id) REFERENCES admin_account(id),
    CONSTRAINT fk_admin_school_school FOREIGN KEY (school_id) REFERENCES school(id)
);

CREATE TABLE admin_festival (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    admin_account_id BIGINT NOT NULL,
    festival_id BIGINT NOT NULL,
    CONSTRAINT uk_admin_festival UNIQUE (admin_account_id, festival_id),
    CONSTRAINT fk_admin_festival_account FOREIGN KEY (admin_account_id) REFERENCES admin_account(id),
    CONSTRAINT fk_admin_festival_festival FOREIGN KEY (festival_id) REFERENCES festival(id)
);

-- 학교마다 학번 자릿수가 달라 9자리 고정을 풉니다.
ALTER TABLE waiting MODIFY COLUMN student_number VARCHAR(20) NOT NULL;
