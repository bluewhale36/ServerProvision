-- HF46 ENUM 컬럼 넓히기: Java enum 에 상수를 더한 뒤 DB 컬럼의 ENUM 목록을 넓히지 않아 좁게 남은 여섯 컬럼을 맞춘다.
-- 2026-12-11 운영 배포 때 새 jar 가 만든 스키마와 운영 스키마를 대조해 찾았다.
--
-- 적용: 앱을 내리지 않고 적용할 수 있다. ALTER 권한이 필요하다. 다시 적용해도 안전하다(같은 정의로 다시 선언한다).
-- 있던 값의 순서는 운영 스키마 그대로 두고 모자란 값만 끝에 더한다. 값을 지우지 않으므로 있던 행은 바뀌지 않는다.
-- Hibernate 가 만든 스키마(값이 알파벳 순서)에 적용하면 값의 순서만 이 파일의 순서로 바뀐다.
--
-- 좁게 남은 경위
--   drift.resource_type, orphan_quarantine.resource_type, purge_log.resource_type: MA7 이 ResourceType 에 RAID_CARD 를 더했다.
--   drift.resolved_by, drift_handling.action: S11-2 가 SUPERSEDED 를, MK4-3-1 이 AUTO_APPLY 를 DriftHandlingAction 에 더했다.
--   raid_volume.raid_level: R17-2 가 RaidLevel 에 RAID00, RAID50, RAID60 을 더했다. 정의서는 다섯 레벨만 고르므로 지금 이 컬럼에
--   새 값이 들어가는 경로는 없다. 같은 enum 을 쓰는 컬럼이라 함께 맞춘다.
--
-- 검증: SHOW CREATE TABLE drift; SHOW CREATE TABLE drift_handling; SHOW CREATE TABLE orphan_quarantine;
--       SHOW CREATE TABLE purge_log; SHOW CREATE TABLE raid_volume;

ALTER TABLE `drift`
  MODIFY `resolved_by` enum('ACCEPT_HASH','APPLY','RECHECK_RESOLVED','RESOLVE_DUPLICATE','SCAN_UNOBSERVED','SNOOZE','UNSNOOZE','AUTO_APPLY','SUPERSEDED') DEFAULT NULL;

ALTER TABLE `drift`
  MODIFY `resource_type` enum('BIOS_BUNDLE','BMC_FIRMWARE','BOARD_MODEL','OS_IMAGE','OS_ISO','SUBPROGRAM','RAID_CARD') NOT NULL;

ALTER TABLE `drift_handling`
  MODIFY `action` enum('ACCEPT_HASH','APPLY','RECHECK_RESOLVED','RESOLVE_DUPLICATE','SCAN_UNOBSERVED','SNOOZE','UNSNOOZE','AUTO_APPLY','SUPERSEDED') NOT NULL;

ALTER TABLE `orphan_quarantine`
  MODIFY `resource_type` enum('BIOS_BUNDLE','BMC_FIRMWARE','BOARD_MODEL','OS_IMAGE','OS_ISO','SUBPROGRAM','RAID_CARD') NOT NULL;

ALTER TABLE `purge_log`
  MODIFY `resource_type` enum('BIOS_BUNDLE','BMC_FIRMWARE','BOARD_MODEL','OS_IMAGE','OS_ISO','SUBPROGRAM','RAID_CARD') NOT NULL;

ALTER TABLE `raid_volume`
  MODIFY `raid_level` enum('RAID0','RAID1','RAID5','RAID6','RAID10','RAID00','RAID50','RAID60') DEFAULT NULL COMMENT 'RAID 없음(단독 디스크 보장)은 NULL';
