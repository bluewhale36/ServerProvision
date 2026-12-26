package com.example.serverprovision.management.os.service.comps.extractor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** U13 — 로컬 ISO 트리의 comps 에서 그룹의 사용자 표시 여부(uservisible)와 환경의 늘 깔리는 그룹(grouplist)을 읽는다. */
class RHELCompsExtractorTest {

    @TempDir Path root;

    @Test
    @DisplayName("uservisible true 는 보임, false 는 숨김, 값이 없으면 comps 기본값대로 보임. 환경의 그룹은 grouplist 다음 optionlist, 늘 깔리는 그룹은 grouplist 만")
    void readsUserVisible() throws IOException {
        Path repo = Files.createDirectories(root.resolve("AppStream/repodata"));
        Files.writeString(repo.resolve("repomd.xml"), """
                <repomd><data type="group"><location href="repodata/comps.xml"/></data></repomd>
                """);
        Files.writeString(repo.resolve("comps.xml"), """
                <comps>
                  <group><id>core</id><name>Core</name><uservisible>false</uservisible></group>
                  <group><id>development</id><name>Development Tools</name><uservisible>true</uservisible></group>
                  <group><id>legacy</id><name>Legacy</name></group>
                  <environment><id>minimal-environment</id><name>Minimal Install</name>
                    <grouplist><groupid>core</groupid></grouplist>
                    <optionlist><groupid>standard</groupid></optionlist>
                  </environment>
                </comps>
                """);

        CompsExtractionResult result = new RHELCompsExtractor(RestClient.create()).extract(root.toString());

        assertThat(result.allGroups().get("core").userVisible()).isFalse();
        assertThat(result.allGroups().get("development").userVisible()).isTrue();
        assertThat(result.allGroups().get("legacy").userVisible()).isTrue();
        assertThat(result.environments()).singleElement()
                .satisfies(env -> {
                    assertThat(env.groupCodes()).containsExactly("core", "standard");
                    assertThat(env.mandatoryGroupCodes()).containsExactly("core");
                });
    }
}
