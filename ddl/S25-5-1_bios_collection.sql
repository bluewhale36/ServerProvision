-- S25-5-1: BIOS 자료 수집의 기록.
-- 관리자가 개시하지 않은 서버에 BIOS 펌웨어를 굽는 실행 한 건이 한 행이다. 서버의 프로비저닝 기록(provisioning_history)과 따로 둔다.
--
-- 적용: 앱 jar 와 같은 순간에, ddl/S25-2_bios_template_firmware.sql 다음에 적용한다. 다시 적용해도 안전하다.
-- 권한: CREATE 가 필요하다.
-- 절차와 점검 SQL 은 docs/deploy/pending/S25.md 에 있다.
--
-- stage, outcome, failure 는 ENUM 이 아니라 varchar 다(ddl-auto=update 로 만든 스키마의 enum CHECK 함정, MA8 실측).
-- active_server_id 와 active_bios_id 는 진행 중인 행만 값을 갖는다. 유일 색인이 한 서버와 한 펌웨어에 진행 중인 수집을 하나로 묶는다.

CREATE TABLE IF NOT EXISTS `bios_collection` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `guest_server_id` uuid NOT NULL,
  `bios_id` bigint(20) DEFAULT NULL COMMENT '구운 BIOS 펌웨어. 펌웨어가 영구 삭제되면 NULL',
  `firmware_name` varchar(255) NOT NULL COMMENT '시작할 때의 펌웨어 이름',
  `target_version` varchar(64) NOT NULL COMMENT '시작할 때의 펌웨어 버전. 버전 확인의 기준',
  `requested_by` varchar(64) DEFAULT NULL COMMENT '실행한 사용자',
  `stage` varchar(24) NOT NULL COMMENT 'BiosCollectionStage: REQUESTED POWERED_OFF FLASHING FLASHED AWAITING_RETURN VERIFIED ABORTING',
  `outcome` varchar(16) NOT NULL COMMENT 'BiosCollectionOutcome: RUNNING SUCCEEDED FAILED',
  `failure` varchar(40) DEFAULT NULL COMMENT 'BiosCollectionFailure',
  `failure_detail` varchar(500) DEFAULT NULL,
  `flash_task_path` varchar(255) DEFAULT NULL COMMENT 'BMC 가 준 굽기 작업 경로',
  `started_at` datetime(6) NOT NULL,
  `powered_off_at` datetime(6) DEFAULT NULL,
  `flash_started_at` datetime(6) DEFAULT NULL,
  `flash_finished_at` datetime(6) DEFAULT NULL,
  `powered_on_at` datetime(6) DEFAULT NULL,
  `wait_since` datetime(6) NOT NULL COMMENT '지금 단계의 시한을 재는 기점',
  `verified_version` varchar(64) DEFAULT NULL COMMENT '구운 뒤 BMC 에서 읽은 버전',
  `finished_at` datetime(6) DEFAULT NULL,
  `retry_count` int(11) NOT NULL DEFAULT 0,
  `active_server_id` uuid DEFAULT NULL COMMENT '진행 중일 때만 서버 id',
  `active_bios_id` bigint(20) DEFAULT NULL COMMENT '진행 중일 때만 펌웨어 id',
  `version` bigint(20) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bios_collection_active_server` (`active_server_id`),
  UNIQUE KEY `uk_bios_collection_active_bios` (`active_bios_id`),
  KEY `idx_bios_collection_guest_server` (`guest_server_id`),
  KEY `idx_bios_collection_bios` (`bios_id`),
  CONSTRAINT `fk_bios_collection_guest_server` FOREIGN KEY (`guest_server_id`) REFERENCES `guest_server` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_bios_collection_bios` FOREIGN KEY (`bios_id`) REFERENCES `board_bios` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
