package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.marker.ContentAcceptEffect;
import com.example.serverprovision.global.marker.ContentAcceptNotice;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * BIOS 펌웨어의 내용 변경을 수용하면 승인을 미검증으로 되돌린다. 승인은 바뀌기 전의 파일을 두고 한 판단이기 때문이다.
 * 수집한 BIOS 자료는 지우지 않는다. 수용 전에 받은 자료로는 승인할 수 없고 다시 수집해야 한다(승인 정책이 막는다).
 * 미리 알리는 영향은 승인 취소와 같다. 자료 수집이 쓰는 펌웨어는 승인 여부와 무관하게 수용을 막는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BiosContentAcceptEffect implements ContentAcceptEffect {

    static final String NOTICE = "수용하면 이 BIOS 펌웨어의 승인이 취소됩니다. 굽기 목표로 쓰려면 BIOS 자료를 다시 받은 뒤 승인해야 합니다.";
    static final String MATERIALS_NOTICE = "수용하면 지금 있는 BIOS 자료로는 승인할 수 없습니다. 승인하려면 BIOS 자료를 다시 받아야 합니다.";

    private final BiosRepository biosRepository;
    private final BiosFirmwareApprovalPolicy policy;
    private final BiosApprovalConfirmQueryService approvalConfirmQueryService;
    private final BiosMaterialPresence materials;

    @Override
    public ResourceType supportedType() {
        return ResourceType.BIOS_BUNDLE;
    }

    @Override
    public Optional<ContentAcceptNotice> noticeOf(Long resourceId) {
        return biosRepository.findById(resourceId).flatMap(this::noticeOf);
    }

    private Optional<ContentAcceptNotice> noticeOf(BoardBIOS bios) {
        if (bios.isApproved()) {
            // 영향은 승인 취소 창이 보이는 문장 그대로다. 수용이 승인 취소를 겸하기 때문이다.
            return Optional.of(new ContentAcceptNotice(NOTICE, approvalConfirmQueryService.revokeWarnings(bios)));
        }
        // 미검증이어도 자료를 다 갖춘 펌웨어는 수용하면 그 자료로 승인하지 못하게 된다.
        return materials.hasBoth(bios.getId())
                ? Optional.of(new ContentAcceptNotice(MATERIALS_NOTICE, List.of())) : Optional.empty();
    }

    @Override
    public Optional<String> blockOf(Long resourceId) {
        // 승인 여부와 무관하게 막는다. 수집이 도는 중에 수용하면 바뀌기 전 내용에서 받은 자료가 수용보다 늦은 시각으로 남는다.
        return biosRepository.findById(resourceId).flatMap(policy::inUseBlock);
    }

    @Override
    public void onAccepted(Long resourceId, String actor, LocalDateTime at) {
        blockOf(resourceId).ifPresent(reason -> {
            throw new BiosFirmwareInUseException(reason);
        });
        biosRepository.findById(resourceId).filter(BoardBIOS::isApproved).ifPresent(bios -> {
            bios.revokeApproval(actor, at);
            log.warn("[AUDIT] 내용 변경 수용으로 BIOS 펌웨어 승인 취소 : biosId={}, version={}, actor={}",
                    resourceId, bios.getVersion(), actor);
        });
    }
}
