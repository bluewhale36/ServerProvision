package com.example.serverprovision.execution.collection.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** 펌웨어 칸의 고르기 창에서 고른 서버. */
public record StartFirmwareCollectionRequest(
        @NotNull(message = "수집할 서버를 골라야 합니다.") UUID guestServerId
) {
}
