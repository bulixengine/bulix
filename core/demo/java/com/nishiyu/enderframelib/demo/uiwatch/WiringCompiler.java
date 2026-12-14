package com.nishiyu.enderframelib.demo.uiwatch;

import com.nishiyu.enderframelib.api.WebViewSurface;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * 監視モードの Java の配線を、フォルダの {@code *.java} から保存のたびに作り直す（ホットリロード。{@link UiWatch} が使う）。
 * ソースは JDK のコンパイラ（{@code javax.tools}）でメモリの中でコンパイルし、版ごとに新しいクラスローダで読む。
 * ローダはフォルダのクラスを親より先に引く（同じ名前のクラスがクラスパスにあっても、フォルダの今の版が勝つ）ので、
 * 比べる元と今の版の配線は別のクラス・別の static を持ち、互いに混ざらない。エンジンの型は親（アプリのローダ）から引くので共有する。
 */
final class WiringCompiler {
    private WiringCompiler() {}

    /**
     * ソース（ファイル名 → 中身）をコンパイルしたクラスを読むローダ。コンパイルできなければ、ファイル名と行つきの
     * {@link IllegalStateException}。
     */
    static ClassLoader compile(Map<String, String> sources, String version) {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) throw new IllegalStateException("Java の配線をコンパイルするには JDK で動かす（JRE にはコンパイラが無い）");
        List<JavaFileObject> units = new ArrayList<>();
        sources.forEach((name, text) -> units.add(new Source(name, text)));
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        Map<String, ByteArrayOutputStream> classes = new HashMap<>();
        try (StandardJavaFileManager std = javac.getStandardFileManager(diagnostics, Locale.ROOT, null)) {
            JavaFileManager files = new ForwardingJavaFileManager<>(std) {
                @Override
                public JavaFileObject getJavaFileForOutput(Location location, String className, JavaFileObject.Kind kind, FileObject sibling) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    classes.put(className, bytes);
                    return new SimpleJavaFileObject(URI.create("mem:///" + className.replace('.', '/') + kind.extension), kind) {
                        @Override
                        public OutputStream openOutputStream() {
                            return bytes;
                        }
                    };
                }
            };
            List<String> options = List.of("-classpath", classpath(), "-proc:none", "-encoding", "UTF-8", "-g");
            boolean ok = javac.getTask(null, files, diagnostics, options, null, units).call();
            if (!ok) throw new IllegalStateException(version + "の Java をコンパイルできない:\n" + describe(diagnostics.getDiagnostics()));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        Map<String, byte[]> bytes = new HashMap<>();
        classes.forEach((name, out) -> bytes.put(name, out.toByteArray()));
        return new FolderLoader(bytes, WiringCompiler.class.getClassLoader());
    }

    /** ローダからクラスを引いて配線を作る（{@code Consumer<WebViewSurface>} を実装し、引数の無い公開のコンストラクタを持つクラス）。 */
    @SuppressWarnings("unchecked")
    static Consumer<WebViewSurface> instantiate(ClassLoader loader, String className) {
        try {
            return (Consumer<WebViewSurface>) Class.forName(className, true, loader).getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new IllegalStateException("配線のクラスを作れない: " + className, e);
        }
    }

    /** 今の JVM のクラスパスに、エンジンと道具のクラスの置き場所を足したもの（テストの JVM ではクラスパスが短いことがある）。 */
    private static String classpath() {
        Set<String> entries = new LinkedHashSet<>(List.of(System.getProperty("java.class.path", "").split(File.pathSeparator)));
        for (Class<?> c : new Class<?>[] {WebViewSurface.class, WiringCompiler.class}) {
            try {
                var source = c.getProtectionDomain().getCodeSource();
                if (source != null) entries.add(new File(source.getLocation().toURI()).getPath());
            } catch (URISyntaxException | SecurityException ignored) {
                // 置き場所が分からなければ、JVM のクラスパスだけで試す
            }
        }
        entries.remove("");
        return String.join(File.pathSeparator, entries);
    }

    private static String describe(List<Diagnostic<? extends JavaFileObject>> diagnostics) {
        StringBuilder sb = new StringBuilder();
        for (Diagnostic<? extends JavaFileObject> d : diagnostics) {
            if (d.getKind() != Diagnostic.Kind.ERROR) continue;
            String file = d.getSource() != null ? ((Source) d.getSource()).fileName : "?";
            sb.append("  ").append(file).append(':').append(d.getLineNumber()).append(": ").append(d.getMessage(Locale.ROOT)).append('\n');
        }
        return sb.toString().stripTrailing();
    }

    /** メモリの中のソース。 */
    private static final class Source extends SimpleJavaFileObject {
        final String fileName;
        private final String text;

        Source(String fileName, String text) {
            super(URI.create("mem:///" + fileName.replace('\\', '/')), Kind.SOURCE);
            this.fileName = fileName;
            this.text = text;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return text;
        }
    }

    /** フォルダのクラスを親より先に引くローダ。 */
    private static final class FolderLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        FolderLoader(Map<String, byte[]> classes, ClassLoader parent) {
            super("ui-watch-wiring", parent);
            this.classes = classes;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null && classes.containsKey(name)) c = findClass(name);
                if (c == null) return super.loadClass(name, resolve);
                if (resolve) resolveClass(c);
                return c;
            }
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] b = classes.get(name);
            if (b == null) throw new ClassNotFoundException(name);
            return defineClass(name, b, 0, b.length);
        }
    }
}
