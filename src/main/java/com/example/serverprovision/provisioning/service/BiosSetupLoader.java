package com.example.serverprovision.provisioning.service;

import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser.ParsedRegistry;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 레지스트리 행 + SetupData 행 → {@link BiosSetupMenu}(S23-2-1, 종전 자료 파일 로더). 두 파서를 조율하고 파싱 실패를
 * 도메인 예외로 감싼다. 자료 행은 불변이고 바꿀 때 새 id 로 들어오므로, 캐시 키를 두 행의 id 로 두면 교체가 자연히 무효화된다.
 */
@Component
@RequiredArgsConstructor
public class BiosSetupLoader {

	private final BiosRegistryParser registryParser;
	private final BiosSetupDataParser setupDataParser;

	private final Map<String, BiosSetupMenu> cache = new ConcurrentHashMap<>();

	public BiosSetupMenu load(String boardKey, BiosRegistrySnapshot registry, BiosSetupDataSnapshot setupData) {
		return cache.computeIfAbsent(keyOf(registry.getId(), setupData.getId()),
				k -> parse(boardKey, registry, setupData));
	}

	/** 두 행으로 메뉴를 만들어 둔 적이 있는가. 행은 불변이라, 만들어 둔 자료는 본문을 다시 읽지 않아도 읽을 수 있는 자료다. */
	public boolean hasLoaded(Long registryId, Long setupDataId) {
		return cache.containsKey(keyOf(registryId, setupDataId));
	}

	private static String keyOf(Long registryId, Long setupDataId) {
		return registryId + ":" + setupDataId;
	}

	private BiosSetupMenu parse(String boardKey, BiosRegistrySnapshot registry, BiosSetupDataSnapshot setupData) {
		try {
			ParsedRegistry parsed = registryParser.parse(
					new ByteArrayInputStream(registry.getRegistryJson().getBytes(StandardCharsets.UTF_8)));
			return setupDataParser.parse(new ByteArrayInputStream(setupData.getContent()), parsed, boardKey);
		} catch (BiosResourceLoadException e) {
			throw e;
		} catch (RuntimeException e) {
			throw new BiosResourceLoadException("BIOS 자료 해석 실패: board=" + boardKey
					+ ", registry=" + registry.getId() + ", setupData=" + setupData.getId(), e);
		}
	}
}
