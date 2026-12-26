package com.example.serverprovision.support;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

/** 저장소가 실제로 던지는 꼴의 무결성 오류. Spring 예외가 위반의 종류를 가진 Hibernate 예외를 감싼다. */
public final class IntegrityViolationFixtures {

    private IntegrityViolationFixtures() {
    }

    public static DataIntegrityViolationException violation(ConstraintKind kind) {
        return new DataIntegrityViolationException("거절",
                new ConstraintViolationException("거절", new SQLException("거절"), kind, "제약"));
    }
}
