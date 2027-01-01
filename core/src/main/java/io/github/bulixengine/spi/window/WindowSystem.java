package io.github.bulixengine.spi.window;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;


import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * 窓の系（計画書 §3.8 BX-259 ①）: OS の窓を開き（{@link #open}。複数可）、出来事を回す。実装は {@link ServiceLoader} で見つける
 * （{@code core-desktop} の Win32〈FFM〉と {@code core-lwjgl} の GLFW）。1 つのスレッド（窓を開いたスレッド）だけが触る。
 * 窓と出来事の配り方だけを持ち、ページ・ビュー・フレームの進め方はエンジンの側が持つ。
 */
@ApiStatus.AvailableSince("2.0")
public interface WindowSystem extends AutoCloseable {
    /** 名前（{@code win32}・{@code glfw}。起動引数 {@code --window} で選ぶ）。 */
    String name();

    /** この OS・この JVM で窓を開けるか（使えない実装は飛ばす。ネイティブを引かずに答える）。 */
    boolean available();

    /**
     * 同じ OS で使える実装が複数あるときの順: 大きいほど先（{@link io.github.bulixengine.spi.gpu.GpuBackendProvider#priority} と同じ向き。
     * 同じ値なら {@link #name} の名前順）。公式の実装は Win32 が 10、GLFW が 0、Wayland が -10。
     */
    default int priority() {
        return 0;
    }

    /**
     * これから CPU の描画先で開く窓 1 つを、後から GPU の描画先に替える口（BX-407C。窓のスレッドで、窓を開く前に呼ぶ）。替えられない系は null（既定）。
     * 渡すと、描き方を選ばない窓（{@link WindowSpec.Render#AUTO}）を、エンジンは {@link WindowSpec.Render#SOFTWARE} で開いて先に見せ、その間に別の
     * スレッドで GPU を用意して、済んだら替える。null なら AUTO のまま開く。
     */
    default @Nullable GpuUpgrade gpuUpgrade() {
        return null;
    }

    /** 窓を開く（出来事は {@code events} へ。開く途中にも届くことがある）。 */
    PlatformWindow open(WindowSpec spec, WindowEvents events);

    /** 溜まった出来事を全て配る（出来事はこの中で各窓の {@link WindowEvents} に届く）。 */
    void pollEvents();

    /** 出来事が来るか {@code timeoutMs} が過ぎるまで待つ（描くものが無い間に CPU を使わない）。 */
    void waitEvents(long timeoutMs);

    /**
     * 待っている {@link #waitEvents} を起こす（BX-338）。どのスレッドから呼んでもよい。待つ前に呼んだ分も失わない（次の {@link #waitEvents}
     * がすぐ戻る）。論理のスレッドが仕事を片付けた・画像や書体が届いたときに呼ばれる。
     */
    default void wakeUp() {}

    /** 系の後始末（開いた窓は先に閉じてあること）。 */
    @Override
    default void close() {}

    /** クラスパスの実装から選ぶ（{@link #choose}）。 */
    static WindowSystem load(String preferred) {
        List<WindowSystem> all = new ArrayList<>();
        for (WindowSystem s : ServiceLoader.load(WindowSystem.class, WindowSystem.class.getClassLoader())) all.add(s);
        return choose(all, preferred);
    }

    /**
     * {@code preferred}（名前。{@code null} なら問わない）が使えればそれを、でなければ使える実装のうち {@link #priority()} の大きいもの
     * （同じなら名前順で先のもの。見つかった順に依らない）を選ぶ。
     * 名前を求めて使えなければ、それを言って投げる。
     */
    static WindowSystem choose(Iterable<WindowSystem> systems, String preferred) {
        WindowSystem best = null;
        List<String> names = new ArrayList<>();
        for (WindowSystem s : systems) {
            names.add(s.name());
            if (!s.available()) continue;
            if (preferred != null) {
                if (s.name().equalsIgnoreCase(preferred)) return s;
            } else if (best == null || s.priority() > best.priority()
                    || s.priority() == best.priority() && s.name().compareTo(best.name()) < 0) {
                best = s;
            }
        }
        if (preferred != null) throw new IllegalStateException("窓の実装 " + preferred + " はこの環境で使えない（ある実装: " + names + "）");
        if (best == null) throw new IllegalStateException("使える窓の実装（WindowSystem）が無い（ある実装: " + names
                + "）。core-desktop（Windows）か core-lwjgl を足してください");
        return best;
    }
}
