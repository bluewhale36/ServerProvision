package com.example.serverprovision.execution.service;

/** 한 서버의 한 펌웨어에 내준 이미지 토큰을 BMC 가 써서 이미지를 당겨 갔는가. */
public enum ImagePullState {

    /** 살아 있는 토큰이 없다. 굽기가 끝나 거뒀거나, 앱이 재기동해 기억이 없다. */
    NO_TOKEN,

    /** 토큰을 내주었고 BMC 가 아직 이미지를 요청하지 않았다. */
    ISSUED,

    /** BMC 가 이미지를 요청했다. 굽기 요청을 받았다는 뜻이다. */
    PULLED;

    /** 토큰이 살아 있는데 BMC 가 한 번도 이미지를 요청하지 않았는가. 토큰의 기억이 없으면 거짓이다. */
    public boolean neverPulled() {
        return this == ISSUED;
    }
}
