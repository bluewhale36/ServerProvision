package com.example.serverprovision.provisioning.parser;

import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * 올린 JSON 파일의 바이트를 글자로 푼다. JSON 파일은 UTF-8, UTF-16, UTF-32 로 올 수 있고 파서도 바이트를 받으면 그렇게 가려 읽는다.
 * 가리는 일을 여기 한 곳에서 한 번만 해서, 형식 검사가 읽은 글자와 저장하는 글자가 달라지지 않게 한다.
 * 맨 앞의 BOM 은 뗀다. 가린 부호화로 풀 수 없는 바이트는 다른 글자로 바꿔 넣지 않고 거절한다.
 */
public final class JsonTextDecoder {

    private static final String BOM = "﻿";
    private static final int BOM_BIG_ENDIAN = 0xFEFF;
    private static final int BOM_UTF16_LITTLE_ENDIAN = 0xFFFE;
    private static final int BOM_UTF32_LITTLE_ENDIAN = 0xFFFE0000;
    private static final int LOW_BYTE = 0xFF;
    private static final int LOW_THREE_BYTES = 0x00FFFFFF;
    private static final Charset UTF_32BE = Charset.forName("UTF-32BE");
    private static final Charset UTF_32LE = Charset.forName("UTF-32LE");

    private JsonTextDecoder() {
    }

    /** @throws BiosResourceLoadException 가린 부호화로 풀 수 없는 바이트가 있을 때 */
    public static String decode(byte[] bytes) {
        CharsetDecoder strict = charsetOf(bytes).newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            String text = strict.decode(ByteBuffer.wrap(bytes)).toString();
            return text.startsWith(BOM) ? text.substring(BOM.length()) : text;
        } catch (CharacterCodingException e) {
            throw new BiosResourceLoadException("JSON 파일의 글자를 풀 수 없습니다.", e);
        }
    }

    /** BOM 으로 가리고, 없으면 JSON 의 첫 글자가 ASCII 라는 점으로 0 바이트가 놓인 자리를 본다(RFC 4627 3절). */
    private static Charset charsetOf(byte[] bytes) {
        if (bytes.length >= Integer.BYTES) {
            int quad = ByteBuffer.wrap(bytes).getInt();
            if (quad == BOM_BIG_ENDIAN || quad >>> Byte.SIZE == 0) {
                return UTF_32BE;
            }
            if (quad == BOM_UTF32_LITTLE_ENDIAN || (quad & LOW_THREE_BYTES) == 0) {
                return UTF_32LE;
            }
        }
        if (bytes.length >= Short.BYTES) {
            int pair = Short.toUnsignedInt(ByteBuffer.wrap(bytes).getShort());
            if (pair == BOM_BIG_ENDIAN || pair >>> Byte.SIZE == 0) {
                return StandardCharsets.UTF_16BE;
            }
            if (pair == BOM_UTF16_LITTLE_ENDIAN || (pair & LOW_BYTE) == 0) {
                return StandardCharsets.UTF_16LE;
            }
        }
        return StandardCharsets.UTF_8;
    }
}
