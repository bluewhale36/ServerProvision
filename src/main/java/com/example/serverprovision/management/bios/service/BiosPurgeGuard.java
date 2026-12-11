package com.example.serverprovision.management.bios.service;

import com.example.serverprovision.global.lifecycle.PurgeBlockers;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.management.bios.exception.IllegalBiosStateException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * "이 BIOS 펌웨어의 기록을 지워도 되나" 의 판정 한 곳. BIOS 행이 지워지는 세 길(휴지통의 영구 삭제, 유령 기록 정리,
 * 강제 정리)의 서버 가드와 버튼의 비활성 사유가 같은 문장을 쓴다. 막는 참조는 {@code PurgeBlocker} 구현이 알려 준다.
 */
@Component
@RequiredArgsConstructor
public class BiosPurgeGuard {

	private final PurgeBlockers purgeBlockers;

	/** 막는 사유 문장. 지워도 되면 {@code null} 이다. */
	@Transactional(readOnly = true)
	public String reasonFor(Long biosId) {
		List<String> remaining = purgeBlockers.remainingReferences(ResourceType.BIOS_BUNDLE, biosId);
		return remaining.isEmpty()
				? null
				: "이 BIOS 펌웨어를 참조하는 다음 항목이 남아 있어 영구 삭제할 수 없습니다: " + String.join(", ", remaining) + ".";
	}

	/** 서버 가드. 화면이 버튼을 먼저 막으므로 주소를 직접 넣은 요청과 동시 조작에서만 닿는다. */
	public void assertPurgeable(Long biosId) {
		String reason = reasonFor(biosId);
		if (reason != null) {
			throw new IllegalBiosStateException(reason);
		}
	}
}
