-- U13 배포 DML: 패키지 그룹을 추출해 둔 ISO 의 추출 완료 표시를 비워 화면에서 [추출] 을 다시 누를 수 있게 한다.
-- 추출은 그룹 코드 기준 upsert 라 그룹 id 가 바뀌지 않고, 정의서가 고른 그룹은 그대로다. 정의서의 ISO 선택은 추출 표시와 무관하다.
-- 적용 시점: ddl/U13_package_group_user_visible.sql 과 새 jar 뒤. 적용 뒤 운영자가 OS 관리 화면에서 해당 ISO 마다 [추출] 을 누른다.
-- 확인: 아래 SELECT 가 대상 ISO 를 보이고, 재추출 뒤 is_user_visible = 1 인 그룹과 environment_mandatory_group 행이 생긴다.
SELECT i.id, i.name, i.extracted_at
FROM iso i
WHERE i.extracted_at IS NOT NULL
  AND EXISTS (SELECT 1 FROM iso_package_group ipg WHERE ipg.iso_id = i.id);

UPDATE iso i
SET i.extracted_at = NULL
WHERE i.extracted_at IS NOT NULL
  AND EXISTS (SELECT 1 FROM iso_package_group ipg WHERE ipg.iso_id = i.id);

-- 재추출 뒤 확인(ISO 마다 사용자 표시 그룹 수):
-- SELECT ipg.iso_id, SUM(g.is_user_visible = 1) AS user_visible_groups, COUNT(*) AS groups
-- FROM iso_package_group ipg JOIN os_package_group g ON g.id = ipg.os_package_group_id GROUP BY ipg.iso_id;

-- 재추출 뒤 확인(OS 마다 늘 깔리는 그룹이 있는 환경 수, U13 추가 수정):
-- SELECT e.os_metadata_id, COUNT(DISTINCT emg.os_environment_id) AS envs_with_mandatory, COUNT(*) AS mandatory_links
-- FROM environment_mandatory_group emg JOIN os_environment e ON e.id = emg.os_environment_id GROUP BY e.os_metadata_id;
