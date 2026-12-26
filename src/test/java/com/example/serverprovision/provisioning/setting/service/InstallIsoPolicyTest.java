package com.example.serverprovision.provisioning.setting.service;

import com.example.serverprovision.execution.engine.osinstall.InstallBlockReason.Moment;
import com.example.serverprovision.execution.engine.osinstall.InstallResolution;
import com.example.serverprovision.management.os.entity.ISO;
import com.example.serverprovision.management.os.repository.ISORepository;
import com.example.serverprovision.provisioning.setting.dto.request.LinuxInstallationRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 설치 ISO 를 쓸 수 없는 까닭과 그 문장을 고정한다(HF72). 개시한 뒤에는 할 수 없는 재할당을 시키지 않는다. */
class InstallIsoPolicyTest {

    private final ISORepository isos = mock(ISORepository.class);
    private final InstallIsoPolicy policy = new InstallIsoPolicy(isos);

    @Test
    @DisplayName("활성이고 휴지통에 없으면 막지 않는다")
    void usable() {
        stored(true, false);
        assertThat(sentence(7L, Moment.BEFORE_START)).isEmpty();
        assertThat(sentence(7L, Moment.STARTED)).isEmpty();
    }

    @Test
    @DisplayName("비활성: 개시 전과 뒤의 할 일이 같다")
    void disabled() {
        stored(false, false);
        String expected = "정의서의 설치 ISO(rocky.iso)가 비활성 상태입니다. ISO 를 활성화해야 합니다.";
        assertThat(sentence(7L, Moment.BEFORE_START)).contains(expected);
        assertThat(sentence(7L, Moment.STARTED)).contains(expected);
    }

    @Test
    @DisplayName("휴지통: 비활성이기도 하면 휴지통을 말한다. 복구가 먼저 할 일이다")
    void inTrash() {
        stored(false, true);
        assertThat(sentence(7L, Moment.BEFORE_START))
                .contains("정의서의 설치 ISO(rocky.iso)가 휴지통에 있습니다. ISO 를 복구하거나 다른 ISO 를 고른 정의서로 재할당해야 합니다.");
        assertThat(sentence(7L, Moment.STARTED)).contains("정의서의 설치 ISO(rocky.iso)가 휴지통에 있습니다. ISO 를 복구해야 합니다.");
    }

    @Test
    @DisplayName("영구 삭제되어 없음")
    void missing() {
        given(isos.findById(7L)).willReturn(Optional.empty());
        assertThat(sentence(7L, Moment.BEFORE_START))
                .contains("정의서의 설치 ISO 를 찾을 수 없습니다. 다른 ISO 를 고른 정의서로 재할당해야 합니다.");
        assertThat(sentence(7L, Moment.STARTED))
                .contains("정의서의 설치 ISO 를 찾을 수 없습니다. 서버를 회수하고 다른 ISO 를 고른 정의서로 다시 투입해야 합니다.");
    }

    @Test
    @DisplayName("ISO 를 고르지 않은 옛 정의서")
    void notSelected() {
        assertThat(sentence(null, Moment.BEFORE_START))
                .contains("정의서에 설치 ISO 가 지정되지 않았습니다. 정의서에서 ISO 를 고른 뒤 다시 할당해야 합니다.");
        assertThat(sentence(null, Moment.STARTED))
                .contains("정의서에 설치 ISO 가 지정되지 않았습니다. 서버를 회수하고 ISO 를 고른 정의서로 다시 투입해야 합니다.");
    }

    private void stored(boolean enabled, boolean deleted) {
        given(isos.findById(7L)).willReturn(Optional.of(ISO.builder().id(7L).name("rocky.iso").isoPath("/isos/rocky.iso")
                .isEnabled(enabled).isDeleted(deleted).build()));
    }

    private Optional<String> sentence(Long isoId, Moment moment) {
        LinuxInstallationRequest install = mock(LinuxInstallationRequest.class);
        given(install.getIsoId()).willReturn(isoId);
        return policy.blockOf(install, moment).map(InstallResolution.Blocked::message);
    }
}
