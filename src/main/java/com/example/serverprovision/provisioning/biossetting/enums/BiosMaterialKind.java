package com.example.serverprovision.provisioning.biossetting.enums;

import com.example.serverprovision.provisioning.parser.BiosRegistryParser;
import com.example.serverprovision.provisioning.parser.BiosSetupDataParser;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * BIOS 자료의 두 종류(S23-2-1). 레지스트리 JSON 은 속성 정의 · 허용값, SetupData XML 은 편집기 메뉴 골격이다.
 * 형식 검사는 실제 파서를 그대로 지나게 해서, 올린 파일이 편집기에서 열리지 않는 일이 업로드 때 드러나게 한다.
 * 확장자는 파서보다 먼저 본다. 화면의 파일 고르기 창도 같은 확장자로 거른다(S23-2-1 CP7).
 */
public enum BiosMaterialKind {

    REGISTRY("레지스트리", "registry", ".json", "BIOS 레지스트리는 JSON 파일(.json)만 올릴 수 있습니다.", "BIOS 레지스트리 파일이 아닙니다.") {
        @Override
        public int inspect(byte[] content, BiosRegistryParser registryParser, BiosSetupDataParser setupDataParser) {
            return registryParser.parse(new ByteArrayInputStream(content)).attributes().size();
        }
    },
    SETUP_DATA("메뉴 자료", "setup-data", ".xml", "BIOS 메뉴 자료는 XML 파일(.xml)만 올릴 수 있습니다.", "BIOS 메뉴 자료 파일이 아닙니다.") {
        @Override
        public int inspect(byte[] content, BiosRegistryParser registryParser, BiosSetupDataParser setupDataParser) {
            // 레지스트리 없이 골격만 읽는다. 속성이 없는 컨트롤은 파서가 미표시로 견딘다(E3-3 실측).
            BiosRegistryParser.ParsedRegistry empty = new BiosRegistryParser.ParsedRegistry(Map.of(), List.of());
            return setupDataParser.parse(new ByteArrayInputStream(content), empty, "upload").pages().size();
        }
    };

    private final String label;
    private final String pathSegment;
    private final String extension;
    private final String extensionMessage;
    private final String formatMessage;

    BiosMaterialKind(String label, String pathSegment, String extension, String extensionMessage, String formatMessage) {
        this.label = label;
        this.pathSegment = pathSegment;
        this.extension = extension;
        this.extensionMessage = extensionMessage;
        this.formatMessage = formatMessage;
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

    public static Optional<BiosMaterialKind> fromPath(String segment) {
        return Arrays.stream(values()).filter(k -> k.pathSegment.equals(segment)).findFirst();
    }
}
