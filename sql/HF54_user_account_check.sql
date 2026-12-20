-- HF54 읽기 전용 점검: 새 저장 규칙에 걸리는 리눅스 사용자.
--   ① 비밀번호가 없는 사용자(RHEL 계열, Ubuntu 모두)
--   ② Ubuntu(Debian 계열) 정의서에서 sudo 가 꺼진 첫 사용자
-- HF54 뒤로 이런 정의서는 수정해 저장할 때 400 으로 막히고, 이미 할당한 서버는 OS 설치 단계에서 막힘 사유와 함께 멈춘다.
-- 적용 시점: 새 jar 배포 전후 아무 때나. 쓰기가 없다. MariaDB 10.6 이상(JSON_TABLE).
-- 결과 행이 있으면 정의서 이름을 사용자에게 알린다. 정의서는 화면에서 고치고, 할당 행은 정의서를 고친 뒤 다시 할당한다.
-- 휴지통의 정의서(is_deleted = 1)도 낸다. 복원하면 다시 쓰이기 때문이다. 할당 행의 consumed_at 이 있으면 그 서버는 이미 이 값으로
-- 개시했다. Ubuntu 22.04 로 설치를 마쳤다면 설치된 계정에 결함이 남아 있을 수 있다(설치된 서버의 계정은 HF54 범위 밖, 사용자가 정한다).
-- 옛 저장본은 비밀번호를 password 칸에 실었다(isPasswordEncrypted). 그 칸도 값으로 센다.
SELECT 'DEFINITION'                AS source,
       sd.id                       AS definition_id,
       sd.name                     AS definition_name,
       sd.is_deleted               AS is_deleted,
       NULL                        AS guest_server_id,
       NULL                        AS consumed_at,
       JSON_VALUE(sp.payload_json, '$.osFamily') AS os_family,
       u.ord                       AS user_order,
       u.username                  AS username,
       CASE WHEN COALESCE(u.password_hash, '') = '' AND COALESCE(u.password_plain, '') = '' THEN 'PASSWORD_MISSING'
            ELSE 'FIRST_USER_NOT_SUDO' END AS problem
FROM setting_definition sd
JOIN setting_process sp ON sp.setting_definition_id = sd.id AND sp.process_type = 'OS_INSTALLATION'
JOIN JSON_TABLE(sp.payload_json, '$.users[*]' COLUMNS (
         ord            FOR ORDINALITY,
         username       VARCHAR(64)  PATH '$.username',
         password_hash  VARCHAR(255) PATH '$.passwordHash',
         password_plain VARCHAR(255) PATH '$.password',
         is_sudoer      VARCHAR(8)   PATH '$.isSudoer')) u
WHERE JSON_VALUE(sp.payload_json, '$.osFamily') IN ('RHEL_BASED', 'DEBIAN_BASED')
  AND ((COALESCE(u.password_hash, '') = '' AND COALESCE(u.password_plain, '') = '')
       OR (JSON_VALUE(sp.payload_json, '$.osFamily') = 'DEBIAN_BASED' AND u.ord = 1 AND COALESCE(u.is_sudoer, 'false') <> 'true'))
UNION ALL
SELECT 'ASSIGNMENT',
       sas.definition_id,
       sas.definition_name,
       NULL,
       sas.guest_server_id,
       sas.consumed_at,
       JSON_VALUE(aps.payload_json, '$.osFamily'),
       u.ord,
       u.username,
       CASE WHEN COALESCE(u.password_hash, '') = '' AND COALESCE(u.password_plain, '') = '' THEN 'PASSWORD_MISSING'
            ELSE 'FIRST_USER_NOT_SUDO' END
FROM setting_assignment_snapshot sas
JOIN assigned_process_snapshot aps ON aps.assignment_id = sas.id AND aps.process_type = 'OS_INSTALLATION'
JOIN JSON_TABLE(aps.payload_json, '$.users[*]' COLUMNS (
         ord            FOR ORDINALITY,
         username       VARCHAR(64)  PATH '$.username',
         password_hash  VARCHAR(255) PATH '$.passwordHash',
         password_plain VARCHAR(255) PATH '$.password',
         is_sudoer      VARCHAR(8)   PATH '$.isSudoer')) u
WHERE sas.superseded_at IS NULL
  AND JSON_VALUE(aps.payload_json, '$.osFamily') IN ('RHEL_BASED', 'DEBIAN_BASED')
  AND ((COALESCE(u.password_hash, '') = '' AND COALESCE(u.password_plain, '') = '')
       OR (JSON_VALUE(aps.payload_json, '$.osFamily') = 'DEBIAN_BASED' AND u.ord = 1 AND COALESCE(u.is_sudoer, 'false') <> 'true'))
ORDER BY source, definition_id, user_order;
