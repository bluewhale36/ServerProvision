package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.vo.SoftwareSpec;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

/**
 * 반영 확인이 구운 뒤 다시 읽은 펌웨어 버전을 서버 정보에 적는다(HF66).
 *
 * <p>서버 정보의 펌웨어 버전은 진단 보고를 받을 때만 바뀌어, 구운 뒤에도 화면에 옛 버전이 남았다.
 * 반영 확인은 굽기의 끝에서 장비의 버전을 직접 읽으므로 그 값이 지금의 버전이다. 진단 보고가 다시 오면 진단 값이 덮는다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InstalledFirmwareRecorder {

    private final GuestServerDetailRepository detailRepository;
    private final ObjectMapper objectMapper;

    /** 축마다 읽은 버전을 넣는다. 상세가 없으면 적을 자리가 없어 아무것도 하지 않는다. */
    public void record(GuestServer server, Map<FirmwareAxis, String> readVersions) {
        if (readVersions.isEmpty()) {
            return;
        }
        detailRepository.findByGuestServer_Id(server.getId()).ifPresent(detail -> {
            SoftwareSpec spec = parse(detail.getSoftwareSpec());
            for (Map.Entry<FirmwareAxis, String> read : readVersions.entrySet()) {
                spec = read.getKey().writeVersion(spec, read.getValue());
            }
            detail.replaceSoftwareSpec(objectMapper.writeValueAsString(spec));
        });
    }

    /** 저장 값이 없거나 읽을 수 없으면 빈 값에서 시작한다. 이번에 읽은 축만 채워진다. */
    private SoftwareSpec parse(String stored) {
        if (stored == null || stored.isBlank()) {
            return SoftwareSpec.EMPTY;
        }
        try {
            return objectMapper.readValue(stored, SoftwareSpec.class);
        } catch (RuntimeException e) {
            log.warn("[flash] 펌웨어 버전 저장 값을 읽지 못해 빈 값에서 시작한다 : {}", e.getMessage());
            return SoftwareSpec.EMPTY;
        }
    }
}
