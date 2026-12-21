package com.example.serverprovision.management.os.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** U13 — 정의서 선택지와 저장 검증이 함께 쓰는 ISO.selectableGroupIds. */
class IsoSelectableGroupsTest {

    private static OSPackageGroup group(long id, boolean userVisible) {
        OSPackageGroup g = Mockito.mock(OSPackageGroup.class);
        Mockito.lenient().when(g.getId()).thenReturn(id);
        Mockito.lenient().when(g.isUserVisible()).thenReturn(userVisible);
        return g;
    }

    @Test
    @DisplayName("(환경 그룹 ∪ 사용자 표시 그룹) ∩ ISO 제공 − 늘 깔리는 그룹: 환경 그룹이 먼저, 제공 밖 · 숨은 그룹 · 늘 깔리는 그룹은 빠진다")
    void selectable() {
        OSPackageGroup core = group(1, false);       // 환경 grouplist, 숨김
        OSPackageGroup standard = group(2, true);    // 환경 optionlist
        OSPackageGroup notProvided = group(3, true); // 환경에 있으나 이 ISO 가 제공하지 않음
        OSPackageGroup development = group(4, true); // 환경 밖, 사용자 표시
        OSPackageGroup conflicts = group(5, false);  // 환경 밖, 숨김
        OSEnvironment env = Mockito.mock(OSEnvironment.class);
        Mockito.when(env.getGroups()).thenReturn(List.of(core, standard, notProvided));
        Mockito.when(env.getMandatoryGroups()).thenReturn(List.of(core));
        ISO iso = Mockito.mock(ISO.class);
        Mockito.when(iso.getProvidedPackageGroups()).thenReturn(List.of(core, standard, development, conflicts));
        Mockito.when(iso.selectableGroupIds(env)).thenCallRealMethod();

        assertThat(iso.selectableGroupIds(env)).containsExactly(2L, 4L);
    }

    @Test
    @DisplayName("U13 추가 수정: 사용자 표시 그룹이라도 그 환경에 늘 깔리면 선택지에서 빠진다(설치 프로그램과 같다)")
    void userVisibleButMandatory() {
        OSPackageGroup core = group(1, false);
        OSPackageGroup standard = group(2, true);    // 환경 grouplist 이면서 사용자 표시
        OSPackageGroup monitoring = group(3, true);  // 환경 optionlist
        OSEnvironment env = Mockito.mock(OSEnvironment.class);
        Mockito.when(env.getGroups()).thenReturn(List.of(core, standard, monitoring));
        Mockito.when(env.getMandatoryGroups()).thenReturn(List.of(core, standard));
        ISO iso = Mockito.mock(ISO.class);
        Mockito.when(iso.getProvidedPackageGroups()).thenReturn(List.of(core, standard, monitoring));
        Mockito.when(iso.selectableGroupIds(env)).thenCallRealMethod();

        assertThat(iso.selectableGroupIds(env)).containsExactly(3L);
    }

    @Test
    @DisplayName("재추출 전(모든 그룹이 숨김, 늘 깔리는 그룹 표가 비어 있음)에는 지금과 같은 선택지(환경 그룹 ∩ 제공)")
    void beforeReextraction() {
        OSPackageGroup core = group(1, false);
        OSPackageGroup standard = group(2, false);
        OSPackageGroup development = group(4, false);
        OSEnvironment env = Mockito.mock(OSEnvironment.class);
        Mockito.when(env.getGroups()).thenReturn(List.of(core, standard));
        ISO iso = Mockito.mock(ISO.class);
        Mockito.when(iso.getProvidedPackageGroups()).thenReturn(List.of(core, standard, development));
        Mockito.when(iso.selectableGroupIds(env)).thenCallRealMethod();

        assertThat(iso.selectableGroupIds(env)).containsExactly(1L, 2L);
    }
}
