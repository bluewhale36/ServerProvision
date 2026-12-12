package com.example.serverprovision.execution.controller;

import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstallTokenRegistry;
import com.example.serverprovision.execution.engine.ubuntu.UbuntuInstaller;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.util.UUID;

/**
 * Ubuntu 설치 서빙. iPXE 가 커널 · initrd 를, casper 가 ISO 를, cloud-init 이 seed 를 당겨 가는 자리다. 무효 토큰은 게스트 체인이 401 로 끝낸다.
 * 트리 경로는 {@code InstallTree.resolve} 로만 파일에 대응시키므로 {@code ..} · 숨김 파일 · 트리 밖 링크는 404 다.
 * ISO 는 등록 원본을 그대로 내고, 그 파일이 사라졌으면 404 다.
 */
@Slf4j
@RestController
@RequestMapping("/api/pxe/v1/ubuntu")
@RequiredArgsConstructor
public class UbuntuInstallAssetRestController {

    static final String USER_DATA = "user-data";

    private final UbuntuInstallTokenRegistry tokenRegistry;
    private final UbuntuInstaller installer;

    /**
     * cloud-init NoCloud seed(E4-1-c-4). 비밀번호 해시가 들어 있어 설치가 진행 중(원장 RUNNING)일 때만 낸다. 다른 파일(vendor-data
     * 등)은 cloud-init 이 있으면 읽는 선택 파일이라 404 로 둔다(plan Q26).
     */
    @GetMapping("/{token}/seed/{file:user-data|meta-data}")
    public ResponseEntity<Resource> seed(@PathVariable("token") UUID token, @PathVariable("file") String file) {
        return installer.seedWhileInstalling(token)
                .map(seed -> {
                    log.info("[ubuntuinstall] seed 서빙 : token={}, file={}", token, file);
                    return ServedFileResponse.text(USER_DATA.equals(file) ? seed.userData() : seed.metaData());
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{token}/tree/{*path}")
    public ResponseEntity<Resource> tree(@PathVariable("token") UUID token, @PathVariable("path") String path) {
        return ServedFileResponse.ofFound(tokenRegistry.treeFileOf(token, path));
    }

    @GetMapping("/{token}/install.iso")
    public ResponseEntity<Resource> iso(@PathVariable("token") UUID token) {
        return tokenRegistry.resolve(token)
                .map(serving -> serving.tree().source())
                .filter(Files::isRegularFile)
                .map(file -> {
                    log.info("[ubuntuinstall] ISO 서빙 : token={}", token);
                    return ServedFileResponse.of(file);
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
