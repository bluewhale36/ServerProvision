package com.example.serverprovision.execution.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HF60 — TFTP 자산 설정이 표지 폴더를 준비하고, 준비하지 못하면 기동을 멈추는지 본다. */
class TftpAssetsPropertiesTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("표지 폴더가 없으면 만든다. TFTP 폴더에는 손대지 않는다")
    void createsMarkerDirectory() throws IOException {
        Path tftp = Files.createDirectory(temp.resolve("tftp"));
        Path markers = temp.resolve("internal").resolve("tftp-markers");

        TftpAssetsProperties properties = new TftpAssetsProperties(tftp.toString(), markers.toString());

        assertThat(properties.getRoot()).isEqualTo(tftp.toAbsolutePath().normalize());
        assertThat(properties.getMarkerDirectory()).isEqualTo(markers.toAbsolutePath().normalize()).isDirectory();
        try (var files = Files.list(tftp)) {
            assertThat(files).isEmpty();
        }
    }

    @Test
    @DisplayName("표지 폴더를 만들 수 없으면 기동을 멈춘다(경로의 중간이 파일이다)")
    void markerDirectoryNotCreatable_failsFast() throws IOException {
        Path tftp = Files.createDirectory(temp.resolve("tftp"));
        Path blocker = Files.writeString(temp.resolve("blocker"), "file");

        assertThatThrownBy(() -> new TftpAssetsProperties(tftp.toString(), blocker.resolve("markers").toString()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pxe.tftp.marker-dir");
    }

    @Test
    @DisplayName("표지 폴더 값이 비어 있으면 기동을 멈춘다")
    void blankMarkerDirectory_failsFast() throws IOException {
        Path tftp = Files.createDirectory(temp.resolve("tftp"));

        assertThatThrownBy(() -> new TftpAssetsProperties(tftp.toString(), " "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PXE_TFTP_MARKER_DIR");
    }

    @Test
    @DisplayName("TFTP 폴더가 없으면 종전대로 기동을 멈춘다")
    void missingTftpRoot_failsFast() {
        assertThatThrownBy(() -> new TftpAssetsProperties(temp.resolve("none").toString(), temp.resolve("m").toString()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pxe.tftp.root");
    }
}
