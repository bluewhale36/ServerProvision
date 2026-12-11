package com.example.serverprovision.management.bios.service;

import com.example.serverprovision.global.lifecycle.PurgeBlocker;
import com.example.serverprovision.global.lifecycle.PurgeBlockers;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.management.bios.exception.IllegalBiosStateException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BIOS 펌웨어의 기록을 지워도 되는지의 판정. 참조가 남으면 무엇이 몇 개 남았는지 한 문장으로 말한다. */
class BiosPurgeGuardTest {

    private static PurgeBlocker blocker(ResourceType guards, String phrase) {
        return new PurgeBlocker() {
            @Override
            public ResourceType guards() {
                return guards;
            }

            @Override
            public String remainingReference(Long resourceId) {
                return phrase;
            }
        };
    }

    private static BiosPurgeGuard guard(PurgeBlocker... blockers) {
        return new BiosPurgeGuard(new PurgeBlockers(List.of(blockers)));
    }

    @Test
    @DisplayName("참조가 없으면 사유가 없고 가드를 지난다")
    void nothingRemaining_passes() {
        BiosPurgeGuard guard = guard(blocker(ResourceType.BIOS_BUNDLE, null));

        assertThat(guard.reasonFor(5L)).isNull();
        assertThatCode(() -> guard.assertPurgeable(5L)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("템플릿이 쓰는 펌웨어는 사유 문장을 내고, 가드는 같은 문장으로 409 를 던진다")
    void templatesRemaining_blocksWithSameSentence() {
        BiosPurgeGuard guard = guard(blocker(ResourceType.BIOS_BUNDLE, "BIOS 세팅 템플릿 3 개"));

        String reason = guard.reasonFor(5L);
        assertThat(reason).isEqualTo(
                "이 BIOS 펌웨어를 참조하는 다음 항목이 남아 있어 영구 삭제할 수 없습니다: BIOS 세팅 템플릿 3 개.");
        assertThatThrownBy(() -> guard.assertPurgeable(5L))
                .isInstanceOf(IllegalBiosStateException.class)
                .hasMessage(reason);
    }

    @Test
    @DisplayName("메인보드를 막는 참조는 BIOS 펌웨어 판정에 끼지 않는다")
    void blockersOfOtherResourceTypes_areIgnored() {
        BiosPurgeGuard guard = guard(blocker(ResourceType.BOARD_MODEL, "등록된 서버 2 대"));

        assertThat(guard.reasonFor(5L)).isNull();
    }
}
