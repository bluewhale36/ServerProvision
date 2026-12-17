package com.example.serverprovision.execution.engine.firmware;

import java.time.LocalDateTime;
import java.util.Optional;

/** BMC 를 한 번 불러 본 결과가 접촉 기록을 어떻게 바꾸는가. */
public enum BmcContactEffect {

    /** 닿았다. 연속 실패를 지우고 닿은 시각을 적는다. */
    REACHED {
        @Override
        BmcContact apply(BmcContact known, LocalDateTime waitAnchor, LocalDateTime at) {
            return new BmcContact(at, waitAnchor, null, 0);
        }

        @Override
        Optional<ContactTurn> turn(boolean lost, String lostDetail) {
            return lost ? Optional.of(new ContactTurn(FlashEvent.BMC_RECOVERED, BmcContactJournal.RECOVERED_DETAIL))
                    : Optional.empty();
        }

        @Override
        Optional<ContactTurn> turnWhenClosing(boolean lost) {
            return turn(lost, null);   // 닿았으면 닫는 주기여도 복구는 사실이다
        }
    },

    /** 닿지 못했다. 같은 대기에서 이어진 실패면 횟수를 올리고, 대기가 바뀌었으면 처음부터 센다. */
    UNREACHED {
        @Override
        BmcContact apply(BmcContact known, LocalDateTime waitAnchor, LocalDateTime at) {
            LocalDateTime lastReachedAt = known == null ? null : known.lastReachedAt();
            boolean continues = known != null && known.consecutiveFailures() > 0 && known.inWait(waitAnchor);
            return continues
                    ? new BmcContact(lastReachedAt, waitAnchor, known.unreachableSince(), known.consecutiveFailures() + 1)
                    : new BmcContact(lastReachedAt, waitAnchor, at, 1);
        }

        @Override
        Optional<ContactTurn> turn(boolean lost, String lostDetail) {
            return lost ? Optional.empty() : Optional.of(new ContactTurn(FlashEvent.BMC_LOST, lostDetail));
        }
    },

    /** 접촉을 시도한 것이 아니다. 기록을 그대로 둔다. */
    NONE {
        @Override
        BmcContact apply(BmcContact known, LocalDateTime waitAnchor, LocalDateTime at) {
            return known;
        }

        @Override
        Optional<ContactTurn> turn(boolean lost, String lostDetail) {
            return Optional.empty();
        }
    };

    /** 알던 기록에 이번 결과를 더한 새 기록. 알던 것이 없으면 {@code known} 은 null 이다. */
    abstract BmcContact apply(BmcContact known, LocalDateTime waitAnchor, LocalDateTime at);

    /**
     * 이번 결과로 연결이 끊겼거나 돌아왔으면 원장에 남길 사건과 문장. {@code lost} 는 이번 시도에서 연결이 끊긴 채였는가,
     * {@code lostDetail} 은 끊겼을 때 적을 문장이다.
     */
    abstract Optional<ContactTurn> turn(boolean lost, String lostDetail);

    /** 이 접촉을 끝으로 대기를 실패로 닫는 주기에 남길 것. 끊긴 것은 남기지 않는다. 다시 시도한다는 줄 뒤에 실패가 붙는다. */
    Optional<ContactTurn> turnWhenClosing(boolean lost) {
        return Optional.empty();
    }

    /** 원장에 남길 접촉 사건 하나. */
    record ContactTurn(FlashEvent event, String detail) {
    }
}
