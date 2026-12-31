package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import io.github.bulixengine.core.l3_layout.constraint_space.SizingContext;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 1 ビューのレイアウトの実行文脈（Engine v3 BX-170）。書体の解決器と {@link LayoutCache} を持つ。ビューポートの大きさは持たない（BX-399B: ここから
 * 読むと記憶の鍵に残らない。根の制約 {@code FragmentLayout} か、箱の入力 {@link BoxNode#lineBasis} から読む）。
 * 状態はすべてこの実例に閉じ、プロセス共有の表・エポック・{@code ThreadLocal} は持たない。
 */
public final class LayoutSession implements SizingContext {
    private final FontResolver fonts;
    private final FormattingEngine.Choice engines;
    private final LayoutCache cache = new LayoutCache();
    private final Map<String, FontFace> faces = new HashMap<>();
    /** 要素の言語が指定されている（非 null）ときの書体表（2 段引きで鍵の文字列を作らない。ビューの寿命に閉じる。BX-361H）。 */
    private final Map<String, Map<String, FontFace>> langFaces = new HashMap<>();
    /**
     * 今組んでいる流れの書字方向（{@code WritingModes} の定数。BX-307）。箱のスタイルの読み方（{@link BoxGeometry}・{@code LogicalBox}）と、
     * 子へ渡す制約（{@link #space}）の書字方向。書字方向の根の中身を組む間だけ根の書字方向になる（{@link #within}）。
     * レイアウトの 1 回の呼び出しの中だけの値で、フレームを跨がない（{@code FragmentLayout} が横書きで始める）。
     */
    private int writingMode;
    /** 断片の値を集める作業域（箱ごとに作らない。{@link #fragment}）。 */
    private final LayoutFragment.Builder fragment = new LayoutFragment.Builder();

    public LayoutSession(FontResolver fonts, FormattingEngine.Choice engines) {
        this.engines = engines;
        this.fonts = fonts != null ? fonts : FontResolver.FALLBACK;
    }

    public LayoutCache cache() { return cache; }

    /** 整形の種類 {@code kind} の実装。 */
    public FormattingEngine engine(FormattingKind kind) { return engines.of(kind); }

    @Override
    public MinMaxSizes minMax(BoxNode box, MinMaxContext ctx) { return cache.minMax(box, ctx, this); }

    /**
     * 断片を作り始める（{@link LayoutFragment#of} と同じ。値を集める作業域を 1 つ使い回す）。{@code build()} まで別の箱を整形しない:
     * 中身・流れの外の箱を整形し終えてから始める（重ねて始めると {@code assert} が落とす）。
     */
    public LayoutFragment.Builder fragment(BoxNode box, ConstraintSpace space, float width, float height) {
        return fragment.start(box, space, width, height);
    }

    /** {@code font-family} と言語（{@link io.github.bulixengine.core.l2_document.css.computed_style.InheritedStyle#language}）の書体（組ごとに 1 度だけ引く。BX-361H）。 */
    public FontFace face(Style st) {
        String family = st.inherited.fontFamily;
        String lang = st.inherited.language;
        String key = family != null ? family : "";
        if (lang == null) {
            FontFace f = faces.get(key);
            if (f == null) {
                f = fonts.resolve(family, null);
                faces.put(key, f);
            }
            return f;
        }
        Map<String, FontFace> byFamily = langFaces.computeIfAbsent(lang, k -> new HashMap<>());
        FontFace f = byFamily.get(key);
        if (f == null) {
            f = fonts.resolve(family, lang);
            byFamily.put(key, f);
        }
        return f;
    }

    /**
     * 制約を作る。照合は {@code ==} の高速路つきの値等価（案 A）。BX-170 の実測で、ビュー内インターン（案 B）はヒット率・確保量が
     * 同じで時間が同等〜やや遅かった（表の探索の分）ので採らない（計画書 §3.3 B の判定基準 3）。
     */
    public ConstraintSpace space(float availableWidth, float fixedWidth, float fixedHeight, float percentHeightBase, int flags) {
        return new ConstraintSpace(availableWidth, fixedWidth, fixedHeight, percentHeightBase, flags, writingMode);
    }

    /** 使えるブロックの寸法 {@code availableBlockSize} も持つ制約（{@link ConstraintSpace#availableBlockSize}）。 */
    public ConstraintSpace space(float availableWidth, float fixedWidth, float fixedHeight, float percentHeightBase, float availableBlockSize, int flags) {
        return new ConstraintSpace(availableWidth, fixedWidth, fixedHeight, percentHeightBase, availableBlockSize, flags, writingMode);
    }

    /**
     * 子 {@code child} へ渡す制約（BX-326 ②）。包含ブロックの確定したブロックの寸法 {@code cbBlock}（NaN なら不定）を、子が読む欄にだけ載せる
     * （鍵の粗粒化。読まない子は親の高さが変わっても記憶に当たる）: % の高さの基準は % の高さ・相対位置の % を持つ子だけ
     * （{@link BoxGeometry#usesPercentHeight}）、使えるブロックの寸法は直交フローの根だけ（{@link FormattingKind#readsAvailableBlockSize}）。
     * 2 つの欄に別の値を渡す親（行を決める前のグリッド）は {@link #space(float, float, float, float, float, int)} を直に呼ぶ。
     */
    public ConstraintSpace childSpace(BoxNode child, ConstraintSpace base, ConstraintSpace withPct) {
        float cb = withPct.percentHeightBase;
        boolean pct = !Float.isNaN(cb) && BoxGeometry.usesPercentHeight(child.style, this);
        if (Float.isNaN(cb) || !FormattingKind.readsAvailableBlockSize(child, writingMode)) return pct ? withPct : base;
        return new ConstraintSpace(base.availableWidth, base.fixedWidth, base.fixedHeight, pct ? cb : Float.NaN, cb, base.flags, base.writingMode,
                base.edgeBasis, base.exclusions, base.extras);
    }

    /**
     * 流れの子 {@code child} の制約（{@link #childSpace(BoxNode, float, float, float, float, int)} と同じ規則）。{@code base} は基準を
     * 持たない制約、{@code withPct} はそれに包含ブロックの確定したブロックの寸法を % の基準として載せた制約で、どちらも親が子の間で使い回す
     * （新しく作るのは直交フローの根だけ）。
     */
    public ConstraintSpace childSpace(BoxNode child, float availableWidth, float fixedWidth, float fixedHeight, float cbBlock, int flags) {
        if (Float.isNaN(cbBlock)) return space(availableWidth, fixedWidth, fixedHeight, Float.NaN, flags);
        return space(availableWidth, fixedWidth, fixedHeight, BoxGeometry.usesPercentHeight(child.style, this) ? cbBlock : Float.NaN,
                FormattingKind.readsAvailableBlockSize(child, writingMode) ? cbBlock : Float.NaN, flags);
    }

    /** 今組んでいる流れの書字方向（{@link #writingMode}）。 */
    @Override
    public int writingMode() { return writingMode; }

    /** 書字方向を {@code wm} にし、前の値を返す（呼び手が {@code finally} で戻す。{@code OrthogonalFlow}・{@code FragmentLayout}）。 */
    public int enterWritingMode(int wm) {
        int prev = writingMode;
        writingMode = wm;
        return prev;
    }

    /** 書字方向を {@code wm} にして {@code work} を走らせる（終われば元へ戻す）。 */
    public <T> T within(int wm, Supplier<T> work) {
        int prev = enterWritingMode(wm);
        try {
            return work.get();
        } finally {
            enterWritingMode(prev);
        }
    }
}
