-- HF57 DML: 게스트가 서버에 더 보고할 일이 없는 서버의 게스트 토큰을 비운다.
-- 대상은 sql/HF57_guest_token_check.sql 이 세는 서버와 같다: 회수된 서버, OS 설치 완료 보고까지 끝난 서버.
-- 진행 중인 서버, OS 설치 전이나 설치 중에 실패한 서버, OS 설치 없이 끝난 서버의 토큰은 건드리지 않는다.
-- 적용 계정: UPDATE 권한. 적용 시점: 새 jar 배포 뒤(앞에 적용하면 옛 jar 가 완료된 서버의 다음 네트워크 부팅에서 토큰을 다시 채운다).
-- 여러 번 돌려도 결과가 같다. 적용 뒤 점검 SQL 이 0 행이어야 한다.
UPDATE guest_server gs
LEFT JOIN provisioning_progress pp ON pp.guest_server_id = gs.id
SET gs.guest_token = NULL
WHERE gs.guest_token IS NOT NULL
  AND (gs.decommissioned_at IS NOT NULL
       OR pp.current_step IN ('OS_SETTING', 'TESTING')
       OR (pp.completed_at IS NOT NULL AND pp.current_step = 'OS_INSTALLING'));
