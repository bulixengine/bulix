package io.github.bulixengine.test_support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Assertions;

/**
 * 失敗の注入（BX-389）: 装置・OS の口の偽物が、呼び出しを 1 つずつ {@link #step} に通し、{@link #failAt} 番目で投げる。作った物と消した回数も
 * ここで数える。{@link #failEveryCall} は、持ち主を「作る・使う・閉じる」場面を、呼び出しの数だけ失敗の位置を変えて回し、どの位置でも残る物が無く、
 * どの物も 1 度だけ消えることを確かめる。
 *
 * <p>失敗の決まり: 物を作る呼び出しは何も作らずに投げ（番号を受け取れない）、それ以外（結ぶ・消す・設定する）は済ませてから投げる。失敗した
 * 呼び出しをもう 1 度出さなくても残る物が 0 になる形だけを正しいとする。</p>
 */
public final class Faults {
    /** 注入した失敗。 */
    public static final class Injected extends RuntimeException {
        public Injected(String call) { super(call); }
    }

    /** 投げる呼び出しの番号（1 から。0 なら投げない）と、今までに数えた呼び出し。 */
    public int failAt, calls;
    /** 呼び出しのたびに名前を受け取る見張り（番の外の呼び出しを数える）。 */
    public java.util.function.Consumer<String> watch = c -> { };
    /** 投げた呼び出し（まだ投げていなければ null）。 */
    public String failed;
    /** 作った物 → 消した回数。 */
    private final Map<String, Integer> made = new LinkedHashMap<>();
    private final List<String> misuse = new ArrayList<>();
    private int next = 1000;

    /** 結果の番号で失敗を知らせる口（Vulkan・OS の関数）の呼び出し 1 つ: 番が来たら真（呼ばれた側は、何もせずに失敗の番号を返す）。 */
    public boolean fails(String call) {
        watch.accept(call);
        boolean fails = ++calls == failAt;
        if (fails) failed = call;
        return fails;
    }

    /** {@link #caused} のうち、失敗した関数の名前が入っている例外だけを、注入した失敗として扱う（入っていなければ、そのまま）。 */
    public RuntimeException named(RuntimeException thrown) {
        return failed != null && String.valueOf(thrown.getMessage()).contains(failed) ? caused(thrown) : thrown;
    }

    /** {@link #fails} で知らせた失敗から持ち主が作った例外 {@code thrown} を、注入した失敗として扱う（失敗させていなければ、そのまま）。 */
    public RuntimeException caused(RuntimeException thrown) {
        if (failed == null) return thrown;
        Injected injected = new Injected(failed);
        injected.initCause(thrown);
        return injected;
    }

    /** 呼び出し 1 つ: 番が来たら投げる。{@code makes}（物を作る）なら何もせずに、そうでなければ済ませてから。 */
    public void step(String call, boolean makes, Runnable does) {
        boolean fails = fails(call);
        if (!fails || !makes) does.run();
        if (fails) throw new Injected(call);
    }

    /** 物を作らない呼び出し 1 つ。 */
    public void step(String call) {
        step(call, false, () -> { });
    }

    /** 種類 {@code kind} の物を作る呼び出し 1 つ。作った物の番号（1001 から）を返す。 */
    public int make(String kind) {
        int[] id = new int[1];
        step("作る " + kind, true, () -> id[0] = made(kind));
        return id[0];
    }

    /** 種類 {@code kind} の物 {@code id} を消す呼び出し 1 つ。 */
    public void delete(String kind, long id) {
        step("消す " + kind + ":" + id, false, () -> gone(kind, id));
    }

    /** 物を 1 つ作った（呼び出しは数えない）。 */
    public int made(String kind) {
        made.put(kind + ":" + ++next, 0);
        return next;
    }

    /** 物を 1 つ消した（呼び出しは数えない）。 */
    public void gone(String kind, long id) {
        String thing = kind + ":" + id;
        if (!made.containsKey(thing)) misuse.add("作っていない物を消した: " + thing);
        else made.merge(thing, 1, Integer::sum);
    }

    /** {@code things}（{@code 種類:番号}）のうち残っている物を消した（それを持つ文脈ごと消えた。呼び出しは数えない）。 */
    public void gone(List<String> things) {
        for (String thing : things) made.merge(thing, 0, (deletes, zero) -> Math.max(1, deletes));
    }

    /** 作って、まだ消していない物か。 */
    public boolean alive(String kind, long id) {
        return Integer.valueOf(0).equals(made.get(kind + ":" + id));
    }

    /** まだ消していない物の数。 */
    public long left() {
        return made.values().stream().filter(n -> n == 0).count();
    }

    /** 使い方の誤り（もう無い物を使った、など）を覚える。{@link #assertNothingLeft} が落とす。 */
    public void misuse(String what) {
        misuse.add(what);
    }

    /** 残った物・2 度以上消した物・使い方の誤りが無いことを確かめる。 */
    public void assertNothingLeft(String when) {
        List<String> wrong = new ArrayList<>(misuse);
        made.forEach((thing, deletes) -> {
            if (deletes != 1) wrong.add(thing + " を消した回数 " + deletes);
        });
        Assertions.assertEquals(List.of(), wrong, when);
    }

    /** 失敗の位置を変えて回す場面 1 回分（毎回新しく作る）。 */
    public abstract static class Scene {
        protected final Faults faults = new Faults();

        /** 持ち主を作り、使い、閉じる（途中で投げてよい）。 */
        protected abstract void live() throws Exception;

        /** {@link #live} の後（失敗していれば、その後）: 使い続けられることと元へ戻したことを確かめ、閉じる（もう 1 度閉じてもよい）。 */
        protected void after(String when) throws Exception { }
    }

    /** 失敗なしで 1 回、続けて全ての呼び出しを 1 つずつ失敗させて回す。呼び出しの数を返す。 */
    public static int failEveryCall(Supplier<? extends Scene> fresh) {
        Scene whole = fresh.get();
        String broken = run(whole, "失敗なし");
        if (broken != null) Assertions.fail(broken);
        List<String> wrong = new ArrayList<>();
        for (int at = 1; at <= whole.faults.calls; at++) {
            Scene s = fresh.get();
            s.faults.failAt = at;
            String why = run(s, at + " 番目の失敗");
            if (why != null) wrong.add(why);
        }
        Assertions.assertEquals(0, wrong.size(), () -> whole.faults.calls + " 箇所のうち " + wrong.size() + " 箇所:\n"
                + String.join("\n", wrong.subList(0, Math.min(15, wrong.size()))));
        return whole.faults.calls;
    }

    private static String run(Scene s, String at) {
        String when = at;
        try {
            Throwable thrown = null;
            try {
                s.live();
            } catch (Throwable t) {
                thrown = t;
            }
            when = at + (s.faults.failed == null ? "" : " " + s.faults.failed);
            if (thrown != null && !injected(thrown, 0)) throw thrown; // 注入していない失敗（使えない物が残っていた、など）
            s.after(when);
            s.faults.assertNothingLeft(when);
            return null;
        } catch (Throwable t) {
            StackTraceElement[] at0 = t.getStackTrace();
            return when + " → " + String.valueOf(t).replace('\n', ' ') + (t instanceof AssertionError || at0.length == 0 ? "" : " @ " + at0[0]);
        }
    }

    /** {@code t} が注入した失敗か、それを原因か添えた失敗に持つか。 */
    private static boolean injected(Throwable t, int depth) {
        if (t == null || depth > 8) return false;
        if (t instanceof Injected || injected(t.getCause(), depth + 1)) return true;
        for (Throwable s : t.getSuppressed()) if (injected(s, depth + 1)) return true;
        return false;
    }
}
