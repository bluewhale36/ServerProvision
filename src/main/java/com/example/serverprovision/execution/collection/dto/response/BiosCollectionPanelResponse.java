package com.example.serverprovision.execution.collection.dto.response;

import com.example.serverprovision.execution.collection.service.ServerCollectionBlock;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 서버 상세에 보이는 BIOS 자료 수집의 판. 시작 버튼을 둘지와 막힌 사유, 고를 펌웨어, 가장 최근 수집을 싣는다.
 *
 * @param offered      이 사용자와 이 서버에 시작 버튼을 두는가
 * @param blockReasons 서버 쪽에서 시작을 막는 사유. 비어 있으면 막지 않는다
 * @param candidates   고르기 창에 나오는 펌웨어
 * @param retryAllowed 이 사용자가 지금 재시도를 누를 수 있는가
 * @param current      이 서버의 가장 최근 수집. 없으면 null
 */
public record BiosCollectionPanelResponse(
        boolean offered,
        List<String> blockReasons,
        List<CandidateResponse> candidates,
        boolean retryAllowed,
        CurrentResponse current
) {

    private static final String NO_SELECTABLE = "수집할 수 있는 펌웨어가 없습니다.";

    /** 고르기 창의 펌웨어 한 줄. 고를 수 없으면 사유가 있다. */
    public record CandidateResponse(Long id, String name, String version, String blockReason) {

        public boolean selectable() {
            return blockReason == null;
        }
    }

    /**
     * 가장 최근 수집의 요약.
     *
     * @param closedSentence 실패나 '확인 필요' 로 닫힌 까닭의 문장. 그 밖에는 null
     * @param nextStep       '확인 필요' 뒤에 할 일. 그 밖에는 null
     * @param firmwareLink   그 펌웨어의 칸으로 가는 주소의 재료. 펌웨어가 영구 삭제됐으면 null
     */
    public record CurrentResponse(
            Long id,
            String firmwareName,
            String targetVersion,
            String requestedBy,
            String stageLabel,
            boolean running,
            boolean succeeded,
            boolean failed,
            boolean needsReview,
            boolean locked,
            boolean retryable,
            String closedSentence,
            String nextStep,
            FirmwareLink firmwareLink,
            LocalDateTime startedAt,
            LocalDateTime finishedAt
    ) {
    }

    /** BIOS 파일 관리에서 그 펌웨어 칸을 여는 데 쓰는 메인보드와 펌웨어의 id. */
    public record FirmwareLink(Long boardId, Long biosId) {
    }

    public boolean startable() {
        return offered && blockReasons.isEmpty() && candidates.stream().anyMatch(CandidateResponse::selectable);
    }

    /** 시작 버튼이 막혔을 때 곁에 보일 문장. */
    public String blockSentence() {
        return blockReasons.isEmpty() ? NO_SELECTABLE : String.join(" ", blockReasons);
    }

    public boolean running() {
        return current != null && current.running();
    }

    /** 수집이 진행 중이라 전원 조작과 회수가 막힌 사유. 막지 않으면 null 이다. 서버의 가드와 같은 문장이다. */
    public String powerAndRecallBlockReason() {
        return running() ? ServerCollectionBlock.IN_PROGRESS.getMessage() : null;
    }

    /** 굽는 도중 실패해 할당, 개시, 새 수집이 막힌 사유. 막지 않으면 null 이다. */
    public String lockedReason() {
        return lockedByFailure() ? ServerCollectionBlock.LOCKED_BY_FAILURE.getMessage() : null;
    }

    public boolean lockedByFailure() {
        return current != null && current.locked();
    }

    public boolean retryOffered() {
        return current != null && current.retryable() && retryAllowed;
    }
}
