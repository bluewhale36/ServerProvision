package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.execution.collection.spi.BiosCollectionMaterialPort;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialCapture;
import com.example.serverprovision.provisioning.biossetting.service.material.BiosMaterialStore;
import com.example.serverprovision.provisioning.biossetting.vo.BiosRegistryComparison;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser.ParsedRegistry;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * BIOS 자료 수집이 BMC 에서 받은 자료 둘을 그 펌웨어의 자료로 바꾼다. 둘을 실제 파서로 읽어 본 뒤에만 저장한다.
 * 승인된 펌웨어는 받은 속성 JSON 이 지금 것과 값으로 같을 때만 바꾼다. 다르면 바꾸지 않고 무엇이 다른지를 돌려준다.
 * 읽어 보는 일은 DB 를 쓰기 전에 끝내고 걸리면 결과를 값으로 돌려준다. 저장 도중의 예외는 수집 주기의 트랜잭션을 깬다.
 * 트랜잭션은 부르는 쪽(수집 주기)의 것을 쓴다. 둘 다 바뀌거나 둘 다 그대로다.
 */
@Component
public class BiosCollectionMaterialWriter implements BiosCollectionMaterialPort {

    static final String FIRMWARE_GONE = "펌웨어가 지워졌습니다.";
    static final String REGISTRY_UNREADABLE = "속성 JSON 을 읽을 수 없습니다.";
    static final String SETUP_DATA_UNREADABLE = "메뉴 XML 을 읽을 수 없습니다.";
    static final String APPROVED_UNREADABLE = "승인된 속성 JSON 을 읽을 수 없어 비교하지 못했습니다.";
    static final String APPROVED_DIFFERS = "속성 JSON 이 승인된 자료와 다릅니다.";

    private final BiosRepository biosRepository;
    private final BiosRegistrySnapshotRepository registryRepository;
    private final BiosRegistryParser registryParser;
    private final BiosSetupDataParser setupDataParser;
    private final Map<BiosMaterialKind, BiosMaterialStore> stores = new EnumMap<>(BiosMaterialKind.class);

    public BiosCollectionMaterialWriter(BiosRepository biosRepository, BiosRegistrySnapshotRepository registryRepository,
                                        BiosRegistryParser registryParser, BiosSetupDataParser setupDataParser,
                                        List<BiosMaterialStore> stores) {
        this.biosRepository = biosRepository;
        this.registryRepository = registryRepository;
        this.registryParser = registryParser;
        this.setupDataParser = setupDataParser;
        stores.forEach(store -> this.stores.put(store.kind(), store));
    }

    @Override
    public StoreResult store(Long biosId, CollectedMaterials materials) {
        Optional<BoardBIOS> found = biosRepository.findById(biosId).filter(bios -> !bios.isDeleted());
        if (found.isEmpty()) {
            return new Rejected(FIRMWARE_GONE);
        }
        BoardBIOS bios = found.get();
        byte[] registry = materials.registryJson().getBytes(StandardCharsets.UTF_8);
        OptionalInt attributes = countOf(BiosMaterialKind.REGISTRY, registry);
        if (attributes.isEmpty()) {
            return new Rejected(REGISTRY_UNREADABLE);
        }
        OptionalInt pages = countOf(BiosMaterialKind.SETUP_DATA, materials.setupData());
        if (pages.isEmpty()) {
            return new Rejected(SETUP_DATA_UNREADABLE);
        }
        Optional<String> difference = bios.isApproved() ? differenceFromApproved(bios, registry) : Optional.empty();
        if (difference.isPresent()) {
            return new NeedsReview(difference.get());
        }
        stores.get(BiosMaterialKind.REGISTRY).putCapture(bios, captureOf(registry, attributes.getAsInt(), materials));
        stores.get(BiosMaterialKind.SETUP_DATA).putCapture(bios, captureOf(materials.setupData(), pages.getAsInt(), materials));
        return new Stored();
    }

    /** 승인된 펌웨어의 지금 속성 JSON 과 받은 것의 차이. 값으로 같으면 비어 있다. 지금 것을 읽지 못하면 다른 것으로 본다. */
    private Optional<String> differenceFromApproved(BoardBIOS bios, byte[] received) {
        Optional<ParsedRegistry> approved = registryRepository.findByBoardBios_Id(bios.getId())
                .map(BiosRegistrySnapshot::getRegistryJson)
                .flatMap(json -> parsedOf(json.getBytes(StandardCharsets.UTF_8)));
        if (approved.isEmpty()) {
            return Optional.of(APPROVED_UNREADABLE);
        }
        BiosRegistryComparison difference = BiosRegistryComparison.between(approved.get(), parsedOf(received).orElseThrow());
        return difference.none() ? Optional.empty() : Optional.of(APPROVED_DIFFERS + " " + difference.summary());
    }

    /** 파서를 직접 부른다. 트랜잭션이 걸린 빈을 거치면 그 빈의 예외가 수집 주기의 트랜잭션을 롤백 전용으로 만든다. */
    private Optional<ParsedRegistry> parsedOf(byte[] content) {
        try {
            return Optional.of(registryParser.parse(new ByteArrayInputStream(content)));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** 실제 파서로 읽어 항목 수를 센다. 읽지 못하거나 항목이 없으면 비어 있다. */
    private OptionalInt countOf(BiosMaterialKind kind, byte[] content) {
        try {
            int count = kind.inspect(content, registryParser, setupDataParser);
            return count > 0 ? OptionalInt.of(count) : OptionalInt.empty();
        } catch (RuntimeException e) {
            return OptionalInt.empty();
        }
    }

    private static BiosMaterialCapture captureOf(byte[] content, int count, CollectedMaterials materials) {
        return new BiosMaterialCapture(content, count, materials.capturedAt(), materials.bmcIp(), materials.guestServerId());
    }
}
