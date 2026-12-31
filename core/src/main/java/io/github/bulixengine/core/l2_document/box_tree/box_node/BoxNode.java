package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_types.MarkerRules;
import io.github.bulixengine.core.l2_document.box_tree.box_types.PopoverLink;
import io.github.bulixengine.core.l2_document.box_tree.box_types.RememberedScroll;
import io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

/**
 * 入力の箱（Engine v3 BX-170）。可変の状態を一切持たない不変の記述で、{@code BoxTreeCompiler} が作る。
 *
 * <p>変わっていない部分木は前回と<b>同じインスタンス</b>が返るので、下流（レイアウトのキャッシュ）は参照同一性（{@code ==}）で
 * 「入力が同じ」を判定できる。{@code equals} / {@code hashCode} は定義しない（同一性のまま。弱参照の表の鍵にもなる）。</p>
 *
 * <p>{@link #node} は DOM の節への参照。旧計画の {@code int nodeId} ではなく参照にしたのは、DOM の番号が節の削除で解放され
 * 再利用される（{@code NodeIds}）ため、番号で「前回と同じ節か」を比べると別の節を取り違えるからである
 * （§3.3 BX-170 の知見）。描画・当たり判定・補間の鍵が要る番号と鍵は、箱を作るときに節から写した {@link #number}・{@link #key()}
 * （BX-323D・決定 DN）を読み、{@link #node} の中身を読まない（論理の側だけが要素として使う不透明な参照）。</p>
 *
 * <p><b>2 つの木</b>（BX-176。計画書 §3.4.2-3）: {@code BoxTreeCompiler} が返す木は<b>最新の全ての群</b>を持つ。レイアウトが読むのは
 * {@link #layout} を辿った<b>レイアウトの入力の木</b>で、描画だけの変化（{@code color} など。{@code Style#sameLayout}）では前回の
 * 箱のまま（{@code ==}）なので、レイアウトのキャッシュが外れない。普段は {@code layout == this} で 2 つの木は全ての節を共有し、
 * 描画だけが変わった節とその祖先だけが、最新の群を持つ別の箱になる（その {@link #layout} は前回の箱で、描画だけの群は古いまま。
 * レイアウトは描画だけの群を読まない〔{@code LayoutPaintGuardTest}〕）。最新の木とレイアウトの入力の木は同じ形（{@link #children}・
 * {@link #flow} の位置が対応する）なので、描画は 2 つを位置で並走して読む。</p>
 */
public final class BoxNode {
    /**
     * 疑似要素の種類（BX-181）。疑似要素の箱とその中の文字の節は持ち主の要素の節を {@link #node} に持つ。{@link #ANONYMOUS} は表の匿名の箱
     * （BX-183。{@link TableBoxes}）で、包んだ子の親の節を {@link #node} に持ち、{@link #children} は包んだ子の並び。
     */
    public enum Pseudo {
        NONE, BEFORE, AFTER, MARKER, ANONYMOUS,
        /** {@code display: list-item} の {@code ::before} / {@code ::after} のマーカー（{@code ::before::marker}。CSS Pseudo 4 §4.1。BX-345 ㉑）。 */
        BEFORE_MARKER, AFTER_MARKER,
        /** {@code ::first-letter} の箱とその中の文字（BX-345。{@link FirstLetterBoxes}。文字の箱の節は持ち主、中の文字の節は元の文字の節）。 */
        FIRST_LETTER,
        /** {@code <textarea>} の中身: 見えている値の文字（BX-345 ⑳。{@code PseudoBoxes#value}。節は欄で、欄の子の文字〔既定の値〕は箱を持たない）。 */
        VALUE,
        /** あふれた行の末に描く文字列と、切って見えない原子の入れ物（{@code text-overflow}。{@link #overflowPart}。箱の木には現れない。BX-345 ㉒）。 */
        ELLIPSIS,
        /** {@code ::first-line} の背景を描く、最初の行の箱（{@link #firstLinePart}。箱の木には現れない。BX-345 ㉓）。 */
        FIRST_LINE;

        /** 生成した箱の層の鍵に入れる名前（小文字。鍵を作るたびに名前を変換しない）。 */
        public final String keyName = name().toLowerCase(java.util.Locale.ROOT);
        /** 持ち主の鍵の後ろに付ける文字列（箱と、その中の文字の箱）。 */
        public final String keySuffix = "_" + keyName, textKeySuffix = keySuffix + "_txt";

        /** この種類の箱（要素なら {@link #NONE}）が {@code list-item} のときの、マーカーの種類。 */
        public Pseudo markerOf() {
            return this == BEFORE ? BEFORE_MARKER : this == AFTER ? AFTER_MARKER : MARKER;
        }

        /** どれかの箱のマーカーか。 */
        public boolean marker() {
            return this == MARKER || this == BEFORE_MARKER || this == AFTER_MARKER;
        }
    }

    /** 元の DOM の節（文書の根も含む）。疑似要素の箱では持ち主の要素。 */
    public final HtmlNode node;
    /**
     * 節の番号（BX-323D・決定 DN。箱を作るときに {@link #node} から写した {@code HtmlNode#nodeId}。節の無い箱は 0。疑似要素・匿名の箱は持ち主の番号）。
     * 確定したフレームの層の番号・補間の鍵・スクロールの鍵はこれを読み、描く時点の DOM を読まない（以前は描くたびに節から引き、フレームの後で
     * 節を外すと番号が 0 になって動いていた箱が始めの位置に戻った）。番号が変われば箱が変わる（{@link #sameIdentity}）。レイアウトの入力の照合には
     * 入れない（レイアウトの入力の箱 {@link #layout} は古い番号を持ちうる。読み手は最新の箱を読む）。
     */
    public final int number;
    /**
     * 節から写した文字列（節が持つ文字列の参照）。要素なら層の鍵の元（作者の {@code id} か節の派生鍵 {@code ~番号}。疑似要素・匿名の箱は持ち主の鍵）で、
     * {@code id} だけの変更も箱の変化として下流（シーン・ホストの中身）へ届く。文字の節なら DOM の文字列（{@link #source}）で、見える文字
     * {@link #text} の変わらない変更（大文字で見せる文字・まとまる空白の書き換え）も、箱の変化として編集へ届く（BX-381）。
     */
    private final String copied;
    /** 節の印（{@link #IN_DOCUMENT}・{@link #VIRTUAL}・{@link #TEXT_NODE}）。 */
    private final byte identity;
    /** {@link #identity}: 節が文書に繋がっている（{@link #paintHandle} が番号を返す）。 */
    private static final byte IN_DOCUMENT = 1;
    /** {@link #identity}: 節が DOM に無い使い捨ての節（画像のマーカーの {@code img}。{@code HtmlNode#isPseudoNode}）。 */
    private static final byte VIRTUAL = 2;
    /** {@link #identity}: 文字の節の箱（{@link #copied} は DOM の文字列）。 */
    private static final byte TEXT_NODE = 4;
    /**
     * カスケードの算出スタイル（BX-160 の不変 {@link Style}。物理のプロパティのまま。BX-307 で軸を入れ替えた写しを廃した）。文字の節は親の
     * 継承群を共有した {@link Style#forTextChild}。レイアウトは組んでいる流れの書字方向の論理の軸で読む（{@code LogicalBox}）。
     */
    public final Style style;
    /**
     * この箱をコンパイルした文脈の符号: 下位 4 ビットは箱を置く流れ（親の内容）の書字方向（{@code WritingModes} の定数）、
     * {@code BoxTreeCompiler#ITEM} は flex・grid の項目の印。生成した箱（疑似要素・マーカーとその中身）も書字方向を持つ（BX-399B。以前は 0 で、
     * 持ち主が自分の {@code writing-mode} を宣言していると、置かれた流れが変わっても前の軸で測った内在サイズが残った）。表の匿名の箱だけは 0 で、
     * 包んだ子の箱が持つ。
     */
    public final short context;
    /**
     * 書字方向の根の符号（BX-307）: 根でなければ 0、根なら {@link #WRITING_ROOT} と自分の書字方向（{@code WritingModes} の定数）。根は書字方向が
     * 親の内容と違うブロックコンテナ・flex・grid・表の箱で（疑似要素も。置換要素は根にならない）、自分の書字方向で組まれる
     * （{@code OrthogonalFlow}）。
     */
    public final byte orthogonal;
    /** {@link #orthogonal} の根の印。 */
    public static final int WRITING_ROOT = 0x10;
    public final BoxKind kind;
    /**
     * 木の上の位置の役割（文書の根・ルート要素。BX-320）。箱を作るときに 1 回だけ DOM から写した不変の値で、レイアウトは生きた DOM の木を
     * 読まずにこれを読む。疑似要素・匿名の箱・文字の節は {@link BoxRole#NONE}。要素の名前で決まる役割は {@link #def}。
     */
    public final BoxRole role;
    /**
     * 要素の定義（BX-323C・決定 DM。{@code ElementRegistry} から箱を作るときに 1 回だけ引いた不変の参照）。レイアウト・シーンの組み立て・描画・
     * 当たり判定は要素の名前を読まず、これの欄（役割・置換の種類・部品ほか）を読む。疑似要素・匿名の箱は {@code StandardElements#GENERIC}、
     * 文字の節は {@code StandardElements#TEXT}。
     */
    public final ElementDefinition def;
    /** 文字の節だけ非 null。親の {@code white-space} で正規化し {@code text-transform} を掛けた中身（{@link TextContent}）。 */
    public final String text;
    /**
     * DOM の子の箱の並び（32 子のチャンク列。DOM の子と 1 対 1 で、{@code BoxTreeCompiler} が前回の木と照合する）。
     * 葉と {@link BoxKind#NONE} は {@link BoxChunk#EMPTY}。
     */
    public final BoxChildren children;
    /** 疑似要素なら種類（それ以外は {@link Pseudo#NONE}）。 */
    public final Pseudo pseudo;
    /**
     * レイアウトが並べる子: {@link #children} の前後に {@code ::before} / {@code ::after} の箱を 1 個ずつのチャンクで足した並び。
     * 疑似要素が無ければ {@link #children} と同じ参照（追加の確保なし）。表の構造を補う箱が要る親では、匿名の表・行・セルで包み
     * 表・行グループ・行の子の空白だけの文字を除いた並び（{@link TableBoxes}。要らなければ同じ参照）。
     */
    public final BoxChildren flow;
    /**
     * 希少な入力（置換要素・マーカー・表の span・ポップオーバー・{@code ::first-line}・{@code ::backdrop}・覚えたスクロール量。BX-312C）。
     * どれも持たない箱は共有の {@link BoxExtras#NONE}（null にならない）。読み手は下の口（{@link #replaced()} ほか）から読む。
     */
    public final BoxExtras extras;
    /**
     * 描画が読む DOM の値の写し（{@link DomValues}。BX-195・決定 F。写すものが無ければ {@link DomValues#NONE}。null にならない）。
     * 描画だけが読む（レイアウトの入力の照合に入れない）。描画は生きた DOM を読まず、属性だけの変化も最新の箱の変化として届く。
     */
    public final DomValues values;
    /**
     * 走っている {@code transform}・{@code opacity} の補間があるか（{@code StackingMotion}。BX-306）。値が none でも重ねの文脈を作る。ビューが
     * 台帳（{@code ChangeKind.MOTION}）で届ける。描画だけが読む（レイアウトの入力の照合に入れない）。
     */
    public final boolean motionStacking;
    /**
     * レイアウトの入力の箱（BX-176。クラスの説明の「2 つの木」）。自分（{@code this}）か、描画だけが違う前回の箱か、子孫に描画だけが
     * 違う箱がある最新の箱のために作った、子を全て {@link #layout} に替えた箱。{@code layout.layout == layout} が常に成り立つ。
     */
    public final BoxNode layout;
    /**
     * 流れだけを替えた写し（{@code ::first-letter} の道。{@link FirstLetterBoxes}）なら元の箱、それ以外は null。写しは持ち主の {@link #flow} にだけ
     * 現れ、{@link #children} には現れない（箱の木の組み立てが DOM の子と照合するのは元の箱）。
     */
    private final BoxNode original;

    public BoxNode(HtmlNode node, Style style, BoxKind kind, String text, BoxChildren children) {
        this(node, style, kind, text, children, Pseudo.NONE, null, null, BoxExtras.NONE, 0, null);
    }

    /**
     * {@code before} / {@code after} は疑似要素の箱、{@code extras} は希少な入力（{@link #extras}）。{@code prevLayout} は同じ箱の前回の
     * レイアウトの入力の箱（{@link #layout}。無ければ null）、{@code context} は箱を置く流れの書字方向（{@link #context}）。
     */
    public BoxNode(HtmlNode node, Style style, BoxKind kind, String text, BoxChildren children, Pseudo pseudo, BoxNode before, BoxNode after,
            BoxExtras extras, int context, BoxNode prevLayout) {
        this(node, style, kind, text, children, pseudo, before, after, extras, context, prevLayout, DomValues.NONE);
    }

    /** {@code values} は描画が読む DOM の値の写し（{@link #values}。DOM に無い使い捨ての節の箱で、その節の属性を描画へ渡すとき）。 */
    public BoxNode(HtmlNode node, Style style, BoxKind kind, String text, BoxChildren children, Pseudo pseudo, BoxNode before, BoxNode after,
            BoxExtras extras, int context, BoxNode prevLayout, DomValues values) {
        this(node, style, kind, text, children, pseudo, before, after, extras, null, context, 0, values, false, prevLayout);
    }

    /** 子を包む匿名の箱（表の匿名の箱）。{@code prevFlow} は同じ箱の前回の {@link #flow}（無ければ null）。 */
    BoxNode(HtmlNode node, Style style, BoxKind kind, BoxChildren children, Pseudo pseudo, BoxExtras extras, BoxChildren prevFlow) {
        this(node, style, kind, null, children, pseudo, null, null, extras, prevFlow, 0, 0, DomValues.NONE, false, null);
    }

    /**
     * 箱の全ての入力。{@code prevFlow} は同じ節の前回の {@link #flow}（匿名の表の箱を前回の参照のまま使うための候補。無ければ null）。
     * {@code context} は文脈の符号（{@link #context}）、{@code orthogonal} は書字方向の根の符号（{@link #orthogonal}）。{@code values} は描画が
     * 読む DOM の値の写し（BX-195）、{@code motionStacking} は走っている補間の重ねの文脈（{@link #motionStacking}。BX-306）、
     * {@code prevLayout} は同じ箱の前回のレイアウトの入力の箱（BX-176。無ければ null）。
     */
    public BoxNode(HtmlNode node, Style style, BoxKind kind, String text, BoxChildren children, Pseudo pseudo, BoxNode before, BoxNode after,
            BoxExtras extras, BoxChildren prevFlow, int context, int orthogonal, DomValues values,
            boolean motionStacking, BoxNode prevLayout) {
        this.original = null;
        this.motionStacking = motionStacking;
        this.values = values != null ? values : DomValues.NONE;
        this.extras = extras;
        this.node = node;
        this.number = node != null ? node.nodeId() : 0;
        this.copied = copyOf(node);
        this.identity = identityOf(node);
        this.style = style;
        this.context = (short) context;
        this.orthogonal = (byte) orthogonal;
        this.kind = kind;
        this.text = text;
        this.children = children;
        this.pseudo = pseudo;
        BoxNode marker = extras.marker();
        BoxNode lead = marker != null && MarkerRules.inside(kind, style) ? marker : null;
        BoxChildren raw = before == null && after == null && lead == null ? children : BoxChildren.withPseudos(lead, before, children, after);
        BoxChildren fixed = TableBoxes.fixup(node, style, kind, raw, prevFlow);
        this.flow = extras.firstLetter() != null ? FirstLetterBoxes.split(fixed, extras.firstLetter(), extras.images(), node, prevFlow) : fixed;
        this.role = BoxRole.of(node, pseudo, kind);
        this.def = pseudo != Pseudo.NONE || node == null ? (kind == BoxKind.TEXT ? StandardElements.TEXT : StandardElements.GENERIC)
                : node.definition();
        this.layout = layoutOf(prevLayout, before, after);
    }

    /**
     * 元の箱 {@code source} のスタイル・疑似要素の種類・文字・流れを替えた写し（{@code ::first-letter} の道と、分けた文字。{@link FirstLetterBoxes}）。
     * 写しは自分自身をレイアウトの入力とする（2 つの木はそれぞれの持ち主が分ける）。
     */
    BoxNode(BoxNode source, Style style, Pseudo pseudo, String text, BoxChildren flow) {
        this.original = source;
        this.motionStacking = source.motionStacking;
        this.values = source.values;
        this.extras = source.extras;
        this.node = source.node;
        this.number = source.number;
        this.copied = source.copied;
        this.identity = source.identity;
        this.style = style;
        this.context = source.context;
        this.orthogonal = source.orthogonal;
        this.kind = source.kind;
        this.text = text;
        this.children = source.children;
        this.pseudo = pseudo;
        this.flow = flow;
        this.role = pseudo == source.pseudo ? source.role : BoxRole.NONE;
        this.def = pseudo == source.pseudo ? source.def : StandardElements.TEXT;
        this.layout = this;
    }

    /**
     * ブロックコンテナ {@code owner} のあふれた行（{@code text-overflow}。BX-345 ㉒）のために描く側が足す箱: 行の末に描く文字列 {@code text}、または
     * （null なら）切って見えない原子の入れ物。書式は {@code style}。箱の木には入れず、描く側が行の記録（{@code LineCut}）から作る。
     */
    public static BoxNode overflowPart(BoxNode owner, Style style, String text) {
        return new BoxNode(owner.node, style, text != null ? BoxKind.TEXT : BoxKind.INLINE, text, BoxChunk.EMPTY, Pseudo.ELLIPSIS, null, null,
                BoxExtras.NONE, owner.flowInside(), null);
    }

    /** ブロックコンテナ {@code owner} の {@code ::first-line} の背景を描く箱（{@link #overflowPart} と同じく描く側が足す。画像の写しは持ち主のもの。BX-345 ㉓）。 */
    public static BoxNode firstLinePart(BoxNode owner) {
        return new BoxNode(owner.node, owner.firstLine(), BoxKind.INLINE, null, BoxChunk.EMPTY, Pseudo.FIRST_LINE, null, null,
                BoxExtras.images(owner.extras.images()), owner.flowInside(), null);
    }

    /** 子を置く流れの書字方向（書字方向の根なら自分の、それ以外は置かれた流れの）。 */
    public int flowInside() {
        return (orthogonal != 0 ? orthogonal : context) & 0x0F;
    }

    /** 写しなら元の箱、それ以外は自分（{@link #original}）。 */
    BoxNode original() {
        return original != null ? original : this;
    }

    /**
     * レイアウトの入力の箱を決める（BX-176）。レイアウトに効く入力（{@link Style#sameLayout} の群・種類・文字・子のレイアウトの入力の箱
     * ほか）が前回の {@code prevL} と同じなら {@code prevL}、子が全て自分自身をレイアウトの入力とするなら自分、どちらでもなければ子を
     * レイアウトの入力の箱に替えて作る。
     */
    private BoxNode layoutOf(BoxNode prevL, BoxNode before, BoxNode after) {
        BoxChildren kidsL = children.layoutView(prevL != null ? prevL.children : null);
        BoxNode bL = before != null ? before.layout : null, aL = after != null ? after.layout : null;
        BoxNode marker = extras.marker(), mL = marker != null ? marker.layout : null;
        if (prevL != null && prevL.sameLayoutInput(this, kidsL, bL, aL, mL)) return prevL;
        if (kidsL == children && bL == before && aL == after && mL == marker) return this;
        return new BoxNode(node, style, kind, text, kidsL, pseudo, bL, aL, extras.withMarker(mL), prevL != null ? prevL.flow : null,
                context, orthogonal, values, motionStacking, null);
    }

    /** この（前回のレイアウトの入力の）箱が、新しい箱 {@code b}（子のレイアウトの入力は {@code kidsL} ほか）とレイアウトに効く入力で同じか。 */
    private boolean sameLayoutInput(BoxNode b, BoxChildren kidsL, BoxNode bL, BoxNode aL, BoxNode mL) {
        BoxExtras e = extras, be = b.extras;
        Style fl = e.firstLine(), bfl = be.firstLine(), fx = e.firstLetter(), bfx = be.firstLetter();
        if (node != b.node || kind != b.kind || pseudo != b.pseudo || role != b.role || def != b.def || children != kidsL || e.marker() != mL || e.ordinal() != be.ordinal()
                || context != b.context || orthogonal != b.orthogonal || Float.compare(e.lineBasis(), be.lineBasis()) != 0 || e.span() != be.span() || !java.util.Objects.equals(text, b.text)
                || !java.util.Objects.equals(e.replaced(), be.replaced()) || !java.util.Objects.equals(e.popover(), be.popover())
                || !java.util.Objects.equals(e.anchorScroll(), be.anchorScroll())
                || pseudoChild(Pseudo.BEFORE) != bL || pseudoChild(Pseudo.AFTER) != aL
                || (fl == null ? bfl != null : bfl == null || !fl.sameLayout(bfl))
                || (fx == null ? bfx != null : bfx == null || !fx.sameLayout(bfx))
                || !style.sameLayout(b.style)) return false;
        return true;
    }

    /** 節 {@code n} から写す文字列（{@link #copied}。節の無い箱は null）。 */
    private static String copyOf(HtmlNode n) {
        return n == null ? null : n.nodeType == NodeType.TEXT ? n.text() : n.key();
    }

    private static byte identityOf(HtmlNode n) {
        if (n == null) return 0;
        return (byte) ((n.paintHandle() != 0 ? IN_DOCUMENT : 0) | (n.isPseudoNode() ? VIRTUAL : 0) | (n.nodeType == NodeType.TEXT ? TEXT_NODE : 0));
    }

    /**
     * この箱が節 {@code n} の今の番号・文字列・印を写しているか（BX-323D。箱を使い回す前に確かめる。{@code id} だけの変更・見える文字の変わらない
     * 文字列の変更・番号の振り直し・文書への出入りで箱を作り直す）。
     */
    public boolean sameIdentity(HtmlNode n) {
        return n == node && (n == null || (number == n.nodeId() && java.util.Objects.equals(copied, copyOf(n)) && identity == identityOf(n)));
    }

    /**
     * 文字の節の、整える前の DOM の文字列（箱を作るときに写した値。{@link #text} の元。ほかの箱は null）。編集が、見える文字と節の中の位置を
     * 対応させるのに読む（BX-381）。{@code <textarea>} の中身（{@link Pseudo#VALUE}）なら、見えている値。
     */
    public String source() {
        return (identity & TEXT_NODE) != 0 ? copied : pseudo == Pseudo.VALUE ? values.text() : null;
    }

    /** 編集できる文字を持たない生成した箱か（{@code ::first-letter} の文字と {@code <textarea>} の中身は、生成した箱でも編集する文字）。 */
    public boolean uneditable() {
        return pseudo != Pseudo.NONE && pseudo != Pseudo.FIRST_LETTER && pseudo != Pseudo.VALUE;
    }

    /** 作者の {@code id}（箱を作るときに写した値。無ければ空）。 */
    public String authorId() {
        return copied != null && (identity & TEXT_NODE) == 0 ? copied : "";
    }

    /**
     * 層の鍵（BX-323D。箱を作るときに写した値から: 作者の {@code id} があればそれ、無ければ番号から導いた {@code ~番号}〔文字の節は {@code ~t番号}〕。
     * 疑似要素・匿名の箱は持ち主の鍵。節の無い箱は空）。
     */
    public String key() {
        if (node == null) return "";
        return (identity & TEXT_NODE) != 0 ? HtmlNode.DERIVED_TEXT_KEY_PREFIX.concat(Integer.toString(number)) : copied;
    }

    /**
     * 描画項目の整数鍵に使う番号（BX-323D。文書に繋がっていなかった節は 0。{@code HtmlNode#paintHandle} を箱を作るときに写した値）。疑似要素・
     * 匿名の箱は持ち主の番号。
     */
    public int paintHandle() {
        return (identity & IN_DOCUMENT) != 0 ? number : 0;
    }

    /** DOM に無い使い捨ての節の箱か（画像のマーカーの {@code img}。BX-323D。以前は描画が {@code HtmlNode#isPseudoNode} を読んだ）。 */
    public boolean virtualNode() {
        return (identity & VIRTUAL) != 0;
    }

    /** {@link #flow} に足した疑似要素の箱（{@code ::before} / {@code ::after}。{@code ::marker} は {@link #marker}。無ければ null）。 */
    public BoxNode pseudoChild(Pseudo which) {
        if (which == Pseudo.MARKER) return extras.marker();
        if (flow == children || pseudo != Pseudo.NONE) return null; // 疑似要素の中の文字は、持ち主と同じ種類を名乗る
        BoxNode p = pseudoIn(flow, which);
        return p != null ? p.original() : null; // ::first-letter の道の写しは元の箱
    }

    /** 並び {@code kids} の先頭（末尾）の疑似要素の箱。表の匿名の箱に包まれていれば中を辿る（{@link TableBoxes}）。 */
    private static BoxNode pseudoIn(BoxChildren kids, Pseudo which) {
        if (kids.size() == 0) return null;
        if (which == Pseudo.BEFORE) {
            int first = kids.get(0).markerBox() ? 1 : 0;
            if (kids.size() <= first) return null;
            BoxNode b = kids.get(first);
            return wraps(b) ? pseudoIn(b.children, which) : b.pseudo == which ? b : null;
        }
        BoxNode b = kids.get(kids.size() - 1);
        return wraps(b) ? pseudoIn(b.children, which) : b.pseudo == which ? b : null;
    }

    /** 子を包む匿名の箱（表の匿名の箱）か。 */
    private static boolean wraps(BoxNode b) {
        return b.pseudo == Pseudo.ANONYMOUS;
    }

    /**
     * 流れの外に出る箱（{@code position: absolute / fixed}）か。{@code display: none} の印と文字の箱は位置を持たないので除く。配置（流れから
     * 外す）と行の中の場面の組み立て（行の箱に入れない）が同じ判定を読む（BX-357 B2。位置の判定は {@code StyleFacts#outOfFlowPositioned}）。
     */
    public boolean outOfFlowPositioned() {
        return kind != BoxKind.NONE && kind != BoxKind.TEXT && style.facts.outOfFlowPositioned;
    }

    /** DOM に節を持たない箱（疑似要素・表の匿名の箱）か（{@link #pseudo} が {@link Pseudo#NONE} でない）。 */
    public boolean generated() {
        return pseudo != Pseudo.NONE;
    }

    /** {@code ::first-letter} の箱か、その中の文字の箱か（文字は文書のもので、描き分けるために箱だけを分けた。{@link Pseudo#FIRST_LETTER}）。 */
    public boolean firstLetterBox() {
        return pseudo == Pseudo.FIRST_LETTER;
    }

    /** {@code ::marker} の箱か（{@link Pseudo#marker}。描画が子の並びの先頭に置く外側のマーカー）。 */
    public boolean markerBox() {
        return pseudo.marker();
    }

    /** 表の匿名の箱か（{@link Pseudo#ANONYMOUS}）。 */
    public boolean anonymousTableBox() {
        return pseudo == Pseudo.ANONYMOUS;
    }

    /** 流れに入らない（{@code list-style-position: outside} の）マーカーの箱（無ければ null）。 */
    public BoxNode outsideMarker() {
        BoxNode marker = extras.marker();
        return marker != null && (flow.size() == 0 || flow.get(0) != marker) ? marker : null;
    }

    /** マーカーだけを差し替えた箱（{@code MarkerBoxes#renumber} が番号を直すとき）。 */
    public BoxNode withMarker(BoxNode m) {
        return new BoxNode(node, style, kind, text, children, pseudo, pseudoChild(Pseudo.BEFORE), pseudoChild(Pseudo.AFTER),
                extras.withMarker(m), flow, context, orthogonal, values, motionStacking, layout);
    }

    /** 生成内容と子の並びを差し替えた箱（{@code CounterPass} が番号を数え直すとき）。 */
    public BoxNode withGenerated(BoxNode marker, BoxNode before, BoxChildren kids, BoxNode after) {
        return new BoxNode(node, style, kind, text, kids, pseudo, before, after, extras.withMarker(marker), flow,
                context, orthogonal, values, motionStacking, layout);
    }

    /** 子の並びだけを差し替えた箱（{@code display: contents} の中の項目の番号を親が直すとき。{@code MarkerBoxes#renumber}）。 */
    public BoxNode withChildren(BoxChildren kids) {
        return new BoxNode(node, style, kind, text, kids, pseudo, pseudoChild(Pseudo.BEFORE), pseudoChild(Pseudo.AFTER), extras, flow,
                context, orthogonal, values, motionStacking, layout);
    }

    /**
     * 走っている補間の重ねの文脈（{@link #motionStacking}）だけを替えた箱（BX-306。疑似要素の箱は {@code PseudoBoxes} が作った後で写す）。
     * 同じ値なら自分。レイアウトの入力の箱は前のまま（描画だけが読む）。
     */
    public BoxNode withMotionStacking(boolean on) {
        if (on == motionStacking) return this;
        return new BoxNode(node, style, kind, text, children, pseudo, pseudoChild(Pseudo.BEFORE), pseudoChild(Pseudo.AFTER), extras,
                flow, context, orthogonal, values, on, layout);
    }


    /** 置換要素・部品なら大きさを決める入力の写し（{@link ReplacedInput}）。それ以外は null。 */
    public ReplacedInput replaced() { return extras.replaced(); }

    /**
     * リスト項目の {@code ::marker} の箱（{@code MarkerBoxes}。無ければ null）。{@code list-style-position: inside} なら {@link #flow} の
     * 先頭にも入る（行の中の原子）。{@code outside} なら流れに入らず、レイアウトが項目の左外に置く（{@link #outsideMarker}）。
     */
    public BoxNode marker() { return extras.marker(); }

    /** マーカーの箱なら組んだ番号（番号に依らなければ {@link MarkerRules#NO_ORDINAL}）。それ以外は {@link MarkerRules#NO_ORDINAL}。 */
    public int ordinal() { return extras.ordinal(); }

    /**
     * 表のセルの {@code colspan} / {@code rowspan}・列の {@code span} の属性の写し（BX-183。{@link TableBoxes#spanOf}）。属性はスタイルに
     * 現れないので入力側が写し、レイアウトは生きた DOM を読まない（属性だけの変化も箱の作り直しとして届く）。それ以外は 0。
     */
    public int span() { return extras.span(); }

    /** ポップオーバーの呼び出し元・ポップオーバー自身なら属性の写し（暗黙のアンカー。{@link PopoverLink}。BX-179）。それ以外は null。 */
    public PopoverLink popover() { return extras.popover(); }

    /**
     * ブロックコンテナの {@code ::first-line} のスタイル（無ければ null）。直交フローの根の中身を包む箱は根のものを持つ（1 行目は包む箱の
     * 行）。書体の指定が 1 行目の折り返しに効くので、レイアウトの入力の照合は {@link Style#sameLayout} で比べる。
     */
    public Style firstLine() { return extras.firstLine(); }

    /** ブロックコンテナの {@code ::first-letter} のスタイル（最初の文字を持つ箱から継承。最初の文字・規則が無ければ null。{@link FirstLetterBoxes}）。 */
    public Style firstLetter() { return extras.firstLetter(); }

    /**
     * Top Layer に入れる要素（{@code dialog}・{@code popover}）の {@code ::backdrop} のスタイル（規則が無い・他の要素は null。G5）。
     * 描画だけが読む（レイアウトの入力の照合に入れない）。
     */
    public Style backdrop() { return extras.backdrop(); }

    /**
     * Top Layer の表示順の番号（BX-313A・決定 DE。入っていなければ 0。大きいほど前面）。対話状態（{@code dialog.showModal()}・{@code showPopover()}
     * の順）の写しで、描画と当たり判定だけが読む（レイアウトの入力の照合に入れない）。
     */
    public int topLayer() { return extras.topLayer(); }

    /** 流れの外の箱のアンカーの覚えたスクロール量（{@link RememberedScroll}。全て 0・アンカーを使わない箱は null。G8）。レイアウトの入力。 */
    public RememberedScroll anchorScroll() { return extras.anchorScroll(); }

    /** 書字方向の根の行の軸の、初期包含ブロックの寸法（{@link BoxExtras#lineBasis}。根でなければ 0）。 */
    public float lineBasis() { return extras.lineBasis(); }

    /**
     * 中身が無い・空白だけで畳まれる文字の節か（ブロックの流れでは箱を作らない）。{@code pre-line} の改行は畳まれず強制改行になるので、改行を
     * 含めば畳まれない（CSS Text 3 §4.1.1。BX-353: 改行だけの {@code pre-line} の要素が高さ 0 になっていた）。
     */
    public boolean collapsibleWhitespace() {
        if (kind != BoxKind.TEXT) return false;
        if (!style.facts.whiteSpace.collapses()) return text.isEmpty();
        boolean keepsNewlines = style.facts.whiteSpace.preservesNewlines();
        for (int i = 0, n = text.length(); i < n; i++) {
            char c = text.charAt(i);
            if (c == '\n' && keepsNewlines) return false;
            if (c != ' ' && c != '\n' && c != '\t' && c != '\r' && c != '\f') return false;
        }
        return true;
    }

    @Override
    public String toString() {
        return kind == BoxKind.TEXT ? "#text\"" + text + "\"" : kind + "<" + node.tag + ">[" + children.size() + "]";
    }
}
