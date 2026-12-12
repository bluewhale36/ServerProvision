package com.example.serverprovision.provisioning.setting.dto.response;

import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.example.serverprovision.provisioning.setting.vo.RequiredBoardModels;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 세팅 정의서 목록 행 응답. ({@code GET /provisioning/setting})
 */
public record SettingSummaryResponse(
        Long id,
        String name,
        /** 정의서에 포함된 단계 타입 목록 — 목록 화면의 단계 요약 배지용. */
        List<SettingProcessType> processTypes,
        /** soft-delete 여부(U3-2-b) — includeDeleted 목록에서 "삭제됨" 배지 렌더용. */
        boolean deleted,
        /** 활성 여부(U3-2-b DEC-G) — false 면 목록에 "비활성" 배지. 신규 할당은 차단된다. */
        boolean enabled,
        /** 사용 중단 권고(U3-2-b DEC-G) — 목록 "사용 중단" 배지 · 할당 드롭다운 옵션 접미. 차단은 아니다. */
        boolean deprecated,
        LocalDateTime createdAt,
        /**
         * 이 정의서가 요구하는 메인보드 집합(U3-5-a, U10). 요구하지 않으면(옛 자동 감지 또는 해당 단계 없음) null 이다.
         * 선택지가 서버의 보드와 대조해 맞지 않는 정의서를 잠그는 데 쓴다. 대조는 id 로, 이름은 잠긴 이유와 보드 열에만 쓴다.
         */
        RequiredBoardModels requiredBoards
) {

    /** 요구 보드 없이 만드는 축약 생성자 — 요구 보드가 무의미한 목록(전체 조회 등)이 쓴다. */
    public SettingSummaryResponse(Long id, String name, List<SettingProcessType> processTypes,
                                  boolean deleted, boolean enabled, boolean deprecated, LocalDateTime createdAt) {
        this(id, name, processTypes, deleted, enabled, deprecated, createdAt, null);
    }
}
