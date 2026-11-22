package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.management.board.entity.BoardModel;

import java.util.Optional;

/** /boot 첫 등록의 결과다. 이번 등록에서 보드를 자동으로 만들었으면 그 보드를 함께 싣는다(S23-2-4). */
public record GuestRegistration(GuestServer server, BoardModel autoRegisteredBoard) {

    public static GuestRegistration of(GuestServer server) {
        return new GuestRegistration(server, null);
    }

    public Optional<BoardModel> autoRegistered() {
        return Optional.ofNullable(autoRegisteredBoard);
    }
}
