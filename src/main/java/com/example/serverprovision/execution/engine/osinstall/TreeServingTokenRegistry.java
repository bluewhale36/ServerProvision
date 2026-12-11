package com.example.serverprovision.execution.engine.osinstall;

import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/**
 * 설치 트리(작업 트리)를 서빙하는 리눅스 설치(RHEL · Ubuntu)의 URL 발급소 공통부(E4-1-c-4 에서 두 발급소의 같은 코드를 올림).
 * 토큰 아래 {@code /tree/**} 가 트리 안 파일이고, 경로는 {@code InstallTree.resolve} 로만 파일에 대응시킨다.
 */
@Slf4j
public abstract class TreeServingTokenRegistry<T extends TreeServing> extends ServingTokenRegistry<T> {

    static final String TREE_PATH = "tree";

    protected TreeServingTokenRegistry(String baseUrl) {
        super(baseUrl);
    }

    /** 설치 트리 URL — RHEL 은 kickstart {@code url} 과 {@code inst.repo}, Ubuntu 는 커널 · initrd 받기가 이 값을 쓴다. */
    public String treeUrlOf(UUID token) {
        return urlOf(token) + "/" + TREE_PATH;
    }

    /** 토큰이 가리키는 트리 안의 파일. 앞의 '/' 를 떼고 대응시키므로 {@code ..} · 숨김 파일 · 트리 밖 링크는 empty 다. */
    public Optional<Path> treeFileOf(UUID token, String path) {
        String relative = path.startsWith("/") ? path.substring(1) : path;
        Optional<Path> file = resolve(token).flatMap(serving -> serving.tree().resolve(relative));
        file.ifPresent(found -> log.debug("[{}] 트리 서빙 : token={}, path={}", logTag(), token, relative));
        return file;
    }
}
