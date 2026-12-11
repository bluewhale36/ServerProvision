package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.exception.BoardAutoRegisterRaceException;
import com.example.serverprovision.execution.exception.BoardModelInTrashException;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.repository.BoardModelRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

/**
 * 처음 보는 메인보드 모델을 /boot 첫 등록 안에서 미검증 보드로 만든다(S23-2-4).
 * 등록 트랜잭션에 묶이므로 등록이 실패하면 보드 생성도 함께 롤백된다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BoardAutoRegistrar {

    /** 게스트가 보고한 문자열이 보드 이름과 iPXE echo 에 그대로 쓰이므로, 모델명다운 글자만 받는다. */
    private static final Pattern REGISTRABLE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final BoardModelRepository boardModelRepository;
    private final Clock clock;

    public BoardModel register(Vendor vendor, String reportedModel, String canonical) {
        if (canonical == null || !REGISTRABLE_NAME.matcher(canonical).matches()) {
            throw new BoardModelNotFoundException(vendor, reportedModel);
        }
        if (boardModelRepository.findByVendorAndModelName(vendor, canonical).isPresent()) {
            // 활성 조회가 모두 빗나갔는데 행이 있다면 휴지통의 행이다.
            throw new BoardModelInTrashException(vendor, canonical);
        }
        BoardModel board = BoardModel.builder()
                .vendor(vendor)
                .modelName(canonical)
                .description("PXE 자동 등록(보고 " + reportedModel + ", " + LocalDateTime.now(clock).format(STAMP) + ")")
                .build();
        try {
            BoardModel saved = boardModelRepository.saveAndFlush(board);
            log.info("[board] 새 메인보드 모델 자동 등록(미검증) : vendor={}, model={}, reported={}",
                    vendor, canonical, reportedModel);
            return saved;
        } catch (DataIntegrityViolationException raced) {
            throw new BoardAutoRegisterRaceException(vendor, canonical);
        }
    }
}
