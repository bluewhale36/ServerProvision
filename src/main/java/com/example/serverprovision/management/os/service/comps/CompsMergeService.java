package com.example.serverprovision.management.os.service.comps;

import com.example.serverprovision.management.os.entity.ISO;
import com.example.serverprovision.management.os.entity.OSEnvironment;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.entity.OSPackageGroup;
import com.example.serverprovision.management.os.exception.ISONotFoundException;
import com.example.serverprovision.management.os.exception.OSMetadataNotFoundException;
import com.example.serverprovision.management.os.repository.ISORepository;
import com.example.serverprovision.management.os.repository.OSEnvironmentRepository;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.management.os.repository.OSPackageGroupRepository;
import com.example.serverprovision.management.os.service.comps.extractor.CompsExtractionResult;
import com.example.serverprovision.management.os.service.comps.extractor.CompsExtractionResult.EnvironmentData;
import com.example.serverprovision.management.os.service.comps.extractor.CompsExtractionResult.GroupData;
import com.example.serverprovision.management.os.vo.EnvironmentCode;
import com.example.serverprovision.management.os.vo.PackageGroupCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 추출 결과를 DB 에 병합 저장하는 전용 트랜잭션 서비스.
 * {@link CompsExtractionService} 의 {@code @Async} 파이프라인과 분리된 이유는 self-invocation 에서는
 * Spring 의 {@code @Transactional} 프록시가 적용되지 않기 때문이다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompsMergeService {

	private final OSMetadataRepository osMetadataRepository;
	private final ISORepository isoRepository;
	private final OSEnvironmentRepository envRepository;
	private final OSPackageGroupRepository grpRepository;

	/**
	 * 환경·그룹 upsert → 환경↔그룹 N:M 재구성 → ISO 제공 관계 재구성 순으로 반영한다.
	 * 이전과 동일한 관계가 유지되는 경우 DELETE+INSERT 가 발생하지 않도록 Set 비교로 변경점만 교체한다.
	 */
	@Transactional
	public void mergeAndSave(Long osMetadataId, Long isoId, CompsExtractionResult result) {
		OSMetadata osMetadata = osMetadataRepository.findById(osMetadataId)
				.orElseThrow(() -> new OSMetadataNotFoundException(osMetadataId));
		ISO iso = isoRepository.findById(isoId)
				.orElseThrow(() -> new ISONotFoundException(osMetadataId, isoId));

		// 1) 환경 upsert (추출 순서 보존)
		List<OSEnvironment> savedEnvs = new ArrayList<>();
		for (EnvironmentData d : result.environments()) {
			OSEnvironment env = envRepository
					.findByOsMetadata_IdAndEnvironmentCode_Value(osMetadataId, d.environmentCode())
					.orElseGet(() -> envRepository.save(OSEnvironment.builder()
																.osMetadata(osMetadata)
																.environmentCode(EnvironmentCode.of(d.environmentCode()))
																.displayName(d.displayName())
																.description(d.description())
																.isDefault(d.isDefault())
																.build()));
			env.update(d.displayName(), d.description(), d.isDefault());
			savedEnvs.add(env);
		}

		// 2) 그룹 upsert (추출 순서 보존). 코드 → 엔티티 맵도 3) 에서 재사용.
		Map<String, OSPackageGroup> savedGroupsByCode = new LinkedHashMap<>();
		for (GroupData g : result.allGroups().values()) {
			OSPackageGroup grp = grpRepository
					.findByOsMetadata_IdAndGroupCode_Value(osMetadataId, g.groupCode())
					.orElseGet(() -> grpRepository.save(OSPackageGroup.builder()
																.osMetadata(osMetadata)
																.groupCode(PackageGroupCode.of(g.groupCode()))
																.displayName(g.displayName())
																.description(g.description())
																.isDefault(g.isDefault())
																.isUserVisible(g.userVisible())
																.build()));
			grp.update(g.displayName(), g.description(), g.isDefault(), g.userVisible());
			savedGroupsByCode.put(g.groupCode(), grp);
		}

		// 3) 환경↔그룹 관계 — 이번 추출에 등장한 환경만 대상. 다른 ISO 제공 환경의 관계는 건드리지 않는다.
		for (int i = 0; i < savedEnvs.size(); i++) {
			OSEnvironment env = savedEnvs.get(i);
			EnvironmentData d = result.environments().get(i);

			List<OSPackageGroup> newGroups = resolveGroups(d.groupCodes(), savedGroupsByCode);
			if (!sameIds(newGroups, env.getGroups())) {
				env.replaceGroups(newGroups);
			}
			// 늘 깔리는 그룹(grouplist)도 같은 방식으로 맞춘다(U13 추가 수정). 정의서 선택지가 이 목록을 뺀다.
			List<OSPackageGroup> newMandatory = resolveGroups(d.mandatoryGroupCodes(), savedGroupsByCode);
			if (!sameIds(newMandatory, env.getMandatoryGroups())) {
				env.replaceMandatoryGroups(newMandatory);
			}
		}

		// 4) ISO 제공 관계 — 이번에 ISO 가 "담고 있다고 밝힌" 환경/그룹 전체로 교체.
		List<OSPackageGroup> allProvided = new ArrayList<>(savedGroupsByCode.values());
		Set<Long> newEnvIds = savedEnvs.stream().map(OSEnvironment::getId).collect(Collectors.toSet());
		Set<Long> newGrpIds = allProvided.stream().map(OSPackageGroup::getId).collect(Collectors.toSet());
		Set<Long> oldEnvIds = iso.getProvidedEnvironments().stream().map(OSEnvironment::getId).collect(Collectors.toSet());
		Set<Long> oldGrpIds = iso.getProvidedPackageGroups().stream().map(OSPackageGroup::getId).collect(Collectors.toSet());

		if (!newEnvIds.equals(oldEnvIds) || !newGrpIds.equals(oldGrpIds)) {
			iso.replaceProvisions(savedEnvs, allProvided);
		}

		// 모든 merge 가 정상 종료된 시점에만 완료 타임스탬프를 찍는다.
		// 이 줄에 도달하지 못하고 예외로 중단되면 extractedAt 은 null 로 유지되어 재추출이 가능하다.
		iso.markExtracted();

		log.info(
				"[CompsMergeService] 병합 완료. osMetadataId={}, isoId={}, envs={}, groups={}",
				osMetadataId, isoId, savedEnvs.size(), allProvided.size()
		);
	}

	private static List<OSPackageGroup> resolveGroups(List<String> codes, Map<String, OSPackageGroup> groupsByCode) {
		return codes.stream().map(groupsByCode::get).filter(Objects::nonNull).toList();
	}

	private static boolean sameIds(List<OSPackageGroup> left, List<OSPackageGroup> right) {
		return idsOf(left).equals(idsOf(right));
	}

	private static Set<Long> idsOf(List<OSPackageGroup> groups) {
		return groups.stream().map(OSPackageGroup::getId).collect(Collectors.toSet());
	}
}
