package com.example.serverprovision.global.util;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Set;

/** ISO 에서 풀어 낸 폴더를 지우는 도구. 풀린 폴더는 쓰기 권한이 없는(0555) 경우가 많아 소유자도 그대로는 지우지 못한다. */
public final class FileTree {

    private FileTree() {
    }

    /**
     * 폴더를 안의 것까지 지운다. 폴더마다 소유자 권한을 준 뒤 지우고, 심볼릭 링크는 가리키는 곳을 두고 링크만 지운다.
     * 없는 경로면 아무것도 하지 않는다.
     *
     * @throws IOException 지우지 못한 것이 처음 나왔을 때. 나머지는 지우지 않고 멈춘다
     */
    public static void delete(Path target) throws IOException {
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(target, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                ensureOwnerWritable(dir);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) throw exc;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** 폴더에 소유자의 읽기, 쓰기, 진입 권한을 준다. 권한 개념이 없는 파일 시스템이면 아무것도 하지 않는다. */
    public static void ensureOwnerWritable(Path dir) throws IOException {
        PosixFileAttributeView view = Files.getFileAttributeView(dir, PosixFileAttributeView.class);
        if (view == null) {
            return;
        }
        Set<PosixFilePermission> perms = EnumSet.noneOf(PosixFilePermission.class);
        perms.addAll(view.readAttributes().permissions());
        if (perms.addAll(EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE))) {
            view.setPermissions(perms);
        }
    }
}
