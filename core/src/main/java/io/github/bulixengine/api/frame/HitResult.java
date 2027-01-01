package io.github.bulixengine.api.frame;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * フレームの当たり判定の答え（計画書 §2.5 の BX-362。{@link FrameSnapshot#hitTest}・{@link FrameSnapshot#localCoords}・
 * {@link FrameSnapshot#scrollContainersAt}）。ゲームへの即時の振り分け（押下を UI とゲームのどちらへ渡すか）に使う。
 *
 * @param element     当たった要素（文字に当たれば文字を持つ要素、疑似要素に当たれば持ち主の要素。DOM の事象の対象と同じ）
 * @param localX      要素の枠の箱（border-box）の左上を原点にした、要素と祖先の変形を戻した後の点の X（CSS px）
 * @param localY      同じく Y（CSS px）
 * @param interaction 押すと何が起きるか（要素か最も近い祖先の種類から。描いたフレームのシーンだけで決める）
 */
@ApiStatus.AvailableSince("2.0")
public record HitResult(ElementHandle element, double localX, double localY, Interaction interaction) {
    public HitResult {
        Objects.requireNonNull(element, "element");
        Objects.requireNonNull(interaction, "interaction");
    }

    /**
     * 当たった所の対話の種別。要素の種類だけで決める（{@code disabled}・{@code inert}・リスナーの有無は論理の側の入力の結果
     * {@link io.github.bulixengine.api.input.InputResult InputResult} で分かる）。
     */
    public enum Interaction {
        /** 文字・絵・枠など、押しても既定の動作の無い所。 */
        NONE,
        /** 押すと動く部品（リンク・ボタン・チェックボックス・ラジオ・{@code select}・{@code summary}・{@code label}）とその中身。 */
        ACTIVATE,
        /** キャレットを置いて文字を入れる欄（1 行の文字の {@code input}・{@code textarea}）とその中身。 */
        EDIT,
        /** スクロールバー（つまみ・溝・矢印）。 */
        SCROLLBAR
    }
}
