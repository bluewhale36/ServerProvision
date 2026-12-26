package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.execution.collection.dto.request.BiosCollectionServerPickerRequest;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionServerPickerResponse;
import com.example.serverprovision.execution.collection.dto.response.BiosCollectionServerPickerResponse.ServerRow;
import com.example.serverprovision.execution.collection.exception.BiosCollectionForbiddenException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotStartableException;
import com.example.serverprovision.execution.collection.service.BiosCollectionCommandService;
import com.example.serverprovision.execution.collection.service.BiosCollectionQueryService;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.global.exception.SaveFailedException;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.provisioning.group.dto.response.GroupBadgeResponse;
import com.example.serverprovision.provisioning.group.service.GuestServerGroupQueryService;
import com.example.serverprovision.support.FixedClockTestConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BIOS 파일 관리의 펌웨어 칸에서 시작하는 BIOS 자료 수집의 HTTP 계층(200, 302, 400, 403, 404, 409).
 * 서비스까지만 대역을 쓰고 advice 매핑과 경로 가드는 실제로 지난다.
 */
@WebMvcTest(controllers = BiosFirmwareCollectionController.class)
@Import(FixedClockTestConfig.class)
class BiosFirmwareCollectionControllerFlowTest {

    private static final UUID SERVER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID BLOCKED = UUID.fromString("11111111-2222-3333-4444-666666666666");
    private static final String START = "/management/bios/5/bios/47/collection";
    private static final String SERVERS = START + "/servers";

    @Autowired MockMvc mvc;
    @MockitoBean BiosCollectionCommandService commandService;
    @MockitoBean BiosCollectionQueryService queryService;
    @MockitoBean GuestServerGroupQueryService groupQueryService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private void pickerIs(BiosCollectionServerPickerResponse picker) {
        given(queryService.serverPickerOf(eq(5L), eq(47L), any(), any())).willReturn(picker);
        given(groupQueryService.findBadges(anyCollection()))
                .willReturn(Map.of(SERVER, new GroupBadgeResponse(3L, "12월 1차", null)));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("서버 조회 200: 검색칸, 조건 창, 조회 표가 실린다. 고를 수 있는 줄만 고르는 표지를 달고, 막힌 줄은 사유와 함께 흐리다")
    void servers() throws Exception {
        pickerIs(new BiosCollectionServerPickerResponse(false, null, 2, List.of(
                new ServerRow(SERVER, "srv-01", "SN-0001", "aaaaaaaa-0000-4000-8000-000000000001",
                        LocalDateTime.of(2026, 10, 1, 9, 30), null),
                new ServerRow(BLOCKED, null, null, "aaaaaaaa-0000-4000-8000-000000000002",
                        LocalDateTime.of(2026, 9, 1, 9, 30), "진단 수집이 끝나지 않았습니다."))));

        String body = mvc.perform(get(SERVERS).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // 검색칸과 조건 창(수집 가능, 등록 시각). 기간은 기본 범위(최근 1 년)로 채워져 있다
        assertThat(body).contains("data-picker-q").contains("id=\"collectionServerFilter\"").contains("data-picker-search")
                .contains("name=\"selectableOnly\"").contains("수집 가능한 것만")
                .containsPattern("name=\"from\"[^>]*value=\"2025-10-11\"").containsPattern("name=\"to\"[^>]*value=\"2026-10-11\"");
        // 조회 표
        assertThat(body).contains("data-picker-results")
                .contains("<th>서버</th><th>그룹</th><th>사내 시리얼 번호</th><th>SMBIOS UUID</th><th>등록 시각</th>");
        assertThat(body).containsPattern("<tr(?=[^>]*data-picker-row=\"true\")(?=[^>]*tabindex=\"0\")(?=[^>]*data-picker-id=\"" + SERVER
                + "\")(?=[^>]*data-picker-name=\"srv-01\")");
        assertThat(body).contains("12월 1차").contains("<td>SN-0001</td>").contains("2026-10-01 09:30");
        // 막힌 줄: 고르는 표지와 초점이 없고 흐리다. 사유는 이름 바로 아래에 진한 글자로 선다
        assertThat(body).containsPattern("<tr(?=[^>]*class=\"n-lookup-row-disabled\")(?=[^>]*data-picker-id=\"" + BLOCKED
                + "\")(?![^>]*data-picker-row)(?![^>]*tabindex)");
        assertThat(body).containsPattern("(?s)\\(이름 미지정\\)</span>\\s*"
                + "<span class=\"n-option-reason\">진단 수집이 끝나지 않았습니다\\.</span>.*aaaaaaaa-0000-4000-8000-000000000002");
        // 숨은 값과 버튼은 창의 껍데기에 있다. 조각만 내려가고 레이아웃을 거치지 않는다
        assertThat(body).doesNotContain("name=\"guestServerId\"").doesNotContain("승인된 펌웨어입니다.").doesNotContain("<html");
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("서버 조회 200: 검색어, 기간, 수집 가능 여부가 서비스에 닿는다. 비운 기간 끝은 기본 범위로 채운다")
    void servers_conditions() throws Exception {
        pickerIs(new BiosCollectionServerPickerResponse(false, null, 3, List.of()));

        String body = mvc.perform(get(SERVERS).param("q", " srv ").param("from", "2026-01-01").param("selectableOnly", "true")
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        ArgumentCaptor<BiosCollectionServerPickerRequest> request = ArgumentCaptor.forClass(BiosCollectionServerPickerRequest.class);
        verify(queryService).serverPickerOf(eq(5L), eq(47L), request.capture(), eq(Set.of(Role.ADMIN, Role.USER)));
        assertThat(request.getValue().q()).isEqualTo("srv");
        assertThat(request.getValue().from()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(request.getValue().to()).isEqualTo(FixedClockTestConfig.TODAY);
        assertThat(request.getValue().isSelectableOnly()).isTrue();
        // 후보는 있는데 조건에 맞는 서버가 없다. 검색 줄은 남고 표 안에 빈 문장이 선다
        assertThat(body).contains("data-picker-q").contains("검색 결과가 없습니다.")
                .containsPattern("name=\"selectableOnly\"[^>]*checked=\"checked\"")
                .doesNotContain("수집할 수 있는 서버가 없습니다.");
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("서버 조회 400: 날짜 꼴이 아닌 기간")
    void servers_badCondition() throws Exception {
        mvc.perform(get(SERVERS).param("from", "어제").accept(MediaType.TEXT_HTML)).andExpect(status().isBadRequest());
        verify(queryService, never()).serverPickerOf(any(), any(), any(), any());
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("서버 조회 200: 승인된 펌웨어면 받은 자료를 견준다는 한 줄이 보인다")
    void servers_approvedFirmware() throws Exception {
        pickerIs(new BiosCollectionServerPickerResponse(true, null, 1, List.of(
                new ServerRow(SERVER, "srv-01", null, "aaaaaaaa-0000-4000-8000-000000000001",
                        LocalDateTime.of(2026, 10, 1, 9, 30), null))));

        mvc.perform(get(SERVERS).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<p class=\"cm-message\">"
                        + "승인된 펌웨어입니다. 받은 속성 JSON 이 승인된 자료와 다르면 자료를 저장하지 않습니다.</p>")));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("서버 조회 200: 펌웨어가 수집할 수 없는 상태면 그 사유만, 후보가 처음부터 없으면 없다는 말만 보인다. 검색 줄과 표가 없다")
    void servers_firmwareBlockedAndEmpty() throws Exception {
        pickerIs(new BiosCollectionServerPickerResponse(false, "펌웨어 파일을 사용할 수 없습니다.", 0, List.of()));
        mvc.perform(get(SERVERS).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("이 펌웨어로는 수집할 수 없습니다.")))
                .andExpect(content().string(containsString("펌웨어 파일을 사용할 수 없습니다.")))
                .andExpect(content().string(not(containsString("data-picker-q"))))
                .andExpect(content().string(not(containsString("data-picker-results"))));

        pickerIs(new BiosCollectionServerPickerResponse(false, null, 0, List.of()));
        mvc.perform(get(SERVERS).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("수집할 수 있는 서버가 없습니다.")))
                .andExpect(content().string(not(containsString("data-picker-q"))))
                .andExpect(content().string(not(containsString("data-picker-results"))));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("서버 목록 403: 사용자 등급. 수집 등급의 문장이 실린다")
    void servers_forbidden() throws Exception {
        given(queryService.serverPickerOf(eq(5L), eq(47L), any(), any())).willThrow(new BiosCollectionForbiddenException());

        mvc.perform(get(SERVERS).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("BIOS 자료 수집은 관리자만 할 수 있습니다."));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("서버 목록 404: 메인보드와 펌웨어가 짝이 아닌 주소")
    void servers_notFound() throws Exception {
        given(queryService.serverPickerOf(eq(5L), eq(47L), any(), any())).willThrow(new BiosNotFoundException(5L, 47L));

        mvc.perform(get(SERVERS).accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "kim.admin", roles = {"ADMIN", "USER"})
    @DisplayName("시작 302: 고른 서버의 상세로 가고, 서비스에 메인보드와 펌웨어, 서버, 등급, 사용자 이름을 넘긴다")
    void start() throws Exception {
        mvc.perform(post(START).param("guestServerId", SERVER.toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/provisioning/server/" + SERVER));

        verify(commandService).startFromFirmware(5L, 47L, SERVER, Set.of(Role.ADMIN, Role.USER), "kim.admin");
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("시작 400: 서버를 고르지 않으면 서비스를 부르지 않고 거절한다")
    void start_missingServer() throws Exception {
        mvc.perform(post(START).accept(MediaType.APPLICATION_JSON)).andExpect(status().isBadRequest());

        verify(commandService, never()).startFromFirmware(any(), any(), any(), any(), any());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("시작 403: 사용자 등급. BIOS 수정 등급의 경로 가드가 아니라 수집 서비스가 수집 등급의 문장으로 거절한다")
    void start_forbidden() throws Exception {
        willThrow(new BiosCollectionForbiddenException()).given(commandService)
                .startFromFirmware(eq(5L), eq(47L), eq(SERVER), any(), any());

        mvc.perform(post(START).param("guestServerId", SERVER.toString()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("BIOS 자료 수집은 관리자만 할 수 있습니다."));
        verify(commandService).startFromFirmware(eq(5L), eq(47L), eq(SERVER), any(), any());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("시작 400: 사용자 등급이 서버 없이 보내도 경로 가드의 403 이 아니라 400 이다. 서버 개요의 시작과 같은 순서다")
    void start_missingServerAsUser() throws Exception {
        mvc.perform(post(START).accept(MediaType.APPLICATION_JSON)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("시작 404: 없는 서버, 메인보드와 펌웨어가 짝이 아닌 주소")
    void start_notFound() throws Exception {
        willThrow(new GuestServerNotFoundException(SERVER)).given(commandService)
                .startFromFirmware(eq(5L), eq(47L), eq(SERVER), any(), any());
        mvc.perform(post(START).param("guestServerId", SERVER.toString()).accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound());

        willThrow(new BiosNotFoundException(9L, 47L)).given(commandService)
                .startFromFirmware(eq(9L), eq(47L), eq(SERVER), any(), any());
        mvc.perform(post("/management/bios/9/bios/47/collection").param("guestServerId", SERVER.toString())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("시작 409: 서버나 펌웨어의 사유에 걸리면 그 사유가 본문에 실린다")
    void start_notStartable() throws Exception {
        willThrow(new BiosCollectionNotStartableException("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."))
                .given(commandService).startFromFirmware(eq(5L), eq(47L), eq(SERVER), any(), any());

        mvc.perform(post(START).param("guestServerId", SERVER.toString()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("시작 500(HF75): 중복이 아닌 저장 실패면 시작하지 못했다는 문장이 본문에 실린다")
    void start_saveFailed() throws Exception {
        String message = "BIOS 자료 수집을 시작하지 못했습니다. 다시 시도해도 같으면 관리자가 시스템 로그를 확인해야 합니다.";
        willThrow(new SaveFailedException("BIOS 자료 수집을 시작하지 못했습니다.", null))
                .given(commandService).startFromFirmware(eq(5L), eq(47L), eq(SERVER), any(), any());

        mvc.perform(post(START).param("guestServerId", SERVER.toString()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value(message));
    }
}
