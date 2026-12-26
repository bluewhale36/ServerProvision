-- S23-2-3: 메인보드 지원 상태(미검증, 지원)와 마지막으로 바꾼 시각, 사람
-- 새 보드는 미검증으로 생긴다. 기존 보드의 지원 전환은 아래 DML(배포 때 한 번)이 맡는다.
ALTER TABLE board_model
    ADD COLUMN support_status varchar(16) NOT NULL DEFAULT 'UNVERIFIED',
    ADD COLUMN support_changed_at datetime(6) NULL,
    ADD COLUMN support_changed_by varchar(64) NULL;

-- 배포 DML(사용자 결정 Q2, 11-21): 휴지통이 아닌 GIGABYTE 보드는 이미 현장에서 프로비저닝해 왔으므로 지원으로 둔다.
-- 변경자 값은 화면의 지원 상태 줄에 그대로 보이므로 단계 코드가 아니라 화면 이름('배포 이관')으로 넣는다(HF79).
-- ASUS, FUJITSU 는 제조사 목록에서 빠졌다(배포 대기 문서의 점검 SQL 로 남은 행이 없는지 먼저 확인한다).
UPDATE board_model
   SET support_status = 'SUPPORTED',
       support_changed_at = NOW(6),
       support_changed_by = '배포 이관'
 WHERE vendor = 'GIGABYTE'
   AND is_deleted = 0;
