package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

/** HF66 — 반영 확인이 읽은 버전이 서버 정보의 펌웨어 버전에 들어가는 방식. */
class InstalledFirmwareRecorderTest {

    private GuestServerDetailRepository repository;
    private InstalledFirmwareRecorder recorder;
    private final GuestServer server = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();

    @BeforeEach
    void setUp() {
        repository = Mockito.mock(GuestServerDetailRepository.class);
        recorder = new InstalledFirmwareRecorder(repository, JsonMapper.builder().build());
    }

    private GuestServerDetail detailWith(String softwareSpec) {
        GuestServerDetail detail = GuestServerDetail.builder().softwareSpec(softwareSpec).build();
        given(repository.findByGuestServer_Id(server.getId())).willReturn(Optional.of(detail));
        return detail;
    }

    @Test
    @DisplayName("진단이 적은 BIOS 버전을 구운 뒤 읽은 버전으로 바꾸고, 건드리지 않은 칸은 그대로 둔다")
    void replacesOnlyReadAxes() {
        GuestServerDetail detail = detailWith("{\"biosVersion\":\"F29\",\"bmcVersion\":\"13.06.20\"}");

        recorder.record(server, Map.of(FirmwareAxis.BIOS, "F31"));

        assertThat(detail.getSoftwareSpec()).contains("\"biosVersion\":\"F31\"").contains("\"bmcVersion\":\"13.06.20\"");
    }

    @Test
    @DisplayName("BIOS 와 BMC 를 모두 구웠으면 두 칸을 함께 적는다")
    void writesBothAxes() {
        GuestServerDetail detail = detailWith("{\"biosVersion\":\"F29\",\"bmcVersion\":null}");

        recorder.record(server, Map.of(FirmwareAxis.BIOS, "F31", FirmwareAxis.BMC, "13.06.27"));

        assertThat(detail.getSoftwareSpec()).contains("\"biosVersion\":\"F31\"").contains("\"bmcVersion\":\"13.06.27\"");
    }

    @Test
    @DisplayName("저장 값이 없거나 읽을 수 없으면 빈 값에서 시작해 읽은 축만 채운다")
    void startsFromEmptyWhenUnreadable() {
        GuestServerDetail broken = detailWith("{not json");

        recorder.record(server, Map.of(FirmwareAxis.BIOS, "F31"));

        assertThat(broken.getSoftwareSpec()).contains("\"biosVersion\":\"F31\"");
    }

    @Test
    @DisplayName("상세가 없거나 읽은 것이 없으면 아무것도 하지 않는다")
    void noDetailOrNothingReadIsNoop() {
        given(repository.findByGuestServer_Id(server.getId())).willReturn(Optional.empty());
        recorder.record(server, Map.of(FirmwareAxis.BIOS, "F31"));

        GuestServerDetail untouched = detailWith("{\"biosVersion\":\"F29\",\"bmcVersion\":null}");
        recorder.record(server, Map.of());

        assertThat(untouched.getSoftwareSpec()).isEqualTo("{\"biosVersion\":\"F29\",\"bmcVersion\":null}");
    }
}
