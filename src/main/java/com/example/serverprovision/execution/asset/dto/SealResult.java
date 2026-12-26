package com.example.serverprovision.execution.asset.dto;

import com.example.serverprovision.execution.asset.enums.SealOutcome;

import java.util.List;

/**
 * 무결성 봉인 결과. 있는 슬롯만 적고 없는 슬롯은 건너뛴다. 실패한 파일이 있어도 나머지는 봉인한다.
 *
 * @param sealed  표지를 적거나 갱신한 슬롯 수
 * @param skipped 자산이 없어 건너뛴 슬롯 수
 * @param failed  봉인하지 못한 파일의 이름(대상 순서)
 */
public record SealResult(int sealed, int skipped, List<String> failed) {

    public SealResult {
        failed = List.copyOf(failed);
    }

    public SealOutcome outcome() {
        return SealOutcome.of(sealed, failed.size());
    }

    /** 화면 알림 문장. 건수와 실패한 파일 이름을 말하고 서버 경로는 말하지 않는다. */
    public String message() {
        StringBuilder message = new StringBuilder(outcome().lead()).append(" 기록 ").append(sealed).append("건");
        if (!failed.isEmpty()) {
            message.append(", 실패 ").append(failed.size()).append("건(").append(String.join(", ", failed)).append(")");
        }
        if (skipped > 0) {
            message.append(", 생략 ").append(skipped).append("건(자산 미배치)");
        }
        return message.append(".").toString();
    }
}
