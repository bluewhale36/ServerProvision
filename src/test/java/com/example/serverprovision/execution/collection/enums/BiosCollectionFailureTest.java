package com.example.serverprovision.execution.collection.enums;

import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure.Aftermath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 실패마다의 뒤처리. 굽기 전은 풀고, 굽는 도중은 잠그고, 구운 뒤는 재시도한다. */
class BiosCollectionFailureTest {

    private static final Set<BiosCollectionFailure> RELEASED = EnumSet.of(
            BiosCollectionFailure.FIRMWARE_UNUSABLE, BiosCollectionFailure.POWER_OFF_FAILED,
            BiosCollectionFailure.BMC_UNREACHABLE, BiosCollectionFailure.BMC_IDENTITY_MISMATCH,
            BiosCollectionFailure.FLASH_REJECTED, BiosCollectionFailure.FLASH_NOT_STARTED);
    private static final Set<BiosCollectionFailure> LOCKED = EnumSet.of(
            BiosCollectionFailure.FLASH_FAILED, BiosCollectionFailure.FLASH_TIMEOUT,
            BiosCollectionFailure.FLASH_UNSETTLED, BiosCollectionFailure.VERSION_MISMATCH);
    private static final Set<BiosCollectionFailure> RETRYABLE = EnumSet.of(
            BiosCollectionFailure.RETURN_TIMEOUT, BiosCollectionFailure.VERSION_UNREADABLE,
            BiosCollectionFailure.BMC_UNREACHABLE_AFTER_FLASH, BiosCollectionFailure.MATERIAL_FETCH_FAILED,
            BiosCollectionFailure.MATERIAL_NOT_STORED);

    @Test
    @DisplayName("실패 열다섯이 세 뒤처리 가운데 하나에 빠짐없이 든다")
    void everyFailureHasAnAftermath() {
        assertThat(RELEASED.size() + LOCKED.size() + RETRYABLE.size()).isEqualTo(BiosCollectionFailure.values().length);
        assertThat(Arrays.stream(BiosCollectionFailure.values()))
                .allSatisfy(failure -> assertThat(failure.getAftermath()).isEqualTo(expectedOf(failure)));
    }

    @ParameterizedTest
    @EnumSource(BiosCollectionFailure.class)
    @DisplayName("화면 문장은 마침표로 끝나는 합니다체 한 문장이고 내부 이름을 내지 않는다")
    void messageIsAUserSentence(BiosCollectionFailure failure) {
        assertThat(failure.getMessage()).endsWith("니다.").doesNotContain(failure.name()).doesNotContain("—");
    }

    @ParameterizedTest
    @EnumSource(BiosCollectionFailure.class)
    @DisplayName("재시도할 수 있는 실패만 다시 여는 단계를 갖는다. 자료를 받지 못한 실패는 버전 확인 완료로, 나머지는 굽기 완료로 연다")
    void onlyRetryableFailureHasARetryStage(BiosCollectionFailure failure) {
        if (failure.getAftermath() != Aftermath.RETRYABLE) {
            assertThat(failure.getRetryStage()).isNull();
            return;
        }
        boolean material = failure == BiosCollectionFailure.MATERIAL_FETCH_FAILED
                || failure == BiosCollectionFailure.MATERIAL_NOT_STORED;
        assertThat(failure.getRetryStage())
                .isEqualTo(material ? BiosCollectionStage.VERIFIED : BiosCollectionStage.FLASHED);
    }

    private static Aftermath expectedOf(BiosCollectionFailure failure) {
        if (RELEASED.contains(failure)) {
            return Aftermath.RELEASED;
        }
        return LOCKED.contains(failure) ? Aftermath.LOCKED : Aftermath.RETRYABLE;
    }
}
