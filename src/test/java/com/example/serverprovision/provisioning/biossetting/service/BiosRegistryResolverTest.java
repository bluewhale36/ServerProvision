package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin.CAPTURED;
import static com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin.UPLOADED;
import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.capturedRegistry;
import static com.example.serverprovision.support.BiosMaterialFixtures.summary;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedRegistry;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedSetupData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * S23-2-1 — 해석 규칙(plan 데모 프리셋과 같은 기대값): 후보 순서 목표 → 번들 순위 → 최근 시각, 레지스트리는 후보 중 첫 버전,
 * 메뉴 자료는 같은 버전 우선. 배지와 할당 사유가 목표 근거(1위 번들 · 판정 버전 · 미상)를 밝힌다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosRegistryResolverTest {

    @Mock BiosRegistrySnapshotRepository registryRepository;
    @Mock BiosSetupDataSnapshotRepository setupDataRepository;
    @Mock BiosRepository biosRepository;
    @Mock BiosSetupLoader loader;

    private final BoardModel board = mock(BoardModel.class);
    private final List<BiosMaterialSummary> registries = new ArrayList<>();
    private final List<BiosMaterialSummary> menus = new ArrayList<>();
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        given(board.getId()).willReturn(5L);
        given(board.getModelName()).willReturn("MS73-HB1");
        given(registryRepository.findByBoardModel_IdOrderByCapturedAtDesc(5L)).willReturn(registries);
        given(setupDataRepository.findByBoardModel_IdOrderByCapturedAtDesc(5L)).willReturn(menus);
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(5L)).willReturn(List.of());
        given(loader.load(anyString(), any(), any())).willReturn(mock(BiosSetupMenu.class));
    }

    private BiosRegistryResolver resolver() {
        return new BiosRegistryResolver(registryRepository, setupDataRepository, biosRepository, loader);
    }

    private void bundles(BoardBIOS... ranked) {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(5L)).willReturn(List.of(ranked));
    }

    private static BoardBIOS bundle(String version, boolean enabled) {
        BoardBIOS bios = mock(BoardBIOS.class);
        given(bios.getVersion()).willReturn(version);
        given(bios.isEnabled()).willReturn(enabled);
        given(bios.isDeleted()).willReturn(false);
        return bios;
    }

    private void registry(String version, BiosMaterialOrigin origin, LocalDateTime at) {
        long id = nextId++;
        registries.add(summary(id, version, origin, at));
        given(registryRepository.findById(id)).willReturn(Optional.of(origin == CAPTURED
                ? capturedRegistry(id, board, version, "{}") : uploadedRegistry(id, board, version, "{}")));
    }

    private void menu(String version, LocalDateTime at) {
        long id = nextId++;
        menus.add(summary(id, version, UPLOADED, at));
        given(setupDataRepository.findById(id)).willReturn(Optional.of(uploadedSetupData(id, board, version)));
    }

    @Test
    @DisplayName("① 배포 직후: 자료 없음 — 편집 불가, 해석은 404 예외")
    void noMaterials_unavailable() {
        bundles(bundle("F44", true));
        assertThat(resolver().available(board)).isFalse();
        assertThatThrownBy(() -> resolver().resolve(board)).isInstanceOf(BiosCatalogNotFoundException.class);
    }

    @Test
    @DisplayName("② 기존 자료 이관: 1위 번들 F44 의 업로드본 두 벌 — 목표 그대로, 배지 \"F44, 2026-11-21 업로드\"")
    void targetUploaded() {
        bundles(bundle("F44", true));
        registry("F44", UPLOADED, AT);
        menu("F44", AT);
        given(registryRepository.existsByBoardModel_Id(5L)).willReturn(true);
        given(setupDataRepository.existsByBoardModel_Id(5L)).willReturn(true);

        ResolvedBiosRegistry resolved = resolver().resolve(board);

        assertThat(resolver().available(board)).isTrue();
        assertThat(resolved.source()).isEqualTo(BiosRegistrySource.TARGET);
        assertThat(resolved.label()).isEqualTo("F44, 2026-11-21 업로드");
    }

    @Test
    @DisplayName("③ 새 번들 F46 을 1위로, 자료 없음 — F44 로 대신, 배지 \"F44(목표 F46 자료 없음)\"")
    void newTopBundleWithoutMaterials_fallsBack() {
        bundles(bundle("F46", true), bundle("F44", true));
        registry("F44", UPLOADED, AT);
        menu("F44", AT);

        ResolvedBiosRegistry resolved = resolver().resolve(board);

        assertThat(resolved.source()).isEqualTo(BiosRegistrySource.FALLBACK);
        assertThat(resolved.registryVersion()).isEqualTo(BiosVersion.of("F44"));
        assertThat(resolved.label()).isEqualTo("F44(목표 F46 자료 없음)");
    }

    @Test
    @DisplayName("④ F46 레지스트리만 채집, 메뉴 자료는 F44 — 배지에 \"메뉴 자료 F44\" 를 덧붙인다")
    void setupDataFromOtherVersion_isNamed() {
        bundles(bundle("F46", true), bundle("F44", true));
        registry("F46", CAPTURED, AT.plusDays(1));
        registry("F44", UPLOADED, AT);
        menu("F44", AT);

        ResolvedBiosRegistry resolved = resolver().resolve(board);

        assertThat(resolved.label()).isEqualTo("F46, 2026-11-21 채집, 10.0.0.15, 메뉴 자료 F44");
        assertThat(resolved.setupDataVersion()).isEqualTo(BiosVersion.of("F44"));
    }

    @Test
    @DisplayName("1위 번들이 없으면(모두 비활성) 배지 \"F44(목표 번들 없음)\"")
    void noTopBundle() {
        bundles(bundle("F44", false));
        registry("F44", UPLOADED, AT);
        menu("F44", AT);

        assertThat(resolver().resolve(board).label()).isEqualTo("F44(목표 번들 없음)");
    }

    @Test
    @DisplayName("후보 순서: 1위 활성 번들 → 삭제 안 된 번들 순위(비활성 포함) → 자료만 있는 버전의 최근 시각(두 자료 중 늦은 것)")
    void candidateOrder() {
        bundles(bundle("F45", false), bundle("F44", true));
        registry("F10", UPLOADED, AT.minusDays(5));
        menu("F10", AT.plusDays(3));          // F10 의 늦은 시각 = +3 일
        registry("F20", UPLOADED, AT.plusDays(1));

        assertThat(resolver().orderedVersions(board)).extracting(BiosVersion::value)
                .containsExactly("F44", "F45", "F10", "F20");
    }

    @Test
    @DisplayName("⑥ 할당 판정 D12: 1위 F31 보드에 F30 지정 정의서 — 판정 버전 F30 의 레지스트리로 대조")
    void expectedVersion_overridesTopBundle() {
        bundles(bundle("F31", true), bundle("F30", true));
        registry("F31", UPLOADED, AT);
        registry("F30", UPLOADED, AT);
        menu("F30", AT);

        ResolvedBiosRegistry resolved = resolver().resolve(board, BiosVersionTarget.expected(BiosVersion.of("F30")));

        assertThat(resolved.source()).isEqualTo(BiosRegistrySource.TARGET);
        assertThat(resolved.registryVersion()).isEqualTo(BiosVersion.of("F30"));
        assertThat(resolved.reasonLabel()).isEqualTo("F30, 2026-11-21 업로드");
    }

    @Test
    @DisplayName("판정 버전의 자료가 없으면 할당 사유 \"목표 F30 자료 없음, F31 기준\"")
    void expectedVersionMissing_reasonNamesBasis() {
        bundles(bundle("F31", true), bundle("F30", true));
        registry("F31", UPLOADED, AT);
        menu("F31", AT);

        ResolvedBiosRegistry resolved = resolver().resolve(board, BiosVersionTarget.expected(BiosVersion.of("F30")));

        assertThat(resolved.reasonLabel()).isEqualTo("목표 F30 자료 없음, F31 기준");
    }

    @Test
    @DisplayName("판정 버전 미상(2차 판정 1): 1위 번들로 대신 — 자료가 있으면 \"판정 버전 미상, 1위 번들 F31 기준\"")
    void unknownExpected_usesTopBundle() {
        bundles(bundle("F31", true));
        registry("F31", UPLOADED, AT);
        menu("F31", AT);

        ResolvedBiosRegistry resolved = resolver().resolve(board, BiosVersionTarget.unknown(BiosVersion.of("F31")));

        assertThat(resolved.reasonLabel()).isEqualTo("판정 버전 미상, 1위 번들 F31 기준");
        assertThat(resolved.label()).isEqualTo("F31(판정 버전 미상, 1위 번들 F31 기준)");
    }

    @Test
    @DisplayName("판정 버전 미상이고 1위 번들 자료도 없으면 \"판정 버전 미상, 1위 번들 F31 자료 없음, F30 기준\"")
    void unknownExpected_topBundleMissing() {
        bundles(bundle("F31", true), bundle("F30", true));
        registry("F30", UPLOADED, AT);
        menu("F30", AT);

        ResolvedBiosRegistry resolved = resolver().resolve(board, BiosVersionTarget.unknown(BiosVersion.of("F31")));

        assertThat(resolved.reasonLabel()).isEqualTo("판정 버전 미상, 1위 번들 F31 자료 없음, F30 기준");
    }

    @Test
    @DisplayName("레지스트리만 있고 메뉴 자료가 없으면 편집 불가(구멍 B 소멸) · 해석은 404")
    void registryWithoutSetupData_unavailable() {
        registry("F44", CAPTURED, AT);
        given(registryRepository.existsByBoardModel_Id(5L)).willReturn(true);
        given(setupDataRepository.existsByBoardModel_Id(5L)).willReturn(false);

        assertThat(resolver().available(board)).isFalse();
        assertThatThrownBy(() -> resolver().resolve(board)).isInstanceOf(BiosCatalogNotFoundException.class);
    }
}
