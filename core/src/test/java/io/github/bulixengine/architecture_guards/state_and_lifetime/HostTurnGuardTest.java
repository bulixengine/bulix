package io.github.bulixengine.architecture_guards.state_and_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * ホストの番（{@code HostTurn}。BX-398）の番人。番を求めるのは {@code HostPlace} だけで、番の中で動くコードはホストのコード（描き手・書体・画像の出所）に
 * 届かない: 参照してよいのは装置の契約（{@code platform.gpu}）と自分たちだけ。走査・描画器・ビューを番の中へ持ち込むと、ここで落ちる。
 */
class HostTurnGuardTest {
    /** 番の中で動くコード。 */
    private static final List<String> INSIDE = List.of("HostPlace", "LentDevice", "LentFrame", "LentSurface", "StagedPixels");

    @Test
    void onlyHostPlaceAsksForATurn() throws IOException {
        Set<String> askers = new TreeSet<>(), readers = new TreeSet<>();
        for (Map.Entry<String, ClassRefs.Refs> e : ClassRefs.scan(ClassRefs.mainClasses(), "io/github/bulixengine").entrySet()) {
            for (ClassRefs.Member m : e.getValue().members()) {
                if (m.owner().equals("io/github/bulixengine/platform/gpu/HostTurn")) askers.add(e.getKey());
                if (m.owner().startsWith("io/github/bulixengine/platform/gpu/HostGpu") && m.name().equals("turn")) readers.add(e.getKey());
            }
        }
        assertEquals(Set.of(file("HostPlace")), askers, "ホストの番を求める所");
        readers.remove("platform/gpu/HostGpu.java");
        assertEquals(Set.of(file("GpuBackends")), readers, "ホストの番を受け取る所");
    }

    /** {@code core} の本体の型 {@code name} のソース（{@code ClassRefs.scan} の鍵の形）。 */
    private static String file(String name) throws IOException {
        return RatchetSupport.rel(RatchetSupport.mainRoot(), RatchetSupport.source(name));
    }

    @Test
    void codeInsideTheTurnCannotReachHostCode() throws IOException {
        List<String> inside = new ArrayList<>();
        for (String name : INSIDE) inside.add(RatchetSupport.internalName(name));
        Pattern allowed = Pattern.compile("java/.*|org/slf4j/.*|org/jetbrains/.*|\\[.*|io/github/bulixengine/platform/(gpu/.*|OwnedResources)(\\$.*)?"
                + "|(" + String.join("|", inside) + ")(\\$.*)?");
        Map<String, ClassRefs.Refs> all = ClassRefs.scan(ClassRefs.mainClasses(), "io/github/bulixengine/core/l4_paint/gpu_renderer");
        Set<String> wrong = new TreeSet<>();
        for (String name : INSIDE) {
            ClassRefs.Refs refs = all.get(file(name));
            assertTrue(refs != null, name + " が無い");
            for (String c : refs.classes()) if (!allowed.matcher(c).matches()) wrong.add(name + " → " + c);
        }
        assertEquals(Set.of(), wrong, "番の中で動くコードが、装置の契約の外の型に届く");
    }
}
