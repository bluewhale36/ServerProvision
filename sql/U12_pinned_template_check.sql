-- U12 읽기 전용 점검: 보드 하나에 BIOS 버전을 지정한 정의서 가운데, 그 버전을 기준이나 호환으로 두지 않은 BIOS 세팅 템플릿을 고른 것.
-- U12 뒤로 이런 정의서는 수정해 저장할 때 400 으로 막힌다(할당 · 개시는 U12 전부터 막혀 있다).
-- 적용 시점: 새 jar 배포 전후 아무 때나. 쓰기가 없다. 결과 행이 있으면 정의서 이름을 사용자에게 알린다.
-- 옛 JSON 의 보드 하나 지정({"boardModelId":n})도 함께 본다(U10 전 데이터).
SELECT sd.id                                                AS definition_id,
       sd.name                                              AS definition_name,
       CAST(JSON_VALUE(bu.payload_json, '$.bios.firmwareId') AS UNSIGNED) AS pinned_bios_id,
       bb.version                                           AS pinned_version,
       t.id                                                 AS template_id,
       t.name                                               AS template_name
FROM setting_definition sd
JOIN setting_process bu ON bu.setting_definition_id = sd.id AND bu.process_type = 'BASIC_UPDATE'
JOIN setting_process bs ON bs.setting_definition_id = sd.id AND bs.process_type = 'BASIC_SETTING'
JOIN setting_process_bios_template spt ON spt.setting_process_id = bs.id
JOIN bios_setting_template t ON t.id = spt.bios_setting_template_id
LEFT JOIN board_bios bb ON bb.id = CAST(JSON_VALUE(bu.payload_json, '$.bios.firmwareId') AS UNSIGNED)
WHERE sd.is_deleted = 0
  AND JSON_VALUE(bu.payload_json, '$.bios.mode') = 'SPECIFIED'
  AND (JSON_LENGTH(bu.payload_json, '$.boardModel.boardModelIds') = 1
       OR JSON_EXISTS(bu.payload_json, '$.boardModel.boardModelId'))
  AND t.base_bios_id <> CAST(JSON_VALUE(bu.payload_json, '$.bios.firmwareId') AS UNSIGNED)
  AND NOT EXISTS (SELECT 1
                  FROM bios_setting_template_compat c
                  WHERE c.template_id = t.id
                    AND c.board_bios_id = CAST(JSON_VALUE(bu.payload_json, '$.bios.firmwareId') AS UNSIGNED))
ORDER BY sd.id, t.id;
