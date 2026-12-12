-- U10 기존 '보드 무관'(자동 감지) 세팅 정의서를 메인보드 4 개 지정으로 바꾼다(사용자 결정 Q3 ②).
-- 대상 보드: MS03-CE0, MS04-CE0, MS73-HB1, MS74-HB0. 보드 id 는 환경마다 다르므로 이름으로 찾는다.
-- 적용: 새 jar 를 배포한 뒤. 옛 jar 는 boardModelIds 만 있는 JSON 을 읽으면 펌웨어 해석에서 깨진다.
-- 적용 계정: UPDATE 권한(claude_code 가능). 다시 적용해도 안전하다(바꾼 행은 더 이상 AUTO 가 아니다).
-- 바꾸지 않는 것: BIOS 설정 단계의 템플릿 목록(파생 표 setting_process_bios_template 과 짝이다), 할당 스냅샷(얼린 값이다).

-- 1) 점검: 네 보드가 모두 있어야 한다. 4 행이 아니면 3) 을 적용하지 않고 사용자에게 알린다.
SELECT id, model_name, is_enabled
FROM board_model
WHERE is_deleted = 0 AND model_name IN ('MS03-CE0', 'MS04-CE0', 'MS73-HB1', 'MS74-HB0')
ORDER BY model_name;

-- 2) 점검: 바꿀 행. 결과를 배포 기록에 남긴다.
SELECT sp.id, sp.setting_definition_id, sd.name, sp.process_type
FROM setting_process sp
JOIN setting_definition sd ON sd.id = sp.setting_definition_id
WHERE sp.process_type IN ('BASIC_UPDATE', 'BASIC_SETTING')
  AND JSON_VALUE(sp.payload_json, '$.boardModel.mode') = 'AUTO'
ORDER BY sp.setting_definition_id, sp.process_type;

-- 3) 적용.
SET @u10_board_ids = (SELECT JSON_ARRAYAGG(id ORDER BY model_name)
                      FROM board_model
                      WHERE is_deleted = 0 AND model_name IN ('MS03-CE0', 'MS04-CE0', 'MS73-HB1', 'MS74-HB0'));

UPDATE setting_process
SET payload_json = JSON_SET(payload_json, '$.boardModel',
        JSON_QUERY(CONCAT('{"mode":"SPECIFIED","boardModelIds":', @u10_board_ids, '}'), '$'))
WHERE process_type IN ('BASIC_UPDATE', 'BASIC_SETTING')
  AND JSON_VALUE(payload_json, '$.boardModel.mode') = 'AUTO'
  AND JSON_LENGTH(@u10_board_ids) = 4;

-- 4) 확인: 남은 AUTO 행이 0 이고, 2) 의 행이 네 보드 id 를 갖는다.
SELECT COUNT(*) AS remaining_auto
FROM setting_process
WHERE process_type IN ('BASIC_UPDATE', 'BASIC_SETTING')
  AND JSON_VALUE(payload_json, '$.boardModel.mode') = 'AUTO';
