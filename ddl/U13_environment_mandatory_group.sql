-- U13 추가 수정: 환경마다 늘 깔리는 패키지 그룹(comps <grouplist>)을 따로 둔다. 정의서 선택지는 이 그룹들을 뺀다.
-- environment_package_group(grouplist 와 optionlist 를 합친 것)은 그대로 두고 관리 화면이 계속 읽는다.
-- 적용 계정: CREATE 권한 필요(claude_code 가능). 적용 시점: 새 jar 앞(ddl-auto=validate 가 이 표를 찾는다).
-- 처음에는 비어 있다. 배포 대기 docs/deploy/pending/U13.md 의 재추출을 마치기 전까지 선택지는 U13 과 같다.
-- 다시 적용해도 안전하다(표가 있으면 건너뛴다). 확인: SHOW CREATE TABLE environment_mandatory_group;
CREATE TABLE IF NOT EXISTS `environment_mandatory_group` (
  `os_environment_id` bigint(20) NOT NULL,
  `os_package_group_id` bigint(20) NOT NULL,
  KEY `FK_env_mandatory_group_env` (`os_environment_id`),
  KEY `FK_env_mandatory_group_group` (`os_package_group_id`),
  CONSTRAINT `FK_env_mandatory_group_env` FOREIGN KEY (`os_environment_id`) REFERENCES `os_environment` (`id`) ON DELETE CASCADE,
  CONSTRAINT `FK_env_mandatory_group_group` FOREIGN KEY (`os_package_group_id`) REFERENCES `os_package_group` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
