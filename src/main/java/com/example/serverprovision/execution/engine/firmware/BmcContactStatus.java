package com.example.serverprovision.execution.engine.firmware;

/** 굽기 단계에서 BMC 에 닿고 있는가. 화면이 세기를 가르는 데 쓴다. */
public enum BmcContactStatus {

    /** 이 대기에서 아직 불러 보지 않았다. 앱을 재기동한 직후에도 이 값이다. */
    UNKNOWN,

    /** 마지막으로 불렀을 때 닿았다. */
    REACHED,

    /** 닿지 못해 다시 시도하고 있다. */
    RETRYING,

    /** 닿지 못하는 것이 계속돼 운영자가 연결을 확인해야 한다. */
    WARNING;

    /** 지금 대기에서 BMC 에 닿지 못하고 있는가. 화면이 다시 시도 중임을 알리고 진행률을 지난 값으로 보이는 기준이다. */
    public boolean lost() {
        return this == RETRYING || this == WARNING;
    }
}
