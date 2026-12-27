package com.example.serverprovision.management.os.service.iso;

import com.example.serverprovision.execution.installtree.FakeRockyTree;
import com.example.serverprovision.management.os.exception.ExtractionFailedException;
import com.example.serverprovision.management.os.service.iso.IsoPreparationService.PreparedIsoPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** 추출이 끝나거나 실패한 뒤 임시 폴더가 남지 않는지 본다. 추출 도구나 ISO 생성기가 없는 환경은 건너뛴다. */
@ExtendWith(OutputCaptureExtension.class)
class IsoPreparationServiceTempCleanupTest {

    private final IsoPreparationService service = new IsoPreparationService();

    @Test
    @DisplayName("풀린 폴더에 쓰기 권한이 없어도 닫으면 임시 폴더가 사라지고 삭제 경고가 없다")
    void closeRemovesReadOnlyExtraction(@TempDir Path temp, CapturedOutput output) throws Exception {
        assumeTrue(service.extractionToolAvailable(), "bsdtar 와 7z 없음");
        Path iso = FakeRockyTree.buildIso(temp, "Rocky Linux", "8.10").orElse(null);
        assumeTrue(iso != null, "ISO 생성기(hdiutil, xorriso) 없음");

        Path extracted;
        try (PreparedIsoPath prepared = service.prepare(iso.toString())) {
            extracted = Path.of(prepared.effectivePath());
            assumeTrue(extracted.getFileName().toString().startsWith("iso_extract_"), "마운트가 되는 환경");
            Files.setPosixFilePermissions(extracted.resolve("images/pxeboot"), PosixFilePermissions.fromString("r-xr-xr-x"));
            Files.setPosixFilePermissions(extracted.resolve("images"), PosixFilePermissions.fromString("r-xr-xr-x"));
        }

        assertThat(extracted).doesNotExist();
        assertThat(output).doesNotContain("삭제 실패");
    }

    @Test
    @DisplayName("ISO 가 아닌 파일이라 추출에 실패해도 임시 폴더가 남지 않는다")
    void failureLeavesNoTempDirectory(@TempDir Path temp) throws Exception {
        Path garbage = Files.writeString(temp.resolve("broken.iso"), "not an iso image");
        Set<Path> before = isoTempDirectories();

        assertThatThrownBy(() -> service.prepare(garbage.toString()))
                .isInstanceOf(ExtractionFailedException.class)
                .hasMessageContaining("ISO 파일을 열 수 없습니다");

        assertThat(isoTempDirectories()).isSubsetOf(before);
    }

    private static Set<Path> isoTempDirectories() throws IOException {
        try (var children = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return children.filter(path -> path.getFileName().toString().matches("iso_(extract|mount)_.*"))
                    .collect(Collectors.toSet());
        }
    }
}
