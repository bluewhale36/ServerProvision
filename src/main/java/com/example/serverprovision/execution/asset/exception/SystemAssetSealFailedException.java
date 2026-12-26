package com.example.serverprovision.execution.asset.exception;

import com.example.serverprovision.global.exception.DomainException;

/**
 * 자산 파일 하나의 봉인 실패(파일 읽기, 표지 서명과 쓰기). 구획 봉인은 이 예외를 파일 단위로 받아 나머지를 이어 봉인하고,
 * 교체와 되돌리기 뒤의 다시 봉인에서는 500 으로 나간다. 문장은 서버 경로 대신 파일 이름만 말한다.
 */
public class SystemAssetSealFailedException extends DomainException {

    private final String filename;

    public SystemAssetSealFailedException(String filename, Throwable cause) {
        this("무결성을 봉인하지 못했습니다.", filename, cause);
    }

    private SystemAssetSealFailedException(String sentence, String filename, Throwable cause) {
        super(sentence + " 파일: " + filename, cause);
        this.filename = filename;
    }

    /**
     * 파일은 이미 바뀐 뒤의 봉인 실패. 교체도 실패했다고 읽지 않게 끝난 일과 다음 행동을 함께 말한다.
     *
     * @param doneClause 끝난 일을 말하는 앞 절(예: '자산을 교체했지만')
     */
    public static SystemAssetSealFailedException afterActivation(String doneClause, SystemAssetSealFailedException cause) {
        return new SystemAssetSealFailedException(
                doneClause + " 무결성을 봉인하지 못했습니다. 시스템 자산 화면에서 다시 봉인해야 합니다.", cause.filename, cause);
    }

    public String filename() {
        return filename;
    }
}
