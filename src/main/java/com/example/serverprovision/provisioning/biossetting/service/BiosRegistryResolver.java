package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.BoardBiosCatalog;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosRegistrySource;
import com.example.serverprovision.provisioning.biossetting.exception.BiosCatalogNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialSummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersionTarget;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.service.BiosSetupLoader;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * "이 보드의 BIOS 자료" 해석(E3-3 R2, S23-2-1). 후보 버전 순서는 목표 → 삭제 안 된 번들 순위 → 자료만 있는 버전의 최근 시각이고,
 * 레지스트리는 후보 중 행이 있는 첫 버전, 메뉴 자료는 같은 버전이 있으면 그것, 없으면 후보 중 첫 버전이다(파서가 XML 에 없는
 * 속성을 견딘다). 편집기 · 상세 · 템플릿 저장 · 할당 판정이 모두 여기를 지나므로 같은 자료를 본다.
 */
@Component
@RequiredArgsConstructor
public class BiosRegistryResolver {

    private final BiosRegistrySnapshotRepository registryRepository;
    private final BiosSetupDataSnapshotRepository setupDataRepository;
    private final BiosRepository biosRepository;
    private final BiosSetupLoader loader;

    /** 할당이 없는 자리(편집기 · 상세 · 템플릿 저장): 목표 = 보드의 순위 1위 활성 번들. */
    @Transactional(readOnly = true)
    public ResolvedBiosRegistry resolve(BoardModel board) {
        return resolve(board, topBundleTarget(board));
    }

    /** 할당 판정: 목표 = 호출자가 정한 판정 버전(S23-2-1 D12). 자료가 없으면 {@link BiosCatalogNotFoundException}. */
    @Transactional(readOnly = true)
    public ResolvedBiosRegistry resolve(BoardModel board, BiosVersionTarget target) {
        List<BiosMaterialSummary> registries = registryRepository.findByBoardModel_IdOrderByCapturedAtDesc(board.getId());
        List<BiosMaterialSummary> setupData = setupDataRepository.findByBoardModel_IdOrderByCapturedAtDesc(board.getId());
        List<BiosVersion> candidates = candidateVersions(board, target, registries, setupData);

        BiosMaterialSummary registry = firstFor(candidates, registries)
                .orElseThrow(() -> new BiosCatalogNotFoundException(board.getModelName()));
        BiosMaterialSummary menu = sameVersion(setupData, registry.getBiosVersion())
                .or(() -> firstFor(candidates, setupData))
                .orElseThrow(() -> new BiosCatalogNotFoundException(board.getModelName()));

        BiosRegistrySnapshot registryRow = registryRepository.findById(registry.getId()).orElseThrow();
        BiosSetupDataSnapshot menuRow = setupDataRepository.findById(menu.getId()).orElseThrow();
        BiosSetupMenu parsed = loader.load(board.getModelName(), registryRow, menuRow);
        BiosRegistrySource source = target.hasVersion() && target.version().equals(registry.getBiosVersion())
                ? BiosRegistrySource.TARGET : BiosRegistrySource.FALLBACK;
        return new ResolvedBiosRegistry(parsed, source, target, registry.getBiosVersion(),
                registryRow.originBadge(), menu.getBiosVersion());
    }

    /** 편집기를 열 수 있는 보드인가 — 레지스트리와 메뉴 자료가 각각 한 벌 이상. 보드 카드 disabled 와 편집기 404 가 함께 본다. */
    @Transactional(readOnly = true)
    public boolean available(BoardModel board) {
        return registryRepository.existsByBoardModel_Id(board.getId())
                && setupDataRepository.existsByBoardModel_Id(board.getId());
    }

    /** 보드의 순위 1위 활성 번들 — 편집기의 목표이고, 판정 버전을 모를 때의 대신이다. */
    @Transactional(readOnly = true)
    public Optional<BiosVersion> topBundleVersion(BoardModel board) {
        return BoardBiosCatalog.latestEnabled(rankedBundles(board)).map(b -> BiosVersion.of(b.getVersion()));
    }

    /** 편집기 기준의 후보 버전 순서 — 메인보드 목록의 자료 표가 이 순서로 행을 그린다(해석과 같은 순서). */
    @Transactional(readOnly = true)
    public List<BiosVersion> orderedVersions(BoardModel board) {
        return candidateVersions(board, topBundleTarget(board),
                registryRepository.findByBoardModel_IdOrderByCapturedAtDesc(board.getId()),
                setupDataRepository.findByBoardModel_IdOrderByCapturedAtDesc(board.getId()));
    }

    /** 삭제 안 된 번들의 버전 — 메인보드 목록의 업로드 버전 제안 목록. */
    @Transactional(readOnly = true)
    public List<BiosVersion> bundleVersions(BoardModel board) {
        return rankedBundles(board).stream().map(b -> BiosVersion.of(b.getVersion())).toList();
    }

    private BiosVersionTarget topBundleTarget(BoardModel board) {
        return BiosVersionTarget.topBundle(topBundleVersion(board).orElse(null));
    }

    private List<BiosVersion> candidateVersions(BoardModel board, BiosVersionTarget target,
                                                List<BiosMaterialSummary> registries,
                                                List<BiosMaterialSummary> setupData) {
        Set<BiosVersion> ordered = new LinkedHashSet<>();
        if (target.hasVersion()) {
            ordered.add(target.version());
        }
        rankedBundles(board).forEach(b -> ordered.add(BiosVersion.of(b.getVersion())));
        latestPerVersion(registries, setupData).entrySet().stream()
                .sorted(Map.Entry.<BiosVersion, LocalDateTime>comparingByValue(Comparator.reverseOrder()))
                .forEach(e -> ordered.add(e.getKey()));
        return List.copyOf(ordered);
    }

    /** 버전마다 두 자료 행 중 늦은 시각 — 자료만 있는 버전의 순서 기준(1차 판정 6). */
    private static Map<BiosVersion, LocalDateTime> latestPerVersion(List<BiosMaterialSummary> registries,
                                                                    List<BiosMaterialSummary> setupData) {
        Map<BiosVersion, LocalDateTime> latest = new LinkedHashMap<>();
        Stream.concat(registries.stream(), setupData.stream())
                .forEach(s -> latest.merge(s.getBiosVersion(), s.getCapturedAt(),
                        (a, b) -> a.isAfter(b) ? a : b));
        return latest;
    }

    private List<BoardBIOS> rankedBundles(BoardModel board) {
        return biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(board.getId());
    }

    private static Optional<BiosMaterialSummary> firstFor(List<BiosVersion> candidates, List<BiosMaterialSummary> rows) {
        return candidates.stream()
                .map(version -> sameVersion(rows, version))
                .flatMap(Optional::stream)
                .findFirst();
    }

    private static Optional<BiosMaterialSummary> sameVersion(List<BiosMaterialSummary> rows, BiosVersion version) {
        return rows.stream().filter(r -> r.getBiosVersion().equals(version)).findFirst();
    }
}
