package io.github.bulixengine.benchmark.regression_gates.start_up;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 起動の検査の測定役が、公開のパッケージの名前が変わる前の版の上でも組める形か（{@link ProbeForBase}）。 */
class ProbeForBaseTest {
    private static final Path PROBE = Path.of("core/src/benchmark/java/io/github/bulixengine/benchmark/regression_gates/start_up/StartupProbe.java"),
            TABLE = Path.of("scripts/release/renamed-packages/moved-types.tsv");

    @Test
    void onlyTheImportsGoBackToTheOldNames() {
        assertEquals("import io.github.bulixengine.host.View;\nimport io.github.bulixengine.benchmark.X;\n// io.github.bulixengine.api.View\n",
                ProbeForBase.withOldNames("import io.github.bulixengine.api.View;\nimport io.github.bulixengine.benchmark.X;\n// io.github.bulixengine.api.View\n",
                        List.of("# 前 TAB 今", "host.View\tapi.View")));
    }

    /** 表に無い公開の型（BX-421 の後に足した型）を測定役が使うと、基準の版では動かない。 */
    @Test
    void theProbeUsesOnlyTypesTheBaseVersionHas() throws IOException {
        String source = Files.readString(PROBE), old = ProbeForBase.withOldNames(source, Files.readAllLines(TABLE));
        assertTrue(source.contains("import io.github.bulixengine.api."), "測定役が公開 API を import していない");
        assertEquals(List.of(), old.lines().filter(l -> l.matches("import io\\.github\\.bulixengine\\.(api|spi)\\..*")).toList());
    }
}
