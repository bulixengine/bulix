package io.github.bulixengine.core.l3_layout.flex_layout;

import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Alignment;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

/**
 * flex の 1 つの軸の余り {@code free} の配り方（主軸の {@code justify-content} と auto 余白、折り返す容器の行の {@code align-content}。不変・値等価）。
 *
 * <p>割り切れない余りは、1 つ分を丸めて足し重ねず、<b>軸の始まりから何番目か</b>から位置を直に求める（先頭のずれは切り捨て、{@code i} 個分の間隔は
 * 最も近い格子点。Chrome の実測 {@code chrome_comparison/flex/shares.txt}）。答えは番号だけで決まるので、項目をどの塊・区画に分けて置いても同じ位置になり
 * （{@code ChunkDivisionTest}）、最後の項目が端からずれない。{@code *-reverse} では、丸めの向きだけが物理の上（左）から数えたものになる。</p>
 *
 * @param free    配る余り（格子の上）
 * @param start   先頭のずれ（格子の上）
 * @param parts   余りを何等分するか（0 なら間に配らない）
 * @param endIndex 最後の区切りの番号（物理の逆の端から数えるときの基準）
 * @param fromEnd 主軸（交差軸）が物理の逆向きか
 */
record FreeSpace(float free, float start, int parts, int endIndex, boolean fromEnd) {
    static final FreeSpace NONE = new FreeSpace(0, 0, 0, 0, false);

    /**
     * {@code n} 個の物の間に、揃え {@code a} で {@code free} を配る。既定の揃えは unsafe: 負の余りは center なら両側へ・end なら始点側へはみ出す。
     * {@code space-between} は負なら軸の始まりへ、{@code space-around}・{@code space-evenly} は書字方向の始まりへ詰める（safe center の代わりは
     * start。逆向きの軸では軸の終わり。CSS Box Alignment 3 §5.3）。
     */
    static FreeSpace between(Alignment a, float free, int n, boolean fromEnd) {
        return switch (a) {
            case CENTER -> new FreeSpace(free, LayoutUnit.share(free, 2), 0, n - 1, fromEnd);
            case END, FLEX_END, RIGHT, SELF_END -> atEnd(free);
            case SPACE_BETWEEN -> free > 0 && n > 1 ? new FreeSpace(free, 0, n - 1, n - 1, fromEnd) : NONE;
            case SPACE_AROUND -> free > 0 && n > 0 ? new FreeSpace(free, LayoutUnit.share(free, 2 * n), n, n - 1, fromEnd) : fromEnd ? atEnd(free) : NONE;
            case SPACE_EVENLY -> free > 0 ? new FreeSpace(free, LayoutUnit.share(free, n + 1), n + 1, n - 1, fromEnd) : fromEnd ? atEnd(free) : NONE;
            default -> NONE;
        };
    }

    private static FreeSpace atEnd(float free) {
        return free == 0 ? NONE : new FreeSpace(free, free, 0, 0, false);
    }

    /** {@code n} 個の物へ正の余り {@code free} を等しく足す（auto 余白・行の {@code stretch}）。{@code i} 番目の物の取り分は {@code before(i + 1) - before(i)}。 */
    static FreeSpace into(float free, int n, boolean fromEnd) {
        return free > 0 && n > 0 ? new FreeSpace(free, 0, n, n, fromEnd) : NONE;
    }

    /** 軸の始まりから数えて {@code i} 番目の物の前に入る余り（先頭のずれを含む）。 */
    float before(int i) {
        return fromEnd ? free - start - spread(endIndex - i) : start + spread(i);
    }

    /** 物の番号で違う分だけ（先頭のずれだけなら {@link #NONE}。区画の中の位置に効くのはこれだけなので、区画の鍵に入れる）。 */
    FreeSpace shared() {
        return parts == 0 ? NONE : this;
    }

    /** 1 つ分が格子に載らず、番号によって取り分が違うか（違わなければ、置いた断片は番号が変わっても使い回せる）。 */
    boolean uneven() {
        return parts > 0 && LayoutUnit.share(free, parts) * parts != free;
    }

    private float spread(int k) {
        return parts == 0 ? 0 : LayoutUnit.share(free, parts, k);
    }

    /** 最初のフレームで呼ばれるので手で書く（record の自動の比較は、初めて呼ぶと JVM が比べるためのクラスを作り、起動が遅くなる）。 */
    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof FreeSpace f && Float.compare(free, f.free) == 0 && Float.compare(start, f.start) == 0 && parts == f.parts
                && endIndex == f.endIndex && fromEnd == f.fromEnd;
    }

    @Override
    public int hashCode() {
        return 31 * (31 * (31 * (31 * Float.hashCode(free) + Float.hashCode(start)) + parts) + endIndex) + Boolean.hashCode(fromEnd);
    }
}
