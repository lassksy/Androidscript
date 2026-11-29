// Scriptable-compatible API layer on top of two native calls: __sync / __async.
// 基于两个原生入口 __sync / __async 实现的 Scriptable 兼容 API。
(function (g) {
  const S = (m, a) => { const r = JSON.parse(__sync(m, JSON.stringify(a || {}))); if (r.e) throw new Error(r.e); return r.v; };
  const A = async (m, a) => { const r = JSON.parse(await __async(m, JSON.stringify(a || {}))); if (r.e) throw new Error(r.e); return r.v; };
  const J = o => { for (const k in o) if (o[k] == null) delete o[k]; return o; };
  const env = S('env');

  g.args = { queryParameters: env.query, plainTexts: env.texts, urls: env.urls, fileURLs: [], images: [], widgetParameter: null, shortcutParameter: null };
  g.config = { runsInApp: !env.widget, runsInWidget: env.widget, runsFromHomeScreen: false, runsInActionExtension: false, runsWithSiri: false, widgetFamily: env.family };

  const fmt = a => a.map(x => typeof x === 'string' ? x : (() => { try { return JSON.stringify(x); } catch (e) { return String(x); } })()).join(' ');
  g.console = { log: (...a) => S('log', { l: 'log', m: fmt(a) }), warn: (...a) => S('log', { l: 'warn', m: fmt(a) }), error: (...a) => S('log', { l: 'error', m: fmt(a) }) };
  g.log = g.console.log; g.logWarning = g.console.warn; g.logError = g.console.error;
  g.sleep = ms => A('sleep', { ms });
  g.setTimeout = (fn, ms) => { A('sleep', { ms: ms || 0 }).then(fn); };

  class Data {
    constructor(b) { this._b = b; }
    static fromString(s) { return new Data(S('b64', { op: 'enc', s })); }
    static fromBase64String(b) { return new Data(b); }
    toRawString() { return S('b64', { op: 'dec', s: this._b }); }
    toBase64String() { return this._b; }
  }
  class Image {
    constructor(b) { this._b = b; }
    static fromData(d) { return new Image(d._b); }
    static fromFile(p) { return new Image(S('fm', { op: 'read', p })); }
    toData() { return new Data(this._b); }
  }
  class Color {
    constructor(hex, a) { this.hex = String(hex).replace('#', ''); this.alpha = a == null ? 1 : a; this._d = null; }
    static dynamic(l, d) { const c = new Color(l.hex, l.alpha); c._d = d; return c; }
    static white() { return new Color('FFFFFF'); } static black() { return new Color('000000'); }
    static red() { return new Color('FF3B30'); } static green() { return new Color('34C759'); }
    static blue() { return new Color('007AFF'); } static yellow() { return new Color('FFCC00'); }
    static orange() { return new Color('FF9500'); } static gray() { return new Color('8E8E93'); }
    static clear() { return new Color('000000', 0); }
    toJSON() { return J({ l: this.hex, a: this.alpha, d: this._d ? this._d.hex : null }); }
  }
  class Font {
    constructor(size, w) { this.size = size; this.w = w; }
    static systemFont(s) { return new Font(s, 'r'); } static regularSystemFont(s) { return new Font(s, 'r'); }
    static semiboldSystemFont(s) { return new Font(s, 's'); } static boldSystemFont(s) { return new Font(s, 'b'); }
    static title1() { return new Font(28, 'r'); } static headline() { return new Font(17, 'b'); }
    static body() { return new Font(17, 'r'); } static caption1() { return new Font(12, 'r'); }
    toJSON() { return { size: this.size, w: this.w }; }
  }

  class Request {
    constructor(url) { this.url = url; this.method = 'GET'; this.headers = {}; this.body = null; this.timeoutInterval = 60; this.response = null; }
    async load() {
      const b = this.body == null ? null : (this.body instanceof Data ? { b64: this.body._b } : { s: String(this.body) });
      const r = await A('request', { url: this.url, method: this.method, headers: this.headers, body: b, timeout: this.timeoutInterval });
      this.response = { url: this.url, statusCode: r.status, headers: r.headers, mimeType: r.mime };
      return new Data(r.b64);
    }
    async loadString() { return (await this.load()).toRawString(); }
    async loadJSON() { return JSON.parse(await this.loadString()); }
    async loadImage() { return Image.fromData(await this.load()); }
  }

  class Alert {
    constructor() { this.title = ''; this.message = ''; this._a = []; this._f = []; this._r = null; }
    addAction(t) { this._a.push({ t, k: 'n' }); } addDestructiveAction(t) { this._a.push({ t, k: 'd' }); } addCancelAction(t) { this._a.push({ t, k: 'c' }); }
    addTextField(p, t) { this._f.push({ p: p || '', t: t || '', s: false }); } addSecureTextField(p, t) { this._f.push({ p: p || '', t: t || '', s: true }); }
    textFieldValue(i) { return this._r.fields[i]; }
    async presentAlert() { this._r = await A('alert', { title: this.title, message: this.message, actions: this._a, fields: this._f }); return this._r.index; }
    presentSheet() { return this.presentAlert(); }
  }

  class Notification {
    constructor() { this.identifier = UUID.string(); this.title = ''; this.subtitle = ''; this.body = ''; this.openURL = null; this._delay = 0; }
    setTriggerDate(d) { this._delay = Math.max(0, Math.round((d.getTime() - Date.now()) / 1000)); }
    async schedule() { await A('notify', J({ id: this.identifier, title: this.title, sub: this.subtitle, body: this.body, url: this.openURL, delay: this._delay })); }
  }

  class Keychain {
    static contains(k) { return S('kc', { op: 'has', k }); } static get(k) { const v = S('kc', { op: 'get', k }); if (v == null) throw new Error('No key ' + k); return v; }
    static set(k, v) { S('kc', { op: 'set', k, v }); } static remove(k) { S('kc', { op: 'del', k }); }
  }
  class Pasteboard {
    static copyString(s) { S('pb', { op: 'set', s }); } static copy(s) { S('pb', { op: 'set', s }); }
    static pasteString() { return S('pb', { op: 'get' }); } static paste() { return S('pb', { op: 'get' }); }
  }
  class FileManager {
    static local() { return new FileManager(); } static iCloud() { return new FileManager(); } // no iCloud on Android; Scripts folder is app-private
    documentsDirectory() { return S('fm', { op: 'dirs' }).docs; } libraryDirectory() { return S('fm', { op: 'dirs' }).lib; } temporaryDirectory() { return S('fm', { op: 'dirs' }).tmp; }
    joinPath(a, b) { return a.replace(/\/+$/, '') + '/' + b.replace(/^\/+/, ''); }
    fileName(p, ext) { let n = p.split('/').pop(); if (!ext) n = n.replace(/\.[^.]*$/, ''); return n; }
    fileExists(p) { return S('fm', { op: 'exists', p }); } isDirectory(p) { return S('fm', { op: 'isDir', p }); }
    readString(p) { return new Data(S('fm', { op: 'read', p })).toRawString(); } writeString(p, s) { S('fm', { op: 'write', p, b64: Data.fromString(s)._b }); }
    read(p) { return new Data(S('fm', { op: 'read', p })); } write(p, d) { S('fm', { op: 'write', p, b64: d._b }); }
    readImage(p) { return Image.fromFile(p); } writeImage(p, i) { S('fm', { op: 'write', p, b64: i._b }); }
    listContents(p) { return S('fm', { op: 'list', p }); } remove(p) { S('fm', { op: 'remove', p }); }
    createDirectory(p) { S('fm', { op: 'mkdir', p }); } move(a, b) { S('fm', { op: 'move', p: a, to: b }); } copy(a, b) { S('fm', { op: 'copy', p: a, to: b }); }
  }
  class Device {
    static _d() { return S('device'); }
    static name() { return Device._d().name; } static model() { return Device._d().model; }
    static systemName() { return 'Android'; } static systemVersion() { return Device._d().ver; }
    static locale() { return Device._d().locale; } static language() { return Device._d().locale.split('-')[0]; }
    static batteryLevel() { return Device._d().battery; } static isCharging() { return Device._d().charging; }
    static screenSize() { const d = Device._d(); return { width: d.w, height: d.h }; }
  }
  class Safari { static open(u) { return A('open', { url: u }); } static openInApp(u) { return A('open', { url: u }); } }
  class ShareSheet { static present(items) { return A('share', { text: items.map(String).join('\n') }); } }
  class Location { static current() { return A('location'); } }
  class UUID { static string() { return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => { const r = Math.random() * 16 | 0; return (c === 'x' ? r : (r & 3 | 8)).toString(16); }).toUpperCase(); } }
  class Timer {
    constructor() { this.timeInterval = 0; this.repeats = false; this._x = false; }
    schedule(cb) { (async () => { do { await A('sleep', { ms: this.timeInterval * 1000 }); if (!this._x) cb(); } while (this.repeats && !this._x); })(); }
    invalidate() { this._x = true; }
  }

  // ---- Widgets (rendered natively by Jetpack Glance / 由 Glance 原生渲染) ----
  class WidgetText {
    constructor(t) { this.text = t; this.textColor = null; this.font = null; this.textOpacity = 1; this.lineLimit = 0; this.url = null; this._al = 'l'; }
    centerAlignText() { this._al = 'c'; } leftAlignText() { this._al = 'l'; } rightAlignText() { this._al = 'r'; }
    toJSON() { return J({ type: 'text', text: String(this.text), color: this.textColor, font: this.font, op: this.textOpacity, lines: this.lineLimit, align: this._al, url: this.url }); }
  }
  class WidgetImage {
    constructor(img) { this.image = img; this.imageSize = null; this.cornerRadius = 0; this.url = null; }
    toJSON() { return J({ type: 'image', b64: this.image._b, size: this.imageSize, radius: this.cornerRadius, url: this.url }); }
  }
  class WidgetSpacer { constructor(l) { this.length = l; } toJSON() { return J({ type: 'spacer', len: this.length }); } }
  class WidgetStack {
    constructor() { this.children = []; this.backgroundColor = null; this.cornerRadius = 0; this.size = null; this.spacing = 0; this.url = null; this._h = false; this._p = null; this._ca = 'l'; }
    layoutHorizontally() { this._h = true; } layoutVertically() { this._h = false; }
    centerAlignContent() { this._ca = 'c'; } topAlignContent() { this._ca = 'l'; } bottomAlignContent() { this._ca = 'r'; }
    setPadding(t, l, b, r) { this._p = [t, l, b, r]; }
    addText(t) { const e = new WidgetText(t); this.children.push(e); return e; }
    addDate(d) { return this.addText(d.toDateString()); } // static text; no live timers on RemoteViews
    addImage(i) { const e = new WidgetImage(i); this.children.push(e); return e; }
    addSpacer(l) { const e = new WidgetSpacer(l); this.children.push(e); return e; }
    addStack() { const e = new WidgetStack(); this.children.push(e); return e; }
    toJSON() { return J({ type: 'stack', h: this._h, bg: this.backgroundColor, radius: this.cornerRadius, size: this.size, spacing: this.spacing, pad: this._p, align: this._ca, url: this.url, children: this.children }); }
  }
  class ListWidget extends WidgetStack {
    constructor() { super(); this.refreshAfterDate = null; }
    presentSmall() { S('log', { l: 'warn', m: 'In-app widget preview is not implemented; add the widget to your home screen.' }); }
    presentMedium() { this.presentSmall(); } presentLarge() { this.presentSmall(); }
  }

  g.Script = {
    name: () => env.name,
    complete: () => { throw new Error('__SCRIPT_COMPLETE__'); },
    setWidget: w => S('widget', { json: JSON.stringify(w) }),
    setShortcutOutput: v => S('output', { v: typeof v === 'string' ? v : JSON.stringify(v) }),
  };
  g.importModule = n => { const src = S('module', { n }); const m = { exports: {} }; new Function('module', 'exports', src)(m, m.exports); return m.exports; };
  Object.assign(g, { Data, Image, Color, Font, Request, Alert, Notification, Keychain, Pasteboard, FileManager, Device, Safari, ShareSheet, Location, UUID, Timer, WidgetText, WidgetImage, WidgetSpacer, WidgetStack, ListWidget });
})(globalThis);
