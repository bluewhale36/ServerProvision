package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosDependency;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.parser.BiosRegistryParser.ParsedRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 속성 JSON 둘을 파싱한 값으로 견준 차이. 글자는 출처마다 꼴이 달라 견주지 않는다.
 * 속성은 이름으로 맞대고, 의존 규칙은 순서에 뜻이 없어 순서와 상관없이 견준다.
 */
public record BiosRegistryComparison(int added, int removed, int changed, boolean dependenciesDiffer) {

    /** {@code base} 를 기준으로 {@code other} 에 더해지고 빠지고 바뀐 것을 센다. */
    public static BiosRegistryComparison between(ParsedRegistry base, ParsedRegistry other) {
        Map<BiosAttributeName, BiosAttribute> before = base.attributes();
        Map<BiosAttributeName, BiosAttribute> after = other.attributes();
        int added = (int) after.keySet().stream().filter(name -> !before.containsKey(name)).count();
        int removed = (int) before.keySet().stream().filter(name -> !after.containsKey(name)).count();
        int changed = (int) before.entrySet().stream()
                .filter(entry -> after.containsKey(entry.getKey()) && !entry.getValue().equals(after.get(entry.getKey())))
                .count();
        return new BiosRegistryComparison(added, removed, changed,
                !countsOf(base.dependencies()).equals(countsOf(other.dependencies())));
    }

    public boolean none() {
        return added == 0 && removed == 0 && changed == 0 && !dependenciesDiffer;
    }

    /** 화면에 보일 요약. 차이가 없으면 빈 글자다. */
    public String summary() {
        List<String> sentences = new ArrayList<>();
        List<String> counts = new ArrayList<>();
        addCount(counts, "더해진 속성", added);
        addCount(counts, "빠진 속성", removed);
        addCount(counts, "바뀐 속성", changed);
        if (!counts.isEmpty()) {
            sentences.add(String.join(", ", counts) + "가 있습니다.");
        }
        if (dependenciesDiffer) {
            sentences.add("의존 규칙이 다릅니다.");
        }
        return String.join(" ", sentences);
    }

    private static void addCount(List<String> counts, String label, int count) {
        if (count > 0) {
            counts.add(label + " " + count + "개");
        }
    }

    private static Map<BiosDependency, Long> countsOf(List<BiosDependency> dependencies) {
        return dependencies.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }
}
