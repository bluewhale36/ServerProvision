package com.example.serverprovision.provisioning.biossetting.vo;

import java.util.List;

/**
 * 템플릿의 값을 어느 BIOS 펌웨어 위에 적용해도 되는지의 사실. 문장은 부르는 쪽이 만든다.
 *
 * @param declared         템플릿이 그 펌웨어를 기준이나 호환으로 두는가
 * @param materialsPresent 그 펌웨어의 BIOS 자료가 있어 값을 대 볼 수 있었는가. 선언이 없으면 대 보지 않는다
 * @param mismatchLines    그 펌웨어의 속성 JSON 과 맞지 않는 값. 화면 이름, 속성 이름, 사유를 이은 한 줄씩이다
 */
public record BiosTemplateFitness(boolean declared, boolean materialsPresent, List<String> mismatchLines) {

    public BiosTemplateFitness {
        mismatchLines = List.copyOf(mismatchLines);
    }

    /** 템플릿이 그 펌웨어를 기준이나 호환으로 두지 않는다. 값은 대 보지 않았다. */
    public static BiosTemplateFitness undeclared() {
        return new BiosTemplateFitness(false, false, List.of());
    }

    /** 선언은 있으나 그 펌웨어의 BIOS 자료가 없어 값을 대 보지 못했다. */
    public static BiosTemplateFitness withoutMaterials() {
        return new BiosTemplateFitness(true, false, List.of());
    }

    public static BiosTemplateFitness compared(List<String> mismatchLines) {
        return new BiosTemplateFitness(true, true, mismatchLines);
    }

    public boolean fits() {
        return declared && materialsPresent && mismatchLines.isEmpty();
    }
}
