package io.github.bulixengine.core.l4_paint.renderer_ports;

import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.LayerCost;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

/**
 * 保つ層の画素の置き場（BX-296。計画書 §1.20 決定 CI〜CP・§3.5d）: 層割りのうち保つ層の選び方・形が変わったときの置き場の移し替え・根の段と層ごとの
 * 描き直す範囲・描く順の並びと動く範囲・前と今の重ね方・重ね直す範囲は、描画器に依らず 1 つの簿記（{@code paint.software.RetainedLayers}）が決める。
 * 描画器ごとに違うのは、段と層の画素をどこに持ち、どこへ描き、どう重ねるかだけで、この口がそれを受け持つ（CPU は疎なタイル、GPU はテクスチャ）。
 *
 * <p>呼ばれる順（1 フレーム）: {@link #accepts}・{@link #affordable}（走査の始めに保つ層を決める）→ {@link #begin} → 描く順に {@link #openSegment}・
 * 錨ごとに {@link #prepare}・{@link #redraw}・{@link #place}・{@link #envelope}・項目の属する層が変わるたびに {@link #openLayer} /
 * {@link #openSegment}・グループの内側の層は {@link #paste} → {@link #pack} → {@link #composite} → {@link #end}。座標は、段と重ねる範囲が描画先
 * （画面）のデバイス画素、層の範囲が層の画素。鋏は {@code {x, y, 幅, 高さ}} を並べた矩形の列（{@code ScissorSet}。null は全部、長さ 0 は空）。</p>
 */
public interface LayerStore {
    /** 描く範囲が空の鋏（{@link #redraw}）。 */
    int[] NOTHING = new int[0];

    /**
     * {@link #pack} の答え（BX-313E で CPU と GPU の意味を揃えた）: 重ねてよい・同じ層割りのまま同じフレームを全面で描き直す（今のフレームだけの事情。
     * 次のフレームはまた保つ）・このフレームを層を保たずに描き直す（理由は {@link #refusal}。簿記が理由と再び試す入力を覚え、入力が変わるまで
     * 同じ層割りを保たない）。
     */
    int PACKED = 0, REDRAW = 1, GIVE_UP = 2;

    /**
     * {@link #GIVE_UP} の理由（BX-313E）: 背景のフィルターが不透明でない背景を読んだ・写す形（変形・切り抜き）を描画器が受け取れない・層の中身が描く順で
     * 割れた・資源（作業用の層の予算）が足りない。
     */
    int BACKDROP = 1, PLACEMENT = 2, ORDER = 3, RESOURCE = 4;

    /**
     * 層割り {@code wanted} を保てる描画器か（値で決める。前のフレームの拒否を覚えない: 拒否は簿記が理由と入力で覚える。BX-313E）。保てなければ
     * 層割りを空にする。
     */
    boolean accepts(Layerization wanted);

    /** {@code wanted} の採る順（{@link Layerization#byPriority}）の初めの何層までを、画素のバイトの上限に収められるか（値で決める）。 */
    int affordable(Layerization wanted);

    /** 前に重ねた画素が描画先に残っているか（偽なら段を全面で描き直し、全面を重ねる）。 */
    boolean keepsPixels();

    /** 層の中の CPU の画素を、描き直すフレームの初めから借りて描くか（偽なら CPU が塗る項目があるときだけ画素を作る）。 */
    boolean drawsCpuPixels();

    /**
     * 全ての層を描く順の所で今の描く先へ写すか（BX-296。{@link Layerization#pasted}）。真なら段を区切らず、層の動いた範囲は根の段の描き直す範囲に
     * なる（描く先が前のフレームの絵を持つ）。偽なら祖先にグループの効果のある層だけを写し、ほかは段の間に重ねる。
     */
    boolean pastes();

    /** 保つ値打ちを決める費用の重み（描画器ごとに測った値。{@link Layerization#promoted}。BX-313G）。 */
    LayerCost.Weights costWeights();

    /** 層割りの形が変わった: 新しい位置 {@code j} へ前の位置 {@code from[j]}（-1 は無い）の置き場を移し、移さない置き場は捨てる。 */
    void remap(int[] from);

    /** 走査の始め: {@code full} なら段を全部描き直す。そうでなければ根の段の描き直す範囲 {@code rootScissor}（空なら描かない）の中だけ。 */
    void begin(boolean full, int[] rootScissor);

    /** 保つ層 {@code i} の置き場を {@code w × h} 画素で用意する。前の中身を使えない（作った・大きさが違う）なら true。 */
    boolean prepare(int i, int w, int h);

    /**
     * 保つ層 {@code i} の画素を {@code (dx, dy)} 層の画素だけずらす（BX-313F。層の窓が動いた: 新しい画素 {@code p} は前の {@code p - (dx, dy)}。
     * 窓の外から入った画素は透明で、簿記が描き直す範囲にする）。ずらせなければ（CPU のタイルの格子に乗らない）偽を返して何もしない
     * （簿記は層の全部を描き直す）。{@link #prepare} の後・{@link #redraw} の前に呼ぶ。
     */
    boolean shift(int i, int dx, int dy);

    /**
     * 保つ層 {@code i} のこのフレームの描き直す範囲（層の画素の鋏。null は全部〈置き場を透明にして全部を描く〉、{@link #NOTHING} は描かない）。
     * 全部を描き直す層は、{@link #pack} で自分のフィルター（{@code spec}。局所の姿勢 {@code local} の倍率で）をかける。
     */
    void redraw(int i, int[] scissor, LayerSpec spec, Matrix2D local);

    /**
     * 保つ層 {@code i} の重ね方（層の画素 → 画面の姿勢 {@code toScreen}・不透明度・混合 {@code spec}・祖先の切り抜き {@code clips}〈画面の座標の
     * GPU の切り抜きの列。null は多すぎて渡せない〉・画面の範囲 {@code bounds}〈無ければ null〉・グループの効果の内側か）。重ねられない（描画器が
     * 受け取れない形）なら false（{@link #pack} が {@link #GIVE_UP} を返す）。
     */
    boolean place(int i, Matrix2D toScreen, float opacity, LayerSpec spec, GpuClip[] clips, int[] bounds, boolean nested);

    /** 描く順の位置 {@code m} の保つ層の動く範囲（画面の画素 {@code {x0, y0, x1, y1}}。段を区切る前に知らせる）。 */
    void envelope(int m, int[] env);

    /** 描く先を段 {@code seg} にする（開いている層を閉じる。同じ段なら何もしない）。 */
    void openSegment(int seg);

    /** 描く先を保つ層 {@code i} にする（開いている層・段を閉じる。グループの効果の内側の層は段と祖先のグループを開いたまま）。 */
    void openLayer(int i);

    /** グループの効果の内側の層 {@code i} を、今の描く先へ画面の範囲 {@code [x0, x1) × [y0, y1)} だけ写す（描く順のこの位置で）。 */
    void paste(int i, int x0, int y0, int x1, int y1);

    /** 走査の後: 開いている描く先を閉じ、描いた層を仕上げる（フィルター）。答えは {@link #PACKED}・{@link #REDRAW}・{@link #GIVE_UP}。 */
    int pack();

    /**
     * 直前の {@link #pack} が {@link #GIVE_UP} を返した理由（{@link #BACKDROP} など）。{@code area} へ理由に掛かる画面の範囲
     * {@code {x0, y0, x1, y1}}（デバイス画素。背景を読んだ範囲・受け取れなかった層の範囲）を書く。範囲に依らない理由なら空（{@code x1 <= x0}）。
     */
    int refusal(int[] area);

    /**
     * 理由 {@code reason} の、範囲に依らない今の入力の値（BX-313E）: {@link #BACKDROP} は塗りの色と根の分離、{@link #RESOURCE} は作業用の層の
     * 予算の空き。簿記は、値が変われば（資源は増えれば）同じ層割りをまた試す。ほかの理由は 0。
     */
    long inputs(int reason);

    /**
     * 段と層を描く順に描画先へ重ねる（{@code region} は重ねる範囲の鋏。null は全面）。{@code order} の初めの {@code orderN} 個が段を区切る層の
     * 位置で、段は {@code orderN + 1} 個。重ねた画素の数（診断）を返す。
     */
    long composite(int[] region, int[] order, int orderN);

    /** フレームの終わり（例外でも）。{@code done} が偽なら画素は不定（次は全面）。 */
    void end(boolean done);

    /** 画素を全て捨てる（層を保たなくなった）。 */
    void drop();

    /** 持っている画素のバイト（計測と試験）。 */
    long heldBytes();
}
