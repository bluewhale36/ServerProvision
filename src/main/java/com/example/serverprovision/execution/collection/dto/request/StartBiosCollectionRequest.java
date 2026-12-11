package com.example.serverprovision.execution.collection.dto.request;

import jakarta.validation.constraints.NotNull;

/** 서버 개요의 고르기 창에서 고른 BIOS 펌웨어. */
public record StartBiosCollectionRequest(
        @NotNull(message = "BIOS 펌웨어를 선택해야 합니다.")
        Long biosId
) {
}
