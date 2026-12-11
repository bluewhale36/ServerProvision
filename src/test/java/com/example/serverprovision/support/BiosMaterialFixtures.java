package com.example.serverprovision.support;

import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialSummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSummary;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.UUID;

/**
 * BIOS 자료와 그 주인인 BIOS 펌웨어의 테스트 고정물. 실물 자료 파일은 저장소 밖 자산이라 넣지 않고, 파서가 받는 최소 모양만 만든다.
 * 메뉴 XML 은 실물처럼 UTF-16LE BOM 에 거짓 UTF-8 선언을 단다.
 */
public final class BiosMaterialFixtures {

    public static final LocalDateTime AT = LocalDateTime.of(2026, 11, 30, 10, 0);

    private BiosMaterialFixtures() {
    }

    public static BoardModel board(long id, String modelName) {
        return BoardModel.builder().id(id).vendor(Vendor.GIGABYTE).modelName(modelName)
                .isEnabled(true).isDeleted(false).build();
    }

    /** 활성이고 미검증인 BIOS 펌웨어. 순위는 id 순서와 같게 둔다. */
    public static BoardBIOS firmware(long id, BoardModel board, String version) {
        return BoardBIOS.builder()
                .id(id).boardModel(board).name("BIOS " + version).version(version)
                .treeRootPath("/srv/bios/" + id).entrypointRelativePath("f.nsh")
                .manifestHash("h").markerSignature("s").fileCount(1).totalBytes(10L)
                .versionRank((int) id).isEnabled(true).isDeleted(false).build();
    }

    /** 승인까지 받은 BIOS 펌웨어. 굽기 목표가 될 수 있다. */
    public static BoardBIOS approvedFirmware(long id, BoardModel board, String version) {
        BoardBIOS bios = firmware(id, board, version);
        bios.approve("root", AT);
        return bios;
    }

    /** 속성 Whitley0000(열거형) 하나를 가진 속성 JSON. 허용값의 첫 값을 기본값으로 한다. */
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

    public static BiosRegistrySnapshot capturedRegistry(long id, BoardBIOS bios, String json) {
        BiosRegistrySnapshot s = BiosRegistrySnapshot.captured(bios, BiosVersion.of(bios.getVersion()), AT,
                IpAddressVO.of("10.0.0.15"), UUID.randomUUID(), 1, json);
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }

    public static BiosRegistrySnapshot uploadedRegistry(long id, BoardBIOS bios, String json) {
        BiosRegistrySnapshot s = BiosRegistrySnapshot.uploaded(bios, AT, "ops", 1, json);
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }

    public static BiosSetupDataSnapshot uploadedSetupData(long id, BoardBIOS bios) {
        BiosSetupDataSnapshot s = BiosSetupDataSnapshot.uploaded(bios, AT, "ops",
                "SetupData.xml", 1, "0".repeat(64), setupDataUtf16());
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }

    /** 속성 JSON 목록 projection 의 테스트 구현. */
    public static BiosRegistrySummary registrySummary(long id, long biosId, BiosMaterialOrigin origin, int attributeCount) {
        return new Summary(id, biosId, origin, attributeCount);
    }

    /** 메뉴 XML 목록 projection 의 테스트 구현. */
    public static BiosSetupDataSummary setupDataSummary(long id, long biosId, BiosMaterialOrigin origin, int pageCount) {
        return new Summary(id, biosId, origin, pageCount);
    }

    private record Summary(Long id, long biosId, BiosMaterialOrigin origin, int count)
            implements BiosRegistrySummary, BiosSetupDataSummary {
        @Override public Long getId() { return id; }
        @Override public BiosMaterialSummary.Owner getBoardBios() { return () -> biosId; }
        @Override public BiosMaterialOrigin getOrigin() { return origin; }
        @Override public LocalDateTime getCapturedAt() { return AT; }
        @Override public IpAddressVO getSourceBmcIp() {
            return origin == BiosMaterialOrigin.CAPTURED ? IpAddressVO.of("10.0.0.15") : null;
        }
        @Override public String getUploadedBy() { return origin == BiosMaterialOrigin.UPLOADED ? "ops" : null; }
        @Override public int getAttributeCount() { return count; }
        @Override public int getPageCount() { return count; }
    }
}
