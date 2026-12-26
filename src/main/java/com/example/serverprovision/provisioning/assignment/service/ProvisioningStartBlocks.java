package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolutionProvider;
import com.example.serverprovision.execution.collection.service.BiosCollectionGuard;
import com.example.serverprovision.execution.engine.osinstall.InstallBlockReason;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.exception.ProvisioningStartRejectedException;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.service.StartNetworkPolicy;
import com.example.serverprovision.execution.vo.StartNetworkBlock;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.setting.dto.request.LinuxInstallationRequest;
import com.example.serverprovision.provisioning.setting.service.InstallIsoPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 프로비저닝 개시를 막는 사유를 한 곳에서 모은다. 미할당, 메인보드, BIOS 설정, 굽기 목표의 내용 변경, 설치 ISO, 네트워크 순이다.
 * 게스트 서버 상세의 개시 버튼과 개시 요청 가드가 이 판정을 함께 쓴다. 네트워크는 실행 엔진의 개시도 따로 막는다(직접 호출의 안전망).
 */
@Component
@RequiredArgsConstructor
public class ProvisioningStartBlocks {

    static final String UNASSIGNED = "세팅 정의서가 할당되지 않았습니다. 정의서를 할당한 뒤 개시할 수 있습니다.";
    static final String UNVERIFIED = "이 서버의 메인보드(%s)는 아직 지원으로 승인되지 않았습니다. 최고 관리자가 지원으로 승인하거나 검증 개시해야 합니다.";

    private final SettingAssignmentSnapshotRepository assignmentRepository;
    private final GuestServerDetailRepository guestServerDetailRepository;
    private final StartNetworkPolicy startNetworkPolicy;
    private final BiosSettingApplicability biosSettingApplicability;
    private final BiosCollectionGuard biosCollectionGuard;
    private final FirmwareResolutionProvider firmwareResolutionProvider;
    private final InstallIsoPolicy installIsoPolicy;

    public StartBlockVerdict of(UUID guestId, Collection<Role> roles) {
        List<String> reasons = new ArrayList<>();
        if (!assigned(guestId)) {
            reasons.add(UNASSIGNED);
        }
        biosCollectionGuard.assignAndStartBlockReason(guestId).ifPresent(reasons::add);
        BoardVerdict board = boardVerdict(guestId, roles);
        board.reason().ifPresent(reasons::add);
        biosSettingApplicability.startBlockReason(guestId).ifPresent(reasons::add);
        reasons.addAll(firmwareStartBlocks(guestId));
        installIsoStartBlock(guestId).ifPresent(reasons::add);
        startNetworkPolicy.blocksOf(guestId).stream().map(StartNetworkBlock::message).forEach(reasons::add);
        return new StartBlockVerdict(List.copyOf(reasons), board.verificationStart());
    }

    /** 개시 요청 가드. 미할당, 메인보드, BIOS 설정, 굽기 목표의 내용 변경, 설치 ISO 를 본다. 네트워크는 이어지는 실행 엔진 개시가 같은 판정으로 막는다. */
    public void assertStartable(UUID guestId, Collection<Role> roles) {
        if (!assigned(guestId)) {
            throw ProvisioningStartRejectedException.unassigned(guestId);
        }
        biosCollectionGuard.assignAndStartBlockReason(guestId).ifPresent(reason -> {
            throw ProvisioningStartRejectedException.biosCollectionBlocked(reason);
        });
        boardVerdict(guestId, roles).reason().ifPresent(reason -> {
            throw ProvisioningStartRejectedException.boardBlocked(reason);
        });
        biosSettingApplicability.startBlockReason(guestId).ifPresent(reason -> {
            throw ProvisioningStartRejectedException.biosSettingBlocked(reason);
        });
        List<String> firmwareBlocks = firmwareStartBlocks(guestId);
        if (!firmwareBlocks.isEmpty()) {
            throw ProvisioningStartRejectedException.firmwareBlocked(firmwareBlocks);
        }
        installIsoStartBlock(guestId).ifPresent(reason -> {
            throw ProvisioningStartRejectedException.installIsoBlocked(reason);
        });
    }

    /** 굽기 목표가 개시를 막는 사유. 어느 사유가 개시를 막는지는 굽기 목표 해석의 사유가 정한다(내용 변경 표시가 열린 펌웨어). */
    private List<String> firmwareStartBlocks(UUID guestId) {
        return firmwareResolutionProvider.resolveFor(guestId).map(FirmwareResolution::startBlocks).orElse(List.of());
    }

    /**
     * 할당된 정의서의 설치 ISO 를 쓸 수 없는 사유(HF72). ISO 를 고르지 않은 옛 할당은 개시를 받고 설치 단계 앞에서 기다린다(종전 동작).
     */
    private Optional<String> installIsoStartBlock(UUID guestId) {
        return assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(guestId)
                .flatMap(snapshot -> snapshot.processRequestOf(LinuxInstallationRequest.class))
                .filter(install -> install.getIsoId() != null)
                .flatMap(install -> installIsoPolicy.blockOf(install, InstallBlockReason.Moment.BEFORE_START))
                .map(InstallResolution.Blocked::message);
    }

    private boolean assigned(UUID guestId) {
        return assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(guestId).isPresent();
    }

    /** 미검증 보드는 최고 관리자만 검증 개시로 넘긴다(현장 검증은 미검증 보드를 실제로 프로비저닝해 봐야 하므로). */
    private BoardVerdict boardVerdict(UUID guestId, Collection<Role> roles) {
        Optional<BoardModel> board = guestServerDetailRepository.findByGuestServer_Id(guestId)
                .map(GuestServerDetail::getBoardModel);
        if (board.isEmpty() || board.get().isSupported()) {
            return new BoardVerdict(Optional.empty(), false);
        }
        if (roles.contains(Role.SUPER_ADMIN)) {
            return new BoardVerdict(Optional.empty(), true);
        }
        return new BoardVerdict(Optional.of(UNVERIFIED.formatted(board.get().getModelName())), false);
    }

    private record BoardVerdict(Optional<String> reason, boolean verificationStart) {
    }
}
