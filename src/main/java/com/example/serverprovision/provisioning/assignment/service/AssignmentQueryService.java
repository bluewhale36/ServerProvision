package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.collection.service.BiosCollectionGuard;
import com.example.serverprovision.execution.dto.response.GuestServerSummaryResponse;
import com.example.serverprovision.execution.engine.raid.RaidInventory;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentFormResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentPlanResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.DefinitionOptionResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.GroupApplyPreviewResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.MemberOutcomeResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.StandardApplyBannerResponse;
import com.example.serverprovision.provisioning.assignment.enums.AssignmentBlockKind;
import com.example.serverprovision.provisioning.assignment.enums.AssignmentBlockKind.AssignmentBlock;
import com.example.serverprovision.provisioning.assignment.enums.MemberApplyOutcome;
import com.example.serverprovision.provisioning.assignment.mapper.SettingProcessPhaseMapper;
import com.example.serverprovision.provisioning.assignment.vo.AssignmentEligibility;
import com.example.serverprovision.provisioning.assignment.vo.OwnedPhases;
import com.example.serverprovision.provisioning.assignment.vo.RequiredRaidCard;
import com.example.serverprovision.provisioning.assignment.repository.SettingAssignmentSnapshotRepository;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.setting.vo.RequiredBoardModel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 할당 조회 — 상세 화면 '계획 phase rail' 입력 공급(read-only).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AssignmentQueryService {

    private final SettingAssignmentSnapshotRepository assignmentRepository;
    // U3-5-a — 할당 가능성 판정 입력. execution 방향 참조이며 setting 을 참조하지 않는다(패키지 순환 회피).
    private final GuestServerRepository guestServerRepository;
    private final GuestServerDetailRepository guestServerDetailRepository;
    private final BoardModelRepository boardModelRepository;
    private final BiosSettingApplicability biosSettingApplicability;
    private final BiosCollectionGuard biosCollectionGuard;
    private final RaidCardRequirementReader raidCardReader;

    /**
     * 정의서 선택지에 <b>이 서버에 붙일 수 있는가</b>를 덧댄다 (U3-5-a).
     *
     * <p>선택지 목록 자체는 호출자(컨트롤러)가 {@code SettingQueryService} 에서 이미 받아 넘긴다. 이 서비스가
     * 직접 조회하면 assignment → setting 참조가 생기는데, setting 은 이미 {@code AssignmentUsageInspector} 로
     * assignment 를 참조하고 있어 패키지가 양방향이 된다(R7 이 없앤 형태). 판정에 필요한 요구 보드는 요약이
     * 이미 싣고 있으므로 조회할 것도 없다.</p>
     *
     * <p>회수된 서버는 어떤 정의서를 골라도 막히므로 화면이 폼 자체를 닫는다 — 그 경우 이 목록은 쓰이지
     * 않지만, 판정을 여기서 빼면 "왜 전부 잠겼는가" 를 화면이 따로 계산하게 되므로 그대로 둔다.</p>
     */
    public AssignmentFormResponse assignmentForm(UUID guestId, List<SettingSummaryResponse> assignable) {
        GuestServer server = guestServerRepository.findById(guestId)
                .orElseThrow(() -> new GuestServerNotFoundException(guestId));
        GuestServerDetail detail = guestServerDetailRepository.findByServerIdWithBoardModel(guestId).orElse(null);

        Map<Long, RequiredRaidCard> requiredCards = raidCardReader.requiredByDefinition(
                assignable.stream().map(SettingSummaryResponse::id).toList());
        RaidInventory inventory = raidCardReader.inventoryOf(detail);

        List<DefinitionOptionResponse> options = assignable.stream().map(summary -> {
            AssignmentEligibility eligibility = eligibilityOf(server, detail, summary, requiredCards, inventory);
            AssignmentBlock block = AssignmentBlockKind.evaluate(eligibility);
            return new DefinitionOptionResponse(
                    summary,
                    block != null ? block.reason() : null,
                    block == null ? eligibility.unverifiedReason() : null);
        }).toList();

        // 폼 자체를 닫을 사유는 엔티티가 답한다 — 화면과 서버 가드가 같은 문자열을 쓰게 하는 유일한 방법이다.
        return new AssignmentFormResponse(serverBlockReasonOf(server), options);
    }

    /**
     * 그룹의 멤버들에게 정의서를 붙이면 어떻게 되는가 (U3-5-c) — 확정하기 전에 보는 미리보기.
     *
     * <p><b>판정은 새로 만들지 않는다.</b> 하드웨어 · 회수 축은 {@link AssignmentBlockKind#evaluate} 를
     * 그대로 부르고, 이 메서드가 더하는 것은 그 앞에 오는 질문 하나 — <b>이미 활성 할당이 있나</b>다.
     * 순서가 중요하다: 이미 있는 멤버는 어차피 건너뛰므로 하드웨어를 대조할 이유가 없다(DEC-G).</p>
     *
     * <p>재료(보드 · 활성 할당)는 <b>조합에 들어가기 전에 한 번씩만</b> 읽는다. 정의서 × 멤버 조합마다
     * 판정하므로 안에서 조회하면 질의가 곱으로 는다.</p>
     *
     * <p>멤버 목록과 정의서 목록을 호출자가 넘기는 것은 {@link #assignmentForm} 과 같은 이유다 —
     * 이 서비스가 {@code group} 이나 {@code setting} 을 직접 참조하면 패키지가 양방향이 된다(DEC-F).</p>
     */
    public List<GroupApplyPreviewResponse> groupPreview(List<GuestServerSummaryResponse> members,
                                                        List<SettingSummaryResponse> assignable) {
        if (members.isEmpty()) {
            return assignable.stream()
                    .map(summary -> new GroupApplyPreviewResponse(summary, List.of()))
                    .toList();
        }
        List<UUID> memberIds = members.stream().map(GuestServerSummaryResponse::id).toList();

        Map<UUID, GuestServer> serverById = guestServerRepository.findAllById(memberIds).stream()
                .collect(Collectors.toMap(GuestServer::getId, Function.identity()));
        Map<UUID, GuestServerDetail> detailByServerId =
                guestServerDetailRepository.findAllByServerIdInWithBoardModel(memberIds).stream()
                        .collect(Collectors.toMap(d -> d.getGuestServer().getId(), Function.identity()));
        Set<UUID> alreadyAssigned = assignmentRepository
                .findByGuestServer_IdInAndSupersededAtIsNull(memberIds).stream()
                .map(assignment -> assignment.getGuestServer().getId())
                .collect(Collectors.toSet());

        // 재료는 조합 전에 한 번씩 — 정의서 쪽 지정 카드 1 회, 멤버 쪽 저장 인벤토리 해석 멤버당 1 회(R20)
        Map<Long, RequiredRaidCard> requiredCards = raidCardReader.requiredByDefinition(
                assignable.stream().map(SettingSummaryResponse::id).toList());
        Map<UUID, RaidInventory> inventoryByServerId = new HashMap<>();
        detailByServerId.forEach((id, detail) -> inventoryByServerId.put(id, raidCardReader.inventoryOf(detail)));

        return assignable.stream().map(summary -> {
            List<MemberOutcomeResponse> outcomes = members.stream()
                    .map(member -> classify(member, serverById.get(member.id()), alreadyAssigned,
                            () -> eligibilityOf(serverById.get(member.id()), detailByServerId.get(member.id()), summary,
                                    requiredCards, inventoryByServerId.get(member.id()))))
                    .toList();
            return new GroupApplyPreviewResponse(summary, outcomes);
        }).toList();
    }

    /**
     * 그룹 표준을 아직 적용받지 않은 멤버가 몇 대인가 (U3-5-d) — 그룹 상세 안내 배너의 재료.
     *
     * <p><b>판정도 질의도 새로 만들지 않는다.</b> {@link #groupPreview} 를 정의서 <b>1 종</b>으로 부른
     * 것이 전부다. 그래서 배너가 세는 대상과 [표준 적용] 이 실제로 붙이는 대상이 같은 술어에서 나온다 —
     * 두 곳에 세는 식을 두면 "2 대에 붙습니다" 를 읽고 눌렀는데 1 대에 붙는 일이 생긴다.</p>
     *
     * <p>모달은 상세를 그릴 때마다 조립하지 않는데(U3-5-c) 이것은 상세에서 계산한다. 모순이 아니다 —
     * 모달은 정의서 <b>전 종</b> × 멤버를 조립하지만 이것은 표준 1 종만 보므로, 질의가 멤버 보드 1 회 ·
     * 활성 할당 1 회로 끝난다(DEC-D).</p>
     *
     * <p>멤버가 없는 그룹은 대상 0 으로 나온다 — {@code groupPreview} 가 빈 멤버 목록을 그렇게 다룬다.
     * 미리 표준만 정해 둔 빈 그룹에서 배너가 뜨지 않는 것이 옳다(할 일이 없다).</p>
     */
    public StandardApplyBannerResponse standardApplyBanner(List<GuestServerSummaryResponse> members,
                                                           SettingSummaryResponse standard) {
        return StandardApplyBannerResponse.of(groupPreview(members, List.of(standard)).getFirst());
    }

    /**
     * 이 정의서를 붙이면 밟게 될 프로비저닝 단계 (U3-5-d 개정) — 선언 순.
     *
     * <p>그룹 상세의 표준 절이 이름 옆에 단계를 늘어놓는 데 쓴다. <b>이름만으로는 그 정의서가 무엇을
     * 하는지 알 수 없다</b> — 운영자가 지은 이름이라 규칙이 없고, 표준을 정하는 자리에서 확인하려면
     * 정의서 상세로 나가야 했다.</p>
     *
     * <p>이름이 {@code plannedPhasesOf} 가 아닌 이유는 그 메서드가 <b>다른 질문</b>에 답하기 때문이다 —
     * 그쪽은 "이 게스트에 든 스냅샷이 밟을 것" 을 묻고 이쪽은 "이 정의서를 붙이면 밟을 것" 을 묻는다.
     * 같은 이름으로 겹쳐 두면 무엇을 부르는지 호출부에서 알 수 없다.</p>
     *
     * <p>계산은 할당이 쓰는 것과 <b>같은 매핑</b>({@code SettingProcessPhaseMapper})과 같은 나열
     * 규칙({@link #orderedPlan})이다. 표준을 실제로 붙이면 나오는 계획과 여기 표시가 어긋날 수 없다.
     * 진단 리눅스가 맨 앞에 오는 것도 그 규칙이 정한다 — 정의서 소비 없이 항상 밟는 phase 다.</p>
     */
    public List<ProvisioningPhase> phasesOfDefinition(SettingSummaryResponse definition) {
        return orderedPlan(SettingProcessPhaseMapper.toOwnedPhases(
                new java.util.HashSet<>(definition.processTypes())));
    }

    /**
     * 서버들에 지금 붙어 있는 정의서 이름 (U3-5-c) — 그룹 상세 멤버 표의 '할당된 정의서' 열.
     *
     * <p>그룹 서비스가 직접 조회하지 않는 이유는 {@code group} 이 {@code assignment} 를 참조하게 되기
     * 때문이다(DEC-F). 컨트롤러가 두 서비스를 받아 잇는다.</p>
     *
     * <p>이 열이 있어야 <b>일괄 할당 결과를 화면에서 확인할 수 있다</b> — flash 문구가 "8 대에 할당했다"
     * 고 알려도 어느 8 대인지는 표에서 봐야 한다.</p>
     */
    public Map<UUID, String> activeDefinitionNamesOf(List<UUID> serverIds) {
        if (serverIds.isEmpty()) {
            return Map.of();
        }
        return assignmentRepository.findByGuestServer_IdInAndSupersededAtIsNull(serverIds).stream()
                .collect(Collectors.toMap(
                        assignment -> assignment.getGuestServer().getId(),
                        assignment -> assignment.getSourceDefinitionRef().getDefinitionName()));
    }

    /**
     * 멤버 하나의 처리 방식 — <b>이미 할당됨을 먼저 보고</b>, 그다음 U3-5-a 판정에 맡긴다.
     *
     * <p>서버 엔티티를 못 찾는 경우(멤버 목록을 만든 뒤 삭제)는 붙일 수 없는 것으로 본다. 예외를 던지지
     * 않는 이유는 미리보기가 화면 재료를 모으는 자리이지 사용자 입력을 검증하는 자리가 아니기 때문이다.</p>
     */
    private MemberOutcomeResponse classify(GuestServerSummaryResponse member,
                                           GuestServer server,
                                           Set<UUID> alreadyAssigned,
                                           Supplier<AssignmentEligibility> eligibility) {
        if (alreadyAssigned.contains(member.id())) {
            return new MemberOutcomeResponse(member, MemberApplyOutcome.ALREADY_ASSIGNED,
                    "이미 세팅 정의서가 할당되어 있습니다.");
        }
        if (server == null) {
            return new MemberOutcomeResponse(member, MemberApplyOutcome.BLOCKED,
                    "이 서버를 찾을 수 없습니다. 목록을 만든 뒤 삭제된 것으로 보입니다.");
        }
        AssignmentBlock block = AssignmentBlockKind.evaluate(eligibility.get());
        return block == null
                ? new MemberOutcomeResponse(member, MemberApplyOutcome.WILL_ASSIGN, null)
                : new MemberOutcomeResponse(member, MemberApplyOutcome.BLOCKED, block.reason());
    }

    /** 정의서 하나 × 서버 하나의 판정 입력 — 서버 폼 · 그룹 미리보기가 같은 조립을 쓴다. */
    private AssignmentEligibility eligibilityOf(GuestServer server, GuestServerDetail detail,
                                                SettingSummaryResponse summary,
                                                Map<Long, RequiredRaidCard> requiredCards, RaidInventory inventory) {
        return new AssignmentEligibility(server, detail, requiredBoardOf(summary),
                biosSettingApplicability.assignBlockReason(summary.id(),
                        detail != null ? detail.getBoardModel().getId() : null).orElse(null),
                requiredCards.get(summary.id()), inventory)
                .withBiosCollectionBlock(biosCollectionGuard.assignAndStartBlockReason(server.getId()).orElse(null));
    }

    /** 재할당을 막는 사유. 할당 자신의 사유가 먼저이고 그다음이 BIOS 자료 수집이다. */
    private String reassignBlockReasonOf(SettingAssignmentSnapshot assignment, UUID guestServerId) {
        String own = assignment.reassignBlockReason();
        return own != null ? own
                : biosCollectionGuard.assignAndStartBlockReason(guestServerId).orElse(null);
    }

    /** 서버 자신의 상태 때문에 할당 폼을 열 수 없는 사유. 회수가 먼저이고 그다음이 BIOS 자료 수집이다. */
    private String serverBlockReasonOf(GuestServer server) {
        String own = server.assignBlockReason();
        return own != null ? own : biosCollectionGuard.assignAndStartBlockReason(server.getId()).orElse(null);
    }

    /** 요약이 싣고 온 요구 보드를 값 객체로 되돌린다 — 요구하지 않으면 null. */
    private static RequiredBoardModel requiredBoardOf(SettingSummaryResponse summary) {
        return summary.requiredBoardModelId() == null
                ? null
                : new RequiredBoardModel(summary.requiredBoardModelId(), summary.requiredBoardModelName());
    }

    /**
     * 게스트의 활성 할당 계획 — 밟을 예정 phase 를 {@code ProvisioningPhase} 선언 순으로(진단 리눅스 포함) 담는다.
     * 활성 할당이 없으면 {@link AssignmentPlanResponse#unassigned()}. 실제 진행 커서 겹침은 뷰 조립
     * ({@code PlannedPhaseRailResponse.of})이 담당한다 — 계획(assigned)과 실제(started)를 분리한다.
     */
    public AssignmentPlanResponse plannedPhasesOf(UUID guestId) {
        return assignmentRepository.findByGuestServer_IdAndSupersededAtIsNull(guestId)
                .map(assignment -> new AssignmentPlanResponse(
                        true,
                        assignment.getSourceDefinitionRef().getDefinitionName(),
                        assignment.state(),
                        reassignBlockReasonOf(assignment, guestId),   // 뷰 disabled + tooltip 판정 SSOT(서버 가드와 동일 소스)
                        snapshotHardwareMismatch(assignment),
                        orderedPlan(assignment.getOwnedPhases())))
                .orElseGet(AssignmentPlanResponse::unassigned);
    }

    /**
     * 이미 든 스냅샷이 이 서버의 하드웨어와 맞는가 (U3-5-a) — 맞으면 {@code null}, 아니면 경고 문구.
     *
     * <p>선택지 잠금과 <b>같은 판정</b>({@code AssignmentBlockKind})을 쓰되 입력이 다르다. 잠금은 정의서
     * 원본에서, 이것은 <b>얼린 스냅샷</b>에서 요구 하드웨어를 뽑는다 — 원본이 나중에 바뀌어도 이 서버가
     * 실제로 밟을 것은 얼린 그 값이기 때문이다. U3-1 이 payload 를 무변환 복사한 덕에 추출 코드가 같다.</p>
     *
     * <p>회수 여부는 여기서 보지 않는다. 회수는 이미 폼을 닫는 사유이고, 이 경고는 "할당은 있는데 그것으로
     * 진행할 수 없다" 를 알리는 자리다. 그래서 서버를 넘기되 하드웨어 축만 묻는다.</p>
     */
    private String snapshotHardwareMismatch(SettingAssignmentSnapshot assignment) {
        GuestServer server = assignment.getGuestServer();
        GuestServerDetail detail = guestServerDetailRepository
                .findByServerIdWithBoardModel(server.getId()).orElse(null);
        if (detail == null) {
            return null;   // 아직 수집 전 — 대조할 것이 없다(막지 않는다는 규칙과 같은 결)
        }
        var requests = assignment.getProcesses().stream().map(p -> p.getPayload().request()).toList();
        RequiredBoardModel required = RequiredBoardModel.from(requests,
                boardModelId -> boardModelRepository.findById(boardModelId)
                        .map(BoardModel::getModelName)
                        .orElse("등록되지 않은 보드"));
        AssignmentBlock block = AssignmentBlockKind.evaluateHardware(new AssignmentEligibility(
                server, detail, required, null, raidCardReader.requiredOf(requests), raidCardReader.inventoryOf(detail)));
        return block == null ? null : block.reason();
    }

    /** 진단 리눅스(무조건 phase) + 소유 phase 를 선언 순으로 나열. */
    private static List<ProvisioningPhase> orderedPlan(OwnedPhases ownedPhases) {
        List<ProvisioningPhase> plan = new ArrayList<>();
        plan.add(ProvisioningPhase.DIAGNOSE_LINUX);   // 정의서 소비 없이 항상 밟는 phase(PhaseSequence 선례)
        for (ProvisioningPhase phase : ProvisioningPhase.values()) {
            if (ownedPhases.contains(phase)) {
                plan.add(phase);
            }
        }
        return List.copyOf(plan);
    }
}
