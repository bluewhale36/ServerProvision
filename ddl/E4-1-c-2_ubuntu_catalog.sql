-- E4-1-c-2 Ubuntu 카탈로그: OSName 에 Ubuntu LTS 판 상수(UBUNTU_22_04, UBUNTU_24_04)를 더하고 옮길 수 있는 행만 옮긴다.
-- 적용: S23-1 DDL 뒤, 앱 jar 와 같은 순간에(ddl-auto=validate). 다시 적용해도 안전하다(MODIFY 는 같은 결과, UPDATE 는 조건이 멱등).
-- 적용 계정: ALTER, UPDATE 권한(claude_code 가능).
--
-- 1) 두 컬럼(os_metadata.os_name, subprogram.os_name)의 ENUM 에 새 값 둘을 더한다. 목록은 Java enum OSName 의 선언 순서와 같다.
--    옛 UBUNTU 는 미지원 상수로 남는다(제거는 운영 점검 뒤 따로, plan Q20).
-- 2) 버전이 22.04 또는 24.04 판인 os_metadata 행만 옮긴다. 다른 버전의 UBUNTU 행과 UBUNTU 드라이버는 그대로 남아
--    화면에 '미지원' 으로 보인다(드라이버 행에는 버전이 없어 판을 정할 수 없다).
--
-- 적용 전 점검: docs/deploy/pending/E4-1-c.md 의 점검 SQL(읽기 전용).
-- 확인: SHOW CREATE TABLE os_metadata; SHOW CREATE TABLE subprogram; SELECT os_name, os_version FROM os_metadata WHERE os_name LIKE 'UBUNTU%';
--
-- ddl-auto=update 로 만든 샌드박스는 enum 컬럼에 Hibernate 가 만든 CHECK 제약이 붙어 있을 수 있다(MA8 선례).
-- 그 경우 아래 UPDATE 가 CHECK 에 걸리면 그 제약을 지운 뒤 다시 적용한다(운영 · 스테이징은 수동 DDL 이라 CHECK 없음).

-- ① ENUM 에 새 값 추가
ALTER TABLE `os_metadata`
  MODIFY `os_name` ENUM('ROCKY_LINUX_8','ROCKY_LINUX_9','ROCKY_LINUX_10',
                        'RHEL_8','RHEL_9','RHEL_10',
                        'WINDOWS_SERVER_2025','UBUNTU_22_04','UBUNTU_24_04',
                        'UBUNTU','ROCKY_LINUX','CENTOS','WINDOWS','WINDOWS_SERVER') NOT NULL;

ALTER TABLE `subprogram`
  MODIFY `os_name` ENUM('ROCKY_LINUX_8','ROCKY_LINUX_9','ROCKY_LINUX_10',
                        'RHEL_8','RHEL_9','RHEL_10',
                        'WINDOWS_SERVER_2025','UBUNTU_22_04','UBUNTU_24_04',
                        'UBUNTU','ROCKY_LINUX','CENTOS','WINDOWS','WINDOWS_SERVER') DEFAULT NULL;

-- ② 행 이전: os_metadata
UPDATE `os_metadata`
   SET `os_name` = 'UBUNTU_22_04'
 WHERE `os_name` = 'UBUNTU'
   AND (TRIM(`os_version`) = '22.04' OR TRIM(`os_version`) LIKE '22.04.%');

UPDATE `os_metadata`
   SET `os_name` = 'UBUNTU_24_04'
 WHERE `os_name` = 'UBUNTU'
   AND (TRIM(`os_version`) = '24.04' OR TRIM(`os_version`) LIKE '24.04.%');
