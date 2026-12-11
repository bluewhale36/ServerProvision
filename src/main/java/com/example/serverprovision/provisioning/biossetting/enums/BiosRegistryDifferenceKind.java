package com.example.serverprovision.provisioning.biossetting.enums;

import com.example.serverprovision.provisioning.biossetting.vo.BiosRegistryDifference;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;

import java.util.Objects;
import java.util.Optional;

/**
 * 두 펌웨어의 속성 JSON 이 한 속성에서 다를 수 있는 방식. 상수마다 다른지 판정하고 양쪽 값의 표기를 만든다.
 * 한 속성이 여러 방식으로 다를 수 있어, 호출자는 상수를 모두 돌려 본다.
 */
public enum BiosRegistryDifferenceKind {

    ONLY_IN_FIRMWARE("이 펌웨어에만 있는 항목") {
        @Override
        protected boolean differs(BiosAttribute base, BiosAttribute firmware) {
            return base == null && firmware != null;
        }
    },
    MISSING_IN_FIRMWARE("이 펌웨어에 없는 항목") {
        @Override
        protected boolean differs(BiosAttribute base, BiosAttribute firmware) {
            return base != null && firmware == null;
        }
    },
    TYPE("종류 차이") {
        @Override
        protected boolean differs(BiosAttribute base, BiosAttribute firmware) {
            return bothPresent(base, firmware) && base.type() != firmware.type();
        }

        @Override
        protected String describe(BiosAttribute attr) {
            return attr.type().displayName();
        }
    },
    ALLOWED_VALUES("허용 값 차이") {
        @Override
        protected boolean differs(BiosAttribute base, BiosAttribute firmware) {
            return sameType(base, firmware)
                    && !base.type().allowedValues(base).equals(firmware.type().allowedValues(firmware));
        }

        @Override
        protected String describe(BiosAttribute attr) {
            return String.join(", ", attr.type().allowedValues(attr));
        }
    },
    DEFAULT_VALUE("기본값 차이") {
        @Override
        protected boolean differs(BiosAttribute base, BiosAttribute firmware) {
            return sameType(base, firmware) && !Objects.equals(base.defaultValue(), firmware.defaultValue());
        }

        @Override
        protected String describe(BiosAttribute attr) {
            return attr.hasDefault() ? attr.defaultValue() : "-";
        }
    },
    READ_ONLY("변경 가능 여부 차이") {
        @Override
        protected boolean differs(BiosAttribute base, BiosAttribute firmware) {
            return bothPresent(base, firmware) && base.readOnly() != firmware.readOnly();
        }

        @Override
        protected String describe(BiosAttribute attr) {
            return attr.readOnly() ? "변경 불가" : "변경 가능";
        }
    };

    private final String label;

    BiosRegistryDifferenceKind(String label) {
        this.label = label;
    }

    /** 화면에 보이는 종류 이름. */
    public String label() {
        return label;
    }

    /**
     * 그 속성이 이 방식으로 다르면 차이 1 건을 낸다.
     *
     * @param base     기준 펌웨어의 속성. 기준에 없으면 null
     * @param firmware 견주는 펌웨어의 속성. 그 펌웨어에 없으면 null
     */
    public Optional<BiosRegistryDifference> between(BiosAttributeName name, BiosAttribute base, BiosAttribute firmware) {
        if (!differs(base, firmware)) {
            return Optional.empty();
        }
        BiosAttribute named = base != null ? base : firmware;
        return Optional.of(new BiosRegistryDifference(this, name, named.trimmedDisplayName(),
                base == null ? null : describe(base), firmware == null ? null : describe(firmware)));
    }

    protected abstract boolean differs(BiosAttribute base, BiosAttribute firmware);

    /** 이 방식이 견주는 값의 표기. 있고 없음만 보는 방식은 견줄 값이 없어 null 이다. */
    protected String describe(BiosAttribute attr) {
        return null;
    }

    private static boolean bothPresent(BiosAttribute base, BiosAttribute firmware) {
        return base != null && firmware != null;
    }

    /** 종류가 다르면 허용 값과 기본값은 견주지 않는다. 종류 차이 한 건이 이미 말한다. */
    private static boolean sameType(BiosAttribute base, BiosAttribute firmware) {
        return bothPresent(base, firmware) && base.type() == firmware.type();
    }
}
