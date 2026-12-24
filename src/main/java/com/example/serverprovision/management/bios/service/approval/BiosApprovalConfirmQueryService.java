package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.BoardBiosCatalog;
import com.example.serverprovision.management.bios.dto.request.BiosApprovalTemplatePickerRequest;
import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse;
import com.example.serverprovision.management.bios.dto.response.BiosApproveConfirmResponse;
import com.example.serverprovision.management.bios.dto.response.BiosRevokeConfirmResponse;
import com.example.serverprovision.management.bios.dto.response.BiosRevokeDependentsResponse;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosApprovalImpactProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * [승인] 과 [승인 취소] 의 확인 창이 보일 내용. 굽기 목표가 바뀌는지는 여기서 판정하고, 템플릿과 정의서와 할당의 사정은 창구로 묻는다.
 * 창을 여는 사이 상태가 바뀌어 막혔으면 사유만 담아 돌려준다. 사유는 버튼과 서버 가드가 쓰는 {@link BiosFirmwareApprovalPolicy} 의 것이다.
 */
@Service
@RequiredArgsConstructor
public class BiosApprovalConfirmQueryService {

    private static final String TARGET_SHIFTS_FROM =
            "승인하면 '최신 버전' 을 고른 세팅 정의서가 굽는 BIOS 펌웨어가 %s 버전에서 이 펌웨어로 바뀝니다.";
    private static final String TARGET_APPEARS = "승인하면 '최신 버전' 을 고른 세팅 정의서가 굽는 BIOS 펌웨어가 이 펌웨어가 됩니다.";
    private static final String TARGET_SHIFT_CONSEQUENCE =
            " '최신 버전' 과 'BIOS 설정' 을 함께 쓰는 세팅 정의서는, 이 펌웨어를 기준이나 호환으로 두지 않은 템플릿을 고르면 할당과 개시가 막힙니다."
                    + " 진행 중인 서버는 BIOS 를 굽기 전이면 대기하고, 풀리지 않으면 실패합니다.";
    private static final String TARGET_UNCHANGED = "승인해도 굽기 목표는 바뀌지 않습니다. 지금 굽기 목표는 %s 버전입니다.";

    private static final String TARGET_DROPS_TO = "'최신 버전' 을 고른 세팅 정의서가 굽는 BIOS 펌웨어가 이 펌웨어에서 %s 버전으로 바뀝니다.";
    private static final String TARGET_VANISHES =
            "굽을 수 있는 BIOS 펌웨어(승인되고 활성인 펌웨어)가 없어집니다. '최신 버전' 을 고른 세팅 정의서는 BIOS 를 굽지 않습니다."
                    + " 'BIOS 설정' 단계가 있으면 개시가 막히고, 진행 중인 서버는 대기하거나 실패합니다.";
    private static final String NEWLY_BLOCKED =
            "이 펌웨어는 기준이나 호환으로 두었지만 %s 버전은 두지 않은 BIOS 세팅 템플릿이 %d개 있습니다(그 템플릿을 쓰는 세팅 정의서 %d개)."
                    + " '최신 버전' 과 'BIOS 설정' 을 함께 쓰는 세팅 정의서가 그 템플릿을 고르면 할당과 개시가 새로 막히고, 진행 중인 서버는 대기하거나 실패합니다.";
    private static final String BASE_TEMPLATES = "이 펌웨어가 기준인 BIOS 세팅 템플릿 %d개는 수정할 수 없게 됩니다.";
    private static final String COMPATIBLE_TEMPLATES =
            "이 펌웨어를 호환 펌웨어로 둔 BIOS 세팅 템플릿이 %d개 있습니다. 그 템플릿의 호환 펌웨어 목록에는 남고, 다시 승인할 때까지 쓰이지 않습니다.";

    private final BiosRepository biosRepository;
    private final BiosFirmwareApprovalPolicy policy;
    private final BiosApprovalImpactProvider impactProvider;

    /**
     * @param request 창의 템플릿 표를 좁히는 조건. 창의 문장은 조건과 상관없이 템플릿 전부로 정한다
     */
    @Transactional(readOnly = true)
    public BiosApproveConfirmResponse approveConfirm(Long boardId, Long biosId,
                                                     BiosApprovalTemplatePickerRequest request,
                                                     Collection<Role> roles) {
        BoardBIOS bios = permittedBios(boardId, biosId, roles);
        String boardName = bios.getBoardModel().getModelName();
        Optional<String> block = policy.inUseBlock(bios)
                .or(() -> policy.approveBlock(bios).map(BiosFirmwareApprovalBlock::message));
        if (block.isPresent()) {
            return BiosApproveConfirmResponse.blocked(boardName, bios.getVersion(), block.get());
        }
        List<BoardBIOS> rankOrdered = rankOrdered(boardId);
        Optional<String> current = BoardBiosCatalog.latestUsable(rankOrdered).map(BoardBIOS::getVersion);
        boolean shifts = BoardBiosCatalog.latestUsableOnceApproved(rankOrdered, bios)
                .filter(target -> target.getId().equals(bios.getId()))
                .isPresent();
        BiosApprovalTemplateImpactResponse templates = impactProvider.templatesFor(bios);
        return new BiosApproveConfirmResponse(boardName, bios.getVersion(), null,
                shifts ? current.map(TARGET_SHIFTS_FROM::formatted).orElse(TARGET_APPEARS) + TARGET_SHIFT_CONSEQUENCE : null,
                shifts ? null : current.map(TARGET_UNCHANGED::formatted).orElse(null),
                templates, templates.rowsMatching(request.q(), request.relations()));
    }

    @Transactional(readOnly = true)
    public BiosRevokeConfirmResponse revokeConfirm(Long boardId, Long biosId, Collection<Role> roles) {
        BoardBIOS bios = permittedBios(boardId, biosId, roles);
        String boardName = bios.getBoardModel().getModelName();
        Optional<String> block = policy.inUseBlock(bios)
                .or(() -> policy.revokeBlock(bios).map(BiosFirmwareApprovalBlock::message));
        if (block.isPresent()) {
            return BiosRevokeConfirmResponse.blocked(boardName, bios.getVersion(), block.get());
        }
        return new BiosRevokeConfirmResponse(boardName, bios.getVersion(), null, revokeWarnings(bios));
    }

    /** 이 펌웨어의 승인이 풀리면 거기에 기대는 것에 생기는 일. 승인 취소 창과 내용 변경 수용 창이 같은 문장을 보인다. */
    @Transactional(readOnly = true)
    public List<String> revokeWarnings(BoardBIOS bios) {
        List<BoardBIOS> rankOrdered = rankOrdered(bios.getBoardModel().getId());
        boolean isTarget = BoardBiosCatalog.latestUsable(rankOrdered)
                .filter(target -> target.getId().equals(bios.getId()))
                .isPresent();
        Optional<BoardBIOS> next = isTarget ? BoardBiosCatalog.latestUsableWithout(rankOrdered, bios) : Optional.empty();
        return warningsOf(isTarget, next, impactProvider.dependentsOf(bios, next));
    }

    /** 표의 순서대로 해당하는 문장만 모은다. 굽기 목표, 새로 막히는 템플릿, 기준, 호환, 직접 지정한 쓰임 순이다. */
    private static List<String> warningsOf(boolean isTarget, Optional<BoardBIOS> next, BiosRevokeDependentsResponse dependents) {
        List<String> warnings = new ArrayList<>();
        if (isTarget) {
            warnings.add(next.map(BoardBIOS::getVersion).map(TARGET_DROPS_TO::formatted).orElse(TARGET_VANISHES));
        }
        if (dependents.newlyBlockedTemplates() > 0) {
            warnings.add(NEWLY_BLOCKED.formatted(next.map(BoardBIOS::getVersion).orElseThrow(),
                    dependents.newlyBlockedTemplates(), dependents.newlyBlockedDefinitions()));
        }
        if (dependents.baseTemplates() > 0) {
            warnings.add(BASE_TEMPLATES.formatted(dependents.baseTemplates()));
        }
        if (dependents.compatibleTemplates() > 0) {
            warnings.add(COMPATIBLE_TEMPLATES.formatted(dependents.compatibleTemplates()));
        }
        dependents.designatedUse().revokeWarning().ifPresent(warnings::add);
        return List.copyOf(warnings);
    }

    private List<BoardBIOS> rankOrdered(Long boardId) {
        return biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(boardId);
    }

    /** 그 보드의 펌웨어를 찾고 등급을 본다. 승인과 승인 취소의 서버 가드와 같은 순서다(404, 403). */
    private BoardBIOS permittedBios(Long boardId, Long biosId, Collection<Role> roles) {
        BoardBIOS bios = biosRepository.findByIdAndBoardModel_Id(biosId, boardId)
                .orElseThrow(() -> new BiosNotFoundException(boardId, biosId));
        if (policy.permissionBlock(roles).isPresent()) {
            throw new BiosAccessDeniedException(BiosAction.APPROVAL_CHANGE);
        }
        return bios;
    }
}
