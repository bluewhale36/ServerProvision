-- HF57 읽기 전용 점검: 게스트가 서버에 더 보고할 일이 없는데 게스트 토큰이 남아 있는 서버의 수.
-- HF57 뒤로는 OS 설치 완료 보고를 받아들일 때와 회수할 때 토큰을 없앤다. 그 전에 끝난 서버의 토큰은 남아 있다.
-- 적용 시점: 새 jar 배포 전후 아무 때나. 쓰기가 없다. 토큰 값은 출력하지 않는다.
-- reason: DECOMMISSIONED = 회수된 서버(인증이 이미 거른다, HF53), INSTALL_REPORTED = OS 설치 완료 보고까지 끝난 서버(토큰이 아직 통한다).
SELECT CASE WHEN gs.decommissioned_at IS NOT NULL THEN 'DECOMMISSIONED' ELSE 'INSTALL_REPORTED' END AS reason,
       COUNT(*)                                                                                   AS servers
FROM guest_server gs
LEFT JOIN provisioning_progress pp ON pp.guest_server_id = gs.id
WHERE gs.guest_token IS NOT NULL
  AND (gs.decommissioned_at IS NOT NULL
       OR pp.current_step IN ('OS_SETTING', 'TESTING')
       OR (pp.completed_at IS NOT NULL AND pp.current_step = 'OS_INSTALLING'))
GROUP BY reason
ORDER BY reason;
