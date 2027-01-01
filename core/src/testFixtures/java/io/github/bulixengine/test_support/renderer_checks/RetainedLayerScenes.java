package io.github.bulixengine.test_support.renderer_checks;

/**
 * GPU の描画器の保つ層（BX-296）の場面: 保つ値打ちのある重い中身（影と勾配の付いた字の行の多い箱）が、変形・不透明度・ぼかし（層自身の
 * フィルター）・混合（{@code mix-blend-mode}）で動き、グループの効果（ぼかし・不透明度）の内側でも動く。GL の {@code GpuRetainedLayersTest} と
 * Vulkan の {@code VkRetainedLayersTest} が同じ場面を使う。
 */
public final class RetainedLayerScenes {
    public static final int W = 400, H = 300;
    /** 保つ値打ちのある重い中身（影と勾配の付いた行の多い箱）。 */
    public static final String ROWS = "<p>retained layer row of text</p>".repeat(8);
    public static final String HEAVY = "p{margin:2px 0;border-radius:6px;background:linear-gradient(90deg,#fde,#def);box-shadow:0 1px 3px #0004;color:#123}";

    /** 動く箱の中身（字の行。GPU の描画器が保つ値打ちのある項目の多い中身。BX-313G）。 */
    static final String FEW_ROWS = "<p>kept row of text</p>".repeat(16);

    /**
     * 変形・不透明度・ぼかし・混合の層（CPU の {@code RetainedLayersTest} の舞台と同じ形）。動く箱は字の行を持つ（GPU の描画器は画素の塗りの
     * 安い箱を保たず項目の多い箱を保つので〈BX-313G〉、CPU と GPU が同じ層を保つ中身にする）。
     */
    public static final String STAGE = "<style>body{margin:0;background:#102;font:16px sans-serif}"
            + "p{margin:1px 0;font:9px sans-serif;color:#fff;border-radius:3px;background:linear-gradient(90deg,#536,#365);box-shadow:0 1px 2px #0006}"
            + "@keyframes spin{to{transform:rotate(360deg)}}"
            + "@keyframes drift{from{transform:translate(0,0) scale(1)}to{transform:translate(120px,40px) scale(1.35)}}"
            + "@keyframes fade{from{opacity:.2}to{opacity:1}}"
            + "#stage{position:absolute;left:10px;top:10px;width:380px;height:200px;overflow:hidden;border-radius:36px;background:#214}"
            + ".a{position:absolute;left:40px;top:20px;width:120px;height:120px;border-radius:50%;"
            + "background:radial-gradient(circle,#f39,rgba(255,51,153,0) 70%);filter:blur(8px);mix-blend-mode:screen;"
            + "animation:drift 900ms ease-in-out infinite alternate}"
            + ".s{position:absolute;left:220px;top:60px;width:70px;height:70px;background:linear-gradient(135deg,#fd7,#f71);"
            + "border-radius:12px;opacity:.8;color:#123;animation:spin 1.3s linear infinite}"
            + ".f{position:absolute;left:300px;top:150px;width:50px;height:30px;background:#3c9;animation:fade 700ms infinite alternate}"
            + ".c{position:absolute;left:330px;top:140px;width:80px;height:80px;background:#9cf;animation:spin 2s linear infinite}"
            + ".t{position:absolute;left:20px;top:230px;color:#fff}</style>"
            + "<div id=stage><div class=a>" + FEW_ROWS + "</div><div class=s>spin" + FEW_ROWS + "</div><div class=f>" + FEW_ROWS + "</div><div class=c>"
            + FEW_ROWS + "</div></div><div class=t>static text over the page</div>";

    /** 重い箱が回り・拡大し・薄れ、掛け合わせの混合で重なる場面。 */
    public static final String SPIN_BLEND = "<style>body{margin:0;background:#eef;font:11px sans-serif}" + HEAVY
            + "@keyframes spin{from{transform:rotate(0deg) scale(1);opacity:.45}to{transform:rotate(200deg) scale(1.2);opacity:1}}"
            + "@keyframes hop{from{transform:translate(0,0)}to{transform:translate(110px,50px)}}"
            + "#a{position:absolute;left:30px;top:30px;width:170px;padding:6px;background:#fff;border-radius:12px;animation:spin 1.1s linear infinite alternate}"
            + "#b{position:absolute;left:150px;top:90px;width:170px;padding:6px;background:#fc6;mix-blend-mode:multiply;animation:hop .9s ease-in-out infinite alternate}"
            + ".bar{position:absolute;left:0;top:250px;width:400px;height:30px;background:#36c}</style>"
            + "<div id=a>" + ROWS + "</div><div id=b>" + ROWS + "</div><div class=bar></div>";

    /** グループの効果（ぼかし・不透明度）の内側で動く重い層（グループの層へ写す。BX-296 の形）。 */
    public static final String NESTED = "<style>body{margin:0;background:#102;font:11px sans-serif}" + HEAVY
            + "@keyframes hop{from{transform:translate(0,0)}to{transform:translate(90px,30px)}}"
            + "#g{position:absolute;left:10px;top:10px;width:380px;height:130px;filter:blur(3px)}"
            + "#o{position:absolute;left:10px;top:150px;width:380px;height:140px;opacity:.6;background:#246}"
            + ".m{position:absolute;left:20px;top:10px;width:150px;padding:4px;background:#fff;animation:hop 1s linear infinite alternate}</style>"
            + "<div id=g><div class=m>" + ROWS + "</div></div><div id=o><div class=m>" + ROWS + "</div></div>";

    /** 背景の無い重い層が動き、中の行が半透明の色を補間する（層の中身を描き直す範囲を消してから描かないと色が積もる）。 */
    public static final String TINT = "<style>body{margin:0;background:#eef;font:11px sans-serif}"
            + "p{margin:2px 0;border-radius:6px;background:linear-gradient(90deg,rgba(255,0,128,.25),rgba(0,128,255,.25));box-shadow:0 1px 3px #0004;color:#123}"
            + "@keyframes hop{from{transform:translate(0,0)}to{transform:translate(120px,40px)}}"
            + "@keyframes tint{from{background:rgba(255,0,0,.1)}to{background:rgba(0,0,255,.35)}}"
            + "#l{position:absolute;left:20px;top:20px;width:200px;animation:hop 1s linear infinite alternate}"
            + "#l p.t{animation:tint .5s linear infinite alternate}</style>"
            + "<div id=l>" + ROWS + "<p class=t>tinted row</p>" + ROWS + "</div>";

    /** 重ねる形を受け取れない（斜めの変形の）層割り。 */
    public static final String SKEWED = SPIN_BLEND.replace("rotate(200deg) scale(1.2)", "skewX(30deg)");

    /**
     * 補間の間だけ保つ層ができる頁（BX-313K）: 重い箱の変形のトランジションと、グループの効果（不透明度）の内側の重い箱の変形のトランジション。
     * 補間が始まると保つ層が 0 から入り、止まると 0 へ抜ける（{@link #enterLeaveSteps}）。{@code #q} の補間はフレームの間隔より短く、層が入った
     * 次のフレームに抜ける（抜けるフレームの走査の記録は層の中の座標で、層を重ねた範囲を足さないと前の位置の絵が残る）。
     */
    public static final String ENTER_LEAVE = "<style>body{margin:0;background:#eef;font:11px sans-serif}" + HEAVY
            + "#m{position:absolute;left:20px;top:20px;width:160px;padding:4px;background:#fff;transition:transform 100ms linear}"
            + "#m.go{transform:translate(150px,30px) rotate(10deg)}"
            + "#g{position:absolute;left:10px;top:170px;width:380px;height:120px;opacity:.7;background:#246;overflow:hidden}"
            + "#k{width:150px;padding:4px;background:#fc6;transition:transform 100ms linear}#k.go{transform:translateX(200px)}"
            + "#q{position:absolute;left:250px;top:60px;width:120px;padding:4px;background:#cfc;transition:transform 10ms linear}"
            + "#q.go{transform:translate(-40px,50px)}"
            + ".o{position:absolute;left:330px;top:20px;width:50px;height:40px;background:#36c}</style>"
            + "<div id=m>" + ROWS + "</div><div id=g><div id=k>" + ROWS + "</div></div><div id=q>" + ROWS + "</div><div class=o></div>";

    /** {@link #ENTER_LEAVE} の手順（1 つが 1 フレーム）: 箱ごとに補間を始め、止まるまで描く（層が入って抜ける）を、行きと帰りで 6 回。 */
    public static java.util.List<java.util.function.Consumer<io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost>> enterLeaveSteps() {
        var steps = new java.util.ArrayList<java.util.function.Consumer<io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost>>();
        for (String[] s : new String[][]{{"m", "go"}, {"k", "go"}, {"m", ""}, {"k", ""}, {"q", "go"}, {"q", ""}}) {
            steps.add(v -> v.root().getNodeById(s[0]).setAttribute("class", s[1]));
            for (int i = 0; i < (s[0].equals("q") ? 2 : 9); i++) steps.add(v -> { });
        }
        return steps;
    }

    private RetainedLayerScenes() {
    }
}
