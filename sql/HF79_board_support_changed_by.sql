-- HF79 배포 DML(수정 창 2 의 Q13): 메인보드 지원 상태의 변경자 값 'S23-2-3 배포' 를 '배포 이관' 으로 바꾼다.
-- S23-2-3 의 배포 DML 이 기존 GIGABYTE 보드를 지원으로 돌리며 변경자에 단계 코드를 넣었고, 화면의 지원 상태 줄이 그 값을 그대로 보인다.
-- '배포 이관' 은 BIOS 자료 출처가 이미 쓰는 화면 이름이다. 지원 상태와 바꾼 시각은 건드리지 않는다.
-- 적용 시점: jar 앞뒤 어느 쪽이든 된다. 다시 적용해도 안전하다(바꿀 행이 없으면 0행).

-- 적용 전: 바꿀 행 수를 본다(읽기 전용).
SELECT COUNT(*) AS rows_to_change
  FROM board_model
 WHERE support_changed_by = 'S23-2-3 배포';

UPDATE board_model
   SET support_changed_by = '배포 이관'
 WHERE support_changed_by = 'S23-2-3 배포';

-- 적용 뒤: 0 이 나와야 한다.
SELECT COUNT(*) AS rows_left
  FROM board_model
 WHERE support_changed_by = 'S23-2-3 배포';
