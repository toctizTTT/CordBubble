import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(__dirname, "..");
const ASSETS = path.join(ROOT, "app", "src", "main", "assets");

const bridgeJs = fs.readFileSync(path.join(ASSETS, "bridge_init.js"), "utf8");
const miniJs = fs.readFileSync(path.join(ASSETS, "mini_patcher.js"), "utf8");
const phase2Js = fs.readFileSync(path.join(ASSETS, "plugins_phase2.js"), "utf8");
const rulesJson = JSON.parse(fs.readFileSync(path.join(ROOT, "patches", "rules.json"), "utf8"));
const pluginCatalogKt = fs.readFileSync(
  path.join(ROOT, "app", "src", "main", "java", "com", "cordbubble", "app", "core", "patcher", "PluginCatalog.kt"),
  "utf8"
);

const catalogIds = [...pluginCatalogKt.matchAll(/id\s*=\s*"([A-Za-z0-9_]+)"/g)].map((m) => m[1]);

function wrapIso(label, js) {
  return `try {\n${js}\n} catch (_fcErr) { window.__FLOATCORD_BOOT_ERRORS__ = window.__FLOATCORD_BOOT_ERRORS__ || []; window.__FLOATCORD_BOOT_ERRORS__.push(${JSON.stringify(label)} + ': ' + String((_fcErr && (_fcErr.message || _fcErr)) || 'err')); }`;
}

// Build mock Discord Flux + Webpack modules
const listeners = new Map();
const mockFluxDispatcher = {
  getName: () => "FluxDispatcher",
  _actionHandlers: {},
  _subscriptions: {},
  subscribe(type, fn) {
    if (!listeners.has(type)) listeners.set(type, new Set());
    listeners.get(type).add(fn);
  },
  unsubscribe(type, fn) {
    listeners.get(type)?.delete(fn);
  },
  dispatch(ev) {
    const fns = listeners.get(ev.type);
    if (!fns) return;
    for (const fn of [...fns]) fn(ev);
  }
};

const mockUserStore = {
  getName: () => "UserStore",
  getCurrentUser: () => ({ id: "ME_999", username: "Toctiz", globalName: "Toctiz" }),
  getUser: (id) => ({ id, username: "User_" + id })
};

const mockChannels = {
  "111222333": { id: "111222333", type: 1, guild_id: null, name: "DM Friend" },
  "444555666": { id: "444555666", type: 0, guild_id: "G1", name: "pinned-chat" },
  "777888999": { id: "777888999", type: 0, guild_id: "G2", name: "spam-server" }
};
const mockChannelStore = {
  getName: () => "ChannelStore",
  getChannel: (id) => mockChannels[String(id)] || null,
  getDMFromUserId: () => "111222333"
};

const mockReadStateStore = {
  getName: () => "ReadStateStore",
  getUnreadCount: () => 0,
  getMentionCount: () => 0
};

const mockPrivateChannelSortStore = {
  getName: () => "PrivateChannelSortStore",
  getPrivateChannelIds: () => ["111222333"]
};

const mockUserGuildSettingsStore = {
  getName: () => "UserGuildSettingsStore",
  isChannelMuted: () => false
};

const mockMessagesDb = {
  "444555666:9001": { id: "9001", channel_id: "444555666", author: { id: "ME_999", username: "Toctiz" }, content: "Grouped self msg" }
};
const mockMessageStore = {
  getName: () => "MessageStore",
  getMessage: (chId, msgId) => mockMessagesDb[`${chId}:${msgId}`] || null
};

const mockWebpackRequire = {
  c: {
    m1: { exports: { default: mockFluxDispatcher } },
    m2: { exports: { default: mockUserStore } },
    m3: { exports: { default: mockChannelStore } },
    m4: { exports: { default: mockReadStateStore } },
    m5: { exports: { default: mockPrivateChannelSortStore } },
    m6: { exports: { default: mockUserGuildSettingsStore } },
    m7: { exports: { default: mockMessageStore } }
  }
};

const mockWebpackChunk = [];
mockWebpackChunk.push = function (...entries) {
  for (const entry of entries) {
    if (Array.isArray(entry) && typeof entry[2] === "function") {
      entry[2](mockWebpackRequire);
    }
  }
  return Array.prototype.push.apply(this, entries);
};

// Real MutationObserver registry simulating connected/disconnected DOM trees faithfully
const activeObservers = [];
const createdStyles = new Map();
const createdById = new Map();
const domListeners = new Map();
const posted = [];
const pendingTimers = [];
let timerSeq = 1;

const doc = {
  readyState: "loading",
  head: null,
  documentElement: null,
  body: null,
  activeElement: null,
  title: "Discord",
  addEventListener(type, fn) {
    if (!domListeners.has(type)) domListeners.set(type, []);
    domListeners.get(type).push(fn);
  },
  removeEventListener: () => {},
  dispatchEvent: () => {},
  querySelector: () => null,
  querySelectorAll: () => [],
  getElementById: () => null,
  getElementsByTagName: () => [],
  createElement: null
};

function isAncestorOrSelf(ancestor, node) {
  let cur = node;
  while (cur) {
    if (cur === ancestor) return true;
    cur = cur.parentNode;
  }
  return false;
}

function notifyObservers(targetNode, addedNodes = [], removedNodes = []) {
  if (!targetNode || !targetNode.isConnected) return;
  for (const obs of [...activeObservers]) {
    if (!obs.active || !obs.target || !obs.target.isConnected) continue;
    const matchDirect = obs.target === targetNode;
    const matchSubtree = !!(obs.opts && obs.opts.subtree && isAncestorOrSelf(obs.target, targetNode));
    if (matchDirect || matchSubtree) {
      obs.cb([{ type: "childList", target: targetNode, addedNodes, removedNodes }]);
    }
  }
}

function makeEl(tag = "div") {
  const children = [];
  const attrs = new Map();
  const evMap = new Map();
  let _id = "";
  const node = {
    nodeType: 1,
    tagName: tag.toUpperCase(),
    className: "",
    textContent: "",
    innerText: "",
    src: "",
    parentNode: null,
    style: {},
    dataset: {},
    children,
    _ev: evMap,
    classList: {
      _set: new Set(),
      add(c) { this._set.add(c); },
      remove(c) { this._set.delete(c); },
      contains(c) { return this._set.has(c); }
    },
    get isConnected() {
      let cur = node;
      while (cur) {
        if (cur === doc.body || cur === doc.head || cur === doc.documentElement) return true;
        cur = cur.parentNode;
      }
      return false;
    },
    setAttribute(k, v) {
      attrs.set(k, String(v));
      if (k === "id") {
        _id = String(v);
        createdById.set(_id, node);
      } else if (k === "class") {
        node.className = String(v);
      }
    },
    getAttribute(k) { return attrs.has(k) ? attrs.get(k) : null; },
    removeAttribute(k) { attrs.delete(k); },
    appendChild(c) {
      if (c.parentNode && c.parentNode !== node) {
        const oldIdx = c.parentNode.children.indexOf(c);
        if (oldIdx >= 0) c.parentNode.children.splice(oldIdx, 1);
      }
      c.parentNode = node;
      children.push(c);
      notifyObservers(node, [c], []);
      return c;
    },
    insertBefore(c) {
      c.parentNode = node;
      children.unshift(c);
      notifyObservers(node, [c], []);
      return c;
    },
    removeChild(c) {
      const i = children.indexOf(c);
      if (i >= 0) children.splice(i, 1);
      notifyObservers(node, [], [c]);
      c.parentNode = null;
      return c;
    },
    querySelector: () => null,
    querySelectorAll: () => [],
    closest: () => null,
    addEventListener(t, fn) {
      if (!evMap.has(t)) evMap.set(t, []);
      evMap.get(t).push(fn);
    },
    removeEventListener: () => {},
    click() {
      for (const fn of evMap.get("click") || []) fn({ preventDefault() {}, stopPropagation() {} });
    },
    get nextSibling() { return null; }
  };
  Object.defineProperty(node, "id", {
    get: () => _id,
    set: (v) => {
      _id = String(v);
      createdById.set(_id, node);
      if (tag === "style") createdStyles.set(_id, node);
    }
  });
  return node;
}

doc.createElement = (tag) => makeEl(tag);

function makeMessageNode({ domId, authorId, authorName, text, includeAuthorHeader = true }) {
  const item = makeEl("li");
  item.id = domId;
  const header = makeEl("h3");
  header.className = "header_abc";
  const username = makeEl("span");
  username.className = "username_abc";
  username.textContent = authorName;
  const contents = makeEl("div");
  contents.className = "contents_abc";
  const avatar = makeEl("img");
  avatar.src = `https://cdn.discordapp.com/avatars/${authorId}/abc.png`;
  const msgContent = makeEl("div");
  msgContent.className = "messageContent_abc";
  msgContent.textContent = text;

  if (includeAuthorHeader) {
    header.appendChild(username);
    contents.appendChild(avatar);
    contents.appendChild(header);
  }
  contents.appendChild(msgContent);
  item.appendChild(contents);

  item.querySelector = (sel) => {
    if (sel.includes("username_")) return includeAuthorHeader ? username : null;
    if (sel.includes("header_")) return includeAuthorHeader ? header : null;
    if (sel.includes("contents_")) return contents;
    if (sel.includes("messageContent_")) return msgContent;
    if (sel.includes("avatars")) return includeAuthorHeader ? avatar : null;
    if (sel.includes("cb-created-tag")) return header.children.find((c) => c.className === "cb-created-tag") || null;
    if (sel.includes("cb-tr-btn")) return contents.children.find((c) => c.className === "cb-tr-row") || null;
    return null;
  };
  item.closest = (sel) => (sel.includes("chat-messages-") ? item : null);
  header.closest = (sel) => (sel.includes("chat-messages-") ? item : null);
  header.querySelector = (sel) => (sel.includes("cb-created-tag") ? header.children.find((c) => c.className === "cb-created-tag") || null : null);
  return { item, header, contents, msgContent, avatar };
}

function makePopoutNode(userId) {
  const pop = makeEl("div");
  pop.className = "userPopout_xyz";
  const body = makeEl("div");
  body.className = "profileBody_xyz";
  const av = makeEl("img");
  av.src = `https://cdn.discordapp.com/avatars/${userId}/abc.png`;
  pop.appendChild(av);
  pop.appendChild(body);
  pop.querySelector = (sel) => {
    if (sel.includes("avatars")) return av;
    if (sel.includes("profileBody") || sel.includes("body_")) return body;
    if (sel.includes("cb-created-tag")) return body.children.find((c) => c.className === "cb-created-tag") || null;
    return null;
  };
  return { pop, body };
}

// Active channel DOM state (swapped live in Test 10 & Test 12!)
const msgA1 = makeMessageNode({
  domId: "chat-messages-111222333-555666777",
  authorId: "571234567890123456",
  authorName: "FriendA",
  text: "Hello world test"
});
const msgA2 = makeMessageNode({
  domId: "chat-messages-111222333-555666778",
  authorId: "ME_999",
  authorName: "Toctiz",
  text: "My own message"
});
const popoutA = makePopoutNode("571234567890123456");

const mockAppMount = makeEl("div");
mockAppMount.id = "app-mount";
let activeMessagesWrapper = makeEl("div");
activeMessagesWrapper.className = "messagesWrapper_a";
activeMessagesWrapper.appendChild(msgA1.item);
activeMessagesWrapper.appendChild(msgA2.item);
let activeComposerForm = makeEl("form");
activeComposerForm.className = "form_a";
let activeComposerButtons = makeEl("div");
activeComposerButtons.className = "buttons_a";
const mockTextbox = makeEl("div");
mockTextbox.setAttribute("role", "textbox");
mockTextbox.setAttribute("contenteditable", "true");
mockTextbox.textContent = "Test send msg";
const sendEvents = [];
mockTextbox.dispatchEvent = (ev) => { sendEvents.push({ type: ev.type, key: ev.key, keyCode: ev.keyCode }); return true; };
mockTextbox.focus = () => {};
activeComposerForm.appendChild(mockTextbox);
activeComposerForm.appendChild(activeComposerButtons);
const mockLayerContainer = makeEl("div");
mockLayerContainer.className = "layerContainer_main";
mockLayerContainer.appendChild(popoutA.pop);

let activeMessages = [msgA1, msgA2];
let activePopouts = [popoutA];
let mockDialogOpen = false;
const escEvents = [];
let dialogCloseClicked = false;
const mockDialogCloseBtn = makeEl("button");
mockDialogCloseBtn.click = () => { dialogCloseClicked = true; };
const mockDialog = makeEl("div");
mockDialog.setAttribute("role", "dialog");
mockDialog.getBoundingClientRect = () => ({ width: 320, height: 420 });
mockDialog.dispatchEvent = (ev) => { escEvents.push({ type: ev.type, key: ev.key, keyCode: ev.keyCode }); return true; };
mockDialog.querySelector = (sel) => (sel.includes("Close") ? mockDialogCloseBtn : null);

doc.querySelector = (sel) => {
  if (sel.includes("messagesWrapper")) return activeMessagesWrapper;
  if (sel.includes("buttons_")) return activeComposerButtons;
  if (sel.includes('role="textbox"')) return mockTextbox;
  if (sel.includes("form_")) return activeComposerForm;
  if (sel.includes("layerContainer")) return mockLayerContainer;
  return null;
};
doc.querySelectorAll = (sel) => {
  if (sel.includes("cb-created-tag")) return [];
  if (sel.includes('role="dialog"') && mockDialogOpen) return [mockDialog];
  if (sel.includes('h3[class*="header_"]')) return activeMessages.map((m) => m.header);
  if (sel.includes("chat-messages-")) return activeMessages.map((m) => m.item);
  if (sel.includes("userPopout")) return activePopouts.map((p) => p.pop);
  return [];
};
doc.getElementById = (id) => {
  if (id === "app-mount") return mockAppMount.isConnected ? mockAppMount : null;
  return createdStyles.get(id) || createdById.get(id) || null;
};

const winListeners = new Map();
const ctx = {
  console,
  Symbol,
  setTimeout: (fn, ms) => {
    const id = timerSeq++;
    pendingTimers.push({ id, fn, ms, cleared: false });
    return id;
  },
  clearTimeout: (id) => {
    const t = pendingTimers.find((x) => x.id === id);
    if (t) t.cleared = true;
  },
  setInterval: () => 1,
  clearInterval: () => {},
  location: { pathname: "/channels/@me/111222333", href: "https://discord.com/channels/@me/111222333" },
  history: {
    pushState(_state, _title, url) {
      if (typeof url === "string") {
        ctx.location.pathname = url;
        ctx.location.href = "https://discord.com" + url;
      }
    },
    replaceState(_state, _title, url) {
      if (typeof url === "string") {
        ctx.location.pathname = url;
        ctx.location.href = "https://discord.com" + url;
      }
    }
  },
  navigator: { sendBeacon: () => true, clipboard: null },
  performance: { now: () => 12, memory: { usedJSHeapSize: 42 * 1048576 } },
  Event: function (t) { this.type = t; },
  PopStateEvent: function (t) { this.type = t; },
  MutationObserver: function (cb) {
    this.cb = cb;
    this.target = null;
    this.opts = null;
    this.active = false;
    this.observe = (target, opts) => {
      this.target = target;
      this.opts = opts || {};
      this.active = true;
      if (!activeObservers.includes(this)) activeObservers.push(this);
    };
    this.disconnect = () => {
      this.active = false;
      const idx = activeObservers.indexOf(this);
      if (idx >= 0) activeObservers.splice(idx, 1);
    };
  },
  Response: function (b, o) { this.body = b; this.status = o?.status || 200; },
  URL,
  fetch: () => Promise.resolve({ ok: true, status: 200, blob: () => Promise.resolve({ size: 256 }) }),
  addEventListener(type, fn) {
    if (!winListeners.has(type)) winListeners.set(type, []);
    winListeners.get(type).push(fn);
  },
  removeEventListener: () => {},
  dispatchEvent(ev) {
    for (const fn of winListeners.get(ev.type) || []) fn(ev);
  },
  webpackChunkdiscord_app: mockWebpackChunk,
  CordBubbleBridge: { postMessage: (raw) => posted.push(JSON.parse(raw)) },
  getComputedStyle: () => ({ backgroundColor: "rgba(0,0,0,0)", backgroundImage: "none", fontFamily: "sans-serif", getPropertyValue: () => "#0A0A0A" }),
  document: doc
};
ctx.window = ctx;
ctx.self = ctx;
vm.createContext(ctx);

function flushTimers(maxMs = 450) {
  let guard = 0;
  while (guard < 40) {
    guard += 1;
    const due = [];
    for (let i = pendingTimers.length - 1; i >= 0; i--) {
      const t = pendingTimers[i];
      if (t.cleared) { pendingTimers.splice(i, 1); continue; }
      if (t.ms <= maxMs) {
        due.unshift(t);
        pendingTimers.splice(i, 1);
      }
    }
    if (due.length === 0) break;
    for (const t of due) {
      if (!t.cleared) {
        try { t.fn(); } catch (_e) {}
      }
    }
  }
}

// Enable 41 plugins initially (matching baseline tests 1–9; Test 14 stress-tests ALL 43/43!)
const enabledPlugins = {
  NoHeavyCosmetics: true, ZeroClutterUI: true, SmartMediaDownscaler: true, NoAutoPlayMedia: true,
  LiteEmbeds: true, NoClientTelemetry: true, TrueBubbleLayout: true, LandscapeGamingHUD: true,
  RoleColorEverywhere: true, PlatformIndicators: true, InstantFluxNavigation: true, RealtimeDispatcherBridge: true,
  NativeMarkAsRead: true, HapticBridge: true, ContextAwareAutoProfile: true, SwipeToReply: true,
  DoubleTapAction: true, QuickMessageToolbar: true, NoReplyMention: true, SilentTyping: true,
  SplitLargeMessages: true, QuickMacros: true, TimestampPicker: true, BetterCodeblocks: true,
  ClearURLs: true, FixMediaLinks: true, EnhancedMediaViewer: true, VoiceMessagePlus: true,
  InlineTranslate: true, SessionMessageLogger: true, PrivacyBlurMode: true, KeywordHighlighter: true,
  HideBlockedMessages: true, ReadOnlyLock: true, LocalNicknames: true, CustomTimestamps: true,
  MiniProfileExtras: true, TypographyControl: true, NativeQuickSwitcher: true, ClipboardImageBridge: true,
  ChatExporter: true
};

const bootCfg = {
  schemaVersion: 1,
  safeMode: false,
  patcherEnabled: true,
  isLandscape: false,
  notifyOnlyDmAndPinned: true,
  pinnedChannelIds: ["444555666"],
  pinnedChannelNames: ["pinned-chat"],
  enabledPlugins,
  pluginSettings: {},
  tokens: { bg: "#0A0A0A", input: "#1C1C1C", accent: "#E31B1B", textScale: 95, density: "balanced", radius: "8px" },
  quickCss: "",
  otaRules: rulesJson
};

const combined = [
  wrapIso("bootConfig", `window.__FLOATCORD_BOOT_CONFIG__ = ${JSON.stringify(bootCfg)};`),
  wrapIso("bridge_init.js", bridgeJs),
  wrapIso("mini_patcher.js", miniJs),
  wrapIso("plugins_phase2.js", phase2Js)
].join("\n");

let failed = 0;
function check(num, name, ok, detail = "") {
  if (ok) {
    console.log(`[PASS] Test ${num}: ${name}${detail ? " — " + detail : ""}`);
  } else {
    failed += 1;
    console.error(`[FAIL] Test ${num}: ${name}${detail ? " — " + detail : ""}`);
  }
}

// Test 1: DocumentStart(head=null) -> DOMContentLoaded -> idempotent re-inject
let uncaught = null;
try {
  vm.runInContext(combined, ctx);
  doc.head = makeEl("head");
  doc.documentElement = makeEl("html");
  doc.body = makeEl("body");
  doc.body.appendChild(mockAppMount);
  mockAppMount.appendChild(activeMessagesWrapper);
  mockAppMount.appendChild(activeComposerForm);
  mockAppMount.appendChild(mockLayerContainer);
  doc.readyState = "complete";
  for (const fn of domListeners.get("DOMContentLoaded") || []) fn();
  vm.runInContext(combined, ctx);
} catch (err) {
  uncaught = err;
}
check(1, "DocumentStart(head=null) + DOMContentLoaded + re-inject throw 0 exceptions", !uncaught, uncaught ? String(uncaught) : "ok");

// Test 2: Boot flags
const core = ctx.__FloatCordCore;
const bootErrors = ctx.__FLOATCORD_BOOT_ERRORS__ || [];
check(2, "__FloatCordCore.__booted === true && bootErrors.length === 0", !!(core && core.__booted === true && bootErrors.length === 0), JSON.stringify(bootErrors));

// Test 3: Initial DOM pass, CSS integrity & zero leaks
let applyErr = null;
try {
  core.applyConfig({ ...bootCfg, pinnedChannelIds: ["444555666"] });
  core.applyConfig({ ...bootCfg, notifyOnlyDmAndPinned: true });
} catch (e) {
  applyErr = e;
}
flushTimers(400);
const layer4Css = createdStyles.get("fc-layer-4-plugins")?.textContent || "";
const leakedHeaderTags = msgA1.header.children.filter((c) => c.className === "cb-created-tag").length;
const popoutCreatedTag = popoutA.body.children.some((c) => c.className === "cb-created-tag" && c.textContent.includes("2019"));
const leakedFormTsBtn = activeComposerForm.children.some((c) => c.className === "cb-ts-btn");
const hasTrueBubbleFixes = layer4Css.includes("padding-left:54px !important") && layer4Css.includes("var(--fc-chat-self-bg") && layer4Css.includes("display:none !important");
const hasCompactTrRow = layer4Css.includes(".cb-tr-row{display:flex;justify-content:flex-start") && layer4Css.includes('[data-cb-self="true"] .cb-tr-row{justify-content:flex-end;}');
const diag = JSON.parse(core.getDiagnosticsJson());
const errorPlugins = Object.entries(diag.pluginStats || {}).filter(([, v]) => v?.status === "FAILED");
check(3, "35+ plugins enabled, 0 errors, no Snowflake leak in chat headers, T-button not in form, TrueBubble/Translate CSS valid", !applyErr && diag.errorCount === 0 && errorPlugins.length === 0 && diag.activePlugins.length >= 35 && leakedHeaderTags === 0 && popoutCreatedTag && !leakedFormTsBtn && hasTrueBubbleFixes && hasCompactTrRow, `active=${diag.activePlugins.length}, errorCount=${diag.errorCount}, failed=${errorPlugins.length}, leakedHeader=${leakedHeaderTags}, popoutDate=${popoutCreatedTag}, leakedFormTs=${leakedFormTsBtn}, tbCss=${hasTrueBubbleFixes}, trCss=${hasCompactTrRow}`);

// Ensure bubble collapsed before testing notifications
ctx.__setBubbleCollapsed(true);
core.setBubbleCollapsed(true);
posted.length = 0;

// Test 4: Non-DM, non-pinned server channel MUST be blocked
mockFluxDispatcher.dispatch({
  type: "MESSAGE_CREATE",
  guildId: "G2",
  channelId: "777888999",
  message: { id: "m1", channel_id: "777888999", guild_id: "G2", author: { id: "OTHER_1", username: "Spammer" }, content: "tin rac server" }
});
const spamNotifs = posted.filter((p) => p.type === "incoming_message_notification");
check(4, "Server channel (not DM, not pinned) sends 0 notifications", spamNotifs.length === 0, `got=${spamNotifs.length}`);

// Test 5: DM message MUST pass through with isDm=true
posted.length = 0;
mockFluxDispatcher.dispatch({
  type: "MESSAGE_CREATE",
  channelId: "111222333",
  message: { id: "m2", channel_id: "111222333", author: { id: "OTHER_2", username: "Minh", global_name: "Minh" }, content: "Vao game di!" }
});
const dmNotifs = posted.filter((p) => p.type === "incoming_message_notification");
check(5, "DM channel sends exactly 1 notification with isDm=true", dmNotifs.length === 1 && dmNotifs[0].channelId === "111222333" && dmNotifs[0].isDm === true && dmNotifs[0].authorName === "Minh" && dmNotifs[0].content === "Vao game di!", JSON.stringify(dmNotifs));

// Test 6: Pinned server channel MUST pass through with isPinned=true
posted.length = 0;
mockFluxDispatcher.dispatch({
  type: "MESSAGE_CREATE",
  guildId: "G1",
  channelId: "444555666",
  message: { id: "m3", channel_id: "444555666", guild_id: "G1", author: { id: "OTHER_3", username: "Lan", global_name: "Lan" }, content: "Check kenh ghim nhe" }
});
const pinNotifs = posted.filter((p) => p.type === "incoming_message_notification");
check(6, "Pinned server channel sends exactly 1 notification with isPinned=true", pinNotifs.length === 1 && pinNotifs[0].channelId === "444555666" && pinNotifs[0].isPinned === true, JSON.stringify(pinNotifs));

// Test 7: Changing document.title to "(661) Discord" while collapsed MUST send 0 fake notifications
posted.length = 0;
doc.title = "(661) Discord";
ctx.__cordBubbleProbeState();
flushTimers(1000);
const fake661 = posted.filter((p) => p.type === "incoming_message_notification" || (p.type === "unread" && p.count === 661));
check(7, "document.title='(661) Discord' sends 0 fake notifications or 661 badges", fake661.length === 0, JSON.stringify(fake661));

// Test 8: dismissActiveOverlay()
mockDialogOpen = false;
const dismissedClosed = core.dismissActiveOverlay();
mockDialogOpen = true;
escEvents.length = 0;
dialogCloseClicked = false;
const dismissedOpen = core.dismissActiveOverlay();
mockDialogOpen = false;
const hasEscKey = escEvents.some((e) => e.type === "keydown" && e.key === "Escape" && e.keyCode === 27);
check(8, "dismissActiveOverlay() returns true + Escape when dialog open, false when closed", dismissedClosed === false && dismissedOpen === true && hasEscKey && dialogCloseClicked === true, `closed=${dismissedClosed}, open=${dismissedOpen}, esc=${hasEscKey}, closeClick=${dialogCloseClicked}`);

// Test 9: fc-native-send-btn
const sendBtn = createdById.get("fc-native-send-btn");
let sendErr = null;
sendEvents.length = 0;
try { if (sendBtn) sendBtn.click(); } catch (e) { sendErr = e; }
const sendBtnInButtons = !!(sendBtn && activeComposerButtons.children.includes(sendBtn));
const sendBtnReady = !!(sendBtn && sendBtn.classList.contains("fc-send-ready"));
const enterSeqOk = sendEvents.some((e) => e.type === "keydown" && e.key === "Enter" && e.keyCode === 13)
  && sendEvents.some((e) => e.type === "keyup" && e.key === "Enter" && e.keyCode === 13);
check(9, "fc-native-send-btn mounts in buttons_ row, marks ready & dispatches Enter without error", !sendErr && sendBtnInButtons && sendBtnReady && enterSeqOk, `mounted=${sendBtnInButtons}, ready=${sendBtnReady}, events=${sendEvents.length}`);

// Test 10 (BUG-001): SPA channel switch replaces messagesWrapper_ + form_ + inserts Popout inside layerContainer_
// NO manual applyConfig call — masterObserver on #app-mount + history/CHANNEL_SELECT MUST update everything!
const msgB1 = makeMessageNode({ domId: "chat-messages-444555666-8001", authorId: "ME_999", authorName: "Toctiz", text: "Tin kenh B cua toi" });
const msgB2 = makeMessageNode({ domId: "chat-messages-444555666-8002", authorId: "OTHER_9", authorName: "Khach", text: "Tin kenh B cua ban" });
const popoutB = makePopoutNode("571234567890123456");

const oldWrapper = activeMessagesWrapper;
const oldForm = activeComposerForm;
activeMessagesWrapper = makeEl("div");
activeMessagesWrapper.className = "messagesWrapper_b";
activeMessagesWrapper.appendChild(msgB1.item);
activeMessagesWrapper.appendChild(msgB2.item);
activeComposerForm = makeEl("form");
activeComposerForm.className = "form_b";
activeComposerButtons = makeEl("div");
activeComposerButtons.className = "buttons_b";
activeComposerForm.appendChild(activeComposerButtons);
activeMessages = [msgB1, msgB2];
activePopouts = [popoutB];

// Unmount old channel DOM and mount new channel DOM + layerContainer popout (triggers real MutationObserver!)
mockAppMount.removeChild(oldWrapper);
mockAppMount.removeChild(oldForm);
mockAppMount.appendChild(activeMessagesWrapper);
mockAppMount.appendChild(activeComposerForm);
mockLayerContainer.appendChild(popoutB.pop);
ctx.history.pushState({}, "", "/channels/G1/444555666");
mockFluxDispatcher.dispatch({ type: "CHANNEL_SELECT", channelId: "444555666", guildId: "G1" });
flushTimers(400);

const sendBtnB = createdById.get("fc-native-send-btn");
const sendReattached = !!(sendBtnB && activeComposerButtons.children.includes(sendBtnB));
const b1Self = msgB1.item.getAttribute("data-cb-self") === "true";
const b2Other = msgB2.item.getAttribute("data-cb-self") === "false";
const popoutBDate = popoutB.body.children.some((c) => c.className === "cb-created-tag" && c.textContent.includes("2019"));
const observerOnAppMount = activeObservers.some((o) => o.active && o.target === mockAppMount);
check(
  10,
  "SPA channel switch + layerContainer popout keep masterObserver alive (re-attaches send btn, TrueBubble & MiniProfileExtras)",
  observerOnAppMount && sendReattached && b1Self && b2Other && popoutBDate,
  `obs=${observerOnAppMount}, sendB=${sendReattached}, b1Self=${b1Self}, b2Other=${b2Other}, popoutB=${popoutBDate}`
);

// Test 11 (BUG-005): Server/Thread window.Notification MUST NOT leak when collapsed on a DM pathname!
ctx.history.pushState({}, "", "/channels/@me/111222333");
ctx.__setBubbleCollapsed(true);
core.setBubbleCollapsed(true);
posted.length = 0;
new ctx.Notification("Mod (Thảo luận chung, Server Lớn)", { body: "ping thread" });
new ctx.Notification("Server Event Without Parens", { body: "unverified server event" });
flushTimers(100);
const leakedThreadNotifs = posted.filter((p) => p.type === "incoming_message_notification");

// Valid DM notification carrying explicit opts.data channel_id MUST pass AND preserve onclick
let realOnClickFired = false;
const validDmN = new ctx.Notification("Minh", {
  body: "DM co channelId that",
  data: { channel_id: "111222333", guild_id: "@me" }
});
validDmN.onclick = () => { realOnClickFired = true; };
flushTimers(100);
const validDmPosted = posted.filter((p) => p.type === "incoming_message_notification" && p.source === "web_notification");
if (validDmPosted.length === 1 && validDmPosted[0].id) {
  ctx.__cordBubbleTriggerNotif(validDmPosted[0].id);
}
check(
  11,
  "Notification polyfill blocks server/thread alerts on DM pathname & preserves onclick for verified DM",
  leakedThreadNotifs.length === 0 && validDmPosted.length === 1 && validDmPosted[0].isDm === true && validDmPosted[0].channelId === "111222333" && realOnClickFired,
  `leaked=${leakedThreadNotifs.length}, valid=${validDmPosted.length}, onclick=${realOnClickFired}`
);

// Test 12 (BUG-010): KeywordHighlighter highlights old history with 0 alerts, alerts ONLY on real-time new message
const kwHist1 = makeMessageNode({ domId: "chat-messages-444555666-901", authorId: "OTHER_1", authorName: "A", text: "Hom nay danh boss nhe" });
const kwHist2 = makeMessageNode({ domId: "chat-messages-444555666-902", authorId: "OTHER_2", authorName: "B", text: "Boss ra luc 8h" });
const kwHist3 = makeMessageNode({ domId: "chat-messages-444555666-903", authorId: "OTHER_3", authorName: "C", text: "Cho team boss" });
activeMessages = [kwHist1, kwHist2, kwHist3];
ctx.history.pushState({}, "", "/channels/G1/444555666");
posted.length = 0;
core.applyConfig({ ...bootCfg, pluginSettings: { keywords: "boss" } });
flushTimers(400);

const histHighlighted = [kwHist1, kwHist2, kwHist3].every((m) => m.item.classList.contains("cb-kw-hit"));
const histAlerts = posted.filter((p) => p.type === "incoming_message_notification" || p.type === "flux_message");

// Now fire real-time MESSAGE_CREATE matching keyword on pinned channel while collapsed
posted.length = 0;
mockFluxDispatcher.dispatch({
  type: "MESSAGE_CREATE",
  guildId: "G1",
  channelId: "444555666",
  message: { id: "kw_live_1", channel_id: "444555666", guild_id: "G1", author: { id: "OTHER_5", username: "Lead" }, content: "Sap co boss moi!" }
});
// Unpinned server keyword message MUST be blocked!
mockFluxDispatcher.dispatch({
  type: "MESSAGE_CREATE",
  guildId: "G2",
  channelId: "777888999",
  message: { id: "kw_spam_1", channel_id: "777888999", guild_id: "G2", author: { id: "OTHER_6", username: "Stranger" }, content: "boss o server ngoai" }
});
const kwLiveAlerts = posted.filter((p) => p.type === "incoming_message_notification" && p.source === "keyword");
const kwSpamAlerts = posted.filter((p) => p.type === "incoming_message_notification" && p.channelId === "777888999");
check(
  12,
  "KeywordHighlighter highlights history with 0 alerts and fires 1 keyword alert only for live DM/pinned message",
  histHighlighted && histAlerts.length === 0 && kwLiveAlerts.length === 1 && kwLiveAlerts[0].isMention === true && kwLiveAlerts[0].isPinned === true && kwSpamAlerts.length === 0,
  `histHL=${histHighlighted}, histAlerts=${histAlerts.length}, liveKw=${kwLiveAlerts.length}, spamKw=${kwSpamAlerts.length}`
);

// Test 13 (BUG-013): TrueBubbleLayout handles grouped top-of-scroller msg (NO username/avatar header) via MessageStore!
const groupedSelfTop = makeMessageNode({
  domId: "chat-messages-444555666-9001",
  authorId: "ME_999",
  authorName: "Toctiz",
  text: "Tin gop dau man hinh",
  includeAuthorHeader: false
});
activeMessages = [groupedSelfTop, msgB2];
flushTimers(400);
core.applyConfig({ ...bootCfg, enabledPlugins: { ...enabledPlugins, TrueBubbleLayout: true } });
flushTimers(400);
const groupedIsSelf = groupedSelfTop.item.getAttribute("data-cb-self") === "true";
const tbCssCheck = layer4Css.includes('li[data-cb-self="true"],li[data-cb-self="false"]')
  && layer4Css.includes('[data-cb-self="true"] [class*="contents_"] > img[class*="avatar_"]')
  && layer4Css.includes("padding-left:54px !important")
  && layer4Css.includes("padding-right:28px !important");
const b1NoHeaderLeak = msgB1.header.children.filter((c) => c.className === "cb-created-tag").length === 0;
check(
  13,
  "TrueBubbleLayout aligns headerless grouped top message via MessageStore & keeps CSS guardrails intact",
  groupedIsSelf && b1Self && b2Other && tbCssCheck && b1NoHeaderLeak,
  `groupedSelf=${groupedIsSelf}, b1Self=${b1Self}, b2Other=${b2Other}, tbCss=${tbCssCheck}, noHeaderLeak=${b1NoHeaderLeak}`
);

// Test 14 (BUG-003 & Stress-Test): ALL 43/43 plugins enabled, DEFAULT_ENABLED parity & --fc-accent-ink sync!
const all43Enabled = {};
for (const id of catalogIds) all43Enabled[id] = true;
const defMatch = miniJs.match(/var DEFAULT_ENABLED = \{([\s\S]*?)\};/);
const defKeys = defMatch ? [...defMatch[1].matchAll(/"([A-Za-z0-9_]+)"\s*:/g)].map((m) => m[1]) : [];
const defParityOk = defKeys.length === catalogIds.length && catalogIds.every((id) => defKeys.includes(id));
core.applyConfig({
  ...bootCfg,
  enabledPlugins: all43Enabled,
  pluginSettings: {
    keywords: "boss",
    dynamicAccentHex: "#38BDF8",
    dynamicAccentInkHex: "#0A0A0A",
    chatWallpaperUrl: "https://discord.com/__fc_local__/chat_wallpaper.jpg?v=1",
    fontFamily: "sans",
    messageRadiusPx: 10
  }
});
flushTimers(400);
const layer4Css43 = createdStyles.get("fc-layer-4-plugins")?.textContent || "";
const hasDynamicAccentInk = layer4Css43.includes("--fc-accent:#38BDF8 !important;--fc-accent-ink:#0A0A0A !important;");
const diag43 = JSON.parse(core.getDiagnosticsJson());
const failed43 = Object.entries(diag43.pluginStats || {}).filter(([, v]) => v?.status === "FAILED");
const bootErr43 = ctx.__FLOATCORD_BOOT_ERRORS__ || [];
check(
  14,
  "Stress-test ALL 43/43 plugins, DEFAULT_ENABLED parity & DynamicSystemTheme --fc-accent-ink sync",
  catalogIds.length === 43 && defParityOk && hasDynamicAccentInk && diag43.activePlugins.length === 43 && diag43.errorCount === 0 && failed43.length === 0 && bootErr43.length === 0,
  `catalog=${catalogIds.length}, defKeys=${defKeys.length}, inkSync=${hasDynamicAccentInk}, active=${diag43.activePlugins.length}, errorCount=${diag43.errorCount}, failed=${failed43.length}, bootErr=${bootErr43.length}`
);

if (failed > 0) {
  console.error(`\nFAILED ${failed}/14 JS runtime assertions!`);
  process.exit(1);
}
console.log("\nALL 14/14 JS RUNTIME ASSERTIONS PASSED!");
