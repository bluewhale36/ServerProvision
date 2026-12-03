package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

/** BIOS 펌웨어의 영구 삭제를 막는 BIOS 세팅 템플릿. 기준으로 삼은 것과 호환으로 둔 것을 함께 센다. */
@ExtendWith(MockitoExtension.class)
class BiosSettingTemplateFirmwareReferenceTest {

    @Mock BiosSettingTemplateRepository repository;
    @InjectMocks BiosSettingTemplateFirmwareReference reference;

    @Test
    @DisplayName("BIOS 펌웨어의 영구 삭제를 막는 참조다")
    void guardsBiosFirmware() {
        assertThat(reference.guards()).isEqualTo(ResourceType.BIOS_BUNDLE);
    }

    @Test
    @DisplayName("기준으로 삼은 템플릿과 호환으로 둔 템플릿의 수를 더해 적는다")
    void countsBaseAndCompatible() {
        given(repository.countByBaseBios_Id(11L)).willReturn(1L);
        given(repository.countByCompatibleFirmwares_Id(11L)).willReturn(2L);

        assertThat(reference.remainingReference(11L)).isEqualTo("BIOS 세팅 템플릿 3 개");
    }

    @Test
    @DisplayName("호환으로만 쓰여도 막는다")
    void compatibleOnly_stillBlocks() {
        given(repository.countByBaseBios_Id(12L)).willReturn(0L);
        given(repository.countByCompatibleFirmwares_Id(12L)).willReturn(1L);

        assertThat(reference.remainingReference(12L)).isEqualTo("BIOS 세팅 템플릿 1 개");
    }

    @Test
    @DisplayName("어느 템플릿도 쓰지 않으면 null 이다")
    void unused_isNull() {
        given(repository.countByBaseBios_Id(13L)).willReturn(0L);
        given(repository.countByCompatibleFirmwares_Id(13L)).willReturn(0L);

        assertThat(reference.remainingReference(13L)).isNull();
    }
}
