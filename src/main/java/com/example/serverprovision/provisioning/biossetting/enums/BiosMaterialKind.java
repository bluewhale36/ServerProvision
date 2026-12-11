package com.example.serverprovision.provisioning.biossetting.enums;

import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser;
import com.example.serverprovision.provisioning.parser.JsonTextDecoder;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * BIOS 자료의 두 종류. 속성 JSON 은 속성 정의와 허용값, 메뉴 XML 은 편집 화면의 메뉴 골격이다.
 * 형식 검사는 실제 파서를 그대로 지나게 해서, 올린 파일이 편집 화면에서 열리지 않는 일이 올릴 때 드러나게 한다.
 * 확장자는 파서보다 먼저 본다. 화면의 파일 고르기 창도 같은 확장자로 거른다.
 */
public enum BiosMaterialKind {

    REGISTRY("속성 JSON", "registry", ".json", "속성 JSON 은 JSON 파일(.json)만 올릴 수 있습니다.", "속성 JSON 파일이 아닙니다.",
            "속성 JSON 을 올렸습니다.", "속성 JSON 을 지웠습니다.") {
        @Override
        public int inspect(byte[] content, BiosRegistryParser registryParser, BiosSetupDataParser setupDataParser) {
            return registryParser.parse(new ByteArrayInputStream(content)).attributes().size();
        }

        @Override
        public byte[] storedBody(byte[] uploaded) {
            return JsonTextDecoder.decode(uploaded).getBytes(StandardCharsets.UTF_8);
        }
    },
    SETUP_DATA("메뉴 XML", "setup-data", ".xml", "메뉴 XML 은 XML 파일(.xml)만 올릴 수 있습니다.", "메뉴 XML 파일이 아닙니다.",
            "메뉴 XML 을 올렸습니다.", "메뉴 XML 을 지웠습니다.") {
        @Override
        public int inspect(byte[] content, BiosRegistryParser registryParser, BiosSetupDataParser setupDataParser) {
            // 속성 JSON 없이 골격만 읽는다. 속성이 없는 컨트롤은 파서가 미표시로 견딘다(E3-3 실측).
            BiosRegistryParser.ParsedRegistry empty = new BiosRegistryParser.ParsedRegistry(Map.of(), List.of());
            return setupDataParser.parse(new ByteArrayInputStream(content), empty, "upload").pages().size();
        }
    };

    private final String label;
    private final String pathSegment;
    private final String extension;
    private final String extensionMessage;
    private final String formatMessage;
    private final String uploadedMessage;
    private final String deletedMessage;

    BiosMaterialKind(String label, String pathSegment, String extension, String extensionMessage, String formatMessage,
                     String uploadedMessage, String deletedMessage) {
        this.label = label;
        this.pathSegment = pathSegment;
        this.extension = extension;
        this.extensionMessage = extensionMessage;
        this.formatMessage = formatMessage;
        this.uploadedMessage = uploadedMessage;
        this.deletedMessage = deletedMessage;
    }

    public String label() {
        return label;
    }

    public String pathSegment() {
        return pathSegment;
    }

    public String formatMessage() {
        return formatMessage;
    }

    /** 올린 뒤 목록 위에 띄우는 문장. 조사를 종류마다 달리 붙여야 해서 문장째 든다. */
    public String uploadedMessage() {
        return uploadedMessage;
    }

    public String deletedMessage() {
        return deletedMessage;
    }

    /** 파일 고르기 창의 {@code accept} 값이기도 하다. */
    public String extension() {
        return extension;
    }

    public String extensionMessage() {
        return extensionMessage;
    }

    public boolean acceptsFileName(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(extension);
    }

    /** 파일을 실제 파서로 읽어 항목 수(속성 수 · 페이지 수)를 돌려준다. 형식이 틀리면 파서 예외가 그대로 난다. */
    public abstract int inspect(byte[] content, BiosRegistryParser registryParser, BiosSetupDataParser setupDataParser);

    /**
     * 손으로 올린 파일을 저장할 본문으로 바꾼다. 형식 검사도 이 본문을 읽어, 검사가 읽은 것과 저장한 것이 같게 한다.
     * 메뉴 XML 은 원본 바이트를 그대로 둔다. 속성 JSON 은 글자로 저장하므로 부호화를 가려 UTF-8 로 맞춘다.
     */
    public byte[] storedBody(byte[] uploaded) {
        return uploaded;
    }

    public static Optional<BiosMaterialKind> fromPath(String segment) {
        return Arrays.stream(values()).filter(k -> k.pathSegment.equals(segment)).findFirst();
    }
}
