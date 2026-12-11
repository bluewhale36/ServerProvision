package com.example.serverprovision.execution.controller;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

/**
 * 설치 서빙 응답 조립. 매체 파일은 형식을 파일 이름으로 추정하고(모르면 octet-stream) {@link FileSystemResource} 로 흘려보내며
 * {@code Range} 요청은 Spring 이 206 으로 처리한다. 설치 설정(kickstart · autoinstall seed)은 UTF-8 text/plain 이다.
 */
final class ServedFileResponse {

    private ServedFileResponse() {
    }

    static ResponseEntity<Resource> of(Path file) {
        FileSystemResource resource = new FileSystemResource(file);
        return ResponseEntity.ok()
                .contentType(MediaTypeFactory.getMediaType(resource).orElse(MediaType.APPLICATION_OCTET_STREAM))
                .body(resource);
    }

    /** 찾은 파일이면 {@link #of(Path)}, 없으면 404. */
    static ResponseEntity<Resource> ofFound(Optional<Path> file) {
        return file.map(ServedFileResponse::of).orElseGet(() -> ResponseEntity.notFound().build());
    }

    static ResponseEntity<Resource> text(String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
                .contentLength(bytes.length)
                .body(new ByteArrayResource(bytes));
    }
}
