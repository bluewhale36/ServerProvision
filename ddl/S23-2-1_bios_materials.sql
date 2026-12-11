-- S23-2-1: BIOS 자료 저장소. 레지스트리 채집본에 출처를 더하고 SetupData XML 테이블을 만든다.
-- 적용: 앱 jar 와 같은 순간에. 다시 적용해도 안전하다(IF NOT EXISTS).
-- 출처 컬럼은 ENUM 이 아니라 varchar 다. ddl-auto=update 로 만든 스키마의 enum CHECK 함정(MA8 실측)을 피한다.
-- 기존 bios_registry_snapshot 행은 DEFAULT 로 전부 CAPTURED 가 된다(지금까지 모든 행이 BMC 채집이라 사실과 같다).
-- 검증: SHOW CREATE TABLE bios_registry_snapshot; SHOW CREATE TABLE bios_setup_data_snapshot;

ALTER TABLE `bios_registry_snapshot`
  ADD COLUMN IF NOT EXISTS `origin` varchar(16) NOT NULL DEFAULT 'CAPTURED'
    COMMENT 'S23-2-1 BiosMaterialOrigin: CAPTURED(BMC 채집) UPLOADED(관리자 업로드)' AFTER `bios_version`,
  ADD COLUMN IF NOT EXISTS `uploaded_by` varchar(64) DEFAULT NULL
    COMMENT 'S23-2-1 업로드한 사용자 이름(채집본은 NULL)' AFTER `guest_server_id`;

CREATE TABLE IF NOT EXISTS `bios_setup_data_snapshot` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `board_model_id` bigint(20) NOT NULL,
  `bios_version` varchar(64) NOT NULL,
  `origin` varchar(16) NOT NULL COMMENT 'BiosMaterialOrigin',
  `captured_at` datetime(6) NOT NULL COMMENT '채집 시각 또는 업로드 시각',
  `source_bmc_ip` varchar(15) DEFAULT NULL COMMENT '채집본만',
  `guest_server_id` uuid DEFAULT NULL COMMENT '채집본만, 소프트 참조',
  `uploaded_by` varchar(64) DEFAULT NULL COMMENT '업로드본만',
  `file_name` varchar(255) DEFAULT NULL COMMENT '업로드 원본 파일 이름',
  `page_count` int(11) NOT NULL COMMENT '파싱한 Page 수(형식 검사 결과, 목록 표시용)',
  `content_sha256` char(64) NOT NULL,
  `content` longblob NOT NULL COMMENT '원본 바이트 그대로(UTF-16LE BOM 보존, 파서가 BOM 으로 인코딩을 판별)',
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bios_setup_data_snapshot_board_version` (`board_model_id`,`bios_version`),
  CONSTRAINT `fk_bios_setup_data_snapshot_board_model` FOREIGN KEY (`board_model_id`)
    REFERENCES `board_model` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
