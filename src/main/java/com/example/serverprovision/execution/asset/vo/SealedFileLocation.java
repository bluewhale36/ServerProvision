package com.example.serverprovision.execution.asset.vo;

import java.nio.file.Path;

/**
 * 봉인하는 자산의 본체 자리와 표지 자리다. 본체는 {@code body} 에서 읽어 해시하고, 표지는 {@code markerAnchor} 를 자원 경로로 삼아 읽고 쓴다.
 * 둘이 같으면 표지가 본체 옆(또는 안)에 놓이고, 다르면 앱이 쓸 수 없는 폴더의 본체를 다른 폴더의 표지로 봉인한다.
 */
public record SealedFileLocation(Path body, Path markerAnchor) {

    /** 표지를 본체 옆(디렉토리 자산이면 그 안)에 둔다. */
    public static SealedFileLocation beside(Path body) {
        return new SealedFileLocation(body, body);
    }

    /** 표지를 {@code markerDirectory} 에 본체와 같은 이름으로 둔다. 본체의 폴더에는 아무것도 쓰지 않는다. */
    public static SealedFileLocation markerIn(Path body, Path markerDirectory) {
        return new SealedFileLocation(body, markerDirectory.resolve(body.getFileName()));
    }
}
