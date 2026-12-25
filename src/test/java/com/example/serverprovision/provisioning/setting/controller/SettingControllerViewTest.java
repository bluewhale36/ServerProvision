package com.example.serverprovision.provisioning.setting.controller;

import com.example.serverprovision.support.FixedClockTestConfig;
import com.example.serverprovision.support.UbuntuDefinitionFixture;
import org.springframework.context.annotation.Import;
import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RHELOSSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UbuntuOSSettingRequest;
import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.FirmwareSelectionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.PartitionRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RHELInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RootPasswordRequest;
import com.example.serverprovision.provisioning.setting.dto.request.TimezoneRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UserRequest;
import com.example.serverprovision.provisioning.setting.dto.response.ReferenceNamesResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingDetailResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.example.serverprovision.provisioning.setting.enums.SizeUnit;
import com.example.serverprovision.provisioning.setting.exception.SettingNotFoundException;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
import com.example.serverprovision.provisioning.setting.dto.request.SettingListQuery;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * U2-1 CP4 — {@link SettingController} SSR 통합 테스트 (목록 / 작성폼 / 상세 / 수정폼).
 * Mocking 은 {@code SettingQueryService} 까지만 — 뷰 선택·Model 적재·initialSettingJson 직렬화(비밀번호 제거)·
 * advice 404 매핑은 실제로 실행된다.
 */
@Import(FixedClockTestConfig.class)
@WebMvcTest(controllers = SettingController.class)
class SettingControllerViewTest {

    @Autowired MockMvc mvc;

    @MockitoBean SettingQueryService queryService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private SettingSummaryResponse summary(long id) {
        return summary(id, false);
    }

    private SettingSummaryResponse summary(long id, boolean deleted) {
        return summary(id, deleted, true, false);
    }

    /** U3-2-b DEC-G — 활성/사용중단 축까지 지정하는 목록 행(배지 렌더 검증용). */
    private SettingSummaryResponse summary(long id, boolean deleted, boolean enabled, boolean deprecated) {
        return new SettingSummaryResponse(id, "표준 세팅",
                List.of(SettingProcessType.BASIC_UPDATE), deleted, enabled, deprecated, LocalDateTime.now());
    }

    /** 비밀번호가 실제로 담긴 RHEL 설치 단계 — initialSettingJson 의 비밀번호 제거를 검증하는 데 쓴다. */
    private SettingDetailResponse detailWithPasswords(long id) {
        return detailWithPasswords(id, true, false);
    }

    /** U3-2-b DEC-G — 활성/사용중단 축까지 지정하는 상세(배지 · 액션 버튼 라벨 검증용). */
    private SettingDetailResponse detailWithPasswords(long id, boolean enabled, boolean deprecated) {
        RHELInstallationRequest rhel = new RHELInstallationRequest(
                1L, 100L,
                new TimezoneRequest("Asia/Seoul", true),
                List.of(new PartitionRequest("/", FileSystem.XFS, 0L, SizeUnit.GB, true)),
                new RootPasswordRequest("root-secret-pw", null, false, false),
                List.of(new UserRequest("admin", "user-secret-pw", null, true, false, false)),
                1L, List.of(1L), true, null);
        return new SettingDetailResponse(id, "표준 세팅",
                false, enabled, deprecated, 0L,
                List.of(new BasicUpdateRequest(
                                BoardModelSelectionRequest.specified(1L),
                                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null),
                                new FirmwareSelectionRequest(FirmwareSelectionMode.SPECIFIED, 1L)),
                        rhel),
                List.of(),
                List.of(),
                com.example.serverprovision.provisioning.setting.dto.response.ReferenceNamesResponse.empty(),
                LocalDateTime.now(), LocalDateTime.now());
    }

    /** 단계 타입 4 종을 한 정의서에 담는다 — 조각이 어느 타입에서 끊겨도 드러나도록. */
    private SettingDetailResponse detailWithAllProcessTypes(long id) {
        RHELInstallationRequest rhel = new RHELInstallationRequest(
                1L, 100L,
                new TimezoneRequest("Asia/Seoul", true),
                List.of(new PartitionRequest("/", FileSystem.XFS, 0L, SizeUnit.GB, true)),
                new RootPasswordRequest("root-secret-pw", null, false, false),
                List.of(new UserRequest("admin", "user-secret-pw", null, true, false, false)),
                1L, List.of(1L), true, null);
        return new SettingDetailResponse(id, "전 타입 세팅",
                false, true, false, 0L,
                List.of(
                        new BasicUpdateRequest(
                                BoardModelSelectionRequest.specified(1L),
                                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null),
                                new FirmwareSelectionRequest(FirmwareSelectionMode.SPECIFIED, 1L)),
                        new BasicSettingRequest(List.of(9L)),
                        rhel,
                        new RHELOSSettingRequest(1L, "enforcing", List.of(), List.of("vim"),
                                List.of(new com.example.serverprovision.provisioning.setting.dto.request.OsSettingScriptRequest(
                                        "init-ntp.sh", "#!/bin/bash\necho <ntp>\n")))),
                List.of(), List.of(),
                new com.example.serverprovision.provisioning.setting.dto.response.ReferenceNamesResponse(
                        java.util.Map.of(1L, "MS03-CE0"), java.util.Map.of(), java.util.Map.of(),
                        java.util.Map.of(1L, "Rocky Linux"), java.util.Map.of(), java.util.Map.of(),
                        java.util.Map.of(9L, "성능 우선"), java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of()),
                LocalDateTime.now(), LocalDateTime.now());
    }

    @Test
    @DisplayName("E4-1-b-7 GET /new — OS 설정 카드가 서버 판정(계열 · 문장 · 상한)을 data-* 로 싣고 안내 넷을 보인다")
    void newForm_osSettingCard() throws Exception {
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        String html = mvc.perform(get("/provisioning/setting/new"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("data-process-card=\"OS_SETTING\"", "data-os-setting-families=\"RHEL_BASED,DEBIAN_BASED\"",
                "data-selinux-families=\"RHEL_BASED\"",
                "data-os-setting-unsupported=\"OS 설정은 RHEL 계열과 Ubuntu 를 설치할 때만 쓸 수 있습니다.\"",
                "data-script-max-count=\"10\"", "data-script-max-bytes=\"65536\"",
                "data-script-limit=\"스크립트는 10 개까지 넣을 수 있습니다.\"",
                "스크립트의 종료 코드가 0 이면 성공, 0 이 아니면 실패로 판정합니다.",
                "systemctl enable 은 동작하고 systemctl start 는 동작하지 않습니다.",
                "설치 기록에 남을 수 있습니다", "<template id=\"tplScriptRow\">");
    }

    @Test
    @DisplayName("E4-1-b-7 GET /{id} — 상세의 추가 스크립트 칸 안에서 순서 · 파일 이름을 펼치면 줄 단위 원문(이스케이프)")
    void detail_showsScripts() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithAllProcessTypes(1L));

        String html = mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // 원문은 칸 안(n-cell-code 가 칸을 남는 폭에 묶음), 줄마다 span 하나(줄 번호는 CSS 카운터), 원문은 이스케이프
        assertThat(html).contains("<th>추가 스크립트</th>", "<td class=\"n-cell-code\">", "<summary>1. init-ntp.sh</summary>",
                "<pre class=\"n-code-block n-code-lines\"><span>#!/bin/bash</span><span>echo &lt;ntp&gt;</span></pre>");
        assertThat(html.indexOf("<summary>1. init-ntp.sh</summary>")).isLessThan(html.indexOf("</table>", html.indexOf("<th>추가 스크립트</th>")));
    }

    @Test
    @DisplayName("HF61 GET /{id} — 고르지 않은 선택 목록(패키지 그룹 · 서비스 · 추가 패키지 · 스크립트)은 빈 값 '-' 로 같게 그린다")
    void detail_emptyOptionalLists_renderDash() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithEmptyOptionalLists(1L));

        String html = mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        for (String label : List.of("추가 패키지 그룹", "서비스 지시", "추가 패키지", "추가 스크립트")) {
            assertThat(html).containsPattern("(?s)<th>" + label + "</th>\\s*<td[^>]*>\\s*<span class=\"n-muted\">-</span>");
            assertThat(html).doesNotContainPattern("(?s)<th>" + label + "</th>\\s*<td[^>]*>\\s*<span class=\"n-muted\">미지정</span>");
        }
    }

    /** RHEL 설치와 OS 설정의 선택 목록을 모두 비운 정의서(HF61). */
    private SettingDetailResponse detailWithEmptyOptionalLists(long id) {
        RHELInstallationRequest rhel = new RHELInstallationRequest(
                1L, 100L,
                new TimezoneRequest("Asia/Seoul", true),
                List.of(new PartitionRequest("/", FileSystem.XFS, 0L, SizeUnit.GB, true)),
                new RootPasswordRequest("root-secret-pw", null, false, false),
                List.of(new UserRequest("admin", "user-secret-pw", null, true, false, false)),
                1L, List.of(), true, null);
        return new SettingDetailResponse(id, "빈 선택 목록",
                false, true, false, 0L,
                List.of(
                        new BasicUpdateRequest(
                                BoardModelSelectionRequest.specified(1L),
                                new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null),
                                new FirmwareSelectionRequest(FirmwareSelectionMode.SPECIFIED, 1L)),
                        rhel,
                        new RHELOSSettingRequest(1L, "enforcing", List.of(), List.of(), List.of())),
                List.of(), List.of(),
                ReferenceNamesResponse.empty(),
                LocalDateTime.now(), LocalDateTime.now());
    }

    // ==== 성공 2xx ====================================================

    @Test
    @DisplayName("GET /provisioning/setting — 목록 200 + list 뷰 + page · query · links (S8-1)")
    void list_returns200() throws Exception {
        given(queryService.search(any(), any())).willReturn(new PageImpl<>(List.of(summary(1L))));

        mvc.perform(get("/provisioning/setting"))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/setting-list"))
                .andExpect(model().attributeExists("page", "query", "links", "processTypes", "sortFields"));
    }

    @Test
    @DisplayName("GET /provisioning/setting?includeDeleted=true — 삭제 포함이 조회 조건으로 바인딩된다 (U3-2-b DEC-F · S8-1)")
    void list_includeDeleted_bindsIntoQuery() throws Exception {
        given(queryService.search(any(), any())).willReturn(new PageImpl<>(List.of(summary(1L), summary(2L, true))));

        mvc.perform(get("/provisioning/setting").param("includeDeleted", "true"))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/setting-list"));

        ArgumentCaptor<SettingListQuery> captor = ArgumentCaptor.forClass(SettingListQuery.class);
        then(queryService).should().search(captor.capture(), any(Pageable.class));
        assertThat(captor.getValue().includeDeleted()).isTrue();
    }

    @Test
    @DisplayName("GET /new — 작성 폼 200 + 선택지 Model (processTypes/boardOptions/osOptions/fileSystems/sizeUnits)")
    void newForm_returns200_withOptions() throws Exception {
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        mvc.perform(get("/provisioning/setting/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/setting-new"))
                .andExpect(model().attributeExists(
                        "processTypes", "boardOptions", "osOptions", "fileSystems", "sizeUnits"));
    }

    @Test
    @DisplayName("GET /{id} — 상세 200 + detail 뷰 + setting")
    void detail_returns200() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithPasswords(1L));

        mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/setting-detail"))
                .andExpect(model().attributeExists("setting"));
    }

    /**
     * 단계 카드 렌더 회귀 (U3-5-b 조각화) — 카드를 그리는 마크업이 이 페이지에서 조각으로 빠져나갔다.
     *
     * <p><b>이 테스트가 없으면 조각화가 렌더를 망가뜨려도 green 이 유지된다.</b> 기존 상세 테스트는 뷰
     * 이름 · 모델 · lifecycle 버튼만 보고 단계 카드를 보지 않았기 때문이다. 그래서 타입 4 종이 모두 실린
     * 상세로 각 타입의 고유 표식을 확인한다 — 조각이 사라지거나 파라미터가 어긋나면 배지부터 빈다.</p>
     *
     * <p>같은 조각을 서버 상세의 정의서 선택 모달도 쓴다. 그쪽 렌더는
     * {@code GuestServerControllerPickerTest} 가 본다 — 한 벌을 두 화면이 쓰므로 양쪽에서 확인한다.</p>
     */
    @Test
    @DisplayName("GET /{id} — 단계 카드는 조각이 그린다 · 타입 4 종이 모두 렌더된다 (U3-5-b DEC-A)")
    void detail_rendersProcessCardsThroughFragment() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithAllProcessTypes(1L));

        mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("n-process-card")))
                .andExpect(content().string(containsString(SettingProcessType.BASIC_UPDATE.getDisplayName())))
                .andExpect(content().string(containsString(SettingProcessType.BASIC_SETTING.getDisplayName())))
                .andExpect(content().string(containsString(SettingProcessType.OS_INSTALLATION.getDisplayName())))
                .andExpect(content().string(containsString(SettingProcessType.OS_SETTING.getDisplayName())))
                // OS 단계의 2 단 판별(계열) 배지 — 다형 accessor 가 조각 안에서도 살아 있는가
                .andExpect(content().string(containsString(OSFamily.RHEL_BASED.getDisplayName())))
                // 참조 명칭 해석이 조각 안에서 동작하는가 (id 폴백이 아니라 이름이 나와야 한다)
                .andExpect(content().string(containsString("MS03-CE0")))
                // OS_SETTING 고유 필드 — 계열별 하위 조각까지 도달했는가
                .andExpect(content().string(containsString("enforcing")));
    }

    /**
     * HF33 O-2 — 카드의 리눅스 공통 갈래가 RHEL 전용 rootPassword 를 읽어 Ubuntu 정의서에서 렌더가 예외로 끝났다.
     * Ubuntu 고유값(호스트명 · OpenSSH 두 항목, E4-1-c-2)은 Debian 조각이 그리고, root 비밀번호 행은 나오지 않아야 한다.
     */
    @Test
    @DisplayName("HF33 GET /{id} — Ubuntu 설치 단계도 200 · 호스트명과 OpenSSH 두 행을 그리고 root 비밀번호 · 패키지 행은 없다")
    void detail_ubuntuInstallation_rendersDebianDetailWithoutRootPassword() throws Exception {
        given(queryService.findDetail(1L)).willReturn(UbuntuDefinitionFixture.detail(1L, "ubuntu-standard"));

        mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(UbuntuDefinitionFixture.HOSTNAME)))
                .andExpect(content().string(containsString("<th>OpenSSH 서버</th>")))
                .andExpect(content().string(containsString("<th>비밀번호 로그인</th>")))
                .andExpect(content().string(containsString(">차단</span>")))
                .andExpect(content().string(not(containsString("추가 설치 패키지"))))
                .andExpect(content().string(not(containsString("<th>root 비밀번호</th>"))));
    }

    @Test
    @DisplayName("E4-1-c-6 GET /{id} — Ubuntu OS 설정 카드는 리눅스 공통 표를 그리고 SELinux 행이 없다. RHEL 카드는 SELinux 행을 그린다")
    void detail_osSettingCard_selinuxRowFollowsFamily() throws Exception {
        SettingDetailResponse ubuntu = UbuntuDefinitionFixture.detail(1L, "ubuntu-standard");
        given(queryService.findDetail(1L)).willReturn(new SettingDetailResponse(1L, "ubuntu-standard", false, true, false, 0L,
                List.of(UbuntuDefinitionFixture.installation(),
                        new UbuntuOSSettingRequest(5L, List.of(), List.of("htop"), List.of())),
                List.of(), List.of(), ubuntu.references(), LocalDateTime.now(), LocalDateTime.now()));
        given(queryService.findDetail(2L)).willReturn(detailWithAllProcessTypes(2L));

        mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(SettingProcessType.OS_SETTING.getDisplayName())))
                .andExpect(content().string(containsString("htop")))
                .andExpect(content().string(not(containsString("<th>SELinux 모드</th>"))))
                .andExpect(content().string(not(containsString("OS 설정 표시는 아직 지원되지 않습니다"))));
        mvc.perform(get("/provisioning/setting/{id}", 2L))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<th>SELinux 모드</th>")));
    }

    @Test
    @DisplayName("HF33 GET /{id} — RHEL 설치 단계는 root 비밀번호 행을 RHEL 조각에서 그대로 그린다(회귀)")
    void detail_rhelInstallation_keepsRootPasswordRow() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithPasswords(1L));

        mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<th>root 비밀번호</th>")))
                .andExpect(content().string(containsString("RHEL 계열 설치 옵션")));
    }

    @Test
    @DisplayName("HF33 GET /new — 작성 폼에 Debian 계열 패널(호스트명 · OpenSSH 두 항목, E4-1-c-2)이 붙어 있다 (O-1)")
    void newForm_includesDebianHostnamePane() throws Exception {
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        mvc.perform(get("/provisioning/setting/new"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-os-family=\"DEBIAN_BASED\"")))
                .andExpect(content().string(containsString("id=\"oiHostname\"")))
                .andExpect(content().string(containsString("id=\"oiInstallSshServer\"")))
                .andExpect(content().string(containsString("id=\"oiAllowSshPassword\"")))
                .andExpect(content().string(containsString("OpenSSH 서버를 설치할 때만 고를 수 있습니다.")))
                .andExpect(content().string(not(containsString("id=\"oiPackages\""))));
    }

    @Test
    @DisplayName("GET /new — 지정했던 펌웨어를 더 고를 수 없을 때의 안내가 BIOS 와 BMC 칸에 숨은 채 붙어 있다(수정 화면의 스크립트가 띄운다)")
    void newForm_includesStaleFirmwareHints() throws Exception {
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        mvc.perform(get("/provisioning/setting/new"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"buBiosStaleHint\" hidden>지정했던 BIOS 펌웨어<span data-stale-version hidden></span>는 지금 쓸 수 없습니다. 저장하면 최신 버전으로 바뀝니다.</span>")))
                .andExpect(content().string(containsString("id=\"buBmcStaleHint\" hidden>지정했던 BMC 펌웨어<span data-stale-version hidden></span>는 지금 쓸 수 없습니다. 저장하면 최신 버전으로 바뀝니다.</span>")));
    }

    @Test
    @DisplayName("GET /new: 메인보드의 굽기 목표인 BIOS 선택지 하나에만 표지가 붙고, 템플릿 선택지가 기준과 호환 펌웨어의 id 를 싣는다")
    void newForm_marksFlashTargetAndTemplateFirmwares() throws Exception {
        var board = new com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse(
                6L, "MS73-HB1", true, null, false, null, null, true, "지원",
                List.of(new com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse.FirmwareOption(9L, "F47", false, null, null),
                        new com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse.FirmwareOption(3L, "F46", false, null, null)),
                List.of());
        given(queryService.findBoardOptions()).willReturn(List.of(
                new com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionGroupResponse("Gigabyte", List.of(board))));
        given(queryService.findOSOptions()).willReturn(List.of());
        given(queryService.findBiosTemplateOptions()).willReturn(List.of(
                new com.example.serverprovision.provisioning.setting.dto.response.BiosTemplateOptionResponse(
                        1L, "표준 BIOS", 6L, "MS73-HB1", List.of(3L, 9L), "F46")));

        String html = mvc.perform(get("/provisioning/setting/new"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html.split("data-flash-target=\"true\"", -1)).hasSize(2);
        assertThat(html).containsPattern("<option[^>]*value=\"9\"[^>]*data-flash-target=\"true\"");
        assertThat(html).doesNotContainPattern("<option[^>]*value=\"3\"[^>]*data-flash-target");
        assertThat(html).containsPattern("data-board-model-name=\"MS73-HB1\"\\s+data-template-name=\"표준 BIOS\"\\s+data-firmware-ids=\"3,9\"");
        // U12: 템플릿은 체크 칸이 아니라 고른 템플릿 표의 숨은 줄로 그려지고, 고르기는 조회 창이 한다.
        assertThat(html).containsPattern("<tr hidden data-template-row data-template-id=\"1\"");
        assertThat(html).contains("id=\"bsTemplatePickerOpen\"", "id=\"biosTemplatePicker\"",
                "data-pinned-pattern=\"지정한 BIOS 펌웨어({0})를 기준이나 호환으로 두지 않은 템플릿입니다.\"");
    }

    private static com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse boardOption(
            Long id, String name, boolean enabled, List<com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse.FirmwareOption> biosList) {
        return new com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse(
                id, name, enabled, enabled ? null : "비활성 메인보드는 고를 수 없습니다.", false, null, null, enabled, enabled ? "지원" : "미검증",
                biosList, List.of());
    }

    @Test
    @DisplayName("GET /new: 메인보드 고르기가 3 칸 Miller 로 그려지고, 비활성 메인보드는 체크박스가 막힌 채 상태와 함께 보인다(U11)")
    void newForm_rendersBoardMillerWithDisabledBoardBlocked() throws Exception {
        var firmware = new com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse.FirmwareOption(9L, "F33", false, null, null);
        var blockedFirmware = new com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionResponse.FirmwareOption(5L, "F05", false, null, null);
        given(queryService.findBoardOptions()).willReturn(List.of(
                new com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionGroupResponse("Gigabyte", List.of(
                        boardOption(9L, "MS74-HB0", true, List.of(firmware)),
                        boardOption(10L, "MD72-HB3", false, List.of(blockedFirmware))))));
        given(queryService.findOSOptions()).willReturn(List.of());

        String html = mvc.perform(get("/provisioning/setting/new"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // 컨테이너와 세 칸. 스크립트가 읽는 id 는 그대로다.
        assertThat(html).contains("<div id=\"buBoardPanel\" class=\"n-miller\" data-board-miller>");
        assertThat(html).containsPattern("<button type=\"button\" class=\"n-miller-item\" data-vendor=\"Gigabyte\">");
        assertThat(html).contains("<div class=\"n-miller-col-header\">메인보드 정보</div>");
        // 고를 수 있는 메인보드: checkbox 가 열려 있고 모델명 버튼을 이름으로 가리킨다. 버튼은 폼을 제출하지 않는다.
        assertThat(html).containsPattern("<input type=\"checkbox\" value=\"9\"[^>]*data-board-name=\"MS74-HB0\"[^>]*aria-labelledby=\"buBoardName9\">");
        assertThat(html).doesNotContainPattern("<input type=\"checkbox\" value=\"9\"[^>]*disabled");
        assertThat(html).contains("<button type=\"button\" class=\"n-miller-choice\" id=\"buBoardName9\">");
        assertThat(html).containsPattern("n-miller-status-tag n-miller-status-tag-on\"[^>]*>활성</span>");
        // 고를 수 없는 메인보드: 빼지 않고 checkbox 를 막는다. 사유는 모델 목록 앞에 한 번만 나온다.
        assertThat(html).containsPattern("class=\"n-miller-item n-miller-item-choice n-miller-item-disabled\"\\s+data-board-id=\"10\"");
        assertThat(html).containsPattern("<input type=\"checkbox\" value=\"10\"[^>]*aria-labelledby=\"buBoardName10\" disabled=\"disabled\">");
        assertThat(html).containsPattern("n-miller-status-tag n-miller-status-tag-off\"[^>]*>비활성</span>");
        assertThat(html.split("비활성 메인보드는 고를 수 없습니다.", -1)).hasSize(2);
        assertThat(html).containsPattern("<div class=\"n-miller-col-note\" data-board-block-note>\\s*<span class=\"n-miller-choice-reason\">비활성 메인보드는 고를 수 없습니다.</span>");
        // 막힌 메인보드의 펌웨어는 셀렉트 선택지로 그리지 않는다.
        assertThat(html).containsPattern("<option[^>]*value=\"9\"[^>]*data-board-id=\"9\"");
        assertThat(html).doesNotContainPattern("<option[^>]*data-board-id=\"10\"");
        // 상세 칸: 관리 화면과 같은 읽기 전용 행에 활성 상태, 펌웨어, 선택 여부가 붙는다.
        assertThat(html).containsPattern("<div class=\"n-miller-detail-panel\" data-board-id=\"10\">");
        // 고르기 상세는 구획 없이 dl 하나다. 관리 화면과 같은 필드 조각이 dl 안에 선다
        assertThat(html).containsPattern("<div class=\"n-miller-detail-panel\" data-board-id=\"10\">\\s*<dl class=\"n-accordion-fields\">\\s*<div class=\"n-accordion-field\">\\s*<dt>ID</dt>\\s*<dd>10</dd>");
        assertThat(html).containsPattern("<dt>활성 상태</dt>\\s*<dd>비활성</dd>");
        assertThat(html).containsPattern("<dt>BIOS 펌웨어</dt>\\s*<dd>F33</dd>");
        assertThat(html).containsPattern("<dt>지원 상태</dt>\\s*<dd><span class=\"n-badge n-badge-gray\">미검증</span></dd>");
        assertThat(html).contains("<dd data-board-chosen-cell>미선택</dd>");
        // 검색칸, 요약 줄, 낡은 메인보드 안내가 숨은 채 서 있다.
        assertThat(html).containsPattern("<input class=\"n-input\" type=\"text\" data-board-q autocomplete=\"off\"\\s+placeholder=\"입력 후 \\[Enter]\" aria-label=\"메인보드 모델명 검색\">");
        assertThat(html).contains("<div class=\"n-hint\" data-board-chosen-summary data-summary-pattern=\"고른 메인보드 {count}개: {names}\" hidden></div>");
        assertThat(html).contains("id=\"buBoardStaleHint\" hidden>골랐던 메인보드<span data-stale-boards></span>는 지금 고를 수 없습니다. "
                + "<span data-stale-boards-only>저장하면 선택에서 빠집니다.</span>"
                + "<span data-stale-with-templates hidden>저장하면 선택에서 빠지고, 그 메인보드의 BIOS 세팅 템플릿<span data-stale-templates></span>도 함께 빠집니다.</span></span>");
    }

    @Test
    @DisplayName("GET /new: BIOS 설정의 안내 셋 · 보드 안내 · 문장 틀이 숨은 채 서 있고, 문장과 문장 틀은 서버의 상수에서 온다(U10 포함)")
    void newForm_carriesBiosSettingNoticesFromServer() throws Exception {
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        String html = mvc.perform(get("/provisioning/setting/new"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("biosSettingNeedsFirmwareUpdate", "BIOS 설정 단계는 펌웨어 업데이트 단계와 함께 있어야 합니다."))
                .andExpect(model().attribute("biosNoneBlocksStart",
                        "이 보드에 승인되고 활성인 BIOS 펌웨어가 없습니다. BIOS 설정 단계가 있어 개시할 수 없습니다."))
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("id=\"buBiosEmptyBlocksHint\" hidden>이 보드에 승인되고 활성인 BIOS 펌웨어가 없습니다. BIOS 설정 단계가 있어 개시할 수 없습니다.</span>");
        assertThat(html).containsPattern("id=\"bsFirmwareStepRequired\" data-error-field=\"biosSettingWithFirmwareUpdate\" hidden>\\s*"
                + "<div class=\"n-hint n-hint-warn\">BIOS 설정 단계는 펌웨어 업데이트 단계와 함께 있어야 합니다.</div>");
        assertThat(html).containsPattern("id=\"bsFirmwareNotice\" hidden\\s+"
                + "data-not-declared-pattern=\"BIOS 세팅 템플릿\\(\\{0}\\)이 구울 BIOS 펌웨어\\(\\{1}\\)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.\"\\s+"
                + "data-none-declared-pattern=\"메인보드\\(\\{0}\\)의 BIOS 세팅 템플릿 가운데 구울 BIOS 펌웨어\\(\\{1}\\)를 기준이나 호환으로 둔 것이 없습니다. 그 펌웨어를 선언한 템플릿을 정의서에 더해야 합니다.\"\\s+"
                + "data-board-bios-none-pattern=\"메인보드\\(\\{0}\\)에 승인되고 활성인 BIOS 펌웨어가 없습니다. BIOS 설정 단계가 있어 이 메인보드의 서버를 개시할 수 없습니다.\"></div>");
        // BIOS 설정 카드에는 메인보드 칸이 없고 펌웨어 업데이트 단계의 선택을 따른다는 안내만 있다(U10).
        assertThat(html).contains("<div class=\"n-hint\" id=\"bsBoardFollowsHint\">메인보드는 펌웨어 업데이트 단계에서 고른 것을 따릅니다.</div>");
        // 보드를 고르지 않았을 때의 안내와 템플릿이 빠진 보드의 문장 틀은 서버의 상수에서 온다.
        assertThat(html).contains("<div class=\"n-hint n-hint-warn\" id=\"buBoardRequiredHint\" hidden>메인보드를 하나 이상 골라야 합니다.</div>");
        assertThat(html).contains("data-missing-pattern=\"고른 메인보드마다 BIOS 세팅 템플릿을 하나 이상 골라야 합니다. (빠진 메인보드: {0})\"");
    }

    private static SettingDetailResponse withWarnings(
            SettingDetailResponse d, List<com.example.serverprovision.provisioning.setting.dto.response.ExecutionWarningResponse> warnings) {
        return new SettingDetailResponse(d.id(), d.name(), d.deleted(), d.enabled(), d.deprecated(), d.referencingCount(),
                d.processList(), d.deprecatedUsages(), warnings, d.references(), d.createdAt(), d.updatedAt());
    }

    @Test
    @DisplayName("GET /{id}: BIOS 설정을 적용할 수 없는 정의서는 BIOS 설정 카드에 '실행 불가' 배지가 서고 사유가 배지에 실린다. 펌웨어 생략 경고는 '실행 시 생략 가능' 이다")
    void detail_marksBiosSettingCardAsNotExecutable() throws Exception {
        String notDeclared = "BIOS 세팅 템플릿(성능 우선)이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";
        String bmcSkipped = "이 보드에 등록된 BMC 펌웨어가 없어 실행 시 BMC 업데이트를 생략합니다.";
        given(queryService.findDetail(1L)).willReturn(withWarnings(detailWithAllProcessTypes(1L), List.of(
                new com.example.serverprovision.provisioning.setting.dto.response.ExecutionWarningResponse(
                        SettingProcessType.BASIC_UPDATE, List.of(bmcSkipped), false),
                new com.example.serverprovision.provisioning.setting.dto.response.ExecutionWarningResponse(
                        SettingProcessType.BASIC_SETTING, List.of(notDeclared), true))));

        String html = mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).containsPattern("<span class=\"n-badge n-badge-red\"\\s+title=\""
                + java.util.regex.Pattern.quote(notDeclared) + "\">실행 불가</span>");
        assertThat(html).containsPattern("<span class=\"n-badge n-badge-yellow\"\\s+title=\""
                + java.util.regex.Pattern.quote(bmcSkipped) + "\">실행 시 생략 가능</span>");
        assertThat(html.split(">실행 불가</span>", -1)).hasSize(2);
    }

    private static SettingDetailResponse deletedCopy(SettingDetailResponse d) {
        return new SettingDetailResponse(d.id(), d.name(), true, d.enabled(), d.deprecated(), d.referencingCount(),
                d.processList(), d.deprecatedUsages(), d.executionWarnings(), d.references(), d.createdAt(), d.updatedAt());
    }

    @Test
    @DisplayName("U9 GET /{id} — 삭제 안 된 정의서 상세에만 [복제] form(POST /{id}/copy)이 있다")
    void detail_copyFormOnlyWhenNotDeleted() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithPasswords(1L));
        mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("action=\"/provisioning/setting/1/copy\"")))
                .andExpect(content().string(containsString(">복제</button>")))
                // U9 CP7 — '목록으로' 가 자기 행 키를 밝혀, 흐름이 끊겨 기본 목록으로 가도 그 행을 짚는다
                .andExpect(content().string(containsString("data-nav-self-key=\"1\"")));

        given(queryService.findDetail(2L)).willReturn(deletedCopy(detailWithPasswords(2L)));
        mvc.perform(get("/provisioning/setting/{id}", 2L))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("/provisioning/setting/2/copy"))));
    }

    @Test
    @DisplayName("U9 GET /{id}/edit — 복제 직후(flash settingCopied)에만 '정의서를 복제했습니다.' 안내")
    void editForm_showsCopiedNoticeOnlyAfterCopy() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithPasswords(1L));
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        mvc.perform(get("/provisioning/setting/{id}/edit", 1L).flashAttr("settingCopied", true))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("정의서를 복제했습니다.")));
        mvc.perform(get("/provisioning/setting/{id}/edit", 1L))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("정의서를 복제했습니다."))));
    }

    private static final String REMOVE_BLOCKED =
            "data-step-remove-blocked=\"{0} 단계가 있으면 제거할 수 없습니다.\"";

    /**
     * 선행 단계 표지는 [+ BIOS 설정], [+ OS 설치], [+ OS 설정] 셋, [단계 제거] 5 개는 사유 감싸개 없이 숨은 곁 글자 옆,
     * 사유 문구는 폼 data 속성 한 곳.
     */
    private static void assertStepDependencyMarkup(String html) {
        assertThat(html).contains("data-step-requires=\"BASIC_UPDATE\">+ BIOS 설정</button>");
        assertThat(html).contains("data-step-requires=\"RAID_CONFIGURATION\">+ OS 설치</button>");
        assertThat(html).contains("data-step-requires=\"OS_INSTALLATION\">+ OS 설정</button>");
        assertThat(html.split("data-step-requires=", -1)).hasSize(4);
        assertThat(html.split("data-step-remove-wrap", -1)).hasSize(6);
        // HF69: 곁 글자가 사유를 말하므로 사유 감싸개로 감싸지 않는다(터치 기기에서 사유가 두 번 보였다, 트래커 5-008)
        assertThat(html.split("<span data-step-remove-wrap>", -1)).hasSize(6);
        assertThat(html).doesNotContain("data-tooltip-active=\"false\" data-step-remove-wrap");
        assertThat(html.split("data-step-remove>단계 제거</button>", -1)).hasSize(6);
        assertThat(html.split("<span class=\"n-hint\" data-step-remove-reason hidden></span>", -1)).hasSize(6);
        assertThat(html).contains(REMOVE_BLOCKED);
    }

    @Test
    @DisplayName("GET /new: [+ BIOS 설정], [+ OS 설치], [+ OS 설정] 이 선행 단계를 싣고, [단계 제거] 5 개가 곁 글자 자리와 함께 서고 사유 감싸개로 감싸지 않는다")
    void newForm_marksRequiredStepAndRemoveLocks() throws Exception {
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        String html = mvc.perform(get("/provisioning/setting/new"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertStepDependencyMarkup(html);
    }

    @Test
    @DisplayName("HF34 GET /{id}/edit — 수정 폼도 같은 폼 조각이라 선행 단계 표지와 제거 잠금 래퍼가 같다")
    void editForm_marksRequiredStepAndRemoveLocks() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithPasswords(1L));
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        String html = mvc.perform(get("/provisioning/setting/{id}/edit", 1L))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertStepDependencyMarkup(html);
    }

    @Test
    @DisplayName("GET /{id} — 단계가 없는 정의서는 조각이 빈 상태 문구를 그린다")
    void detail_rendersEmptyProcessState() throws Exception {
        given(queryService.findDetail(1L)).willReturn(new SettingDetailResponse(
                1L, "빈 세팅", false, true, false, 0L,
                List.of(), List.of(), List.of(),
                com.example.serverprovision.provisioning.setting.dto.response.ReferenceNamesResponse.empty(),
                LocalDateTime.now(), LocalDateTime.now()));

        mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("등록된 프로비저닝 단계가 없습니다")));
    }

    @Test
    @DisplayName("GET /provisioning/setting — 비활성 · 사용 중단 정의서에 상태 배지 렌더 (U3-2-b DEC-G)")
    void list_rendersLifecycleBadges() throws Exception {
        given(queryService.search(any(), any())).willReturn(new PageImpl<>(List.of(summary(1L, false, false, true))));

        mvc.perform(get("/provisioning/setting"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("비활성")))
                .andExpect(content().string(containsString("사용 중단")));
    }

    @Test
    @DisplayName("GET /{id} — 비활성 · 사용 중단 상세는 액션 버튼이 '활성화' · '사용 중단 권고 해제'로 뒤집힌다")
    void detail_rendersInverseLifecycleActions() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithPasswords(1L, false, true));

        mvc.perform(get("/provisioning/setting/{id}", 1L))
                .andExpect(status().isOk())
                // 상태 전이 액션은 현재 상태의 반대를 제시한다(현 상태는 배지가 알린다).
                // 버튼 문구는 자원 화면과 같은 '사용 중단 권고 (해제)' 다 — 배지(상태)와 버튼(동작)을 한 어휘로 맞춘 S17-1.
                .andExpect(content().string(containsString(">활성화<")))
                .andExpect(content().string(containsString(">사용 중단 권고 해제<")))
                .andExpect(content().string(containsString("/provisioning/setting/1/toggle")))
                .andExpect(content().string(containsString("/provisioning/setting/1/undeprecate")));
    }

    @Test
    @DisplayName("GET /{id}/edit — 수정 폼 200 + initialSettingJson 에 판별자 포함·비밀번호 미포함")
    void editForm_returns200_initialJsonExcludesPasswords() throws Exception {
        given(queryService.findDetail(1L)).willReturn(detailWithPasswords(1L));
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        mvc.perform(get("/provisioning/setting/{id}/edit", 1L))
                .andExpect(status().isOk())
                .andExpect(view().name("provisioning/setting-edit"))
                .andExpect(model().attributeExists("setting", "initialSettingJson"))
                // 다형 직렬화 — 1단/2단 판별자가 pre-fill JSON 에 실려야 폼이 카드를 복원한다.
                .andExpect(model().attribute("initialSettingJson", containsString("\"type\":\"OS_INSTALLATION\"")))
                .andExpect(model().attribute("initialSettingJson", containsString("\"osFamily\":\"RHEL_BASED\"")))
                // 비밀번호는 서버 밖으로 다시 내보내지 않는다 (기존-유지 플래그로 대체).
                .andExpect(model().attribute("initialSettingJson", not(containsString("root-secret-pw"))))
                .andExpect(model().attribute("initialSettingJson", not(containsString("user-secret-pw"))))
                .andExpect(model().attribute("initialSettingJson", containsString("\"keepExistingPassword\":true")))
                // 지정한 펌웨어가 선택지에서 사라졌을 때 폼이 그 이름을 안내에 싣도록 저장된 지정의 버전을 함께 준다
                .andExpect(model().attribute("initialSettingJson", containsString("\"firmwareVersions\":{")));
    }

    @Test
    @DisplayName("GET /{id}/edit — initialSettingJson 이 저장된 지정 펌웨어의 버전을 싣는다(승인 취소된 지정도 이름을 알 수 있다)")
    void editForm_initialJsonCarriesFirmwareVersions() throws Exception {
        SettingDetailResponse base = detailWithPasswords(1L);
        ReferenceNamesResponse names = new ReferenceNamesResponse(Map.of(10L, "MD72-HB3"), Map.of(3L, "F46"), Map.of(1L, "13.06.27"),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
        given(queryService.findDetail(1L)).willReturn(new SettingDetailResponse(base.id(), base.name(), false, true, false, 0L,
                base.processList(), List.of(), List.of(), names, base.createdAt(), base.updatedAt()));
        given(queryService.findBoardOptions()).willReturn(List.of());
        given(queryService.findOSOptions()).willReturn(List.of());

        mvc.perform(get("/provisioning/setting/{id}/edit", 1L))
                .andExpect(status().isOk())
                .andExpect(model().attribute("initialSettingJson", containsString("\"3\":\"F46\"")))
                .andExpect(model().attribute("initialSettingJson", containsString("\"1\":\"13.06.27\"")))
                // 저장된 메인보드의 이름도 싣는다. 더 고를 수 없게 된 메인보드의 이름을 폼이 안내에 쓴다(U11)
                .andExpect(model().attribute("initialSettingJson", containsString("\"boardNames\":{\"10\":\"MD72-HB3\"}")));
    }

    // ==== 404 ========================================================

    @Test
    @DisplayName("GET /{id} — 없는 id → SettingNotFound 404 (advice, silent redirect 폐기)")
    void detail_notFound_returns404() throws Exception {
        willThrow(new SettingNotFoundException(99L)).given(queryService).findDetail(99L);

        mvc.perform(get("/provisioning/setting/{id}", 99L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /{id}/edit — 없는 id → SettingNotFound 404 (advice)")
    void editForm_notFound_returns404() throws Exception {
        willThrow(new SettingNotFoundException(99L)).given(queryService).findDetail(99L);

        mvc.perform(get("/provisioning/setting/{id}/edit", 99L).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());
    }
}
