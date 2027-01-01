package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.spi.gpu.description.Glsl;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import io.github.bulixengine.spi.gpu.description.VertexAttr;
import io.github.bulixengine.spi.gpu.description.VertexLayout;
import io.github.bulixengine.spi.lifetime.OwnedResources;

/**
 * 組み立てた GL のプログラム 1 つ（BX-403）。文脈を分け合う装置が、それぞれの {@link GlProgram} で一緒に使う。サンプラーの値と定数の塊の番号は
 * プログラムに残るので、組み立てるときに 1 度だけ入れ、その後は誰も書き換えない（定数の中身は装置ごとの UBO が持つ）。使う装置を数え、最後の
 * 1 つが、自分の文脈で消す（作った装置は先に閉じていてよい）。数の読み書きはどのスレッドからでもよい。
 */
final class GlSharedProgram {
    /**
     * 描く命令の {@code baseInstance} を渡す頂点の入力 {@code efBaseInstance}（{@link Glsl}）の場所。配列を使わない入力の値は文脈の状態で、プログラムには残らない
     * （プログラムの定数で渡すと、プログラムを分け合うほかの文脈が見る）。どの GL にもある 16 個の最後で、頂点の並びは使わない。
     */
    static final int BASE_INSTANCE = 15;

    final ShaderProgram shader;
    final VertexLayout layout;
    final int id;
    /** {@code baseInstance} を読むか。 */
    final boolean readsBaseInstance;
    /** 入れたサンプラーの値の数（試験）。 */
    final int samplers;
    /** 組み立て終えた印。ほかの文脈は、最初に使う前に GPU の側で待つ。 */
    private final long built;
    private int users = 1;

    /** 今の文脈で組み立てる（使っているプログラムは元へ戻す）。 */
    GlSharedProgram(GlApi gl, ShaderProgram shader, VertexLayout layout) {
        this.shader = shader;
        this.layout = layout;
        this.readsBaseInstance = shader.vertexBody().contains("EF_INSTANCE_INPUT");
        OwnedResources made = new OwnedResources();
        try {
            OwnedResources shaders = made.own(new OwnedResources()); // リンクしたら要らない
            int vs = compile(gl, shaders, GL_VERTEX_SHADER, Glsl.gl150(shader.vertexBody()), shader.id());
            int fs = compile(gl, shaders, GL_FRAGMENT_SHADER, Glsl.gl150(shader.fragmentBody()), shader.id());
            int p = this.id = GlNames.program(gl, made);
            gl.glAttachShader(p, vs);
            gl.glAttachShader(p, fs);
            for (VertexAttr attr : layout.attrs()) gl.glBindAttribLocation(p, attr.location(), attr.name());
            if (readsBaseInstance) gl.glBindAttribLocation(p, BASE_INSTANCE, "efBaseInstance");
            gl.glLinkProgram(p);
            made.release(shaders);
            if (gl.glGetProgrami(p, GL_LINK_STATUS) == 0) {
                throw new IllegalStateException("シェーダーのリンクに失敗（" + shader.id() + "）: " + gl.glGetProgramInfoLog(p));
            }
            if (shader.uniformBlockBytes() > 0) {
                int blockIdx = gl.glGetUniformBlockIndex(p, "PassParams");
                if (blockIdx != GL_INVALID_INDEX) gl.glUniformBlockBinding(p, blockIdx, 0);
            }
            this.samplers = samplers(gl);
            long sync = this.built = gl.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            if (sync == 0L) {
                gl.glFinish(); // 印を置けなければ、その場で待つ
            } else {
                made.own(() -> gl.glDeleteSync(sync));
                gl.glFlush(); // ほかの文脈が待てるように、印を送り出す
            }
        } catch (RuntimeException | Error e) {
            made.closeAfter(e);
            throw e;
        }
    }

    private static int compile(GlApi gl, OwnedResources shaders, int type, String src, String id) {
        int sh = GlNames.shader(gl, shaders, type);
        gl.glShaderSource(sh, src);
        gl.glCompileShader(sh);
        if (gl.glGetShaderi(sh, GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("シェーダーのコンパイルに失敗（" + id + "）: " + gl.glGetShaderInfoLog(sh));
        }
        return sh;
    }

    /** サンプラーの値（ユニットの番号）を入れ、その数を返す。 */
    private int samplers(GlApi gl) {
        int images = shader.samplers().size(), records = shader.records().size();
        if (images + records == 0) return 0;
        int before = gl.glGetInteger(GL_CURRENT_PROGRAM);
        OwnedResources back = new OwnedResources();
        back.own(() -> gl.glUseProgram(before));
        try {
            gl.glUseProgram(id);
            for (int i = 0; i < images; i++) gl.glUniform1i(gl.glGetUniformLocation(id, shader.samplers().get(i)), shader.firstTextureUnit() + i);
            for (int i = 0; i < records; i++) gl.glUniform1i(gl.glGetUniformLocation(id, shader.records().get(i).sampler()), shader.records().get(i).unit());
        } catch (RuntimeException | Error e) {
            back.closeAfter(e);
            throw e;
        }
        back.close();
        return images + records;
    }

    /** 今の文脈（{@code gl}）でも使う: 組み立て終えるのを GPU の側で待たせ、使う装置を 1 つ増やす。 */
    synchronized void share(GlApi gl) {
        if (users == 0) throw new IllegalStateException("消したプログラム");
        if (built != 0L) gl.glWaitSync(built, 0, GL_TIMEOUT_IGNORED);
        users++;
    }

    /** 使い終えた。最後の 1 つなら、今の文脈（{@code gl}）で消す。 */
    synchronized void release(GlApi gl) {
        if (--users > 0) return;
        OwnedResources gone = new OwnedResources();
        gone.own(() -> gl.glDeleteProgram(id));
        if (built != 0L) gone.own(() -> gl.glDeleteSync(built));
        gone.close();
    }
}
