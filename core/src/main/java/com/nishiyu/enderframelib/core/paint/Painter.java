package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.SceneWalker.Group;
import com.nishiyu.enderframelib.core.paint.scene.Layerization;
import com.nishiyu.enderframelib.core.paint.scene.TransformTree;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import java.util.List;

/**
 * 走査の結果を受け取る描画側。項目・保持層の中身は層の文脈（{@link LayerContext}）で受け取り、項目の列の位置で走査器に問わない
 * （M3b-4c-2b-3b-2b-4a）。
 */
public interface Painter {
    /**
     * 走査器が描き直す範囲を決めた（シーンのあるフレーム。項目を描く前）。{@code damage} は根の段の範囲（null なら全面）、{@code layers} は保つ層
     * ごとの範囲（{@link #retain} が層を保たなければ層は無い）。false を返すと項目を描かない（範囲が空）。既定は true。
     */
    default boolean beginWalk(SceneDamage.Rects damage, LayerDamage layers) { return true; }

    /**
     * 層を保つ描画側が、変形の木 {@code transforms} の時刻 {@code nowMs} の層割り（{@link TransformTree#layers}）のうち保つ層を返す（M3g。
     * 計画書 §1.20 決定 CI〜CL）。描画器は画素のバイトの上限まで {@link Layerization#first} で絞る（値で決める。決定 CK ④）。走査器は返した
     * 層割りの層の中身を層の画素の座標で渡し、錨を {@link #retained} で、項目の属する層を {@link #target} で知らせる。既定は層を保たない
     * （{@link Layerization#NONE}。層割りを作らず、層の中身も根の座標で渡す）。シーンのあるフレームの走査の始めに 1 度だけ聞く。
     * {@code sceneDamage} はシーンの違い（{@link SceneDamage}。null は同じフレームの描き直し）: 前に保てなかった事情が変わったかを描画側が見る（M9-2E）。
     */
    default Layerization retain(TransformTree transforms, long nowMs, SceneDamage.Rects sceneDamage) { return Layerization.NONE; }

    /**
     * 保つ層を重ねる先（画面）の大きさ（デバイス画素の {@code {幅, 高さ}}。M3g-4 ②）: 走査器は保つ層ごとに、この範囲に見える所と余白だけの窓を
     * 層の画素にする（{@code WalkPoses#window}）。null なら窓を絞らず包含矩形の全部（既定）。{@link #retain} の後に 1 度だけ聞く。
     */
    default int[] compositeSize() { return null; }

    /**
     * 保つ層 {@code layer}（層割りの位置）の錨に来た（描く順。根の段はここで区切る。前に開いていたグループは閉じてある）。{@code anchor} は錨の項目、
     * {@code device} はその文脈（姿勢・不透明度は根の座標。クリップの持ち主は根の座標）、{@code local} は層の中の項目の基準（錨の局所の座標 →
     * 層の画素）、{@code w × h} は層の画素の大きさ、{@code envelope} は補間の全部の時刻に層が重なりうる画面の範囲（デバイス画素の
     * {@code {x0, y0, x1, y1}}。見積もれなければ null。M3g-5 ②）。呼び出しの間だけ有効。答えは層の中身を描くか（偽なら層の画素は前のフレームの
     * まま使うので、走査器は層の項目を描かない。M3g-10）。
     */
    default boolean retained(int layer, PaintItem anchor, LayerContext.Item device, Matrix2D local, int w, int h, int[] envelope) { return true; }

    /** 次に描く項目の属する保つ層（根の段は -1）。変わるときだけ呼ぶ（走査の始めは根の段）。 */
    default void target(int layer) {}

    /**
     * グループの効果の内側の保つ層 {@code layer}（{@code Layerization#nested}。M3g-8）の中身を描き終えた（描く先は根の段に戻り、祖先のグループは
     * 開いている）: 層の画素を今の描く先（一番内側のグループの層）へ、描く順のこの位置で写す。祖先の効果はグループを閉じるときにかかる。
     */
    default void paste(int layer) {}

    /**
     * {@link #beginWalk} が真を返した後に、描画側が描き直す範囲（CSS px のビューポート座標の矩形 {@code {x0, y0, x1, y1}} を 1 つ以上。外の画素は
     * 前のフレームのまま残す）。走査器はどれかと交わるチャンクだけをたどる（M3e-7。M3e-8 で矩形の列）。全部を描くなら null（既定）。
     */
    default float[] repaintBounds() { return null; }

    /**
     * 前のフレームに保った層が動く範囲（CSS px の矩形を 4 語ずつ。無ければ null。M3g-9）: 走査器は、{@code backdrop-filter} の読む範囲がこれに
     * 掛かれば、その要素を描き直す範囲に入れる（保つ層の動きは根の描き直す範囲に入らないが、背景を変える）。
     */
    default float[] movingBounds() { return null; }

    /**
     * 描き直す範囲を塗り直す単位（CSS px。M3g-9）: 正なら、描画器は範囲の矩形の外接矩形をこの大きさの格子（原点から）へ外へ広げた所を塗り直す
     * （CPU の描画器の 64×64 のタイル）。0 なら範囲の矩形だけ。走査器は、背景のフィルターの読む範囲が塗り直す所に掛かるかをこれで決める。
     */
    default float damageTile() { return 0f; }

    /**
     * 開いている層を、項目の祖先のグループ {@code want}（外側から内側の順）に合わせる。{@code want} は呼び出しの間だけ有効（走査が次の項目で
     * 使い回す。持ち続けるなら写す）。{@code at} は層を開く項目（グループの錨の子孫）の文脈で、開く層のクリップ（{@link Group#clip}）の
     * 持ち主の姿勢をここから引く（閉じるだけなら null。呼び出しの間だけ有効。M9-1 ①）。
     */
    void syncLayers(List<Group> want, LayerContext at);

    /**
     * 項目を描く。{@code el} は描く項目（呼び出しの間だけ有効な読み口。M3b-4.29）、{@code item} は項目の文脈（姿勢・補間値・クリップの持ち主。
     * 呼び出しの間だけ有効）、{@code flat} は層にしなかったグループの不透明度の積。
     */
    void drawItem(PaintItem el, LayerContext.Item item, float flat);

    /**
     * スクロールコンテナの中身 {@code content}（描画順で連続する節の子孫の項目）を、保持した層として扱うかを決める。
     * 既定は {@link RetainPlan#NONE}（ふつうに 1 項目ずつ描く）。層を保持できる描画側（GPU）だけが上書きする。
     *
     * <p>呼ぶのは、節の祖先にグループ（不透明度・フィルター）が無いときだけ。{@link RetainPlan#SKIP} を返したら、描画側は
     * 保持済みの層を {@link #drawRetained} で重ねるので、走査器は中身の項目を走査しない。{@link RetainPlan#RECORD} なら、
     * 中身の先頭の前で {@link #beginRetained}、末尾の後で {@link #endRetained} を呼ぶ（その間の項目は層へ描く）。</p>
     *
     * <p>中身の同一性の印は {@link LayerContext.Content#token}（M3b-4b-3b）: 同じ印なら、節の移動量以外は前に描いたときと同じ中身。
     * {@code content} は呼び出しの間だけ有効（覚えるなら {@link LayerContext.Content#id} で）。</p>
     */
    default RetainPlan planRetained(LayerContext.Content content) { return RetainPlan.NONE; }

    /** {@link RetainPlan#SKIP}: 保持済みの層を今の位置で重ねる。 */
    default void drawRetained(LayerContext.Content content) {}

    /** {@link RetainPlan#RECORD}: 中身の項目を、保持する層へ描き始める。 */
    default void beginRetained(LayerContext.Content content) {}

    /**
     * {@link RetainPlan#RECORD}: 中身を描き終えた。層を保存して重ねたら true。保持できなかった（描き方が層に向かない）なら、層を捨てて false を返す。
     * false のとき、走査器は同じ中身をふつうに描き直す。
     */
    default boolean endRetained(LayerContext.Content content) { return true; }

}
