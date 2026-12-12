package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;

import java.util.HashSet;
import java.util.List;

/**
 * BIOS 설정 단계 요청 ({@code "type": "BASIC_SETTING"}) — BIOS 세팅 템플릿 참조로 실체화(U2-2-3).
 *
 * <p>자체 보드 selector 를 갖고, 펌웨어 업데이트 단계와 같은 보드 집합이어야 한다({@link SettingSaveRequest}).
 * 템플릿은 고른 보드마다 1 개 이상이고, 같은 보드의 템플릿끼리는 선언 펌웨어(기준 · 호환)가 겹치지 않는다(U10 Q5).
 * 판정과 실행은 그 보드의 템플릿 가운데 목표 BIOS 펌웨어를 선언한 하나를 쓴다.</p>
 */
@Getter
public class BasicSettingRequest extends AbstractProcessRequest {

    @NotNull(message = "메인보드 선택 정보는 필수 값입니다.")
    @Valid
    private final BoardModelSelectionRequest boardModel;

    @NotEmpty(message = "BIOS 세팅 템플릿을 1개 이상 선택해야 합니다.")
    private final List<Long> biosSettingTemplateIds;

    /** 편의 생성자 — 자동 감지 + 템플릿 목록(테스트·프로그램 조립용). */
    public BasicSettingRequest(List<Long> biosSettingTemplateIds) {
        this(new BoardModelSelectionRequest(
                com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode.AUTO, null),
                biosSettingTemplateIds);
    }

    @JsonCreator
    public BasicSettingRequest(
            @JsonProperty("boardModel")             BoardModelSelectionRequest boardModel,
            @JsonProperty("biosSettingTemplateIds") List<Long> biosSettingTemplateIds
    ) {
        this.boardModel = boardModel;
        this.biosSettingTemplateIds = biosSettingTemplateIds != null ? biosSettingTemplateIds : List.of();
    }

    @AssertTrue(message = "같은 BIOS 세팅 템플릿을 중복 선택할 수 없습니다.")
    public boolean isTemplateIdsUnique() {
        return biosSettingTemplateIds.size() == new HashSet<>(biosSettingTemplateIds).size();
    }

    @Override
    public SettingProcessType processType() {
        return SettingProcessType.BASIC_SETTING;
    }

    @Override
    public List<Long> referencedBiosSettingTemplateIds() {
        return biosSettingTemplateIds;
    }

    /** BIOS 세팅 템플릿은 보드 모델에 매여 있으므로 이 단계도 보드를 요구한다(U3-5-a). */
    @Override
    public BoardModelSelectionRequest requiredBoardModel() {
        return boardModel;
    }
}
