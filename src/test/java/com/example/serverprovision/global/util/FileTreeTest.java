package com.example.serverprovision.global.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class FileTreeTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("쓰기 권한이 없는(0555) 폴더가 겹쳐 있어도 안의 것까지 지운다")
    void deletesReadOnlyTree() throws IOException {
        Path tree = temp.resolve("tree");
        Path inner = Files.createDirectories(tree.resolve("images/pxeboot"));
        Files.writeString(inner.resolve("vmlinuz"), "kernel");
        setPermissions(inner, "r-xr-xr-x");
        setPermissions(inner.getParent(), "r-xr-xr-x");

        FileTree.delete(tree);

        assertThat(tree).doesNotExist();
    }

    @Test
    @DisplayName("심볼릭 링크는 링크만 지우고 가리키는 폴더와 그 권한은 그대로 둔다")
    void keepsLinkTarget() throws IOException {
        Path outside = Files.createDirectories(temp.resolve("outside"));
        Files.writeString(outside.resolve("keep.txt"), "keep");
        Path tree = Files.createDirectories(temp.resolve("tree"));
        Files.createSymbolicLink(tree.resolve("link"), outside);

        FileTree.delete(tree);

        assertThat(tree).doesNotExist();
        assertThat(outside.resolve("keep.txt")).hasContent("keep");
    }

    @Test
    @DisplayName("없는 경로는 그냥 지나간다")
    void ignoresAbsentPath() {
        assertThatCode(() -> FileTree.delete(temp.resolve("absent"))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("상위 폴더에 막혀 지우지 못하면 IOException 으로 알린다")
    void reportsUndeletable() throws IOException {
        assumeFalse("root".equals(System.getProperty("user.name")), "root 는 권한에 막히지 않음");
        Path parent = Files.createDirectories(temp.resolve("parent"));
        Path tree = Files.createDirectories(parent.resolve("tree"));
        setPermissions(parent, "r-xr-xr-x");
        try {
            assertThatThrownBy(() -> FileTree.delete(tree)).isInstanceOf(IOException.class);
        } finally {
            setPermissions(parent, "rwxr-xr-x");
        }
    }

    private static void setPermissions(Path dir, String permissions) throws IOException {
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString(permissions));
    }
}
