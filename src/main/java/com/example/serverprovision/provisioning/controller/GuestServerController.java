package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.global.web.list.ListDateRangeDefaults;
import com.example.serverprovision.provisioning.assignment.dto.request.DefinitionPickerQuery;
import com.example.serverprovision.global.web.list.dto.LookupChip;
import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.dto.request.ServerListQuery;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.execution.enums.ServerSortField;
import com.example.serverprovision.execution.vo.ServerScope;
import com.example.serverprovision.global.web.list.ListLinks;
import com.example.serverprovision.global.web.list.Paging;
import com.example.serverprovision.provisioning.group.vo.GroupFilter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import com.example.serverprovision.execution.dto.response.GuestServerListResponse;
import com.example.serverprovision.execution.dto.response.GuestServerSummaryResponse;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.dto.request.UpdateGuestServerRequest;
import com.example.serverprovision.execution.service.GuestServerCommandService;
import com.example.serverprovision.execution.service.GuestServerQueryService;
import com.example.serverprovision.provisioning.assignment.dto.request.AssignSettingRequest;
import com.example.serverprovision.provisioning.assignment.dto.request.ReassignSettingRequest;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentFormResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentPickerResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentPlanResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.AssignmentResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.DefinitionOptionResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.PlannedPhaseRailResponse;
import com.example.serverprovision.provisioning.assignment.dto.response.ReassignmentResponse;
import com.example.serverprovision.provisioning.assignment.service.AssignmentCommandService;
import com.example.serverprovision.provisioning.assignment.service.AssignmentQueryService;
import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import com.example.serverprovision.provisioning.assignment.service.AssignmentStartService;
import com.example.serverprovision.provisioning.assignment.service.ProvisioningStartBlocks;
import com.example.serverprovision.provisioning.assignment.service.StartBlockVerdict;
import com.example.serverprovision.provisioning.group.dto.response.GroupBadgeResponse;
import com.example.serverprovision.provisioning.group.service.GuestServerGroupQueryService;
import com.example.serverprovision.provisioning.setting.dto.response.SettingDetailResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
import com.example.serverprovision.execution.dto.request.PurgeGuestServerRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * 등록된 게스트 서버 조회 + 인라인 수정 + 회수 + 세팅 정의서 할당/개시 페이지 (사용자 영역 진입점).
 * 게스트 서버 애그리거트의 application service 는 execution 이 소유하고(U1 §D11), 할당 스냅샷은 provisioning
 * 이 소유한다(U3-1). 본 컨트롤러는 각 서비스만 호출한다(리포지토리 직접 주입 없음).
 * <ul>
 *   <li>{@code GET  /provisioning/server}                  — 목록</li>
 *   <li>{@code GET  /provisioning/server/{id}}              — 상세 (인라인 수정 + 할당 폼 + 계획 phase rail)</li>
 *   <li>{@code POST /provisioning/server/{id}/edit}         — 상세 화면의 4 필드 저장</li>
 *   <li>{@code POST /provisioning/server/{id}/decommission} — 서버 회수</li>
 *   <li>{@code GET  /provisioning/server/{id}/assignment/picker}   — 정의서 선택 모달 내용 (HTML 조각, U3-5-b)</li>
 *   <li>{@code POST /provisioning/server/{id}/assignment}          — 세팅 정의서 할당 (XHR JSON)</li>
 *   <li>{@code POST /provisioning/server/{id}/assignment/reassign} — 세팅 정의서 재할당 (XHR JSON, U3-2-a)</li>
 *   <li>{@code POST /provisioning/server/{id}/start}               — 프로비저닝 개시 (+ 활성 스냅샷 소비)</li>
 * </ul>
 */
@Controller
@RequestMapping("/provisioning/server")
@RequiredArgsConstructor
public class GuestServerController {

    private static final String PURGED_NOTICE = "서버를 영구 삭제했습니다.";

    private final GuestServerQueryService guestServerQueryService;
    private final GuestServerCommandService guestServerCommandService;
    private final com.example.serverprovision.execution.service.GuestPowerControlService guestPowerControlService;   // 재시도 후 전원 켜기. BMC 신원 대조를 지난다
    private final AssignmentCommandService assignmentCommandService;
    private final AssignmentQueryService assignmentQueryService;
    private final AssignmentStartService assignmentStartService;
    private final com.example.serverprovision.execution.collection.service.BiosCollectionQueryService biosCollectionQueryService;
    private final ProvisioningStartBlocks provisioningStartBlocks;   // S23-2-3 — 개시 사유 판정(화면 · 가드 공용)
    private final SettingQueryService settingQueryService;
    private final GuestServerGroupQueryService groupQueryService;
    private final ListDateRangeDefaults rangeDefaults;
    private final com.example.serverprovision.execution.service.GuestServerLookupService lookupService;   // S8-6 — 보드 검색 선택기   // S8-4 · S8-5 — 등록 시각 기본 범위

    /**
     * 게스트 서버 목록 (U3-3 · S8-2) — 묶음 보기(시간 × 스펙) 또는 표 보기(정렬 · 페이징)로 그린다.
     *
     * <p>검색 · 필터 · 보기는 전부 <b>질의 파라미터</b>다(DEC-E). {@code server-stream.js} 가 SSE 신호마다
     * {@code fetch(location.href)} 로 같은 URL 을 다시 받아 {@code [data-live]} 만 교체하므로, 상태가 URL 에 있으면
     * 갱신 뒤에도 같은 화면이 다시 그려진다. 조회 조건은 {@link ServerListQuery} 로 바인딩되고, 소속 그룹 조건만
     * 따로 받아 provisioning 이 서버 id 범위({@code ServerScope})로 번역한다 — 조회(execution)가 그룹을 모르게(DEC-C).
     * 알 수 없는 값은 바인딩 실패로 400 이다.</p>
     */
    @GetMapping
    public String list(@ModelAttribute("query") ServerListQuery requested,
                       @RequestParam(value = "group", required = false) List<GroupFilter> groups,
                       @RequestParam(value = "pending", required = false) String pending,
                       @PageableDefault(size = Paging.DEFAULT_SIZE) Pageable pageable,
                       ListLinks links, Model model) {
        // S8-6 — 보드 · 소속 그룹은 검색 선택기의 칩이다. 실재하는 것만 칩 · 조건으로 남긴다(없는 id 는 숨은 조건이 되지 않게).
        List<LookupChip> boardChips = lookupService.boardChips(requested.boardModelIds());
        ServerListQuery cleaned = requested.withBoardModelIds(
                boardChips.stream().map(chip -> Long.valueOf(chip.value())).collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new)));
        GroupFilter groupFilter = groupQueryService.retainExisting(GroupFilter.merge(groups));
        model.addAttribute("selectedBoards", boardChips);
        model.addAttribute("selectedGroups", groupQueryService.groupChips(groupFilter));
        java.time.LocalDate today = rangeDefaults.addTo(model);
        ServerListQuery query = cleaned.withDefaultRange(today);
        model.addAttribute("query", query);
        ServerScope scope = groupQueryService.scopeOf(groupFilter);
        List<UUID> visible;
        if (query.isTable()) {
            Page<GuestServerSummaryResponse> page = guestServerQueryService.findPage(query, scope, pageable);
            model.addAttribute("page", page);
            model.addAttribute("resultCount", page.getTotalElements());
            visible = page.getContent().stream().map(GuestServerSummaryResponse::id).toList();
        } else {
            GuestServerListResponse list = guestServerQueryService.findGrouped(query, scope);
            model.addAttribute("list", list);
            visible = visibleServerIds(list);
            model.addAttribute("resultCount", visible.size());
        }
        boolean pendingOpen = "open".equals(pending);
        model.addAttribute("pendingOpen", pendingOpen);
        model.addAttribute("group", groupFilter);
        model.addAttribute("filtered", cleaned.isFiltered(today) || groupFilter.isSet());
        model.addAttribute("links", links);
        model.addAttribute("phases", ProvisioningPhase.values());
        model.addAttribute("statuses", SELECTABLE_STATUSES);
        model.addAttribute("sortFields", ServerSortField.values());
        model.addAttribute("sortDefault", ServerListQuery.DEFAULT_SORT);
        // U3-4 — 소속 그룹 배지. 목록 조회는 execution 이고 그룹은 provisioning 이라 요약 응답에 실을 수 없다(DEC-C).
        model.addAttribute("groupBadges", groupQueryService.findBadges(visible));
        return "provisioning/server-list";
    }

    /**
     * 보드 검색 팝업 내용(S8-6) — 검색어 · 비활성 포함 여부로 거른 행 조각(사용 중단은 거르지 않고 배지로 알린다). 팝업을 열 때와 그 안에서 검색할 때 fetch 한다.
     * 줄 입력칸 Enter 의 '1 건이면 바로 칩' 판정도 이 응답의 행 수를 본다(같은 검색 규칙).
     */
    @GetMapping("/lookup/boards")
    public String lookupBoards(@RequestParam(value = "q", required = false) String q,
                               @RequestParam(value = "includeDisabled", defaultValue = "false") boolean includeDisabled,
                               Model model) {
        model.addAttribute("rows", lookupService.lookupBoards(q, includeDisabled));
        return "fragments/provisioning/server-lookup-rows :: boards";
    }

    /** 소속 그룹 검색 팝업 내용(S8-6) — 이름 검색으로 거른 그룹 행 + 검색어가 맞으면 무소속 행. */
    @GetMapping("/lookup/groups")
    public String lookupGroups(@RequestParam(value = "q", required = false) String q, Model model) {
        model.addAttribute("rows", groupQueryService.lookupGroups(q));
        model.addAttribute("ungroupedRow", groupQueryService.ungroupedMatches(q));
        model.addAttribute("ungroupedValue", GroupFilter.UNGROUPED_PARAM);
        model.addAttribute("ungroupedLabel", GroupFilter.UNGROUPED_LABEL);
        return "fragments/provisioning/server-lookup-rows :: groups";
    }

    /** 상태 칩 선택지 — 회수됨은 '회수된 서버 보기' 체크박스 한 축이 맡는다(S8-2 D7). */
    private static final List<GuestServerStatus> SELECTABLE_STATUSES = java.util.Arrays.stream(GuestServerStatus.values())
            .filter(s -> s != GuestServerStatus.DECOMMISSIONED)
            .toList();

    /** 화면에 실제로 그려지는 서버들 — 그룹 배지는 이들만 있으면 된다. */
    private List<UUID> visibleServerIds(GuestServerListResponse list) {
        Stream<GuestServerSummaryResponse> pending = list.pending() == null
                ? Stream.of()
                : Stream.concat(list.pending().registeredOnly().stream(), list.pending().collecting().stream());
        Stream<GuestServerSummaryResponse> grouped = list.timeGroups().stream()
                .flatMap(tg -> tg.specGroups().stream())
                .flatMap(sg -> sg.servers().stream());
        return Stream.concat(pending, grouped).map(GuestServerSummaryResponse::id).toList();
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable("id") UUID id, Model model) {
        GuestServerDetailResponse server = guestServerQueryService.findDetail(id);
        addDetailModel(model, id, server);
        // 수정 폼 초깃값 — 상세 응답의 현재 값으로 채운다 (4 필드 모두 guest_server).
        model.addAttribute("updateForm", new UpdateGuestServerRequest(
                server.name(), server.modelName(), server.serialNumber(), server.memo()));
        return "provisioning/server-detail";
    }

    @PostMapping("/{id}/edit")
    public String update(
            @PathVariable("id") UUID id,
            @Valid @ModelAttribute("updateForm") UpdateGuestServerRequest request,
            BindingResult bindingResult,
            Model model
    ) {
        // 유니크 컬럼(name / serial_number) 의 외부 상태 검증 → 인라인 필드 에러로 표시 (예외 아님).
        if (StringUtils.hasText(request.name())
                && guestServerCommandService.isNameTakenByOther(id, request.name().trim())) {
            bindingResult.rejectValue("name", "duplicate", "이미 사용 중인 이름입니다.");
        }
        if (StringUtils.hasText(request.serialNumber())
                && guestServerCommandService.isSerialTakenByOther(id, request.serialNumber().trim())) {
            bindingResult.rejectValue("serialNumber", "duplicate", "이미 사용 중인 시리얼 번호입니다.");
        }

        if (bindingResult.hasErrors()) {
            // 검증 실패 — 같은 상세 화면을 다시 렌더(읽기 전용 영역 복원 + 입력값/에러 유지).
            // 폼은 관리 탭에 있다(S21-1) — 재렌더 URL 엔 hash 가 없으므로 서버가 그 탭을 열어 준다.
            addDetailModel(model, id, guestServerQueryService.findDetail(id));
            model.addAttribute("activeTab", "manage");
            return "provisioning/server-detail";
        }

        guestServerCommandService.update(id, request);
        // 네이티브 제출은 PRG 에서 hash 를 잃는다 — 저장한 자리(관리 탭)로 돌아가게 fragment 를 싣는다(S21-1).
        return "redirect:/provisioning/server/" + id + "#manage";
    }

    @PostMapping("/{id}/decommission")
    public String decommission(@PathVariable("id") UUID id) {
        guestServerCommandService.decommission(id);
        return "redirect:/provisioning/server/" + id;
    }

    /**
     * 회수 서버 영구 삭제(U6 D-5) — 성공하면 목록으로 보낸다(보던 상세가 사라지는 액션 — 화면 JS 가
     * {@code AsyncSubmitResult} 로 이 도착지를 따라간다). 검증 · 상태 거절은 advice 가 모달로 수렴
     * (BindingResult 없음 — 재렌더할 화면이 없다, new-form.md 판정). 보던 화면이 사라지므로 결과는 목록의 알림 줄이 말한다.
     */
    @PostMapping("/{id}/purge")
    public String purge(@PathVariable("id") UUID id,
                        @Valid @ModelAttribute PurgeGuestServerRequest request,
                        RedirectAttributes redirectAttributes) {
        guestServerCommandService.purge(id, request.typedSuffix());
        redirectAttributes.addFlashAttribute("flashMessage", PURGED_NOTICE);
        return "redirect:/provisioning/server";
    }

    /**
     * 정의서 선택 모달의 내용 (U3-5-b) — 좌측 목록과 우측 상세 패널을 한 조각으로 내려준다.
     *
     * <p><b>상세를 그릴 때마다 조립하지 않고 모달을 열 때 받는 이유</b>는 정의서 상세가 목록 수만큼의 자원
     * 명칭 해석을 동반하기 때문이다. 열지도 않을 화면의 값을 상세 진입마다 치르게 된다(U3-4 서버 넣기 모달
     * 선례와 같은 판단).</p>
     *
     * <p>회수된 서버는 화면이 [정의서 할당] 버튼 자체를 내지 않으므로(DEC-D) 이 조각도 열리지 않는다.
     * 그래도 direct GET 은 막지 않는다 — 고를 수 없다는 사실은 제출 시 서버 가드가 409 로 답하고, 조회
     * 자체는 아무것도 바꾸지 않는다. 없는 게스트는 {@code assignmentForm} 이 404 로 끊는다.</p>
     */
    @GetMapping("/{id}/assignment/picker")
    public String assignmentPicker(@PathVariable("id") UUID id,
                                   @ModelAttribute DefinitionPickerQuery query, Model model) {
        // R20 — 이름 · 단계 · 등록 시각(비면 최근 1 년)은 세팅 정의서 목록과 같은 조건 · 같은 Specification 으로 거른다.
        // 재검색도 같은 조각을 받고 화면은 결과 영역만 갈아끼운다.
        DefinitionPickerQuery filled = query.withDefaultRange(rangeDefaults.addTo(model));
        List<SettingSummaryResponse> universe = settingQueryService.findAssignable();
        AssignmentFormResponse form = assignmentQueryService.assignmentForm(id,
                settingQueryService.findAssignable(filled.toListQuery()));
        List<SettingDetailResponse> details = settingQueryService.findDetailsOf(
                form.options().stream().map(DefinitionOptionResponse::id).toList());
        model.addAttribute("pickerQuery", filled);
        model.addAttribute("picker", AssignmentPickerResponse.of(form, details, filled, universe));
        return "fragments/provisioning/definition-picker :: picker";
    }

    /**
     * 세팅 정의서 할당(U3-1, XHR JSON). 정상 흐름은 뷰가 활성 할당이 있으면 폼을 숨겨 1차 차단하고,
     * direct POST 는 서비스 가드가 409(중복 활성)/404(없는 게스트·정의서) 로 거절한다(advice 매핑).
     * {@code @ResponseBody} — 성공 시 도출 {@code ownedPhases} 를 JSON 으로 반환한다.
     */
    @PostMapping("/{id}/assignment")
    @ResponseBody
    public ResponseEntity<AssignmentResponse> assign(
            @PathVariable("id") UUID id,
            @Valid @RequestBody AssignSettingRequest request
    ) {
        return ResponseEntity.ok(assignmentCommandService.assign(id, request.definitionId()));
    }

    /**
     * 세팅 정의서 재할당(U3-2-a, XHR JSON) — 미개시 활성을 supersede 하고 현재 정의서로 새 활성 스냅샷을 만든다.
     * 정상 흐름은 뷰가 미개시 활성일 때만 재할당 폼을 노출하고 개시된 활성이면 버튼을 {@code disabled} + tooltip
     * 으로 1차 차단한다(같은 SSOT {@code reassignBlockReason()}). direct POST 는 서비스 가드가 409(개시 후 재할당 ·
     * 활성 부재) / 404(없는 게스트 · 정의서) 로 거절한다(advice 매핑).
     */
    @PostMapping("/{id}/assignment/reassign")
    @ResponseBody
    public ResponseEntity<ReassignmentResponse> reassign(
            @PathVariable("id") UUID id,
            @Valid @RequestBody ReassignSettingRequest request
    ) {
        return ResponseEntity.ok(assignmentCommandService.reassign(id, request.definitionId()));
    }

    /**
     * 프로비저닝 개시(E1-0a, DEC-26) + 활성 스냅샷 소비(U3-1, D-D)를 한 트랜잭션으로. 정상 흐름은 뷰가
     * startable 플래그로 버튼을 숨겨 차단하고, direct POST 는 서비스 가드가 409 로 거절한다(안전망) —
     * plain form PRG(회수 버튼과 동일 패턴).
     */
    @PostMapping("/{id}/start")
    public String startProvisioning(@PathVariable("id") UUID id) {
        assignmentStartService.startProvisioning(id, CurrentActor.roles());
        return "redirect:/provisioning/server/" + id;
    }

    /**
     * 운영자 수동 실패 전환(E1-2, DEC-4) — 무보고 침묵(UC-4) 대응. 노출 판정(markFailable)은
     * 서버 가드와 같은 도메인 메서드 SSOT — direct POST 는 409 안전망.
     */
    @PostMapping("/{id}/mark-failed")
    public String markFailed(@PathVariable("id") UUID id) {
        guestServerCommandService.markFailedManually(id);
        return "redirect:/provisioning/server/" + id;
    }

    /**
     * 운영자 재시도(E1-2, DEC-4) — 실패 신호 해제 후 커서 유지 재개. 펌웨어 실패는 서버 가드가 차단
     * (UI 는 disabled + tooltip — 같은 SSOT).
     */
    @PostMapping("/{id}/retry")
    public String retry(@PathVariable("id") UUID id) {
        guestServerCommandService.retry(id);
        return "redirect:/provisioning/server/" + id;
    }

    /**
     * 재시도 + 전원 켜기(HF15-1 · 실기 3호 O-10, HF24 에서 무장 제거) — 재시도는 커서를 되돌릴 뿐 전원을 움직이지 않는데,
     * 운영자가 그 뒤에 예외 없이 하는 일이 전원 넣기다. 기본 [재시도] 는 전원 중립으로 두고(그 사이 배선이 바뀌었을 수 있다 —
     * 사용자 판단), 이 액션만 재시도 뒤 On/ForceRestart 를 잇는다. 전원 결과는 flash 로 알린다(실패도 결과).
     */
    @PostMapping("/{id}/retry-boot")
    public String retryAndPowerOn(@PathVariable("id") UUID id,
                                      RedirectAttributes redirectAttributes) {
        guestServerCommandService.retryBeforePowerOn(id);
        com.example.serverprovision.global.redfish.PowerControlResult power = guestPowerControlService.powerOnOrRestart(id);
        redirectAttributes.addFlashAttribute("flashMessage", power.retryBootNotice());
        redirectAttributes.addFlashAttribute("flashTone", power.retryBootTone().getCssClass());
        return "redirect:/provisioning/server/" + id;
    }

    /**
     * 상세 화면의 할당 관련 모델 — 정의서 선택지 + 계획 phase rail. 계획(활성 할당)에 실제 진행 커서
     * (개시된 경우만)를 겹쳐 done/current/pending 을 계산한다(계획 vs 실제 라벨 구분).
     */
    /** 상세 화면이 최초 렌더와 재렌더에서 같은 재료를 받도록 한 곳에서 얹는다. */
    private void addDetailModel(Model model, UUID id, GuestServerDetailResponse server) {
        model.addAttribute("server", server);
        model.addAttribute("osSetting", guestServerQueryService.findOsSettingOutcome(id).orElse(null));
        populateAssignmentModel(id, server, model);
        populateGroupStandardModel(id, model);
    }

    /**
     * 이 서버가 속한 그룹이 표준 정의서를 두고 있으면 알린다 (U3-5-d R6) — <b>강제하지 않고 알리기만</b>.
     *
     * <p>표준은 그룹의 정책이지 서버의 제약이 아니다. 다른 정의서를 붙이는 것도 정상 조작이므로 선택지를
     * 잠그거나 기본값을 바꾸지 않고, 한 줄로 "이 그룹은 이것으로 간다" 를 알릴 뿐이다. 몰라서 다른 것을
     * 고르는 일만 없애면 된다.</p>
     *
     * <p>배지에 표준 id 가 함께 실려 오므로(U3-5-d) 소속 조회는 한 번이고, 정의서 해석은 표준이 있을
     * 때만 한 건 더 읽는다. 이름 해석을 그룹 쪽에 맡기지 않는 것은 {@code group} 이 {@code setting} 을
     * 조회 경로에서 참조하지 않게 하려는 것으로, 그룹 상세와 같은 형태다.</p>
     */
    private void populateGroupStandardModel(UUID id, Model model) {
        GroupBadgeResponse badge = groupQueryService.findBadges(List.of(id)).get(id);
        model.addAttribute("groupBadge", badge);
        model.addAttribute("groupStandard",
                badge != null && badge.standardDefinitionId() != null
                        ? settingQueryService.resolveReference(badge.standardDefinitionId())
                        : null);
    }

    private void populateAssignmentModel(UUID id, GuestServerDetailResponse server, Model model) {
        // 할당 대상은 "할당 가능" 정의서만(삭제 · 비활성 제외, U3-2-b DEC-G). 판정은 서버 가드와 같은
        // 도메인 SSOT(assignBlockReason) 이므로 옵션에서 뺀 정의서를 direct POST 해도 409 로 일관 거절된다.
        // U3-5-a — 여기에 "이 서버에 붙일 수 있는가" 를 덧댄다. 정의서 lifecycle 은 서버와 무관해 목록에서
        // 빼지만, 하드웨어 대조는 서버마다 결과가 달라 빼지 않고 잠근다(사라지면 이유를 알 수 없다).
        // 폼 자체를 닫을 사유(회수)와 옵션별 사유(하드웨어)가 한 응답으로 온다 — 같은 판정에서 나온다.
        model.addAttribute("assignmentForm",
                assignmentQueryService.assignmentForm(id, settingQueryService.findAssignable()));
        // S21-1 — rail 은 계획 phase 에 진행 커서와 원장 행을 겹친 단계 패널 목록이다(암시 단계 2 + 계획 + 원장 + 데이터가 실린 단계).
        AssignmentPlanResponse plan = assignmentQueryService.plannedPhasesOf(id);
        model.addAttribute("phaseRail", PlannedPhaseRailResponse.of(plan, server));
        populateStartBlockModel(id, model);
        // BIOS 자료 수집의 버튼, 막힌 사유, 가장 최근 수집. 시작 가드와 같은 판정에서 온다.
        model.addAttribute("biosCollection", biosCollectionQueryService.panelOf(id, CurrentActor.roles()));
    }

    /**
     * 개시를 막는 이유 전부(U3-6 미할당, S23-2-3 보드, U7 네트워크). 화면은 이유마다 안내 한 줄로 그리고, 비활성 버튼에는 사유를 다시 달지 않는다.
     * 개시 요청 가드({@code AssignmentStartService})가 같은 {@link ProvisioningStartBlocks} 판정을 쓴다. 최고 관리자가 미검증 보드를
     * 검증 개시로 넘기는 경우는 경고 한 줄과 확인 창을 단다(startVerificationWarning).
     */
    private void populateStartBlockModel(UUID id, Model model) {
        StartBlockVerdict verdict = provisioningStartBlocks.of(id, CurrentActor.roles());
        model.addAttribute("startBlockReasons", verdict.reasons());
        model.addAttribute("startVerificationStart", verdict.verificationStart());
    }
}
