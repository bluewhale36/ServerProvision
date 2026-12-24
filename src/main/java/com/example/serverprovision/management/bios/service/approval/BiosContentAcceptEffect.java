package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.marker.ContentAcceptEffect;
import com.example.serverprovision.global.marker.ContentAcceptNotice;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * BIOS 펌웨어의 내용 변경을 수용하면 승인을 미검증으로 되돌린다. 승인은 바뀌기 전의 파일을 두고 한 판단이기 때문이다.
 * 수집한 BIOS 자료는 지우지 않는다. 승인이 풀리면 다시 수집할 수 있다. 막는 기준과 미리 알리는 영향은 승인 취소와 같다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BiosContentAcceptEffect implements ContentAcceptEffect {

    static final String NOTICE = "수용하면 이 BIOS 펌웨어의 승인이 취소됩니다. 굽기 목표로 쓰려면 BIOS 자료를 다시 수집한 뒤 승인해야 합니다.";

    private final BiosRepository biosRepository;
    private final BiosFirmwareApprovalPolicy policy;
    private final BiosApprovalConfirmQueryService approvalConfirmQueryService;

    @Override
    public ResourceType supportedType() {
        return ResourceType.BIOS_BUNDLE;
    }

    @Override
    public Optional<ContentAcceptNotice> noticeOf(Long resourceId) {
        // 영향은 승인 취소 창이 보이는 문장 그대로다. 수용이 승인 취소를 겸하기 때문이다.
        return biosRepository.findById(resourceId).filter(BoardBIOS::isApproved)
                .map(bios -> new ContentAcceptNotice(NOTICE, approvalConfirmQueryService.revokeWarnings(bios)));
    }

    @Override
    public Optional<String> blockOf(Long resourceId) {
        return biosRepository.findById(resourceId).filter(BoardBIOS::isApproved).flatMap(policy::inUseBlock);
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
