package com.example.serverprovision.provisioning.setting.service.reference;

import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.entity.LifecycleEntity;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bmc.exception.BmcNotFoundException;
import com.example.serverprovision.management.bmc.repository.BmcRepository;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.example.serverprovision.provisioning.setting.exception.DisabledResourceReferenceException;
import com.example.serverprovision.provisioning.setting.exception.UnapprovedFirmwareReferenceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * BASIC_UPDATE — 보드/BIOS/BMC selector 참조 검사. 내부 다형 없음(flat — 사용자 확정:
 * 단순 자원 업데이트라 계열 축이 존재하지 않는다).
 */
@Component
@RequiredArgsConstructor
public class BasicUpdateReferenceInspector implements ProcessReferenceInspector {

    private final BoardModelRepository boardModelRepository;
    private final BiosRepository biosRepository;
    private final BmcRepository bmcRepository;

    @Override
    public SettingProcessType target() {
        return SettingProcessType.BASIC_UPDATE;
    }

    @Override
    public void validateReferences(AbstractProcessRequest process, ProcessValidationContext context) {
        BasicUpdateRequest firmware = (BasicUpdateRequest) process;
        firmware.getBoardModel().boardModelIds().forEach(this::requireUsableBoard);
        if (!firmware.getBoardModel().isSingleBoard()) {
            return; // 보드가 하나로 정해지지 않으면 최신 버전만 허용(@AssertTrue)이라 펌웨어 id 참조가 없다.
        }
        Long boardModelId = firmware.getBoardModel().boardModelIds().getFirst();
        if (!firmware.getBios().isLatest()) {
            requireUsableBios(firmware.getBios().firmwareId(), boardModelId);
        }
        if (!firmware.getBmc().isLatest()) {
            requireUsableBmc(firmware.getBmc().firmwareId(), boardModelId);
        }
    }

    /** 실존 404, 비활성 409. 화면은 그런 보드를 선택지로 그리지 않고, 여기는 direct POST 안전망이다. */
    private void requireUsableBoard(Long boardModelId) {
        var board = boardModelRepository.findByIdAndIsDeletedFalse(boardModelId)
                .orElseThrow(() -> new BoardModelNotFoundException(boardModelId));
        if (!board.isEnabled()) {
            throw new DisabledResourceReferenceException("boardModel", "메인보드 " + board.getModelName());
        }
    }

    /** 실존 + 보드 소속을 한 조회로(다른 보드의 펌웨어 id forging 차단). 승인된 펌웨어만 굽기 목표가 된다. */
    private void requireUsableBios(Long biosId, Long boardModelId) {
        var bios = biosRepository.findByIdAndBoardModel_Id(biosId, boardModelId)
                .filter(b -> !b.isDeleted())
                .orElseThrow(() -> new BiosNotFoundException(boardModelId, biosId));
        if (!bios.isEnabled()) {
            throw new DisabledResourceReferenceException("bios", "BIOS " + bios.getVersion());
        }
        if (!bios.isApproved()) {
            throw new UnapprovedFirmwareReferenceException("bios", "BIOS " + bios.getVersion());
        }
    }

    private void requireUsableBmc(Long bmcId, Long boardModelId) {
        var bmc = bmcRepository.findByIdAndBoardModel_Id(bmcId, boardModelId)
                .filter(b -> !b.isDeleted())
                .orElseThrow(() -> new BmcNotFoundException(boardModelId, bmcId));
        if (!bmc.isEnabled()) {
            throw new DisabledResourceReferenceException("bmc", "BMC " + bmc.getVersion());
        }
    }

    @Override
    public List<String> describeDeprecatedReferences(AbstractProcessRequest process) {
        BasicUpdateRequest firmware = (BasicUpdateRequest) process;
        List<String> names = new ArrayList<>();
        firmware.getBoardModel().boardModelIds().forEach(boardId ->
                boardModelRepository.findByIdAndIsDeletedFalse(boardId)
                        .filter(LifecycleEntity::isDeprecated)
                        .ifPresent(b -> names.add("메인보드 " + b.getModelName())));
        if (!firmware.getBios().isLatest()) {
            biosRepository.findById(firmware.getBios().firmwareId())
                    .filter(b -> !b.isDeleted() && b.isDeprecated())
                    .ifPresent(b -> names.add("BIOS " + b.getVersion()));
        }
        if (!firmware.getBmc().isLatest()) {
            bmcRepository.findById(firmware.getBmc().firmwareId())
                    .filter(b -> !b.isDeleted() && b.isDeprecated())
                    .ifPresent(b -> names.add("BMC " + b.getVersion()));
        }
        return names;
    }

    /**
     * MK4-2 — 이 단계가 지목한 BIOS · BMC 펌웨어 파일. 메인보드 모델은 파일 실체가 없어 담지 않는다.
     *
     * <p>버전을 고정하지 않은 선택(LATEST)은 참조로 세지 않는다. 어느 펌웨어 파일이 쓰일지는 실행
     * 시점에 정해지므로 지금 특정 자원을 지정하고 있다고 말할 수 없다.</p>
     */
    @Override
    public List<ResourceKey> referencedResources(AbstractProcessRequest process) {
        BasicUpdateRequest firmware = (BasicUpdateRequest) process;
        List<ResourceKey> keys = new ArrayList<>();
        if (!firmware.getBios().isLatest()) {
            keys.add(new ResourceKey(ResourceType.BIOS_BUNDLE, firmware.getBios().firmwareId()));
        }
        if (!firmware.getBmc().isLatest()) {
            keys.add(new ResourceKey(ResourceType.BMC_FIRMWARE, firmware.getBmc().firmwareId()));
        }
        return keys;
    }
}
