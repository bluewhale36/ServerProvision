package com.example.serverprovision.execution.exception;

import com.example.serverprovision.global.exception.ConflictException;

import com.example.serverprovision.execution.vo.StartNetworkBlock;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 개시할 수 없는 서버에 대한 개시 요청(E1-0a, DEC-26). 정상 흐름은 UI 가 버튼을 숨겨 차단하므로
 * direct POST · stale 화면에서만 도달하는 안전망이다. (advice 가 base {@link ConflictException} 으로 409 매핑)
 * 사유는 메시지로 구분한다 — 사유별 클래스 분리는 소비 분기가 생기는 시점에(현재는 표시만).
 */
public class ProvisioningStartRejectedException extends ConflictException {

    private ProvisioningStartRejectedException(String message) {
        super(message);
    }

    public static ProvisioningStartRejectedException alreadyStarted(UUID id) {
        return new ProvisioningStartRejectedException("이미 개시된 서버입니다. id=" + id);
    }

    public static ProvisioningStartRejectedException decommissioned(UUID id) {
        return new ProvisioningStartRejectedException("회수된 서버는 프로비저닝을 개시할 수 없습니다. id=" + id);
    }

    /** R13 — 미개시 진단 창의 게스트 실패 보고로 생기는 "미개시 실패" 상태. 회복 경로는 재시도다. */
    public static ProvisioningStartRejectedException failed(UUID id) {
        return new ProvisioningStartRejectedException("실패 상태의 서버는 개시할 수 없습니다. 재시도해야 합니다. id=" + id);
    }

    /**
     * U3-6 — 세팅 정의서 미할당. R13 이후 개시의 실효는 "진단 이후로 나아가기" 인데, 미할당 개시는
     * 소급 완주 판정이 소유 phase 빈 집합을 보고 즉시 종단시켜 회수 전까지 어떤 액션도 못 하게 된다.
     */
    public static ProvisioningStartRejectedException unassigned(UUID id) {
        return new ProvisioningStartRejectedException(
                "세팅 정의서가 할당되지 않은 서버는 개시할 수 없습니다. 정의서를 할당한 뒤 개시해야 합니다. id=" + id);
    }

    /**
     * 서버의 메인보드가 아직 지원으로 승인되지 않아 개시를 막을 때. 메시지는 화면 사유 문구 그대로다
     * ({@code ProvisioningStartBlocks}). 최고 관리자의 검증 개시는 여기까지 오지 않는다(S23-2-3).
     */
    public static ProvisioningStartRejectedException boardBlocked(String message) {
        return new ProvisioningStartRejectedException(message);
    }

    /**
     * 할당된 BIOS 설정을 이 서버에 적용할 수 없어 개시를 막을 때. 구울 BIOS 펌웨어를 쓸 수 없거나 템플릿이 그 펌웨어와 맞지 않는 경우다.
     * 메시지는 화면 사유 문구 그대로다.
     */
    /** BIOS 자료 수집이 진행 중이거나 굽는 도중 실패한 서버의 개시. 사유는 수집의 가드가 만든 문장이다. */
    public static ProvisioningStartRejectedException biosCollectionBlocked(String message) {
        return new ProvisioningStartRejectedException(message);
    }

    public static ProvisioningStartRejectedException biosSettingBlocked(String message) {
        return new ProvisioningStartRejectedException(message);
    }

    /** 굽기 목표인 펌웨어에 내용 변경 표시가 열려 있어 개시를 막을 때(HF67). 메시지는 화면 사유 문구를 공백으로 이은 것이다. */
    public static ProvisioningStartRejectedException firmwareBlocked(List<String> reasons) {
        return new ProvisioningStartRejectedException(String.join(" ", reasons));
    }

    /** 정의서의 설치 ISO 가 비활성이거나 휴지통에 있거나 없어 개시를 막을 때(HF72). 메시지는 화면 사유 문구 그대로다. */
    public static ProvisioningStartRejectedException installIsoBlocked(String message) {
        return new ProvisioningStartRejectedException(message);
    }

    /** BMC 와 LAN 주소가 프로비저닝 허용 대역 밖이거나 판정할 수 없을 때(U7). 메시지는 화면 사유 문구를 공백으로 이은 것이다. */
    public static ProvisioningStartRejectedException outsideAllowedRange(UUID id, List<StartNetworkBlock> blocks) {
        return new ProvisioningStartRejectedException(
                blocks.stream().map(StartNetworkBlock::message).collect(Collectors.joining(" ")));
    }
}
