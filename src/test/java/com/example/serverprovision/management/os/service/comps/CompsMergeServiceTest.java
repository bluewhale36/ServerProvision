package com.example.serverprovision.management.os.service.comps;

import com.example.serverprovision.management.os.entity.ISO;
import com.example.serverprovision.management.os.entity.OSEnvironment;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.entity.OSPackageGroup;
import com.example.serverprovision.management.os.repository.ISORepository;
import com.example.serverprovision.management.os.repository.OSEnvironmentRepository;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.management.os.repository.OSPackageGroupRepository;
import com.example.serverprovision.management.os.service.comps.extractor.CompsExtractionResult;
import com.example.serverprovision.management.os.service.comps.extractor.CompsExtractionResult.EnvironmentData;
import com.example.serverprovision.management.os.service.comps.extractor.CompsExtractionResult.GroupData;
import com.example.serverprovision.management.os.vo.EnvironmentCode;
import com.example.serverprovision.management.os.vo.PackageGroupCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

/** U13 — 재추출이 그룹의 사용자 표시 값과 환경의 늘 깔리는 그룹(grouplist)을 기존 행에 갱신한다. */
@ExtendWith(MockitoExtension.class)
class CompsMergeServiceTest {

    private static final long OS_ID = 1L;
    private static final long ISO_ID = 7L;

    @Mock OSMetadataRepository osMetadataRepository;
    @Mock ISORepository isoRepository;
    @Mock OSEnvironmentRepository envRepository;
    @Mock OSPackageGroupRepository grpRepository;
    @InjectMocks CompsMergeService service;

    private final Map<String, OSPackageGroup> groups = new LinkedHashMap<>();
    private OSEnvironment minimal;
    private ISO iso;

    @BeforeEach
    void setUp() {
        OSMetadata os = Mockito.mock(OSMetadata.class);
        given(osMetadataRepository.findById(OS_ID)).willReturn(Optional.of(os));
        iso = Mockito.mock(ISO.class);
        given(isoRepository.findById(ISO_ID)).willReturn(Optional.of(iso));
        // 재추출 전의 저장 상태: 그룹은 모두 숨김(새 열 기본값), 환경의 그룹은 grouplist 와 optionlist 를 합친 것, 늘 깔리는 그룹은 없음
        groups.put("core", storedGroup(11L, "core"));
        groups.put("standard", storedGroup(12L, "standard"));
        groups.put("development", storedGroup(13L, "development"));
        minimal = OSEnvironment.builder().id(21L).environmentCode(EnvironmentCode.of("^minimal-environment"))
                .displayName("Minimal Install").groups(new ArrayList<>(List.of(groups.get("core"), groups.get("standard"))))
                .build();
        given(envRepository.findByOsMetadata_IdAndEnvironmentCode_Value(anyLong(), anyString()))
                .willReturn(Optional.of(minimal));
        given(grpRepository.findByOsMetadata_IdAndGroupCode_Value(anyLong(), anyString()))
                .willAnswer(inv -> Optional.ofNullable(groups.get(inv.<String>getArgument(1))));
    }

    private static OSPackageGroup storedGroup(long id, String code) {
        return OSPackageGroup.builder().id(id).groupCode(PackageGroupCode.of(code)).displayName(code).build();
    }

    private static CompsExtractionResult extracted() {
        Map<String, GroupData> all = new LinkedHashMap<>();
        all.put("core", new GroupData("core", "Core", null, false, false));
        all.put("standard", new GroupData("standard", "Standard", null, false, true));
        all.put("development", new GroupData("development", "Development Tools", null, false, true));
        EnvironmentData env = new EnvironmentData("^minimal-environment", "Minimal Install", null, true,
                List.of("core", "standard"), List.of("core"));
        return new CompsExtractionResult(List.of(env), all);
    }

    @Test
    @DisplayName("재추출: 그룹 id 는 그대로, 사용자 표시 값과 늘 깔리는 그룹이 들어오고 환경의 그룹 목록은 그대로")
    void reextraction_fillsUserVisibleAndMandatory() {
        service.mergeAndSave(OS_ID, ISO_ID, extracted());

        assertThat(groups.get("core").isUserVisible()).isFalse();
        assertThat(groups.get("standard").isUserVisible()).isTrue();
        assertThat(groups.get("development").isUserVisible()).isTrue();
        assertThat(minimal.getGroups()).extracting(OSPackageGroup::getId).containsExactly(11L, 12L);
        assertThat(minimal.getMandatoryGroups()).extracting(OSPackageGroup::getId).containsExactly(11L);
        Mockito.verify(iso).markExtracted();
    }

    @Test
    @DisplayName("다른 ISO 의 comps 에서 늘 깔리는 그룹이 달라지면 마지막 추출의 것으로 바뀐다(OS 단위 관계, U13 O-2 와 같은 모델)")
    void changedMandatory_replaced() {
        service.mergeAndSave(OS_ID, ISO_ID, extracted());
        Map<String, GroupData> all = new LinkedHashMap<>(extracted().allGroups());
        EnvironmentData widened = new EnvironmentData("^minimal-environment", "Minimal Install", null, true,
                List.of("core", "standard"), List.of("core", "standard"));

        service.mergeAndSave(OS_ID, ISO_ID, new CompsExtractionResult(List.of(widened), all));

        assertThat(minimal.getMandatoryGroups()).extracting(OSPackageGroup::getId).containsExactly(11L, 12L);
    }
}
