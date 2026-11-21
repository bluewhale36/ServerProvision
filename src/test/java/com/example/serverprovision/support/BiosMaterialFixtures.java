package com.example.serverprovision.support;

import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialSummary;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.UUID;

/**
 * BIOS 자료 테스트 고정물(S23-2-1). 실물 자료 파일은 저장소 밖 자산이라 넣지 않고, 파서가 받는 최소 모양만 만든다.
 * SetupData 는 실물처럼 UTF-16LE BOM 에 거짓 UTF-8 선언을 단다.
 */
public final class BiosMaterialFixtures {

    public static final LocalDateTime AT = LocalDateTime.of(2026, 11, 21, 10, 0);

    private BiosMaterialFixtures() {
    }

    /** 속성 Whitley0000(열거형) 하나를 가진 레지스트리 JSON. 허용값이 첫 값을 기본값으로 한다. */
    public static String registryJson(String... options) {
        String values = String.join(",", Arrays.stream(options)
                .map(o -> "{\"ValueName\":\"" + o + "\",\"ValueDisplayName\":\"" + o + "\"}").toList());
        return "{\"RegistryEntries\":{\"Attributes\":[{\"AttributeName\":\"Whitley0000\",\"Type\":\"Enumeration\","
                + "\"DisplayName\":\"SpeedStep\",\"ReadOnly\":false,\"ResetRequired\":false,\"DefaultValue\":\""
                + options[0] + "\",\"Value\":[" + values + "]}]}}";
    }

    /** Page 하나(Advanced)에 Whitley0000 컨트롤 하나. UTF-16LE BOM 바이트. */
    public static byte[] setupDataUtf16() {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <SetupData><Platform Guid="G" Handle="0x1"><Pages>
                  <Page PageID="0x3" PageParentID="0x0" PageTitle="Advanced" PageFlags="0x0">
                    <Control AttributeName="Whitley0000" />
                  </Page>
                </Pages></Platform></SetupData>
                """;
        byte[] body = xml.getBytes(StandardCharsets.UTF_16LE);
        byte[] out = new byte[body.length + 2];
        out[0] = (byte) 0xFF;
        out[1] = (byte) 0xFE;
        System.arraycopy(body, 0, out, 2, body.length);
        return out;
    }

    public static BiosRegistrySnapshot capturedRegistry(long id, BoardModel board, String version, String json) {
        BiosRegistrySnapshot s = BiosRegistrySnapshot.captured(board, BiosVersion.of(version), AT,
                IpAddressVO.of("10.0.0.15"), UUID.randomUUID(), 1, json);
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }

    public static BiosRegistrySnapshot uploadedRegistry(long id, BoardModel board, String version, String json) {
        BiosRegistrySnapshot s = BiosRegistrySnapshot.uploaded(board, BiosVersion.of(version), AT, "ops", 1, json);
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }

    public static BiosSetupDataSnapshot uploadedSetupData(long id, BoardModel board, String version) {
        BiosSetupDataSnapshot s = BiosSetupDataSnapshot.uploaded(board, BiosVersion.of(version), AT, "ops",
                "SetupData.xml", 1, "0".repeat(64), setupDataUtf16());
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }

    /** 목록 projection 의 테스트 구현. */
    public static BiosMaterialSummary summary(long id, String version, BiosMaterialOrigin origin, LocalDateTime at) {
        return new Summary(id, BiosVersion.of(version), origin, at,
                origin == BiosMaterialOrigin.CAPTURED ? IpAddressVO.of("10.0.0.15") : null,
                origin == BiosMaterialOrigin.UPLOADED ? "ops" : null);
    }

    private record Summary(Long id, BiosVersion biosVersion, BiosMaterialOrigin origin, LocalDateTime capturedAt,
                           IpAddressVO sourceBmcIp, String uploadedBy) implements BiosMaterialSummary {
        @Override public Long getId() { return id; }
        @Override public BiosVersion getBiosVersion() { return biosVersion; }
        @Override public BiosMaterialOrigin getOrigin() { return origin; }
        @Override public LocalDateTime getCapturedAt() { return capturedAt; }
        @Override public IpAddressVO getSourceBmcIp() { return sourceBmcIp; }
        @Override public String getUploadedBy() { return uploadedBy; }
    }
}
