-- MA9 — ISO 이름(화면에서 ISO 를 부르는 DB 표지)
-- 적용 계정: ALTER · UPDATE 권한 필요 (claude_code 가능). 적용 후 SHOW CREATE TABLE iso 로 검증.
--
-- ISO 는 이름이 필수다. 이름은 DB 에만 있는 표지라 바꿔도 디스크의 파일 이름과 마커는 그대로다.
-- 기존 행은 경로의 파일 이름으로 채운다. 칼럼 길이 128 을 넘는 파일 이름은 앞 128 자로 자른다.
--
-- 세 단계로 나눈다. MariaDB 는 기본값 없는 NOT NULL 칼럼을 한 번에 더하면 기존 행을 빈 문자열로 채우고 실패하지 않는다.
-- 그러면 이름 없는 행이 필수 칼럼을 통과한 채 남는다. 그래서 NULL 로 더하고 채운 뒤 NOT NULL 로 바꾼다.
-- 3 단계는 채우지 못한 행이 남아 있으면 실패해 빈 이름을 막는다.
ALTER TABLE iso ADD COLUMN name VARCHAR(128) NULL AFTER os_metadata_id;
UPDATE iso SET name = LEFT(SUBSTRING_INDEX(iso_path, '/', -1), 128) WHERE name IS NULL;
ALTER TABLE iso MODIFY COLUMN name VARCHAR(128) NOT NULL;
