package com.example.serverprovision.management.os.enums;

import com.example.serverprovision.management.os.vo.OsMajorVersion;

import java.util.regex.Pattern;

/**
 * OS 버전 칸을 채우는 규칙(S23-1). 등록 화면이 미리 채울 값과 서버가 받아들일 값을 같은 상수에서 읽는다.
 */
public enum OSVersionRule {

	/** 메이저로 시작하는 '메이저.세부' 버전이다. 화면은 "9." 을 미리 채운다. */
	MAJOR_PREFIX {
		@Override
		public boolean accepts(OsMajorVersion major, String version) {
			return major != null && dottedNumbers(version) && major.leads(version);
		}

		@Override
		public String prefill(OsMajorVersion major) {
			return major + ".";
		}
	},

	/** 메이저 그대로가 버전이다. 화면은 "2025" 를 채우고 고칠 수 없게 둔다. */
	EXACT_MAJOR {
		@Override
		public boolean accepts(OsMajorVersion major, String version) {
			return major != null && major.isExactly(version);
		}

		@Override
		public String prefill(OsMajorVersion major) {
			return major.toString();
		}

		@Override
		public boolean locked() {
			return true;
		}
	},

	/** Ubuntu LTS. 메이저(출시 연도)에 4 월 판 ".04" 를 붙인 줄이 버전의 머리다. 화면은 "24.04." 을 미리 채운다. */
	UBUNTU_LTS {
		@Override
		public boolean accepts(OsMajorVersion major, String version) {
			if (major == null || version == null) {
				return false;
			}
			String line = releaseLine(major);
			String v = version.strip();
			return dottedNumbers(v) && (v.equals(line) || v.startsWith(line + "."));
		}

		@Override
		public String prefill(OsMajorVersion major) {
			return releaseLine(major) + ".";
		}

		@Override
		public String releaseLine(OsMajorVersion major) {
			return major + ".04";
		}
	},

	/** 형식을 정하지 않는다. */
	FREE {
		@Override
		public boolean accepts(OsMajorVersion major, String version) {
			return true;
		}

		@Override
		public String prefill(OsMajorVersion major) {
			return "";
		}
	};

	private static final Pattern DOTTED_NUMBERS = Pattern.compile("\\d+(\\.\\d+)*");

	/** 숫자를 점으로 이은 꼴인가. "9.6", "24.04.4" 는 맞고 미리 채운 값 그대로인 "9.", "24.04." 과 "9.x" 는 아니다. */
	private static boolean dottedNumbers(String version) {
		return version != null && DOTTED_NUMBERS.matcher(version.strip()).matches();
	}

	/** 이 규칙에서 받아들이는 버전인가. */
	public abstract boolean accepts(OsMajorVersion major, String version);

	/** 등록 화면 버전 칸에 미리 채울 값. */
	public abstract String prefill(OsMajorVersion major);

	/** 선택지 라벨에 붙는 판 이름. 기본은 메이저 그대로다("Rocky Linux 9"). */
	public String releaseLine(OsMajorVersion major) {
		return major.toString();
	}

	/** 미리 채운 값을 고칠 수 없게 두는가. */
	public boolean locked() {
		return false;
	}
}
