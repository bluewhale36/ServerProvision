package com.example.serverprovision.provisioning.biossetting.vo;

import java.util.List;

/**
 * 템플릿의 값을 어느 BIOS 펌웨어 위에 적용해도 되는지의 사실. 선언, 자료, 값 순으로 보아 어디서 멈췄는지를 든다.
 * 문장은 부르는 쪽이 만든다.
 *
 * @param verdict       판정이 멈춘 자리
 * @param mismatchLines 그 펌웨어의 속성 JSON 과 맞지 않는 값. 값을 대 봤을 때만 있다. 화면 이름, 속성 이름, 사유를 이은 한 줄씩이다
 */
public record BiosTemplateFitness(Verdict verdict, List<String> mismatchLines) {

    /** 판정이 멈춘 자리. 선언이 없으면 자료를 열지 않고, 자료를 열지 못하면 값을 대 보지 않는다. */
    public enum Verdict {
        /** 템플릿이 그 펌웨어를 기준이나 호환으로 두지 않는다. */
        UNDECLARED,
        /** 그 펌웨어의 BIOS 자료가 없다. */
        NO_MATERIALS,
        /** BIOS 자료는 있으나 읽을 수 없다. */
        UNREADABLE_MATERIALS,
        /** 값을 그 펌웨어의 속성 JSON 에 대 봤다. */
        COMPARED
    }

    public BiosTemplateFitness {
        mismatchLines = List.copyOf(mismatchLines);
    }

    public static BiosTemplateFitness undeclared() {
        return new BiosTemplateFitness(Verdict.UNDECLARED, List.of());
    }

    public static BiosTemplateFitness withoutMaterials() {
        return new BiosTemplateFitness(Verdict.NO_MATERIALS, List.of());
    }

    public static BiosTemplateFitness unreadableMaterials() {
        return new BiosTemplateFitness(Verdict.UNREADABLE_MATERIALS, List.of());
    }

    public static BiosTemplateFitness compared(List<String> mismatchLines) {
        return new BiosTemplateFitness(Verdict.COMPARED, mismatchLines);
    }

    public boolean declared() {
        return verdict != Verdict.UNDECLARED;
    }

    public boolean fits() {
        return verdict == Verdict.COMPARED && mismatchLines.isEmpty();
    }
}
