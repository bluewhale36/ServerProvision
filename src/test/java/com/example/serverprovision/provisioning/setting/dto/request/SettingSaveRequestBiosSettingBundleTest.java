package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BIOS 설정은 펌웨어 업데이트와 함께만 저장된다. 템플릿의 값을 대 볼 펌웨어가 굽기 목표 하나로 정해져야 하기 때문이다.
 * 폼이 먼저 묶으므로 이 검증은 화면을 거치지 않은 요청의 안전망이다.
 */
class SettingSaveRequestBiosSettingBundleTest {

    private static final String FIELD = "biosSettingWithFirmwareUpdate";

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void openValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    private static BasicUpdateRequest firmwareUpdate() {
        FirmwareSelectionRequest latest = new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null);
        return new BasicUpdateRequest(new BoardModelSelectionRequest(BoardModelSelectionMode.AUTO, null), latest, latest);
    }

    private static BasicSettingRequest biosSetting() {
        return new BasicSettingRequest(List.of(1L));
    }

    private static List<String> bundleMessages(SettingSaveRequest request) {
        Set<ConstraintViolation<SettingSaveRequest>> violations = validator.validate(request);
        return violations.stream()
                .filter(violation -> violation.getPropertyPath().toString().equals(FIELD))
                .map(ConstraintViolation::getMessage)
                .toList();
    }

    @Test
    @DisplayName("BIOS 설정만 있으면 거절한다. 폼은 이 필드 이름으로 안내 자리를 찾는다")
    void biosSettingAlone_isRejected() {
        SettingSaveRequest request = new SettingSaveRequest("정의서", List.of(biosSetting()));

        assertThat(request.isBiosSettingWithFirmwareUpdate()).isFalse();
        assertThat(bundleMessages(request)).containsExactly("BIOS 설정 단계는 펌웨어 업데이트 단계와 함께 있어야 합니다.");
    }

    @Test
    @DisplayName("BIOS 설정과 펌웨어 업데이트가 함께 있으면 통과한다. 적힌 순서는 보지 않는다")
    void biosSettingWithFirmwareUpdate_passes() {
        assertThat(bundleMessages(new SettingSaveRequest("정의서", List.of(firmwareUpdate(), biosSetting())))).isEmpty();
        assertThat(bundleMessages(new SettingSaveRequest("정의서", List.of(biosSetting(), firmwareUpdate())))).isEmpty();
    }

    @Test
    @DisplayName("BIOS 설정이 없으면 이 검증에 걸리지 않는다. 단계 목록이 없는 요청도 다른 검증이 말한다")
    void withoutBiosSetting_notJudged() {
        assertThat(bundleMessages(new SettingSaveRequest("정의서", List.of(firmwareUpdate())))).isEmpty();
        assertThat(new SettingSaveRequest("정의서", null).isBiosSettingWithFirmwareUpdate()).isTrue();
    }
}
