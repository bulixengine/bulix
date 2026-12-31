package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import java.util.Arrays;

/**
 * ホストの文脈で描くときだけ見る GL の状態の表（BX-398。{@link GlHostState} の部品）。エンジンの命令はこれらが GL の既定の値だと見なして何も設定しない
 * （自前の文脈ではいつもそう）が、ホストが変えていれば、描く・送る・読む結果が変わる。{@link #save} が全て覚え、{@link #neutralize} が既定と違うものだけを
 * 既定にし、{@link #put} が変えたものだけを戻す。
 *
 * <p>エンジンが使う命令の結果を変える状態を足したら、ここか {@link GlHostState} に行を足す（ホストが全ての行を変えた文脈でも画素が同じことを
 * {@code HostStateTest} が見る）。GL では読み出せず戻せないもの（問い合わせ・transform feedback・条件つき描画の途中）は、番の約束
 * （{@code HostTurn}）でホストに断ってある。</p>
 */
final class GlGuestState {
    /** 切り替えの状態: 名前、エンジンに要る値（1 = 入）、使える版（それ未満の文脈では問わない）。 */
    private static final int[][] SWITCHES = {
            {GL_STENCIL_TEST, 0, 32}, {GL_COLOR_LOGIC_OP, 0, 32}, {GL_RASTERIZER_DISCARD, 0, 32}, {GL_DEPTH_CLAMP, 0, 32}, {GL_FRAMEBUFFER_SRGB, 0, 32},
            {GL_POLYGON_SMOOTH, 0, 32}, {GL_SAMPLE_ALPHA_TO_COVERAGE, 0, 32}, {GL_SAMPLE_ALPHA_TO_ONE, 0, 32}, {GL_SAMPLE_COVERAGE, 0, 32},
            {GL_SAMPLE_MASK, 0, 32}, {GL_SAMPLE_SHADING, 0, 40}, {GL_PRIMITIVE_RESTART, 0, 32}, {GL_PRIMITIVE_RESTART_FIXED_INDEX, 0, 43},
            {GL_CLIP_DISTANCE0, 0, 32}, {GL_CLIP_DISTANCE0 + 1, 0, 32}, {GL_CLIP_DISTANCE0 + 2, 0, 32}, {GL_CLIP_DISTANCE0 + 3, 0, 32},
            {GL_CLIP_DISTANCE0 + 4, 0, 32}, {GL_CLIP_DISTANCE0 + 5, 0, 32}, {GL_CLIP_DISTANCE0 + 6, 0, 32}, {GL_CLIP_DISTANCE0 + 7, 0, 32},
            {GL_MULTISAMPLE, 1, 32}, {GL_DITHER, 1, 32},
    };
    /** 画素の転送の状態のうち、既定が 0 のもの（詰め方と行の長さは {@link GlHostState} が持つ）。 */
    private static final int[] TRANSFERS = {GL_UNPACK_SWAP_BYTES, GL_UNPACK_SKIP_ROWS, GL_UNPACK_SKIP_PIXELS, GL_PACK_SWAP_BYTES, GL_PACK_SKIP_ROWS, GL_PACK_SKIP_PIXELS};
    /** {@link #put} の番号: 切り替え・転送の後に続く、1 つずつの状態。 */
    private static final int UNPACK_BUFFER = 0, PACK_BUFFER = 1, EQUATION = 2, POLYGON = 3, POLYGON_BACK = 4, RANGE = 5, CLIP = 6, SINGLES = 7;

    private final GlApi gl;
    private final GlSlotZero zero;
    private final int[] switches;
    private final boolean[] wanted;
    private final boolean clipControl;

    /** 既定と違ったので変えたもの（{@link #put} の番号のビット）。 */
    private long changed;
    private final boolean[] differs;
    private final int[] transfers = new int[TRANSFERS.length];
    private int unpackBuffer, packBuffer, equationRgb, equationAlpha, clipOrigin, clipDepth;
    private final int[] polygon = new int[2];
    private final float[] range = new float[2];

    GlGuestState(GlApi gl, GlSlotZero zero) {
        this.gl = gl;
        this.zero = zero;
        this.clipControl = gl.version(4, 5) || gl.extension("GL_ARB_clip_control");
        int[] caps = new int[SWITCHES.length + 1];
        boolean[] on = new boolean[caps.length];
        int n = 0;
        for (int[] s : SWITCHES) {
            if (!gl.version(s[2] / 10, s[2] % 10)) continue;
            on[n] = s[1] != 0;
            caps[n++] = s[0];
        }
        // 互換の文脈にだけ残る、シェーダーの後の判定（コアの文脈で問うと GL の誤りになる）
        if ((gl.glGetInteger(GL_CONTEXT_PROFILE_MASK) & GL_CONTEXT_COMPATIBILITY_PROFILE_BIT) != 0) caps[n++] = GL_ALPHA_TEST;
        this.switches = Arrays.copyOf(caps, n);
        this.wanted = Arrays.copyOf(on, n);
        this.differs = new boolean[n];
    }

    /** 今の値を全て読む（何も変えない）。 */
    void save() {
        changed = 0;
        for (int i = 0; i < switches.length; i++) differs[i] = gl.glIsEnabled(switches[i]) != wanted[i];
        for (int i = 0; i < TRANSFERS.length; i++) transfers[i] = gl.glGetInteger(TRANSFERS[i]);
        unpackBuffer = gl.glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        packBuffer = gl.glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING);
        equationRgb = gl.glGetInteger(GL_BLEND_EQUATION_RGB);
        equationAlpha = gl.glGetInteger(GL_BLEND_EQUATION_ALPHA);
        polygon[1] = 0;
        gl.glGetIntegerv(GL_POLYGON_MODE, polygon);
        gl.glGetFloatv(GL_DEPTH_RANGE, range);
        if (clipControl) {
            clipOrigin = gl.glGetInteger(GL_CLIP_ORIGIN);
            clipDepth = gl.glGetInteger(GL_CLIP_DEPTH_MODE);
        }
    }

    /** 既定と違うものを既定にする（変える前に印を付けるので、途中で投げても {@link #put} が戻す）。 */
    void neutralize() {
        for (int i = 0; i < switches.length; i++) if (differs[i] && mark(i)) set(switches[i], wanted[i]);
        int at = switches.length;
        for (int i = 0; i < TRANSFERS.length; i++) if (transfers[i] != 0 && mark(at + i)) gl.glPixelStorei(TRANSFERS[i], 0);
        at += TRANSFERS.length;
        if (unpackBuffer != 0 && mark(at + UNPACK_BUFFER)) gl.glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
        if (packBuffer != 0 && mark(at + PACK_BUFFER)) gl.glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
        if ((equationRgb != GL_FUNC_ADD || equationAlpha != GL_FUNC_ADD) && mark(at + EQUATION)) zero.blendEquation(GL_FUNC_ADD, GL_FUNC_ADD);
        if (polygon[0] != GL_FILL || backDiffers()) {
            mark(at + POLYGON);
            mark(at + POLYGON_BACK);
            gl.glPolygonMode(GL_FRONT_AND_BACK, GL_FILL);
        }
        if ((range[0] != 0f || range[1] != 1f) && mark(at + RANGE)) zero.depthRange(0, 1);
        if (clipControl && (clipOrigin != GL_LOWER_LEFT || clipDepth != GL_NEGATIVE_ONE_TO_ONE) && mark(at + CLIP)) {
            gl.glClipControl(GL_LOWER_LEFT, GL_NEGATIVE_ONE_TO_ONE);
        }
    }

    /** 裏の面の塗り方が表と違うか（互換の文脈だけ。コアの文脈は 1 つの値しか返さず、表と裏を分けて書けない）。 */
    private boolean backDiffers() { return polygon[1] != 0 && polygon[1] != polygon[0]; }

    private boolean mark(int k) {
        changed |= 1L << k;
        return true;
    }

    /** {@link #put} の番号の数。 */
    int size() { return switches.length + TRANSFERS.length + SINGLES; }

    /** {@code k} 番目を変えたなら戻す。 */
    void put(int k) {
        if ((changed & 1L << k) == 0) return;
        changed &= ~(1L << k);
        if (k < switches.length) {
            set(switches[k], !wanted[k]);
            return;
        }
        int t = k - switches.length;
        if (t < TRANSFERS.length) {
            gl.glPixelStorei(TRANSFERS[t], transfers[t]);
            return;
        }
        switch (t - TRANSFERS.length) {
            case UNPACK_BUFFER -> gl.glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
            case PACK_BUFFER -> gl.glBindBuffer(GL_PIXEL_PACK_BUFFER, packBuffer);
            case EQUATION -> zero.blendEquation(equationRgb, equationAlpha);
            case POLYGON -> gl.glPolygonMode(backDiffers() ? GL_FRONT : GL_FRONT_AND_BACK, polygon[0]);
            case POLYGON_BACK -> { if (backDiffers()) gl.glPolygonMode(GL_BACK, polygon[1]); }
            case RANGE -> zero.depthRange(range[0], range[1]);
            default -> gl.glClipControl(clipOrigin, clipDepth);
        }
    }

    private void set(int cap, boolean on) {
        if (on) gl.glEnable(cap);
        else gl.glDisable(cap);
    }
}
