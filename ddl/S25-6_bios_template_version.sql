-- S25-6: BIOS 세팅 템플릿의 버전 칸(낙관적 잠금).
-- 수정 화면을 연 뒤 그 템플릿이 바뀌었으면 저장을 거절한다. BIOS 펌웨어 승인 창이 더한 호환 펌웨어가
-- 열어 둔 수정 화면의 저장으로 지워지는 것을 막는다.
--
-- 적용: 앱 jar 와 같은 순간에, ddl/S25-5-1_bios_collection.sql 다음에 적용한다.
--       다시 적용해도 안전하다. 있던 행은 0 으로 시작한다.
-- 권한: ALTER 가 필요하다.
-- 절차와 배포 때 볼 것은 docs/deploy/pending/S25.md 에 있다.

ALTER TABLE `bios_setting_template`
  ADD COLUMN IF NOT EXISTS `version` bigint(20) NOT NULL DEFAULT 0 COMMENT 'S25-6 낙관적 잠금의 버전';
