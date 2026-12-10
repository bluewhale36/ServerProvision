package com.example.serverprovision.execution.collection.spi;

import com.example.serverprovision.execution.engine.firmware.AxisResolution;

/** 수집으로 구울 BIOS 펌웨어의 파일과 무결성 표식을 확인해 이미지 경로를 내준다. 승인 여부는 보지 않는다. */
public interface BiosCollectionImagePort {

    AxisResolution resolve(Long biosId, Long boardModelId);
}
