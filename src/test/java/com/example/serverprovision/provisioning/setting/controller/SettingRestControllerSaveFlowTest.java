package com.example.serverprovision.provisioning.setting.controller;

import com.example.serverprovision.provisioning.setting.dto.request.BasicSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RHELInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.request.RHELOSSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.OsSettingScriptRequest;
import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.example.serverprovision.provisioning.setting.dto.request.SettingSaveRequest;
import com.example.serverprovision.provisioning.setting.exception.InvalidBiosTemplateSelectionException;
import com.example.serverprovision.provisioning.setting.dto.request.UbuntuInstallationRequest;
import com.example.serverprovision.provisioning.setting.dto.response.PartitionPresetResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSaveResponse;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.enums.ServiceAction;
import com.example.serverprovision.provisioning.setting.enums.SizeUnit;
import com.example.serverprovision.provisioning.setting.exception.SettingNotFoundException;
import com.example.serverprovision.provisioning.setting.service.SettingCommandService;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import com.example.serverprovision.provisioning.setting.dto.request.WindowsInstallationRequest;
import com.example.serverprovision.provisioning.setting.service.reference.os.OsInstallTargetPolicy;
import com.example.serverprovision.provisioning.setting.exception.UnsupportedOsInstallTargetException;
import com.example.serverprovision.management.os.exception.OSMetadataNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * U2-1 CP4 — {@link SettingRestController} 저장 플로우 통합 테스트.
 * Mocking 은 Service 단까지만 — <b>Jackson 2단 다형 역직렬화(type→osFamily, Linux 중간층 경유) +
 * Bean Validation 재귀 + advice 매핑(400/404, MALFORMED_REQUEST_BODY)</b>이 실제로 실행된다.
 * U2-1 은 상태 가드가 없어 409 신규 예외가 0건이므로 409 범주는 해당 없음(U2-2 에서 PENDING 가드와 함께 도입).
 */
@WebMvcTest(controllers = SettingRestController.class)
class SettingRestControllerSaveFlowTest {

    @Autowired MockMvc mvc;

    @MockitoBean SettingCommandService commandService;
    @MockitoBean SettingQueryService queryService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static final String LINUX_COMMON = """
            "osMetadataId": 1, "isoId": 100,
            "timezone": {"timezone": "Asia/Seoul", "isUTC": true},
            "partitions": [
              {"mountPoint": "/boot/efi", "fileSystem": "EFI", "diskName": null, "size": 600, "sizeUnit": "MB", "isGrow": false},
              {"mountPoint": "/", "fileSystem": "XFS", "diskName": null, "size": 0, "sizeUnit": "GB", "isGrow": true}
            ],
            "rootPassword": {"password": "pw", "isPasswordEncrypted": false, "keepExistingPassword": false},
            "users": [{"username": "admin", "password": "pw", "isSudoer": true, "isPasswordEncrypted": false, "keepExistingPassword": false}]
            """;

    private static String body(String processItems) {
        return "{\"name\": \"표준 세팅\", \"processList\": [" + processItems + "]}";
    }

    /** HF32 — OS 설치 단계는 OS 영역 RAID 묶음을 정하는 RAID 구성 단계가 있어야 저장된다. 설치 단계 뒤에 붙여 processList[0] 을 유지한다. */
    private static final String OS_RAID_STEP = """
            {"type": "RAID_CONFIGURATION", "raidCardId": 1, "existingConfigPolicy": "DESTROY", "volumePriorities": [],
             "diskGroups": [{"raidLevel": "RAID1", "diskType": "SSD", "transport": "SATA",
                             "capacity": {"mode": "AUTO", "size": null, "unit": null},
                             "count": {"mode": "EXACT", "value": 2}, "role": "OS"}]}
            """;

    /** 단계의 종류가 관심사가 아닌 시나리오의 유효한 단계 하나. BIOS 설정은 펌웨어 업데이트와 함께만 저장되므로 채움 단계로 쓰지 않는다. */
    private static final String ANY_VALID_STEP =
            "{\"type\": \"BASIC_UPDATE\", \"boardModel\": {\"mode\": \"SPECIFIED\", \"boardModelIds\": [6]}, \"bios\": {\"mode\": \"LATEST\"}, \"bmc\": {\"mode\": \"LATEST\"}}";
    private static final String BIOS_SETTING_STEP =
            "{\"type\": \"BASIC_SETTING\", \"boardModel\": {\"mode\": \"SPECIFIED\", \"boardModelIds\": [6]}, \"biosSettingTemplateIds\": [1]}";

    private static String withOsVolume(String osInstallProcess) {
        return osInstallProcess + "," + OS_RAID_STEP;
    }

    private SettingSaveResponse saved(long id) {
        return new SettingSaveResponse(id, "표준 세팅");
    }

    @Test
    @DisplayName("POST — 접근 가능 사용자 규칙 위반 → 400 + fieldErrors[rootPassword] (legacy NO_ACCESSIBLE_USER 이관)")
    void create_noAccessibleUser_returns400_fieldBound() throws Exception {
        given(commandService.create(any())).willThrow(
                com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException.rhelNoAccessibleUser());

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'rootPassword')]").exists());
    }

    @Test
    @DisplayName("HF54 POST — 비밀번호 없는 사용자 → 400 + fieldErrors[users] 와 사용자 이름이 든 문장")
    void create_userPasswordMissing_returns400_fieldBound() throws Exception {
        given(commandService.create(any())).willThrow(
                com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException.passwordRequired("ops"));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'users')].message").value("사용자(ops)의 비밀번호를 입력해야 합니다."));
    }

    @Test
    @DisplayName("HF54 PUT — Ubuntu 첫 사용자의 sudo 를 끈 직접 요청 → 400 + fieldErrors[users]")
    void update_firstUserNotSudo_returns400_fieldBound() throws Exception {
        given(commandService.update(eq(1L), any())).willThrow(
                com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException.firstUserSudoRequired("ops"));

        mvc.perform(put("/provisioning/setting/1")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'users')].message").value("Ubuntu 설치의 첫 사용자(ops)는 sudo 권한이 있어야 합니다."));
    }

    @Test
    @DisplayName("POST — 파티션 fs 규칙 위반 → 400 + fieldErrors[partitions] (신규 예외 시나리오 의무)")
    void create_invalidPartition_returns400_fieldBound() throws Exception {
        given(commandService.create(any())).willThrow(
                com.example.serverprovision.provisioning.setting.exception.InvalidPartitionException.fixedFileSystem(
                        "/boot/efi", java.util.Set.of(com.example.serverprovision.provisioning.setting.enums.FileSystem.EFI, com.example.serverprovision.provisioning.setting.enums.FileSystem.FAT32)));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'partitions')]").exists());
    }

    @Test
    @DisplayName("POST — 환경-그룹 정합 위반 → 400 + fieldErrors[packageGroupIds] (comps.xml 관계 안전망)")
    void create_environmentGroupMismatch_returns400_fieldBound() throws Exception {
        given(commandService.create(any())).willThrow(
                com.example.serverprovision.provisioning.setting.exception.InvalidEnvironmentSelectionException.groupNotAllowed(99L));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'packageGroupIds')]").exists());
    }

    @Test
    @DisplayName("POST — disabled 자원 참조 → 409 + fieldErrors[boardModel] (direct POST 안전망, 신규 예외 시나리오)")
    void create_disabledResource_returns409_fieldBound() throws Exception {
        given(commandService.create(any())).willThrow(
                new com.example.serverprovision.provisioning.setting.exception.DisabledResourceReferenceException(
                        "boardModel", "메인보드 MS73-HB1"));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'boardModel')]").exists());
    }

    @Test
    @DisplayName("POST — 승인되지 않은 BIOS 펌웨어를 버전으로 지정 → 409 + fieldErrors[bios] 와 사유(직접 보낸 요청의 안전망)")
    void create_unapprovedFirmware_returns409_fieldBound() throws Exception {
        given(commandService.create(any())).willThrow(
                new com.example.serverprovision.provisioning.setting.exception.UnapprovedFirmwareReferenceException(
                        "bios", "BIOS F29"));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'bios')]").exists())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "승인되지 않은 펌웨어는 정의서에 사용할 수 없습니다: BIOS F29")));
    }

    @Test
    @DisplayName("POST: BIOS 설정만 있고 펌웨어 업데이트가 없으면 400 과 fieldErrors[biosSettingWithFirmwareUpdate]. 화면은 둘을 함께 넣어 먼저 막는다")
    void create_biosSettingWithoutFirmwareUpdate_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(BIOS_SETTING_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'biosSettingWithFirmwareUpdate')].message")
                        .value("BIOS 설정 단계는 펌웨어 업데이트 단계와 함께 있어야 합니다."));
        verify(commandService, org.mockito.Mockito.never()).create(any());
    }

    @Test
    @DisplayName("PUT: 수정도 같은 검증을 거친다. BIOS 설정만 남기면 400")
    void update_biosSettingWithoutFirmwareUpdate_returns400() throws Exception {
        mvc.perform(put("/provisioning/setting/{id}", 5L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(BIOS_SETTING_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'biosSettingWithFirmwareUpdate')]").exists());
    }

    @Test
    @DisplayName("POST: BIOS 설정과 펌웨어 업데이트가 함께 있으면 201")
    void create_biosSettingWithFirmwareUpdate_returns201() throws Exception {
        given(commandService.create(any())).willReturn(saved(11L));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP + ", " + BIOS_SETTING_STEP)))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("POST — BASIC_SETTING 템플릿 규칙(Layer A): 빈 목록/목록 중복 → 400. 보드마다 템플릿 · 선언 겹침은 검사기가 본다(U10)")
    void create_basicSettingTemplateRules_return400() throws Exception {
        // 빈 목록 — @NotEmpty
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP + ", {\"type\": \"BASIC_SETTING\", \"boardModel\": {\"mode\": \"SPECIFIED\", \"boardModelIds\": [6]}, \"biosSettingTemplateIds\": []}")))
                .andExpect(status().isBadRequest());
        // 목록 내 중복 — @AssertTrue(templateIdsUnique)
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP + ", {\"type\": \"BASIC_SETTING\", \"boardModel\": {\"mode\": \"SPECIFIED\", \"boardModelIds\": [6]}, \"biosSettingTemplateIds\": [1, 1]}")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST — 같은 보드 템플릿끼리 선언 펌웨어 겹침 · 템플릿 빠진 보드(검사기, U10 Q5) → 400 fieldErrors[biosSettingTemplateIds] + 문장")
    void create_templateOverlapOrMissing_returns400() throws Exception {
        given(commandService.create(any()))
                .willThrow(InvalidBiosTemplateSelectionException.overlappingFirmware("MS74 F32+F33", "MS74 F33", "F33"))
                .willThrow(InvalidBiosTemplateSelectionException.missingTemplate("MS03-CE0"));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP + ", " + BIOS_SETTING_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'biosSettingTemplateIds')].message")
                        .value("같은 메인보드의 템플릿 'MS74 F32+F33' 와 'MS74 F33' 가 같은 BIOS 펌웨어(F33)를 기준이나 호환으로 두고 있습니다."));
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP + ", " + BIOS_SETTING_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'biosSettingTemplateIds')].message")
                        .value("고른 메인보드마다 BIOS 세팅 템플릿을 하나 이상 골라야 합니다. (빠진 메인보드: MS03-CE0)"));
    }

    @Test
    @DisplayName("POST — 보드 하나에 지정한 BIOS 버전을 선언하지 않은 템플릿(검사기, U12) → 400 fieldErrors[biosSettingTemplateIds] + 문장")
    void create_pinnedBiosUndeclaredTemplate_returns400() throws Exception {
        given(commandService.create(any()))
                .willThrow(InvalidBiosTemplateSelectionException.pinnedNotDeclared("MS74 F32",
                        "지정한 BIOS 펌웨어(F33)를 기준이나 호환으로 두지 않은 템플릿입니다."));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP + ", " + BIOS_SETTING_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'biosSettingTemplateIds')].message")
                        .value("BIOS 세팅 템플릿(MS74 F32): 지정한 BIOS 펌웨어(F33)를 기준이나 호환으로 두지 않은 템플릿입니다."));
    }

    @Test
    @DisplayName("POST — 펌웨어·BIOS 설정의 보드 selector 불일치 → @AssertTrue 400 (UI 는 미러 고정으로 1차 차단)")
    void create_boardSelectionMismatch_returns400() throws Exception {
        String mismatch = """
                {"name": "보드 불일치", "processList": [
                  {"type": "BASIC_UPDATE",
                   "boardModel": {"mode": "SPECIFIED", "boardModelIds": [6, 7]},
                   "bios": {"mode": "LATEST"}, "bmc": {"mode": "LATEST"}},
                  {"type": "BASIC_SETTING",
                   "boardModel": {"mode": "SPECIFIED", "boardModelIds": [6]},
                   "biosSettingTemplateIds": [1]}]}
                """;
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(mismatch))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'boardSelectionConsistent')]").exists());
    }

    @Test
    @DisplayName("POST — OS 설치 · OS 설정의 대상 OS 불일치 → @AssertTrue 400 (UI 는 select 고정으로 1차 차단)")
    void create_osSelectionMismatch_returns400() throws Exception {
        String mismatch = """
                {"name": "os 불일치", "processList": [
                  {"type": "OS_INSTALLATION", "osFamily": "RHEL_BASED", "isoId": 100, "osMetadataId": 1,
                   "timezone": {"timezone": "Asia/Seoul", "isUTC": true},
                   "partitions": [{"mountPoint": "/", "fileSystem": "EXT4", "size": 0, "sizeUnit": "GB", "isGrow": true}],
                   "rootPassword": {"password": "pw1"}, "users": [], "environmentId": 1, "packageGroupIds": []},
                  {"type": "OS_SETTING", "osFamily": "RHEL_BASED", "osMetadataId": 2,
                   "selinuxMode": "enforcing", "services": [], "packages": []}]}
                """;
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(mismatch))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'osSelectionConsistent')]").exists());
    }

    @Test
    @DisplayName("POST — 비실재 타임존 → @AssertTrue 400 (IANA tzdb 검증, U2-4)")
    void create_unknownTimezone_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"RHEL_BASED\","
                                + LINUX_COMMON.replace("Asia/Seoul", "Asia/Nowhere")
                                + ", \"environmentId\": 1, \"packageGroupIds\": [], \"isKDumpEnabled\": true, \"allowSshRoot\": null}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field =~ /.*knownZone/)]").exists());
    }

    @Test
    @DisplayName("POST — 같은 단계 타입 2개 → @AssertTrue 400 (D7 — DB UNIQUE 안전망의 선차단)")
    void create_duplicateProcessType_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "중복 타입 세팅", "processList": [
                                  {"type": "BASIC_SETTING", "boardModel": {"mode": "SPECIFIED", "boardModelIds": [6]}, "biosSettingTemplateIds": [1]}, {"type": "BASIC_SETTING", "boardModel": {"mode": "SPECIFIED", "boardModelIds": [6]}, "biosSettingTemplateIds": [1]}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processTypeUnique')]").exists());
    }

    // ==== 성공 2xx — 다형 역직렬화 매트릭스 =============================

    @Test
    @DisplayName("POST — flat 2타입(BASIC_UPDATE 직접지정/BASIC_SETTING) → 201 + Location + concrete 타입 역직렬화")
    void create_flatTypes_returns201() throws Exception {
        given(commandService.create(any())).willReturn(saved(3L));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "BASIC_UPDATE",
                                 "boardModel": {"mode": "SPECIFIED", "boardModelId": 1},
                                 "bios": {"mode": "SPECIFIED", "firmwareId": 2},
                                 "bmc": {"mode": "LATEST"}},
                                {"type": "BASIC_SETTING",
                                 "boardModel": {"mode": "SPECIFIED", "boardModelId": 1},
                                 "biosSettingTemplateIds": [1]}
                                """)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/provisioning/setting/3"))
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.name").value("표준 세팅"));

        ArgumentCaptor<SettingSaveRequest> captor = ArgumentCaptor.forClass(SettingSaveRequest.class);
        verify(commandService).create(captor.capture());
        assertThat(captor.getValue().processList()).hasSize(2);
        assertThat(captor.getValue().processList().get(0)).isInstanceOfSatisfying(BasicUpdateRequest.class, bu -> {
            assertThat(bu.getBoardModel().boardModelIds()).containsExactly(1L);
            assertThat(bu.getBios().firmwareId()).isEqualTo(2L);
            assertThat(bu.getBmc().isLatest()).isTrue();
        });
        assertThat(captor.getValue().processList().get(1)).isInstanceOf(BasicSettingRequest.class);
    }

    @Test
    @DisplayName("POST — 보드 자동 감지 → 400 + fieldErrors[…boardModel.boardChosen] (U10 Q2: 새로 저장하는 정의서는 보드를 지정한다)")
    void create_autoBoard_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "BASIC_UPDATE",
                                 "boardModel": {"mode": "AUTO"},
                                 "bios": {"mode": "LATEST"},
                                 "bmc": {"mode": "LATEST"}}
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].boardModel.boardChosen')].message")
                        .value("메인보드를 하나 이상 골라야 합니다."));
        verify(commandService, never()).create(any());
    }

    @Test
    @DisplayName("POST — 보드 둘 + BIOS/BMC 최신 버전 → 201, 옛 boardModelId 대신 boardModelIds 로 운반(U10)")
    void create_twoBoardsLatestFirmware_returns201() throws Exception {
        given(commandService.create(any())).willReturn(saved(7L));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "BASIC_UPDATE",
                                 "boardModel": {"mode": "SPECIFIED", "boardModelIds": [1, 2]},
                                 "bios": {"mode": "LATEST"},
                                 "bmc": {"mode": "LATEST"}}
                                """)))
                .andExpect(status().isCreated());

        ArgumentCaptor<SettingSaveRequest> captor = ArgumentCaptor.forClass(SettingSaveRequest.class);
        verify(commandService).create(captor.capture());
        assertThat(captor.getValue().processList().get(0)).isInstanceOfSatisfying(BasicUpdateRequest.class,
                bu -> assertThat(bu.getBoardModel().boardModelIds()).containsExactly(1L, 2L));
    }

    @Test
    @DisplayName("POST — 보드 둘 + BIOS 직접 지정 → 400 (U10 Q4: 보드가 하나일 때만 버전 지정)")
    void create_twoBoardsWithSpecifiedFirmware_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "BASIC_UPDATE",
                                 "boardModel": {"mode": "SPECIFIED", "boardModelIds": [1, 2]},
                                 "bios": {"mode": "SPECIFIED", "firmwareId": 3},
                                 "bmc": {"mode": "LATEST"}}
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].firmwareSelectionCoherent')].message")
                        .value("메인보드를 하나만 고르면 버전을 지정할 수 있습니다."));
    }

    @Test
    @DisplayName("POST — SPECIFIED 인데 id 누락 → 400 + fieldErrors[…boardModel.modeConsistent] (@AssertTrue)")
    void create_specifiedWithoutId_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "BASIC_UPDATE",
                                 "boardModel": {"mode": "SPECIFIED"},
                                 "bios": {"mode": "LATEST"},
                                 "bmc": {"mode": "LATEST"}}
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].boardModel.modeConsistent')]").exists());
    }

    @Test
    @DisplayName("POST — 보드 AUTO + BIOS 직접지정 → 400 (SSOT 가드: 자동 감지 시 최신 버전만, direct POST 안전망)")
    void create_autoBoardWithSpecifiedFirmware_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "BASIC_UPDATE",
                                 "boardModel": {"mode": "AUTO"},
                                 "bios": {"mode": "SPECIFIED", "firmwareId": 2},
                                 "bmc": {"mode": "LATEST"}}
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].firmwareSelectionCoherent')]").exists());
    }

    @Test
    @DisplayName("POST — OS_INSTALLATION/RHEL_BASED → 201 + Linux 중간층 필드까지 역직렬화 (v2 계층 검증)")
    void create_rhelInstallation_returns201_middleLayerDeserialized() throws Exception {
        given(commandService.create(any())).willReturn(saved(4L));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"RHEL_BASED\","
                                + LINUX_COMMON
                                + ", \"environmentId\": 1, \"packageGroupIds\": [1, 2], \"isKDumpEnabled\": true, \"allowSshRoot\": null}"))))
                .andExpect(status().isCreated());

        ArgumentCaptor<SettingSaveRequest> captor = ArgumentCaptor.forClass(SettingSaveRequest.class);
        verify(commandService).create(captor.capture());
        assertThat(captor.getValue().processList().get(0)).isInstanceOfSatisfying(RHELInstallationRequest.class, rhel -> {
            // 베이스(osMetadataId) · Linux 중간층(timezone/partitions) · concrete(environmentId) 3층 모두 채워져야 한다.
            assertThat(rhel.getOsMetadataId()).isEqualTo(1L);
            assertThat(rhel.getTimezone().getTimezone()).isEqualTo("Asia/Seoul");
            assertThat(rhel.getPartitions()).hasSize(2);
            assertThat(rhel.getPartitions().get(0).getFileSystem()).isEqualTo(FileSystem.EFI);
            assertThat(rhel.getEnvironmentId()).isEqualTo(1L);
            assertThat(rhel.getPackageGroupIds()).containsExactly(1L, 2L);
            assertThat(rhel.isKDumpEnabled()).isTrue();
        });
    }

    @Test
    @DisplayName("POST — OS_INSTALLATION/DEBIAN_BASED → 201 + Ubuntu 필드 역직렬화(E4-1-c-2: OpenSSH 두 항목, 옛 packages 키는 무시)")
    void create_ubuntuInstallation_returns201() throws Exception {
        given(commandService.create(any())).willReturn(saved(5L));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"DEBIAN_BASED\","
                                + LINUX_COMMON
                                + ", \"hostname\": \"node-01\", \"installSshServer\": false, \"packages\": [\"openssh-server\"]}"))))
                .andExpect(status().isCreated());

        ArgumentCaptor<SettingSaveRequest> captor = ArgumentCaptor.forClass(SettingSaveRequest.class);
        verify(commandService).create(captor.capture());
        assertThat(captor.getValue().processList().get(0)).isInstanceOfSatisfying(UbuntuInstallationRequest.class, ubuntu -> {
            assertThat(ubuntu.getHostname()).isEqualTo("node-01");
            assertThat(ubuntu.isInstallSshServer()).isFalse();
            assertThat(ubuntu.isAllowSshPassword()).isTrue();   // 빠진 항목은 기본 켬
            assertThat(ubuntu.sshPasswordLoginOpen()).isFalse();
        });
    }

    @Test
    @DisplayName("POST — OS_SETTING/RHEL_BASED(+ RHEL 설치) → 201 + services 기본 action(ENABLE) 해석 · 스크립트 CRLF 를 LF 로")
    void create_rhelOsSetting_returns201() throws Exception {
        given(commandService.create(any())).willReturn(saved(6L));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "OS_SETTING", "osFamily": "RHEL_BASED", "osMetadataId": 1,
                                 "selinuxMode": "enforcing",
                                 "services": [{"name": "firewalld", "action": "DISABLE"}, {"name": "sshd"}],
                                 "additionalPackages": ["vim"],
                                 "scripts": [{"fileName": "init.sh", "content": "echo a\\r\\necho b\\r\\n"}]},
                                """ + RHEL_INSTALL_WITH_RAID)))
                .andExpect(status().isCreated());

        ArgumentCaptor<SettingSaveRequest> captor = ArgumentCaptor.forClass(SettingSaveRequest.class);
        verify(commandService).create(captor.capture());
        assertThat(captor.getValue().processList().get(0)).isInstanceOfSatisfying(RHELOSSettingRequest.class, os -> {
            assertThat(os.getSelinuxMode()).isEqualTo("enforcing");
            assertThat(os.getServices().get(0).action()).isEqualTo(ServiceAction.DISABLE);
            // action 미지정 시 ENABLE 기본 해석 (계약 규칙).
            assertThat(os.getServices().get(1).action()).isEqualTo(ServiceAction.ENABLE);
            assertThat(os.getScripts().get(0).content()).isEqualTo("echo a\necho b\n");
        });
    }

    /** E4-1-b-7 — OS 설정은 RHEL 설치(와 그 선행인 RAID 구성)가 있어야 저장된다. */
    private static final String RHEL_INSTALL_WITH_RAID = withOsVolume("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"RHEL_BASED\","
            + LINUX_COMMON + ", \"environmentId\": 1, \"packageGroupIds\": [], \"isKDumpEnabled\": false, \"allowSshRoot\": null}");

    /** E4-1-c-6 — Ubuntu 설치 + Ubuntu OS 설정(SELinux 없음)은 저장된다. 판별자 DEBIAN_BASED 가 Ubuntu 계약으로 풀린다. */
    @Test
    @DisplayName("E4-1-c-6 POST — Ubuntu 설치 + Ubuntu OS 설정 → 201, OS 설정은 UbuntuOSSettingRequest(서비스 · 패키지 · 스크립트)")
    void create_ubuntuOsSetting_returns201() throws Exception {
        given(commandService.create(any())).willReturn(saved(7L));
        String ubuntuInstall = withOsVolume("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"DEBIAN_BASED\","
                + LINUX_COMMON + ", \"hostname\": \"node-01\"}");

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "OS_SETTING", "osFamily": "DEBIAN_BASED", "osMetadataId": 1,
                                 "services": [{"name": "chronyd"}], "additionalPackages": ["vim"],
                                 "scripts": [{"fileName": "init.sh", "content": "echo a"}]},
                                """ + ubuntuInstall)))
                .andExpect(status().isCreated());

        ArgumentCaptor<SettingSaveRequest> captor = ArgumentCaptor.forClass(SettingSaveRequest.class);
        verify(commandService).create(captor.capture());
        assertThat(captor.getValue().processList().get(0)).isInstanceOfSatisfying(
                com.example.serverprovision.provisioning.setting.dto.request.UbuntuOSSettingRequest.class, os -> {
                    assertThat(os.getServices().get(0).action()).isEqualTo(ServiceAction.ENABLE);
                    assertThat(os.getAdditionalPackages()).containsExactly("vim");
                    assertThat(os.getScripts()).hasSize(1);
                });
    }

    @Test
    @DisplayName("교차 검증 CV-5 — 서비스 · 패키지 개수와 이름 길이가 첫 부팅 보고 계약과 같은 상한을 넘으면 400(Layer A)")
    void create_osSettingOverReportLimits_returns400() throws Exception {
        String ubuntuInstall = withOsVolume("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"DEBIAN_BASED\","
                + LINUX_COMMON + ", \"hostname\": \"node-01\"}");
        int over = com.example.serverprovision.provisioning.setting.dto.request.LinuxOSSettingRequest.MAX_SERVICES + 1;
        String services = java.util.stream.IntStream.range(0, over)
                .mapToObj(i -> "{\"name\": \"svc" + i + "\"}").collect(java.util.stream.Collectors.joining(","));
        String longPackage = "p".repeat(com.example.serverprovision.provisioning.setting.dto.request.LinuxOSSettingRequest.MAX_NAME_LENGTH + 1);

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("{\"type\": \"OS_SETTING\", \"osFamily\": \"DEBIAN_BASED\", \"osMetadataId\": 1,"
                                + " \"services\": [" + services + "], \"additionalPackages\": [\"" + longPackage + "\"], \"scripts\": []},"
                                + ubuntuInstall)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].services')].message")
                        .value("서비스 지시는 200 개까지 넣을 수 있습니다."))
                .andExpect(jsonPath("$.fieldErrors[?(@.field =~ /processList\\[0\\]\\.additionalPackages.*/)]").exists());
        verify(commandService, org.mockito.Mockito.never()).create(any());
    }

    @Test
    @DisplayName("교차 검증 CV-5 — 같은 서비스에 지시 둘(신규 예외 InvalidServiceDirectiveException) → 400 + fieldErrors[services]")
    void create_duplicateService_returns400_fieldBound() throws Exception {
        given(commandService.create(any())).willThrow(
                com.example.serverprovision.provisioning.setting.exception.InvalidServiceDirectiveException.duplicateName("ssh"));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'services')].message")
                        .value("서비스(ssh)가 두 번 있습니다. 같은 서비스는 켜기나 끄기 중 하나만 정해야 합니다."));
    }

    @Test
    @DisplayName("교차 검증 CV-5 — 사용자 이름 중복 · root 이름 → 400 fieldErrors[users], 마운트 포인트 중복 → 400 fieldErrors[partitions]")
    void create_duplicateAccountOrMount_returns400_fieldBound() throws Exception {
        String anyBody = body(ANY_VALID_STEP);
        given(commandService.create(any()))
                .willThrow(com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException.duplicateUsername("ops"))
                .willThrow(com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException.reservedUsername("root"))
                .willThrow(com.example.serverprovision.provisioning.setting.exception.InvalidPartitionException.duplicateMountPoint("/"));

        mvc.perform(post("/provisioning/setting").contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).content(anyBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'users')].message").value("사용자 이름(ops)이 두 번 있습니다. 사용자 이름은 겹치지 않아야 합니다."));
        mvc.perform(post("/provisioning/setting").contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).content(anyBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'users')]").exists());
        mvc.perform(post("/provisioning/setting").contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).content(anyBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'partitions')]").exists());
    }

    @Test
    @DisplayName("교차 검증 CV-4 — OS 설정 판별자와 OS 계열 불일치(RHEL 설치 + Debian OS 설정, 그 반대) → OS 설치와 같은 400 fieldErrors[osMetadataId]")
    void create_osSettingFamilyMismatch_returns400() throws Exception {
        given(commandService.create(any())).willThrow(new com.example.serverprovision.provisioning.setting.exception.UnsupportedOsInstallTargetException(
                com.example.serverprovision.provisioning.setting.service.reference.os.OsInstallTargetPolicy.FAMILY_MISMATCH_REASON));
        String rhelInstall = withOsVolume("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"RHEL_BASED\","
                + LINUX_COMMON + ", \"environmentId\": 6, \"packageGroupIds\": [], \"isKDumpEnabled\": true}");
        String debianSetting = "{\"type\": \"OS_SETTING\", \"osFamily\": \"DEBIAN_BASED\", \"osMetadataId\": 1,"
                + " \"services\": [], \"additionalPackages\": [], \"scripts\": []},";
        String ubuntuInstall = withOsVolume("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"DEBIAN_BASED\","
                + LINUX_COMMON + ", \"hostname\": \"node-01\"}");

        for (String processes : List.of(debianSetting + rhelInstall, osSetting("[]") + "," + ubuntuInstall)) {
            mvc.perform(post("/provisioning/setting")
                            .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                            .content(body(processes)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[?(@.field == 'osMetadataId')].message")
                            .value(com.example.serverprovision.provisioning.setting.service.reference.os.OsInstallTargetPolicy.FAMILY_MISMATCH_REASON));
        }
    }

    private static String osSetting(String scripts) {
        return "{\"type\": \"OS_SETTING\", \"osFamily\": \"RHEL_BASED\", \"osMetadataId\": 1, \"selinuxMode\": \"enforcing\","
                + " \"services\": [], \"additionalPackages\": [], \"scripts\": " + scripts + "}";
    }

    @Test
    @DisplayName("E4-1-b-7 POST — OS 설치 없이 OS 설정만 → 400 + fieldErrors[osSettingSupported]")
    void create_osSettingWithoutInstall_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(osSetting("[]"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'osSettingSupported')].message")
                        .value(OSFamily.OS_SETTING_UNSUPPORTED));
    }

    @Test
    @DisplayName("E4-1-b-7 POST — Windows 설치 + OS 설정 → 400 + fieldErrors[osSettingSupported]")
    void create_osSettingWithWindows_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(osSetting("[]") + "," + withOsVolume(WINDOWS_PROCESS))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'osSettingSupported')]").exists());
    }

    @Test
    @DisplayName("E4-1-b-7 POST — 64 KB 넘는 스크립트 → 400 + fieldErrors[processList[0].scripts[0].withinSizeLimit]")
    void create_scriptTooBig_returns400() throws Exception {
        String big = "a".repeat(OsSettingScriptRequest.MAX_BYTES + 1);
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(osSetting("[{\"fileName\": \"big.sh\", \"content\": \"" + big + "\"}]")
                                + "," + RHEL_INSTALL_WITH_RAID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].scripts[0].withinSizeLimit')].message")
                        .value("스크립트 파일은 64 KB 이하여야 합니다."));
    }

    @Test
    @DisplayName("E4-1-b-7 POST — NUL 이 든 스크립트 · 11 개 → 400 + 필드 메시지")
    void create_scriptNotTextAndTooMany_returns400() throws Exception {
        String eleven = String.join(",", java.util.Collections.nCopies(11, "{\"fileName\": \"a.sh\", \"content\": \"echo\"}"));
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(osSetting("[{\"fileName\": \"bin\", \"content\": \"a\\u0000b\"}]")
                                + "," + RHEL_INSTALL_WITH_RAID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].scripts[0].text')].message")
                        .value("텍스트 파일만 올릴 수 있습니다."));
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(osSetting("[" + eleven + "]") + "," + RHEL_INSTALL_WITH_RAID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].scripts')].message")
                        .value("스크립트는 10 개까지 넣을 수 있습니다."));
    }

    @Test
    @DisplayName("PUT /{id} — 수정 200 + 바디 필드")
    void update_returns200() throws Exception {
        given(commandService.update(eq(1L), any())).willReturn(saved(1L));

        mvc.perform(put("/provisioning/setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    @DisplayName("GET /default-partitions — 200 + 프리셋 배열 (SSR GET /{id} 와의 경로 충돌 없음 검증)")
    void defaultPartitions_returns200_noPathClash() throws Exception {
        given(queryService.findDefaultPartitions(anyString())).willReturn(List.of(
                new PartitionPresetResponse("/boot/efi", FileSystem.EFI, 600L, SizeUnit.MB, false),
                new PartitionPresetResponse("/", FileSystem.XFS, null, null, true)));

        // 리터럴 세그먼트가 {id} 템플릿보다 우선 매칭되어야 한다 — Long 변환 오류/404 없이 200.
        mvc.perform(get("/provisioning/setting/default-partitions")
                        .param("osName", "ROCKY_LINUX").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].mountPoint").value("/boot/efi"))
                .andExpect(jsonPath("$[1].isGrow").value(true));
    }

    // ==== 400 — Bean Validation (@Valid 재귀) ==========================

    @Test
    @DisplayName("POST — name blank → 400 + fieldErrors[name]")
    void create_blankName_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"\", \"processList\": [" + ANY_VALID_STEP + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'name')]").exists());
    }

    @Test
    @DisplayName("POST — processList empty → 400 + fieldErrors[processList]")
    void create_emptyProcessList_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"표준 세팅\", \"processList\": []}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList')]").exists());
    }

    @Test
    @DisplayName("POST — RHEL partitions empty → 400 + 중첩 경로 fieldErrors[processList[0].partitions] (중간층 선언 필드)")
    void create_emptyPartitions_returns400_nestedPath() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "OS_INSTALLATION", "osFamily": "RHEL_BASED", "isoId": 100, "osMetadataId": 1,
                                 "timezone": {"timezone": "Asia/Seoul", "isUTC": true},
                                 "partitions": [], "environmentId": 1}
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].partitions')]").exists());
    }

    @Test
    @DisplayName("POST — timezone.timezone blank → 400 + 2단 중첩 경로 fieldErrors")
    void create_blankTimezone_returns400_deepNestedPath() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"RHEL_BASED\", \"osMetadataId\": 1,"
                                + "\"timezone\": {\"timezone\": \"\", \"isUTC\": true},"
                                + "\"partitions\": [{\"mountPoint\": \"/\", \"fileSystem\": \"XFS\", \"size\": 0, \"sizeUnit\": \"GB\", \"isGrow\": true}],"
                                + "\"environmentId\": 1}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].timezone.timezone')]").exists());
    }

    @Test
    @DisplayName("POST — selinuxMode 패턴 위반 → 400 + fieldErrors[processList[0].selinuxMode]")
    void create_invalidSelinuxMode_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "OS_SETTING", "osFamily": "RHEL_BASED", "osMetadataId": 1,
                                 "selinuxMode": "on", "services": [], "additionalPackages": []}
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'processList[0].selinuxMode')]").exists());
    }

    // ==== 400 — 판별자 오류 (HttpMessageNotReadable advice 신규 매핑) ====

    @Test
    @DisplayName("POST — 알 수 없는 type 판별자 → 400 + MALFORMED_REQUEST_BODY (500 아님)")
    void create_unknownType_returns400_notServerError() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("{\"type\": \"FIRMWARE_ROLLBACK\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST_BODY"));
    }

    private static final String WINDOWS_PROCESS = """
            {"type": "OS_INSTALLATION", "osFamily": "WINDOWS", "osMetadataId": 2, "isoId": 60,
             "imageName": "Windows Server 2025 SERVERSTANDARD",
             "administratorPassword": {"password": "S3rver!2025", "keepExistingPassword": false}}
            """;

    @Test
    @DisplayName("POST — WINDOWS 판별자 → 201 + WindowsInstallationRequest 해석(설치 이미지 · 비밀번호 값 보존) (E4-1-a-2)")
    void create_windows_returns201() throws Exception {
        given(commandService.create(any())).willReturn(saved(11L));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume(WINDOWS_PROCESS))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(11));

        ArgumentCaptor<SettingSaveRequest> captor = ArgumentCaptor.forClass(SettingSaveRequest.class);
        verify(commandService).create(captor.capture());
        assertThat(captor.getValue().processList().get(0)).isInstanceOfSatisfying(WindowsInstallationRequest.class, w -> {
            assertThat(w.getImageName().value()).isEqualTo("Windows Server 2025 SERVERSTANDARD");
            assertThat(w.getAdministratorPassword().getPassword()).isEqualTo("S3rver!2025");
            assertThat(w.getAdministratorPassword().isKeepExistingPassword()).isFalse();
        });
    }

    @Test
    @DisplayName("POST — WINDOWS 필수 누락(ISO · 설치 이미지 · 비밀번호) → 400 + fieldErrors (Layer A)")
    void create_windowsMissingRequired_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"WINDOWS\", \"osMetadataId\": 1}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field =~ /.*imageName/)]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field =~ /.*administratorPassword/)]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field =~ /.*isoId/)]").exists());
    }

    // ==== 404 ========================================================

    @Test
    @DisplayName("PUT /{id} — 없는 id → SettingNotFound 404 (advice)")
    void update_notFound_returns404() throws Exception {
        given(commandService.update(eq(99L), any())).willThrow(new SettingNotFoundException(99L));

        mvc.perform(put("/provisioning/setting/{id}", 99L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").exists());
    }

    // ==== E4-1-a-2 — R11 식별 전용 퇴역: 판별자 부재는 다른 OS 타입과 같은 400 ==========================

    @Test
    @DisplayName("POST — osFamily 부재(구 식별 전용 형식) → 400 MALFORMED_REQUEST_BODY (E4-1-a-2 D-3: 식별 전용 퇴역)")
    void create_withoutFamily_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("{\"type\": \"OS_INSTALLATION\", \"osMetadataId\": 1, \"isoId\": 100}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST_BODY"));
    }

    @Test
    @DisplayName("POST — osFamily: null 명시도 400 (저장본 치환 SQL 이 배포 전에 선행해야 하는 이유)")
    void create_explicitNullFamily_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("{\"type\": \"OS_INSTALLATION\", \"osFamily\": null, \"osMetadataId\": 1, \"isoId\": 100}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST_BODY"));
    }

    @Test
    @DisplayName("POST — OS_SETTING 판별자 부재 → 400 (식별 전용 미등록 — 기존 계약 유지, R11 D-R2)")
    void create_osSettingWithoutFamily_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("{\"type\": \"OS_SETTING\", \"osMetadataId\": 1, \"selinuxMode\": \"enforcing\", \"services\": [], \"additionalPackages\": []}")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST — 타입만 있는 OS 설치 단계 → 400 (판별자 부재 — 필드 검증 이전에 해석 단계에서 거절)")
    void create_typeOnly_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("{\"type\": \"OS_INSTALLATION\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST_BODY"));
    }

    @Test
    @DisplayName("POST — 리눅스 OS 에 WINDOWS 판별자 위조 → 400 + fieldErrors[osMetadataId] (1단 검사기 계열 일치 가드)")
    void create_windowsOnLinuxTarget_returns400() throws Exception {
        given(commandService.create(any())).willThrow(
                new UnsupportedOsInstallTargetException(OsInstallTargetPolicy.FAMILY_MISMATCH_REASON));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume(WINDOWS_PROCESS))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'osMetadataId')]").exists());
    }

    @Test
    @DisplayName("POST — Windows 설치 단계의 미실존 OS 참조 → 404 (기존 NotFound 계열 실제 트리거)")
    void create_windowsUnknownOs_returns404() throws Exception {
        given(commandService.create(any())).willThrow(new OSMetadataNotFoundException(9L));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume(WINDOWS_PROCESS))))
                .andExpect(status().isNotFound());
    }

    // ==== E4-1-a-2 — Windows 신규 예외 2종 + Layer A(비밀번호) ==========================

    @Test
    @DisplayName("POST — 소스에 없는 설치 이미지(검사기 거절) → 400 + fieldErrors[imageName]")
    void create_windowsImageNotInSource_returns400() throws Exception {
        given(commandService.create(any())).willThrow(
                com.example.serverprovision.provisioning.setting.exception.InvalidWindowsImageSelectionException.notInSource(
                        new com.example.serverprovision.execution.wininstall.vo.WindowsImageName("Windows Server 2025 SERVERSTANDARD")));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume(WINDOWS_PROCESS))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'imageName')]").exists());
    }

    @Test
    @DisplayName("PUT — 유지할 기존 비밀번호가 없는데 유지 플래그 → 400 + fieldErrors[administratorPassword]")
    void update_windowsRetainedPasswordUnavailable_returns400() throws Exception {
        given(commandService.update(eq(1L), any())).willThrow(
                new com.example.serverprovision.provisioning.setting.exception.RetainedPasswordUnavailableException());

        mvc.perform(put("/provisioning/setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume("""
                                {"type": "OS_INSTALLATION", "osFamily": "WINDOWS", "osMetadataId": 2, "isoId": 60,
                                 "imageName": "Windows Server 2025 SERVERSTANDARD",
                                 "administratorPassword": {"password": null, "keepExistingPassword": true}}
                                """))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'administratorPassword')]").exists());
    }

    @Test
    @DisplayName("PUT — 리눅스 root 유지인데 저장본에 값이 없음 → 400 + fieldErrors[rootPassword] (HF12 · 새 생성자 시나리오)")
    void update_linuxRetainedPasswordUnavailable_returns400() throws Exception {
        given(commandService.update(eq(1L), any())).willThrow(
                new com.example.serverprovision.provisioning.setting.exception.RetainedPasswordUnavailableException("rootPassword", "root"));

        mvc.perform(put("/provisioning/setting/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume("{\"type\": \"OS_INSTALLATION\", \"osFamily\": \"RHEL_BASED\","
                                + LINUX_COMMON.replace("\"rootPassword\": {\"password\": \"pw\", \"isPasswordEncrypted\": false, \"keepExistingPassword\": false}",
                                                       "\"rootPassword\": {\"password\": null, \"isPasswordEncrypted\": false, \"keepExistingPassword\": true}")
                                + ", \"environmentId\": 1, \"packageGroupIds\": [1], \"isKDumpEnabled\": false, \"allowSshRoot\": null}"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'rootPassword')].message").value(
                        org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.containsString("root"))));
    }

    @Test
    @DisplayName("HF54 CP5 D-1 POST — 새 정의서에 사용자 유지 표시 → 400 + fieldErrors[users] (이어받을 저장본 없음)")
    void create_linuxUserKeepWithoutStored_returns400() throws Exception {
        given(commandService.create(any())).willThrow(
                new com.example.serverprovision.provisioning.setting.exception.RetainedPasswordUnavailableException("users", "사용자(ops)"));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(ANY_VALID_STEP)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'users')].message").value(
                        org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.containsString("사용자(ops)"))));
    }

    @Test
    @DisplayName("POST — 비밀번호 빈 값 + 유지 아님 → 400 Layer A(administratorPassword) · 서비스 미도달")
    void create_windowsBlankPassword_returns400() throws Exception {
        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body("""
                                {"type": "OS_INSTALLATION", "osFamily": "WINDOWS", "osMetadataId": 2, "isoId": 60,
                                 "imageName": "Windows Server 2025 SERVERSTANDARD",
                                 "administratorPassword": {"password": "", "keepExistingPassword": false}}
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field =~ /.*administratorPassword.*/)]").exists());
        verify(commandService, org.mockito.Mockito.never()).create(any());
    }

    @Test
    @DisplayName("POST — 해시 비밀번호 키 직접 주입 → 400 + fieldErrors[rootPassword] (E4-1-b-2 D-18, HashedPasswordInputException)")
    void create_hashedPasswordInput_returns400() throws Exception {
        given(commandService.create(any())).willThrow(
                new com.example.serverprovision.provisioning.setting.exception.HashedPasswordInputException("rootPassword"));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume(WINDOWS_PROCESS))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'rootPassword')].message").value("비밀번호는 해시가 아닌 원래 값으로 입력해야 합니다."));
    }

    @Test
    @DisplayName("POST — 등록에 실패한 ISO 지목 → 400 + fieldErrors[isoId] (E4-1-b-2 D-20, IsoRegistrationFailedException)")
    void create_registrationFailedIso_returns400() throws Exception {
        given(commandService.create(any())).willThrow(
                new com.example.serverprovision.provisioning.setting.exception.IsoRegistrationFailedException("등록에 실패한 ISO 입니다. 사유"));

        mvc.perform(post("/provisioning/setting")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(body(withOsVolume(WINDOWS_PROCESS))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'isoId')].message").value("등록에 실패한 ISO 입니다. 사유"));
    }
}
