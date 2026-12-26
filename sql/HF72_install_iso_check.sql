-- HF72 읽기 전용 점검: 설치에 쓸 수 없는 ISO(영구 삭제, 휴지통, 비활성)를 가리키는 리눅스 정의서와 활성 할당.
-- HF72 뒤로 이런 할당의 서버는 개시가 막히고, 이미 개시했으면 OS 설치 단계 앞에서 자원 대기로 기다린다.
-- 적용 시점: 새 jar 배포 전. 쓰기가 없다.
-- 할당 행의 consumed_at 이 있으면 그 서버는 이미 개시했다. 설치를 마친 서버도 나오므로 current_step 과 completed_at 을 함께 본다.
SELECT 'DEFINITION'      AS source,
       sd.id             AS definition_id,
       sd.name           AS definition_name,
       NULL              AS guest_server_id,
       NULL              AS consumed_at,
       NULL              AS current_step,
       NULL              AS completed_at,
       JSON_VALUE(sp.payload_json, '$.isoId') AS iso_id,
       i.name            AS iso_name,
       CASE WHEN i.id IS NULL THEN 'MISSING' WHEN i.is_deleted = 1 THEN 'IN_TRASH' ELSE 'DISABLED' END AS problem
FROM setting_definition sd
JOIN setting_process sp ON sp.setting_definition_id = sd.id AND sp.process_type = 'OS_INSTALLATION'
LEFT JOIN iso i ON i.id = JSON_VALUE(sp.payload_json, '$.isoId')
WHERE sd.is_deleted = 0
  AND JSON_VALUE(sp.payload_json, '$.osFamily') IN ('RHEL_BASED', 'DEBIAN_BASED')
  AND JSON_VALUE(sp.payload_json, '$.isoId') IS NOT NULL
  AND (i.id IS NULL OR i.is_deleted = 1 OR i.is_enabled = 0)
UNION ALL
SELECT 'ASSIGNMENT',
       sas.definition_id,
       sas.definition_name,
       sas.guest_server_id,
       sas.consumed_at,
       pp.current_step,
       pp.completed_at,
       JSON_VALUE(aps.payload_json, '$.isoId'),
       i.name,
       CASE WHEN i.id IS NULL THEN 'MISSING' WHEN i.is_deleted = 1 THEN 'IN_TRASH' ELSE 'DISABLED' END
FROM setting_assignment_snapshot sas
JOIN guest_server gs ON gs.id = sas.guest_server_id AND gs.decommissioned_at IS NULL
LEFT JOIN provisioning_progress pp ON pp.guest_server_id = gs.id
JOIN assigned_process_snapshot aps ON aps.assignment_id = sas.id AND aps.process_type = 'OS_INSTALLATION'
LEFT JOIN iso i ON i.id = JSON_VALUE(aps.payload_json, '$.isoId')
WHERE sas.superseded_at IS NULL
  AND JSON_VALUE(aps.payload_json, '$.osFamily') IN ('RHEL_BASED', 'DEBIAN_BASED')
  AND JSON_VALUE(aps.payload_json, '$.isoId') IS NOT NULL
  AND (i.id IS NULL OR i.is_deleted = 1 OR i.is_enabled = 0)
ORDER BY source, definition_id;
