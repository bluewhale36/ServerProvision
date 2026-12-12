-- S25-1: BIOS 펌웨어 승인과 자료 연결.
-- BIOS 펌웨어에 승인 상태를 두고, BIOS 자료(속성 JSON, 메뉴 XML)의 주인을 (메인보드, 버전)에서 BIOS 펌웨어로 옮긴다.
--
-- 적용: 앱 jar 와 같은 순간에, ddl/S23-2-1_bios_materials.sql 과 ddl/S23-2-3_board_support.sql 다음에 적용한다.
--       다시 적용해도 안전하다. 중간에 멈춘 적용을 처음부터 그대로 다시 돌릴 수 있고, 끝난 뒤에 다시 돌리면 바뀌는 것이 없다.
-- 권한: ALTER, UPDATE 가 필요하다.
-- 이 파일 다음에 scripts/deploy/s25-1-bios-materials.py 가 만든 SQL 을 적용한다(메뉴 XML 넣기, 넘긴 펌웨어의 승인).
-- 절차와 점검 SQL 은 docs/deploy/pending/S25.md 에 있다.
--
-- 옛 컬럼(board_model_id)이 있을 때만 해야 하는 일과 이름이 환경마다 다른 키는 information_schema 를 보고 정한다(HF26 과 같은 방식).
-- 외래 키 이름은 수동 DDL 로 만든 스키마와 ddl-auto=update 로 만든 스키마가 다르다(2026-11-30 로컬 개발 DB 실측).

-- 1. 승인 상태. 기존 펌웨어는 모두 미검증으로 시작하고, 승인으로 넘기는 일은 이 파일 다음의 SQL 이 한다.
--    상태 컬럼은 ENUM 이 아니라 varchar 다(ddl-auto=update 로 만든 스키마의 enum CHECK 함정, MA8 실측).
ALTER TABLE `board_bios`
  ADD COLUMN IF NOT EXISTS `approval_status` varchar(16) NOT NULL DEFAULT 'UNVERIFIED'
    COMMENT 'S25-1 BiosFirmwareApprovalStatus: UNVERIFIED(미검증) APPROVED(승인)',
  ADD COLUMN IF NOT EXISTS `approval_changed_at` datetime(6) DEFAULT NULL
    COMMENT 'S25-1 승인 상태를 마지막으로 바꾼 시각(바꾼 적 없으면 NULL)',
  ADD COLUMN IF NOT EXISTS `approval_changed_by` varchar(64) DEFAULT NULL
    COMMENT 'S25-1 승인 상태를 마지막으로 바꾼 사용자';

-- 2. 자료의 주인 컬럼. 전환이 끝날 때까지는 NULL 을 허용한다.
--    출처 컬럼은 varchar 로 맞춘다. 수동 DDL 로 만든 스키마에서는 이미 varchar 라 달라지는 것이 없다.
--    ddl-auto=update 로 만든 스키마(샌드박스)에서는 enum 이라 새 값(TRANSFERRED)이 들어가지 않는다.
ALTER TABLE `bios_registry_snapshot`
  ADD COLUMN IF NOT EXISTS `board_bios_id` bigint(20) DEFAULT NULL AFTER `id`,
  MODIFY `origin` varchar(16) NOT NULL DEFAULT 'CAPTURED'
    COMMENT 'BiosMaterialOrigin: CAPTURED(BMC 채집) UPLOADED(관리자 업로드) TRANSFERRED(S25-1 배포 때 넘김)';
ALTER TABLE `bios_setup_data_snapshot`
  ADD COLUMN IF NOT EXISTS `board_bios_id` bigint(20) DEFAULT NULL AFTER `id`,
  MODIFY `origin` varchar(16) NOT NULL
    COMMENT 'BiosMaterialOrigin: CAPTURED(BMC 채집) UPLOADED(관리자 업로드) TRANSFERRED(S25-1 배포 때 넘김)';

-- 3. 전환: 버전이 같은 펌웨어에 자료를 잇고 넘긴 자료(TRANSFERRED)로 표시한다.
--    board_bios 에는 (메인보드, 버전) 유일 키가 없어 휴지통 행과 살아 있는 행이 같은 버전일 수 있다.
--    그때는 살아 있는 행에 잇고, 그것도 여럿이면 나중에 등록한 행에 잇는다.
--    옛 컬럼을 읽는 UPDATE 라서 그 컬럼이 남아 있을 때만 실행한다(6 번까지 끝난 뒤의 재적용에서는 건너뛴다).
SET @old := (SELECT COUNT(*) FROM information_schema.COLUMNS c
              WHERE c.TABLE_SCHEMA = DATABASE() AND c.TABLE_NAME = 'bios_registry_snapshot'
                AND c.COLUMN_NAME = 'board_model_id');
SET @dml := IF(@old = 0, 'DO 0', '
UPDATE bios_registry_snapshot s
   SET s.board_bios_id = (SELECT b.id FROM board_bios b
                           WHERE b.board_model_id = s.board_model_id AND b.version = s.bios_version
                           ORDER BY b.is_deleted ASC, b.id DESC LIMIT 1),
       s.origin = ''TRANSFERRED''
 WHERE s.board_bios_id IS NULL
   AND EXISTS (SELECT 1 FROM board_bios b
                WHERE b.board_model_id = s.board_model_id AND b.version = s.bios_version)');
PREPARE stmt FROM @dml; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @old := (SELECT COUNT(*) FROM information_schema.COLUMNS c
              WHERE c.TABLE_SCHEMA = DATABASE() AND c.TABLE_NAME = 'bios_setup_data_snapshot'
                AND c.COLUMN_NAME = 'board_model_id');
SET @dml := IF(@old = 0, 'DO 0', '
UPDATE bios_setup_data_snapshot s
   SET s.board_bios_id = (SELECT b.id FROM board_bios b
                           WHERE b.board_model_id = s.board_model_id AND b.version = s.bios_version
                           ORDER BY b.is_deleted ASC, b.id DESC LIMIT 1),
       s.origin = ''TRANSFERRED''
 WHERE s.board_bios_id IS NULL
   AND EXISTS (SELECT 1 FROM board_bios b
                WHERE b.board_model_id = s.board_model_id AND b.version = s.bios_version)');
PREPARE stmt FROM @dml; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. 점검: 이을 펌웨어가 없는 자료 행. 둘 다 0 이어야 한다.
--    0 이 아니면 5 번에서 이 파일이 멈춘다. 그 행을 지울지, 그 버전의 펌웨어를 먼저 등록할지는 사용자가 정한다.
SELECT 'bios_registry_snapshot 의 주인 없는 행' AS 점검, COUNT(*) AS 행수
  FROM `bios_registry_snapshot` WHERE `board_bios_id` IS NULL
UNION ALL
SELECT 'bios_setup_data_snapshot 의 주인 없는 행', COUNT(*)
  FROM `bios_setup_data_snapshot` WHERE `board_bios_id` IS NULL;

-- 5. 주인을 비울 수 없게 한다. 주인 없는 행이 있으면 여기서 멈춘다.
--    멈춰도 옛 컬럼과 키는 그대로 남으므로, 그 행을 처리한 뒤 이 파일을 처음부터 다시 적용하면 된다.
--    두 표를 모두 지난 뒤에 6 번으로 간다.
ALTER TABLE `bios_registry_snapshot`
  MODIFY `board_bios_id` bigint(20) NOT NULL COMMENT 'S25-1 이 자료의 주인인 BIOS 펌웨어';
ALTER TABLE `bios_setup_data_snapshot`
  MODIFY `board_bios_id` bigint(20) NOT NULL COMMENT 'S25-1 이 자료의 주인인 BIOS 펌웨어';

-- 6. 키를 펌웨어로 옮긴다. 펌웨어마다 자료 한 벌이고, 펌웨어를 영구 삭제하면 그 자료도 함께 지워진다.
--    옛 외래 키와 옛 유일 키는 이름을 적지 않고 (표, 열)로 찾아 지운다. 옛 외래 키가 옛 유일 키를 색인으로 쓰므로
--    외래 키를 먼저 지운다. 새 외래 키는 아직 없을 때만 건다. 여기부터는 데이터에 따라 실패하지 않는다.

-- bios_registry_snapshot
SET @fk := (SELECT k.CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE k
             WHERE k.TABLE_SCHEMA = DATABASE() AND k.TABLE_NAME = 'bios_registry_snapshot'
               AND k.COLUMN_NAME = 'board_model_id' AND k.REFERENCED_TABLE_NAME = 'board_model' LIMIT 1);
SET @ddl := IF(@fk IS NULL, 'DO 0', CONCAT('ALTER TABLE bios_registry_snapshot DROP FOREIGN KEY `', @fk, '`'));
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @uk := (SELECT s.INDEX_NAME FROM information_schema.STATISTICS s
             WHERE s.TABLE_SCHEMA = DATABASE() AND s.TABLE_NAME = 'bios_registry_snapshot'
               AND s.COLUMN_NAME = 'board_model_id' AND s.NON_UNIQUE = 0 LIMIT 1);
SET @ddl := IF(@uk IS NULL, 'DO 0', CONCAT('ALTER TABLE bios_registry_snapshot DROP INDEX `', @uk, '`'));
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
ALTER TABLE `bios_registry_snapshot`
  DROP COLUMN IF EXISTS `board_model_id`,
  ADD UNIQUE INDEX IF NOT EXISTS `uk_bios_registry_snapshot_bios` (`board_bios_id`);
SET @fk := (SELECT k.CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE k
             WHERE k.TABLE_SCHEMA = DATABASE() AND k.TABLE_NAME = 'bios_registry_snapshot'
               AND k.COLUMN_NAME = 'board_bios_id' AND k.REFERENCED_TABLE_NAME = 'board_bios' LIMIT 1);
SET @ddl := IF(@fk IS NOT NULL, 'DO 0', 'ALTER TABLE bios_registry_snapshot ADD CONSTRAINT fk_bios_registry_snapshot_bios
    FOREIGN KEY (board_bios_id) REFERENCES board_bios (id) ON DELETE CASCADE');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- bios_setup_data_snapshot
SET @fk := (SELECT k.CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE k
             WHERE k.TABLE_SCHEMA = DATABASE() AND k.TABLE_NAME = 'bios_setup_data_snapshot'
               AND k.COLUMN_NAME = 'board_model_id' AND k.REFERENCED_TABLE_NAME = 'board_model' LIMIT 1);
SET @ddl := IF(@fk IS NULL, 'DO 0', CONCAT('ALTER TABLE bios_setup_data_snapshot DROP FOREIGN KEY `', @fk, '`'));
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @uk := (SELECT s.INDEX_NAME FROM information_schema.STATISTICS s
             WHERE s.TABLE_SCHEMA = DATABASE() AND s.TABLE_NAME = 'bios_setup_data_snapshot'
               AND s.COLUMN_NAME = 'board_model_id' AND s.NON_UNIQUE = 0 LIMIT 1);
SET @ddl := IF(@uk IS NULL, 'DO 0', CONCAT('ALTER TABLE bios_setup_data_snapshot DROP INDEX `', @uk, '`'));
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
ALTER TABLE `bios_setup_data_snapshot`
  DROP COLUMN IF EXISTS `board_model_id`,
  ADD UNIQUE INDEX IF NOT EXISTS `uk_bios_setup_data_snapshot_bios` (`board_bios_id`);
SET @fk := (SELECT k.CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE k
             WHERE k.TABLE_SCHEMA = DATABASE() AND k.TABLE_NAME = 'bios_setup_data_snapshot'
               AND k.COLUMN_NAME = 'board_bios_id' AND k.REFERENCED_TABLE_NAME = 'board_bios' LIMIT 1);
SET @ddl := IF(@fk IS NOT NULL, 'DO 0', 'ALTER TABLE bios_setup_data_snapshot ADD CONSTRAINT fk_bios_setup_data_snapshot_bios
    FOREIGN KEY (board_bios_id) REFERENCES board_bios (id) ON DELETE CASCADE');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 검증: SHOW CREATE TABLE board_bios; SHOW CREATE TABLE bios_registry_snapshot; SHOW CREATE TABLE bios_setup_data_snapshot;
--       두 자료 표에 board_model_id 가 없고, 키는 PRIMARY 와 uk_..._bios, 외래 키는 fk_..._bios(ON DELETE CASCADE) 하나여야 한다.
