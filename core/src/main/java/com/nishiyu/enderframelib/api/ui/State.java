package com.nishiyu.enderframelib.api.ui;

import com.nishiyu.enderframelib.api.event.AbortSignal;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * A reactive state holder that notifies registered listeners whenever its value changes.
 *
 * <p><b>Lifetime of subscriptions.</b> A listener registered with {@link #onChange(Consumer, AbortSignal)} is removed when the
 * signal aborts. The UI DSL passes the mount's signal ({@link VNode#mount(com.nishiyu.enderframelib.api.dom.Document, AbortSignal)}),
 * so bindings made while rendering a subtree go away with that subtree ({@link UI#watch} aborts the previous render's signal
 * before rendering again, and the view aborts the document's signal when it closes or loads another document).</p>
 *
 * <p><b>Derived states</b> ({@link #map}, {@link #derive}, {@link #combine}, {@link #lens}) subscribe to their sources only while
 * they themselves have listeners. Without listeners they re-compute on {@link #get()} when a source has changed since the
 * last read, so a derived state built inside a render and then dropped keeps nothing registered on its sources. What a derived
 * state returns is the same either way: the value of its function at the last change of a source, or the value last
 * {@link #set} on it if no source has changed since.</p>
 *
 * @param <T> the state value type
 */
@ApiStatus.AvailableSince("1.0")
public final class State<T> {

    private T value;
    private CopyOnWriteArrayList<Consumer<T>> listeners;
    /** Bumped on every change of the value (readers of a derived state compare it to see whether to re-compute). */
    private int version;
    /** For derived states: the sources and the function (null for a plain state). */
    private final Derivation<T> derivation;
    /** For a {@link #lens} view: writes a value set on the view back into the source (null otherwise). */
    private Consumer<T> writeBack;

    public State(@Nullable T initial) {
        this.value = initial;
        this.derivation = null;
    }

    private State(Supplier<? extends T> compute, State<?>[] sources) {
        this.derivation = new Derivation<>(this, compute, sources);
        this.value = compute.get();
        derivation.markSeen();
    }

    public static <T> State<T> of(@Nullable T initial) {
        return new State<>(initial);
    }

    /**
     * Creates a derived reactive state from {@code compute}, re-computed whenever any dependency in {@code deps} changes.
     */
    public static <T> State<T> derive(Supplier<? extends T> compute, State<?>... deps) {
        Objects.requireNonNull(compute, "compute");
        State<?>[] sources = deps == null ? new State<?>[0]
                : java.util.Arrays.stream(deps).filter(Objects::nonNull).toArray(State<?>[]::new);
        return new State<>(compute, sources);
    }

    /** Derived state from two sources, recomputed whenever either changes. */
    public static <A, B, R> State<R> combine(State<A> a, State<B> b, BiFunction<? super A, ? super B, ? extends R> fn) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        Objects.requireNonNull(fn, "fn");
        return new State<>(() -> fn.apply(a.get(), b.get()), new State<?>[]{a, b});
    }

    /**
     * A two-way view of part of this state: reads project {@code getter}, and setting the view writes
     * {@code setter.apply(current, next)} back into this state (immutable-update style).
     * Changes in either direction propagate; equal values stop the echo.
     */
    public <V> State<V> lens(Function<? super T, ? extends V> getter, BiFunction<? super T, ? super V, ? extends T> setter) {
        Objects.requireNonNull(getter, "getter");
        Objects.requireNonNull(setter, "setter");
        State<V> view = new State<>(() -> getter.apply(get()), new State<?>[]{this});
        view.writeBack = v -> set(setter.apply(get(), v));
        return view;
    }

    @Nullable
    public T get() {
        if (derivation != null) derivation.refresh();
        return value;
    }

    /**
     * Alias for {@link #get()}, matching JS/signal-style accessors.
     */
    @Nullable
    public T value() {
        return get();
    }

    /**
     * Sets a new value for this state. If the new value differs from the previous value,
     * all registered change listeners are notified.
     */
    public void set(@Nullable T next) {
        if (derivation != null) derivation.refresh();
        if (Objects.equals(this.value, next)) return;
        this.value = next;
        version++;
        if (writeBack != null) writeBack.accept(next); // a lens view writes into its source before its own listeners run (as before)
        notifyListeners(next);
    }

    /** A derived state takes the re-computed value (no write-back: the value came from the sources). */
    private void assign(T next) {
        if (Objects.equals(this.value, next)) return;
        this.value = next;
        version++;
        notifyListeners(next);
    }

    private void notifyListeners(T next) {
        if (listeners != null) {
            for (Consumer<T> l : listeners) {
                l.accept(next);
            }
        }
    }

    /** The version of the value, after catching up with the sources (derived states). */
    private int currentVersion() {
        if (derivation != null) derivation.refresh();
        return version;
    }

    /**
     * Updates the current state value using an updater function.
     */
    public void update(UnaryOperator<T> updater) {
        set(updater.apply(get()));
    }

    /**
     * Creates a derived reactive state by applying {@code mapper} whenever this state changes.
     */
    public <R> State<R> map(Function<? super T, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return new State<>(() -> mapper.apply(get()), new State<?>[]{this});
    }

    /**
     * Creates a derived reactive state returning {@code whenTrue} if this state equals {@link Boolean#TRUE},
     * or {@code whenFalse} otherwise.
     */
    public <R> State<R> when(@Nullable R whenTrue, @Nullable R whenFalse) {
        return map(v -> Boolean.TRUE.equals(v) ? whenTrue : whenFalse);
    }

    /**
     * Creates a derived reactive state returning {@code whenTrue} if this state equals {@link Boolean#TRUE},
     * or {@code null} otherwise.
     */
    public <R> State<R> when(@Nullable R whenTrue) {
        return when(whenTrue, null);
    }

    /**
     * Registers a listener to be called whenever this state value changes. It stays registered until
     * {@link #removeListener}; prefer {@link #onChange(Consumer, AbortSignal)} for listeners tied to a part of the UI.
     *
     * @return the registered listener, suitable for passing to {@link #removeListener}
     */
    public Consumer<T> onChange(Consumer<T> listener) {
        Objects.requireNonNull(listener, "listener");
        if (listeners == null) {
            listeners = new CopyOnWriteArrayList<>();
        }
        boolean first = listeners.isEmpty();
        listeners.add(listener);
        if (first && derivation != null) derivation.connect();
        return listener;
    }

    /**
     * Registers a listener that is removed when {@code signal} aborts (like the {@code signal} option of
     * {@code addEventListener}). Nothing is registered if the signal has already aborted.
     *
     * @return the listener
     */
    public Consumer<T> onChange(Consumer<T> listener, AbortSignal signal) {
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(signal, "signal");
        if (signal.isAborted()) return listener;
        onChange(listener);
        signal.addEventListener("abort", e -> removeListener(listener));
        return listener;
    }

    /**
     * Removes a previously registered change listener.
     */
    public void removeListener(Consumer<T> listener) {
        if (listeners != null && listeners.remove(listener) && listeners.isEmpty() && derivation != null) {
            derivation.disconnect();
        }
    }

    /** Listeners registered on this state (a derived state with listeners counts as one listener of each of its sources). */
    int listenerCount() {
        return listeners == null ? 0 : listeners.size();
    }

    @Override
    public String toString() {
        return String.valueOf(get());
    }

    /**
     * The sources of a derived state. While the state has listeners it listens to every source and re-computes on each change;
     * otherwise it only remembers the versions it last saw and re-computes on the next read if one differs.
     */
    private static final class Derivation<T> {
        private final State<T> owner;
        private final Supplier<? extends T> compute;
        private final State<?>[] sources;
        private final int[] seen;
        private final Consumer<Object> onSource = v -> refresh();
        private boolean connected;

        Derivation(State<T> owner, Supplier<? extends T> compute, State<?>[] sources) {
            this.owner = owner;
            this.compute = compute;
            this.sources = sources;
            this.seen = new int[sources.length];
        }

        void markSeen() {
            for (int i = 0; i < sources.length; i++) seen[i] = sources[i].currentVersion();
        }

        /** Re-computes if a source changed since the last look. */
        void refresh() {
            boolean changed = false;
            for (int i = 0; i < sources.length; i++) {
                int v = sources[i].currentVersion();
                if (v != seen[i]) {
                    seen[i] = v;
                    changed = true;
                }
            }
            if (changed) owner.assign(compute.get());
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        void connect() {
            if (connected) return;
            refresh();
            connected = true;
            for (State source : sources) source.onChange(onSource);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        void disconnect() {
            if (!connected) return;
            connected = false;
            for (State source : sources) source.removeListener(onSource);
        }
    }
}
