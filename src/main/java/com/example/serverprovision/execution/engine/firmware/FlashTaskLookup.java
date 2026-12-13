package com.example.serverprovision.execution.engine.firmware;

import java.util.Optional;

/**
 * BMC 에서 진행 중인 펌웨어 갱신 Task 를 찾은 결과. 찾음, 진행 중인 Task 없음, 판정 불가, 연결하지 못함 넷이다.
 * 진행 중인 Task 없음은 BMC 가 굽는 중이 아니라는 증거로 쓰이므로, 목록을 끝까지 읽어 확인한 때에만 낸다.
 */
public sealed interface FlashTaskLookup {

    /** 진행 중인 갱신 Task 의 경로. 찾지 못했으면 비어 있다. */
    default Optional<String> activeTaskPath() {
        return Optional.empty();
    }

    /** BMC 가 굽는 중이 아니라고 확인했는가. 판정 불가는 거짓이다. */
    default boolean provesIdle() {
        return false;
    }

    /** 이 조회가 BMC 접촉 기록에 남길 것. BMC 가 답했으면 판정을 못 내렸어도 닿은 것이다. */
    default BmcContactEffect contactEffect() {
        return BmcContactEffect.REACHED;
    }

    static FlashTaskLookup found(String taskPath) {
        return new Found(taskPath);
    }

    static FlashTaskLookup noneActive() {
        return new NoneActive();
    }

    static FlashTaskLookup undetermined() {
        return new Undetermined();
    }

    static FlashTaskLookup notConnected() {
        return new NotConnected();
    }

    record Found(String taskPath) implements FlashTaskLookup {

        @Override
        public Optional<String> activeTaskPath() {
            return Optional.of(taskPath);
        }
    }

    /** Task 목록을 모두 읽었고 전부 끝난 Task 다. */
    record NoneActive() implements FlashTaskLookup {

        @Override
        public boolean provesIdle() {
            return true;
        }
    }

    /** 목록이나 Task 를 읽지 못했거나, 읽은 것으로는 굽는 중인지 가릴 수 없다. */
    record Undetermined() implements FlashTaskLookup {
    }

    /** BMC 에 연결하지 못해 목록을 읽지 못했다. 굽는 중인지는 판정 불가와 같이 모른다. */
    record NotConnected() implements FlashTaskLookup {

        @Override
        public BmcContactEffect contactEffect() {
            return BmcContactEffect.UNREACHED;
        }
    }
}
