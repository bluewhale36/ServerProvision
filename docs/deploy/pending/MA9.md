# MA9 ISO 이름

ISO 에 필수 이름 칼럼을 더한다. 이름은 DB 에만 있는 표지라 파일과 마커는 바뀌지 않는다.

## DDL 과 DML

- 파일: `ddl/MA9_iso_name.sql`
- 적용 시점: jar 와 같은 순간. 옛 jar 를 멈추고 DDL 을 적용한 뒤 새 jar 를 띄운다.
  - 새 jar 는 `ddl-auto=validate` 라 칼럼이 없으면 기동하지 않는다.
  - 옛 jar 는 이름 없이 ISO 를 저장하므로, DDL 뒤에 옛 jar 로 ISO 를 등록하면 NOT NULL 에 걸려 실패한다.
- 적용 계정: ALTER 와 UPDATE 권한
- 기존 행은 경로의 파일 이름으로 채운다. 128 자를 넘는 파일 이름은 앞 128 자로 자른다.
- 확인 SQL:

```sql
SHOW CREATE TABLE iso;   -- `name` varchar(128) NOT NULL
SELECT COUNT(*) FROM iso WHERE name IS NULL OR name = '';   -- 0
```

## 점검 SQL

읽기 전용. DDL 적용 전에 돌려 결과를 사용자에게 보인다.

```sql
-- 파일 이름이 128 자를 넘어 잘릴 행
SELECT id, iso_path FROM iso WHERE CHAR_LENGTH(SUBSTRING_INDEX(iso_path, '/', -1)) > 128;

-- 같은 OS 버전 안에서 같은 파일 이름을 쓰는 행(채운 뒤 이름이 겹친다)
SELECT os_metadata_id, SUBSTRING_INDEX(iso_path, '/', -1) AS file_name, COUNT(*) AS cnt
FROM iso GROUP BY os_metadata_id, file_name HAVING cnt > 1;
```

두 결과 모두 적용을 막지 않는다. 이름이 겹쳐도 등록과 삭제는 경로로 구별된다. 행이 나오면 적용 뒤 ISO 수정 화면에서 이름을 고칠지 사용자가 정한다.

## 사용자 결정

운영과 스테이징 적용 시점은 사용자가 지시한다.
