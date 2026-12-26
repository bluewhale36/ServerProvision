package com.example.serverprovision.global.exception;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;

import static org.assertj.core.api.Assertions.assertThat;

/** 요청 검증이 실패한 로그가 틀린 필드의 이름만 말하고 받은 값은 싣지 않는 것을 고정한다(HF72). */
class ExceptionLogPolicyTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger("exception-advice");
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();

    @BeforeEach
    void attach() {
        lines.start();
        logger.addAppender(lines);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(lines);
    }

    @Test
    @DisplayName("검증 예외는 틀린 필드 이름을 싣고, 받은 값과 문장은 싣지 않는다")
    void bindException_namesFieldsOnly() {
        BindException invalid = new BindException(new Object(), "request");
        invalid.addError(new FieldError("request", "systemUuidWellFormed", "받은-값", false, null, null, "장비 UUID 형식"));
        invalid.addError(new FieldError("request", "macAddressWellFormed", "zz:zz", false, null, null, "MAC 형식"));

        ExceptionLogPolicy.record("pxe.boot.converted", invalid, HttpStatus.BAD_REQUEST, "ipxe");

        assertThat(only()).isEqualTo("[pxe.boot.converted] type=BindException fields=macAddressWellFormed,systemUuidWellFormed "
                + "status=400 variant=ipxe outcome=400");
    }

    @Test
    @DisplayName("다른 예외의 줄은 종전 꼴 그대로다")
    void otherException_isUnchanged() {
        ExceptionLogPolicy.record("advice.domain.mapped", new IllegalStateException("비밀"), HttpStatus.CONFLICT, "json");

        assertThat(only()).isEqualTo("[advice.domain.mapped] type=IllegalStateException status=409 variant=json outcome=409");
    }

    private String only() {
        assertThat(lines.list).hasSize(1);
        return lines.list.getFirst().getFormattedMessage();
    }
}
