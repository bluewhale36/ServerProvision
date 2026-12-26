-- HF79: 자원 일곱 표의 낙관적 잠금 열과 드리프트 조회 인덱스.
-- 한 요청이 행을 읽은 뒤 다른 요청이 그 행을 고쳤으면, 먼저 읽은 쪽의 저장을 거절한다.
-- 내용 수용처럼 파일 해시를 계산하는 동안 같은 행을 고친 요청이 덮이는 것을 막는다.
--
-- 적용: 앱 jar 보다 먼저 적용한다. 새 jar 는 이 열이 없으면 뜨지 않는다(ddl-auto=validate).
--       옛 jar 는 이 열이 있어도 돈다(INSERT 가 열을 빼고 보내면 DEFAULT 0 이 채운다).
--       다시 적용해도 안전하다. 있던 행은 0 으로 시작한다.
-- 권한: ALTER, INDEX 가 필요하다.
-- 절차와 배포 때 볼 것은 docs/deploy/pending/HF79.md 에 있다.

ALTER TABLE `board_model`
  ADD COLUMN IF NOT EXISTS `lock_version` bigint(20) NOT NULL DEFAULT 0 COMMENT 'HF79 낙관적 잠금';
ALTER TABLE `raid_card`
  ADD COLUMN IF NOT EXISTS `lock_version` bigint(20) NOT NULL DEFAULT 0 COMMENT 'HF79 낙관적 잠금';
ALTER TABLE `board_bios`
  ADD COLUMN IF NOT EXISTS `lock_version` bigint(20) NOT NULL DEFAULT 0 COMMENT 'HF79 낙관적 잠금';
ALTER TABLE `board_bmc`
  ADD COLUMN IF NOT EXISTS `lock_version` bigint(20) NOT NULL DEFAULT 0 COMMENT 'HF79 낙관적 잠금';
ALTER TABLE `os_metadata`
  ADD COLUMN IF NOT EXISTS `lock_version` bigint(20) NOT NULL DEFAULT 0 COMMENT 'HF79 낙관적 잠금';
ALTER TABLE `iso`
  ADD COLUMN IF NOT EXISTS `lock_version` bigint(20) NOT NULL DEFAULT 0 COMMENT 'HF79 낙관적 잠금';
ALTER TABLE `subprogram`
  ADD COLUMN IF NOT EXISTS `lock_version` bigint(20) NOT NULL DEFAULT 0 COMMENT 'HF79 낙관적 잠금';

-- 점검과 펌웨어 판정이 자원마다 신원으로 열린 문제를 찾는 조회의 인덱스.
-- sql/MK4-1_drift_persistence.sql 에만 있던 정의를 여기에도 둔다. 이미 있으면 건너뛴다.
CREATE INDEX IF NOT EXISTS `idx_drift_identity` ON `drift` (`resource_type`, `resource_id`, `kind`, `status`);
