package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import com.example.serverprovision.provisioning.setting.dto.request.RHELOSSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.ServiceDirectiveRequest;
import com.example.serverprovision.provisioning.setting.dto.request.UbuntuOSSettingRequest;
import com.example.serverprovision.provisioning.setting.enums.ServiceAction;
import com.example.serverprovision.provisioning.setting.exception.DisabledResourceReferenceException;
import com.example.serverprovision.provisioning.setting.exception.InvalidServiceDirectiveException;
import com.example.serverprovision.provisioning.setting.exception.UnsupportedOsInstallTargetException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * U2-3-1 CP4 — OS 설정 1단 검사기: 공통 가드 + 계열 위임(현재 RHEL family 는 no-op).
 */
@ExtendWith(MockitoExtension.class)
class OSSettingReferenceInspectorTest {

    private static final com.example.serverprovision.provisioning.setting.service.reference.ProcessValidationContext CTX =
            new com.example.serverprovision.provisioning.setting.service.reference.ProcessValidationContext(java.util.List.of());

    @Mock OSMetadataRepository osMetadataRepository;

    private OSSettingReferenceInspector build() {
        return new OSSettingReferenceInspector(
                new OsMetadataReferenceChecker(osMetadataRepository),
                List.of(new RHELOSSettingFamilyInspector(), new UbuntuOSSettingFamilyInspector()));
    }

    @Test
    @DisplayName("공통 — disabled OS 409 · deprecated 서술")
    void commonGuardAndDescribe() {
        OSSettingReferenceInspector inspector = build();
        OSMetadata disabled = Mockito.mock(OSMetadata.class);
        given(disabled.isEnabled()).willReturn(false);
        Mockito.lenient().when(disabled.getOsName()).thenReturn(OSName.ROCKY_LINUX);
        Mockito.lenient().when(disabled.getOsVersion()).thenReturn("8.10");
        given(osMetadataRepository.findByIdAndIsDeletedFalse(2L)).willReturn(Optional.of(disabled));

        assertThatThrownBy(() -> inspector.validateReferences(
                new RHELOSSettingRequest(2L, "enforcing", List.of(), List.of(), List.of()), CTX))
                .isInstanceOf(DisabledResourceReferenceException.class);

        OSMetadata deprecated = Mockito.mock(OSMetadata.class);
        given(deprecated.isDeprecated()).willReturn(true);
        given(deprecated.getOsName()).willReturn(OSName.ROCKY_LINUX);
        given(deprecated.getOsVersion()).willReturn("8.10");
        given(osMetadataRepository.findByIdAndIsDeletedFalse(3L)).willReturn(Optional.of(deprecated));
        assertThat(inspector.describeDeprecatedReferences(
                new RHELOSSettingRequest(3L, "enforcing", List.of(), List.of(), List.of())))
                .containsExactly("Rocky Linux 8.10");
    }

    private void enabledOs(long id, OSName name, String version) {
        OSMetadata os = Mockito.mock(OSMetadata.class);
        Mockito.lenient().when(os.isEnabled()).thenReturn(true);
        Mockito.lenient().when(os.getOsName()).thenReturn(name);
        Mockito.lenient().when(os.getOsVersion()).thenReturn(version);
        given(osMetadataRepository.findByIdAndIsDeletedFalse(id)).willReturn(Optional.of(os));
    }

    @Test
    @DisplayName("교차 검증 CV-4 — 판별자와 OS 계열이 다르면 OS 설치와 같은 400(RHEL 판별자 + Ubuntu OS, Ubuntu 판별자 + Rocky OS)")
    void familyMismatch_rejected() {
        OSSettingReferenceInspector inspector = build();
        enabledOs(5L, OSName.UBUNTU_24_04, "24.04.1");
        enabledOs(6L, OSName.ROCKY_LINUX_9, "9.5");

        assertThatThrownBy(() -> inspector.validateReferences(
                new RHELOSSettingRequest(5L, "enforcing", List.of(), List.of(), List.of()), CTX))
                .isInstanceOf(UnsupportedOsInstallTargetException.class)
                .hasMessage(OsInstallTargetPolicy.FAMILY_MISMATCH_REASON);
        assertThatThrownBy(() -> inspector.validateReferences(
                new UbuntuOSSettingRequest(6L, List.of(), List.of("htop"), List.of()), CTX))
                .isInstanceOf(UnsupportedOsInstallTargetException.class)
                .hasMessage(OsInstallTargetPolicy.FAMILY_MISMATCH_REASON);
    }

    @Test
    @DisplayName("교차 검증 CV-4 · CV-5 — 계열이 맞으면 통과, 같은 서비스에 지시가 둘(켜기와 끄기)이면 400 services")
    void matchingFamily_passes_duplicateServiceRejected() {
        OSSettingReferenceInspector inspector = build();
        enabledOs(5L, OSName.UBUNTU_24_04, "24.04.1");
        enabledOs(6L, OSName.ROCKY_LINUX_9, "9.5");

        inspector.validateReferences(new RHELOSSettingRequest(6L, "enforcing",
                List.of(new ServiceDirectiveRequest("sshd", ServiceAction.ENABLE)), List.of(), List.of()), CTX);
        assertThatThrownBy(() -> inspector.validateReferences(new UbuntuOSSettingRequest(5L, List.of(
                new ServiceDirectiveRequest("ssh", ServiceAction.ENABLE),
                new ServiceDirectiveRequest("ssh", ServiceAction.DISABLE)), List.of(), List.of()), CTX))
                .isInstanceOf(InvalidServiceDirectiveException.class)
                .satisfies(e -> assertThat(((InvalidServiceDirectiveException) e).fieldName()).isEqualTo("services"));
    }
}
