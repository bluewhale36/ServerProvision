package com.example.serverprovision.provisioning.parser;

import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 올린 JSON 파일의 부호화를 가려 글자로 푸는 규칙. Windows PowerShell 5.1 의 리디렉션은 UTF-16LE 와 BOM 으로 저장한다.
 * 파서가 바이트에서 스스로 가려 읽는 부호화 전부를 같은 글자로 풀어야, 검사를 지난 파일이 깨진 채 저장되지 않는다.
 */
class JsonTextDecoderTest {

    private static final String JSON = "{\"DisplayName\":\"부팅 모드\",\"Value\":1}";

    private static byte[] withBom(Charset charset, int... bom) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int b : bom) {
            out.write(b);
        }
        out.writeBytes(JSON.getBytes(charset));
        return out.toByteArray();
    }

    @ParameterizedTest
    @ValueSource(strings = {"UTF-8", "UTF-16LE", "UTF-16BE", "UTF-32LE", "UTF-32BE"})
    @DisplayName("BOM 이 없어도 첫 글자의 0 바이트 자리로 부호화를 가려 같은 글자로 푼다")
    void decodesWithoutBom(String charsetName) {
        assertThat(JsonTextDecoder.decode(JSON.getBytes(Charset.forName(charsetName)))).isEqualTo(JSON);
    }

    @Test
    @DisplayName("BOM 이 있으면 BOM 으로 가리고, 푼 글자에서 BOM 은 뗀다")
    void decodesWithBomAndStripsIt() {
        assertThat(JsonTextDecoder.decode(withBom(StandardCharsets.UTF_8, 0xEF, 0xBB, 0xBF))).isEqualTo(JSON);
        assertThat(JsonTextDecoder.decode(withBom(StandardCharsets.UTF_16LE, 0xFF, 0xFE))).isEqualTo(JSON);
        assertThat(JsonTextDecoder.decode(withBom(StandardCharsets.UTF_16BE, 0xFE, 0xFF))).isEqualTo(JSON);
        assertThat(JsonTextDecoder.decode(withBom(Charset.forName("UTF-32LE"), 0xFF, 0xFE, 0x00, 0x00))).isEqualTo(JSON);
        assertThat(JsonTextDecoder.decode(withBom(Charset.forName("UTF-32BE"), 0x00, 0x00, 0xFE, 0xFF))).isEqualTo(JSON);
    }

    @Test
    @DisplayName("한두 바이트짜리 본문도 UTF-8 로 푼다")
    void decodesShortBodies() {
        assertThat(JsonTextDecoder.decode("1".getBytes(StandardCharsets.UTF_8))).isEqualTo("1");
        assertThat(JsonTextDecoder.decode("{}".getBytes(StandardCharsets.UTF_8))).isEqualTo("{}");
        assertThat(JsonTextDecoder.decode(new byte[0])).isEmpty();
    }

    @Test
    @DisplayName("가린 부호화로 풀 수 없는 바이트는 다른 글자로 바꾸지 않고 거절한다")
    void rejectsMalformedBytes() {
        byte[] brokenUtf8 = {'{', '"', (byte) 0xC3, '"', '}'};
        byte[] oddUtf16 = {'{', 0x00, '}'};

        assertThatThrownBy(() -> JsonTextDecoder.decode(brokenUtf8)).isInstanceOf(BiosResourceLoadException.class);
        assertThatThrownBy(() -> JsonTextDecoder.decode(oddUtf16)).isInstanceOf(BiosResourceLoadException.class);
    }
}
