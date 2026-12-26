-- U13 패키지 그룹의 사용자 표시 여부(comps <uservisible>). 정의서는 환경의 그룹에 더해 이 그룹들을 고를 수 있다.
-- 적용 계정: ALTER 권한 필요(claude_code 가능). 적용 시점: 새 jar 앞(ddl-auto=validate 가 이 열을 찾는다).
-- 이미 있는 행은 0(보이지 않음)이다. 배포 대기 docs/deploy/pending/U13.md 의 재추출을 마치기 전까지 선택지는 지금과 같다.
-- 다시 적용해도 안전하다(열이 있으면 건너뛴다). 확인: SHOW CREATE TABLE os_package_group;
SET @has := (SELECT COUNT(*) FROM information_schema.COLUMNS
             WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'os_package_group' AND COLUMN_NAME = 'is_user_visible');
SET @sql := IF(@has = 0,
               'ALTER TABLE `os_package_group` ADD COLUMN `is_user_visible` bit(1) NOT NULL DEFAULT b''0''',
               'SELECT ''is_user_visible already exists''');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
