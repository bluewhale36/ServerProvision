-- S25-2: BIOS 세팅 템플릿의 기준 펌웨어와 호환 펌웨어.
-- 템플릿에 기준 BIOS 펌웨어(base_bios_id)를 두고, 호환 BIOS 펌웨어를 조인 표(bios_setting_template_compat)에 둔다.
-- 이미 있는 템플릿은 그 메인보드의 최신 승인 펌웨어를 기준으로, 그보다 하위 버전인 승인 펌웨어를 모두 호환으로 채운다(사용자 결정).
--
-- 적용: 앱 jar 와 같은 순간에, ddl/S25-1_bios_fw_approval.sql 과 scripts/deploy/s25-1-bios-materials.py 가 만든 SQL 다음에 적용한다.
--       전환이 승인 상태를 읽으므로 펌웨어를 승인으로 넘긴 뒤여야 한다.
--       다시 적용해도 안전하다. 중간에 멈춘 적용을 처음부터 그대로 다시 돌릴 수 있고, 끝난 뒤에 다시 돌리면 바뀌는 것이 없다.
-- 권한: CREATE, ALTER, INSERT, UPDATE 가 필요하다.
-- 절차와 점검 SQL 은 docs/deploy/pending/S25.md 에 있다.
--
-- 전환(3, 5 번)은 기준 컬럼이 아직 NULL 을 허용할 때만 실행한다. 6 번까지 끝난 뒤의 재적용에서 다시 돌면,
-- 운영자가 호환에서 뺀 펌웨어가 되살아나기 때문이다. 외래 키는 이름이 아니라 (표, 열)로 찾는다(HF26, S25-1 과 같은 방식).

-- 1. 기준 펌웨어 컬럼. 전환이 끝날 때까지는 NULL 을 허용한다.
ALTER TABLE `bios_setting_template`
  ADD COLUMN IF NOT EXISTS `base_bios_id` bigint(20) DEFAULT NULL AFTER `board_model_id`;

-- 2. 호환 펌웨어 조인 표. 템플릿을 지우면 그 행이 함께 지워지고, 템플릿이 쓰는 펌웨어는 지울 수 없다.
CREATE TABLE IF NOT EXISTS `bios_setting_template_compat` (
  `template_id` bigint(20) NOT NULL COMMENT 'S25-2 BIOS 세팅 템플릿',
  `board_bios_id` bigint(20) NOT NULL COMMENT 'S25-2 그 템플릿이 호환으로 둔 BIOS 펌웨어(기준은 들지 않는다)',
  PRIMARY KEY (`template_id`, `board_bios_id`),
  CONSTRAINT `fk_bios_template_compat_template` FOREIGN KEY (`template_id`)
      REFERENCES `bios_setting_template` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_bios_template_compat_bios` FOREIGN KEY (`board_bios_id`)
      REFERENCES `board_bios` (`id`)
);

-- 전환을 아직 해야 하는가. 기준 컬럼이 NULL 을 허용하면 아직 끝나지 않은 것이다.
SET @pending := (SELECT COUNT(*) FROM information_schema.COLUMNS c
                  WHERE c.TABLE_SCHEMA = DATABASE() AND c.TABLE_NAME = 'bios_setting_template'
                    AND c.COLUMN_NAME = 'base_bios_id' AND c.IS_NULLABLE = 'YES');

-- 3. 전환: 기준 = 그 메인보드의 승인되고 휴지통이 아닌 펌웨어 가운데 활성을 먼저, 그 안에서 순위 1 위.
SET @dml := IF(@pending = 0, 'DO 0', '
UPDATE bios_setting_template t
   SET t.base_bios_id = (SELECT b.id FROM board_bios b
                          WHERE b.board_model_id = t.board_model_id
                            AND b.is_deleted = 0 AND b.approval_status = ''APPROVED''
                          ORDER BY b.is_enabled DESC, b.version_rank ASC LIMIT 1)
 WHERE t.base_bios_id IS NULL');
PREPARE stmt FROM @dml; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. 점검: 기준을 정하지 못한 템플릿. 0 이어야 한다.
--    0 이 아니면 6 번에서 이 파일이 멈춘다. 그 메인보드에 승인된 펌웨어가 없는 것이므로,
--    펌웨어를 승인한 뒤 이 파일을 처음부터 다시 적용하거나 그 템플릿을 지운다. 어느 쪽인지는 사용자가 정한다.
SELECT '기준 펌웨어를 정하지 못한 템플릿' AS 점검, COUNT(*) AS 행수
  FROM `bios_setting_template` WHERE `base_bios_id` IS NULL;

-- 5. 전환: 기준보다 하위 버전(순위 숫자가 큰 쪽)인 승인 펌웨어를 모두 호환으로 넣는다. 값은 대조하지 않는다.
--    맞지 않는 펌웨어는 배포 뒤 템플릿 상세와 수정 화면에 '불일치' 표지로 보인다.
SET @dml := IF(@pending = 0, 'DO 0', '
INSERT IGNORE INTO bios_setting_template_compat (template_id, board_bios_id)
SELECT t.id, b.id
  FROM bios_setting_template t
  JOIN board_bios base ON base.id = t.base_bios_id
  JOIN board_bios b ON b.board_model_id = t.board_model_id
 WHERE b.id <> base.id AND b.is_deleted = 0 AND b.approval_status = ''APPROVED''
   AND b.version_rank > base.version_rank');
PREPARE stmt FROM @dml; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 6. 기준을 비울 수 없게 하고 외래 키를 건다. 기준을 정하지 못한 템플릿이 있으면 여기서 멈춘다.
--    멈춰도 1 ~ 5 번의 결과는 남고 기준 컬럼은 NULL 을 허용한 채이므로, 처리한 뒤 처음부터 다시 적용하면 된다.
ALTER TABLE `bios_setting_template`
  MODIFY `base_bios_id` bigint(20) NOT NULL COMMENT 'S25-2 기준 BIOS 펌웨어. 편집 화면과 저장 검증이 이 펌웨어의 자료를 쓴다';
SET @fk := (SELECT k.CONSTRAINT_NAME FROM information_schema.KEY_COLUMN_USAGE k
             WHERE k.TABLE_SCHEMA = DATABASE() AND k.TABLE_NAME = 'bios_setting_template'
               AND k.COLUMN_NAME = 'base_bios_id' AND k.REFERENCED_TABLE_NAME = 'board_bios' LIMIT 1);
SET @ddl := IF(@fk IS NOT NULL, 'DO 0', 'ALTER TABLE bios_setting_template ADD CONSTRAINT fk_bios_setting_template_base_bios
    FOREIGN KEY (base_bios_id) REFERENCES board_bios (id)');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 검증: SHOW CREATE TABLE bios_setting_template; SHOW CREATE TABLE bios_setting_template_compat;
--       bios_setting_template.base_bios_id 가 NOT NULL 이고 외래 키 fk_bios_setting_template_base_bios 가 있어야 한다.
--       조인 표의 외래 키는 둘이다. template 쪽은 ON DELETE CASCADE, board_bios 쪽은 삭제 제한이다.
