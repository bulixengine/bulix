// BX-361C: 公開 Java API の上の ECMAScript の束縛（Web IDL §3）。Web IDL と Java の対応表から作った定義（meta）だけに従って、
// インターフェースのオブジェクト・プロトタイプの鎖・属性・操作・定数・コンストラクターを作る。DOM の動作は全て Java の公開 API が持ち、
// ここは値の変換（ラッパーの同一性・添字・例外・コールバック）だけを行う。試験ごとの分岐や代わりの DOM は持たない。
// 呼ばれ方: (function(bridge, metaJson) { ... }) を Java が 1 度だけ呼ぶ。bridge はこの関数の中だけに残り、大域には出さない。
(function (bridge, metaJson) {
  'use strict';
  const meta = JSON.parse(metaJson);
  const G = globalThis;
  const HOST = new WeakMap(); // ラッパー → Java のオブジェクト（試験からは見えない）
  const THROWN = bridge.thrown();
  const UNDEF = bridge.undef();
  const PROTOS = Object.create(null);
  const INDEXED = Object.create(null);

  function result(r) {
    if (r === UNDEF) return undefined;
    if (r === THROWN) throw toError(bridge.takeError());
    return r;
  }

  function hostOf(self) {
    const h = HOST.get(self === undefined || self === null ? G : self);
    if (h === undefined) throw new TypeError('Illegal invocation');
    return h;
  }

  // ---- DOMException（WebIDL §3.14.1。名前と旧来の番号の表は仕様の表） ----
  const LEGACY_CODES = {
    IndexSizeError: 1, HierarchyRequestError: 3, WrongDocumentError: 4, InvalidCharacterError: 5, NoModificationAllowedError: 7,
    NotFoundError: 8, NotSupportedError: 9, InUseAttributeError: 10, InvalidStateError: 11, SyntaxError: 12,
    InvalidModificationError: 13, NamespaceError: 14, InvalidAccessError: 15, TypeMismatchError: 17, SecurityError: 18,
    NetworkError: 19, AbortError: 20, URLMismatchError: 21, QuotaExceededError: 22, TimeoutError: 23,
    InvalidNodeTypeError: 24, DataCloneError: 25,
  };
  const EXC = new WeakMap();
  class DOMException extends Error {
    constructor(message = '', name = 'Error') {
      super();
      EXC.set(this, { message: String(message), name: String(name) });
      delete this.message;
    }
    get name() { return EXC.get(this).name; }
    get message() { return EXC.get(this).message; }
    get code() { return LEGACY_CODES[EXC.get(this).name] || 0; }
  }
  const excConsts = (meta.interfaces.find((i) => i.name === 'DOMException') || { constants: {} }).constants;
  for (const [k, v] of Object.entries(excConsts)) {
    Object.defineProperty(DOMException, k, { value: v, enumerable: true });
    Object.defineProperty(DOMException.prototype, k, { value: v, enumerable: true });
  }
  Object.defineProperty(G, 'DOMException', { value: DOMException, writable: true, configurable: true });

  function toError(e) {
    const kind = e[0], name = e[1], message = e[2];
    if (kind === 'DOMException') return new DOMException(message, name);
    if (kind === 'TypeError') return new TypeError(message);
    if (kind === 'RangeError') return new RangeError(message);
    if (kind === 'Script') return e[3]; // コールバックの中で投げた JS の値をそのまま
    return new Error(message);
  }

  // ---- 添字と名前つきのプロパティ（WebIDL §3.9 の legacy platform object） ----
  function isIndex(p) {
    return typeof p === 'string' && p !== '' && String(p >>> 0) === p && (p >>> 0) !== 4294967295;
  }
  const indexed = {
    get(t, p, r) {
      if (isIndex(p)) {
        const n = Number(p);
        return n < Reflect.get(t, 'length', r) ? r.item(n) : undefined;
      }
      return Reflect.get(t, p, r);
    },
    has(t, p) {
      if (isIndex(p)) return Number(p) < Reflect.get(t, 'length', PROXY_OF.get(t));
      return Reflect.has(t, p);
    },
    getOwnPropertyDescriptor(t, p) {
      if (isIndex(p)) {
        const r = PROXY_OF.get(t);
        const n = Number(p);
        if (n >= r.length) return undefined;
        return { value: r.item(n), writable: false, enumerable: true, configurable: true };
      }
      return Reflect.getOwnPropertyDescriptor(t, p);
    },
    ownKeys(t) {
      const r = PROXY_OF.get(t);
      const keys = [];
      for (let k = 0; k < r.length; k++) keys.push(String(k));
      return keys.concat(Reflect.ownKeys(t));
    },
    set(t, p, v, r) {
      if (isIndex(p)) return true; // 読むだけの添字（非 strict の代入は黙って無視）
      return Reflect.set(t, p, v, r);
    },
    defineProperty(t, p, d) {
      if (isIndex(p)) return false;
      return Reflect.defineProperty(t, p, d);
    },
  };
  // CSSStyleDeclaration のプロパティ名の属性（CSSOM §6.7.1 camel-cased / dashed attribute）
  function cssName(p) {
    if (p === 'cssFloat') return 'float';
    if (p.includes('-')) return p;
    let s = p.replace(/[A-Z]/g, (c) => '-' + c.toLowerCase());
    if (/^webkit-/.test(s)) s = '-' + s;
    return s;
  }
  const styleDecl = Object.assign({}, indexed, {
    get(t, p, r) {
      if (typeof p === 'string' && !isIndex(p) && !(p in t)) return r.getPropertyValue(cssName(p));
      return indexed.get(t, p, r);
    },
    set(t, p, v, r) {
      if (typeof p === 'string' && !isIndex(p) && !(p in t)) {
        r.setProperty(cssName(p), String(v));
        return true;
      }
      return indexed.set(t, p, v, r);
    },
  });
  const PROXY_OF = new WeakMap(); // 添字のラッパーの的 → Proxy

  function makeWrapper(host, ifaceName) {
    const proto = PROTOS[ifaceName];
    const target = Object.create(proto);
    let w = target;
    if (ifaceName === 'CSSStyleDeclaration') w = new Proxy(target, styleDecl);
    else if (INDEXED[ifaceName]) w = new Proxy(target, indexed);
    if (w !== target) PROXY_OF.set(target, w);
    HOST.set(w, host);
    return w;
  }

  // ---- インターフェース（WebIDL §3.7） ----
  function defineMembers(proto, i, ifaceName) {
    for (const a of i.attrs) {
      const get = function () { return result(bridge.get(hostOf(this), ifaceName, a.name)); };
      const set = a.setter ? function (v) { result(bridge.set(hostOf(this), ifaceName, a.name, v)); } : undefined;
      Object.defineProperty(get, 'name', { value: 'get ' + a.name });
      Object.defineProperty(proto, a.name, { get, set, enumerable: true, configurable: true });
    }
    for (const o of i.ops) {
      const fn = { [o.name](...args) { return result(bridge.call(hostOf(this), ifaceName, o.name, args)); } }[o.name];
      Object.defineProperty(fn, 'length', { value: o.length });
      Object.defineProperty(proto, o.name, { value: fn, writable: true, enumerable: true, configurable: true });
    }
    for (const [k, v] of Object.entries(i.constants)) {
      Object.defineProperty(proto, k, { value: v, enumerable: true });
    }
  }
  const byName = Object.create(null);
  for (const i of meta.interfaces) byName[i.name] = i;
  const ORDERED = [];
  const seen = new Set();
  (function order(list) {
    for (const i of list) {
      if (seen.has(i.name) || i.mixin || i.name === 'DOMException') continue;
      if (i.parent && byName[i.parent] && !seen.has(i.parent)) order([byName[i.parent]]);
      seen.add(i.name);
      ORDERED.push(i);
    }
  })(meta.interfaces);
  for (const i of ORDERED) {
    const parentCtor = i.parent ? G[i.parent] : undefined;
    const ctor = {
      [i.name]: function (...args) {
        if (!new.target) throw new TypeError("Failed to construct '" + i.name + "': Please use the 'new' operator");
        if (!i.constructible) throw new TypeError('Illegal constructor');
        return result(bridge.construct(i.name, args));
      },
    }[i.name];
    Object.defineProperty(ctor, 'length', { value: i.ctorLength || 0 });
    const proto = Object.create(parentCtor ? parentCtor.prototype : Object.prototype);
    Object.defineProperty(proto, 'constructor', { value: ctor, writable: true, configurable: true });
    Object.defineProperty(proto, Symbol.toStringTag, { value: i.name, configurable: true });
    Object.defineProperty(ctor, 'prototype', { value: proto, writable: false });
    if (parentCtor) Object.setPrototypeOf(ctor, parentCtor);
    defineMembers(proto, i, i.name);
    for (const m of i.includes) if (byName[m]) defineMembers(proto, byName[m], m);
    for (const [k, v] of Object.entries(i.constants)) Object.defineProperty(ctor, k, { value: v, enumerable: true });
    const all = [i].concat(i.includes.map((m) => byName[m]).filter(Boolean));
    const hasItem = all.some((x) => x.ops.some((o) => o.name === 'item'));
    const hasLength = all.some((x) => x.attrs.some((a) => a.name === 'length'));
    if (hasItem && hasLength) {
      INDEXED[i.name] = true;
      Object.defineProperty(proto, Symbol.iterator, { value: Array.prototype.values, writable: true, configurable: true });
    }
    PROTOS[i.name] = proto;
    Object.defineProperty(G, i.name, { value: ctor, writable: true, configurable: true });
  }
  if (PROTOS.NodeList) Object.defineProperty(PROTOS.NodeList, 'forEach', { value: Array.prototype.forEach, writable: true, configurable: true });

  // ---- 大域のオブジェクトは Window（HTML §7.2。名前つきの節は WindowProperties の Proxy が文書の id で引く） ----
  const windowProps = new Proxy(Object.create(PROTOS.EventTarget), {
    has(t, p) {
      if (Reflect.has(t, p)) return true;
      return typeof p === 'string' && p !== '' && G.document != null && G.document.getElementById(p) !== null;
    },
    get(t, p, r) {
      if (Reflect.has(t, p) || typeof p !== 'string' || p === '') return Reflect.get(t, p, r);
      const el = G.document != null ? G.document.getElementById(p) : null;
      return el === null ? undefined : el;
    },
  });
  Object.setPrototypeOf(PROTOS.Window, windowProps);
  Object.setPrototypeOf(G, PROTOS.Window);
  HOST.set(G, bridge.window());
  for (const k of ['window', 'self', 'frames', 'parent', 'top']) {
    Object.defineProperty(G, k, { get() { return G; }, configurable: true });
  }
  Object.defineProperty(G, 'opener', { value: null, writable: true, configurable: true });
  // HTML のタイマーと queueMicrotask は関数の後ろの引数を渡す（Java の口は Runnable）
  for (const k of ['setTimeout', 'setInterval']) {
    const op = PROTOS.Window[k];
    Object.defineProperty(G, k, {
      value: { [k](handler, timeout = 0, ...rest) {
        const fn = typeof handler === 'function' ? () => handler.apply(G, rest) : () => (0, eval)(String(handler));
        return op.call(G, fn, Number(timeout) || 0);
      } }[k],
      writable: true, configurable: true,
    });
  }

  bridge.init({
    makeWrapper,
    unwrap: (v) => (v === G ? HOST.get(G) : HOST.get(v)),
    isWrapper: (v) => v === G || HOST.has(v),
    global: G,
    newArray: () => [],
    enqueueJob: (task) => { Promise.resolve().then(() => bridge.runTask(task)); },
    callListener: (fn, thisArg, args) => (typeof fn === 'function' ? fn.apply(thisArg, args) : fn.handleEvent.apply(fn, args)),
    toNumber: (v) => Number(v),
    toStringValue: (v) => String(v),
    toBoolean: (v) => Boolean(v),
    isCallable: (v) => typeof v === 'function' || (v !== null && typeof v === 'object' && typeof v.handleEvent === 'function'),
    ownKeys: (o) => Object.keys(o),
  });
})
