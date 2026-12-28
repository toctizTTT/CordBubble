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
    for (const fn of fns) fn(ev);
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

const mockWebpackRequire = {
  c: {
    m1: { exports: { default: mockFluxDispatcher } },
    m2: { exports: { default: mockUserStore } },
    m3: { exports: { default: mockChannelStore } },
    m4: { exports: { default: mockReadStateStore } },
    m5: { exports: { default: mockPrivateChannelSortStore } },
    m6: { exports: { default: mockUserGuildSettingsStore } }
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

// Mock DOM elements supporting DocumentStart (head=null, body=null) -> DOMContentLoaded transition
function makeEl(tag = "div") {
  const children = [];
  const attrs = new Map();
  const node = {
    nodeType: 1,
    tagName: tag.toUpperCase(),
    id: "",
    textContent: "",
    innerText: "",
    src: "",
    parentNode: null,
    style: {},
    dataset: {},
    children,
    classList: {
      _set: new Set(),
      add(c) { this._set.add(c); },
      remove(c) { this._set.delete(c); },
      contains(c) { return this._set.has(c); }
    },
    setAttribute(k, v) { attrs.set(k, String(v)); if (k === "id") node.id = String(v); },
    getAttribute(k) { return attrs.has(k) ? attrs.get(k) : null; },
    removeAttribute(k) { attrs.delete(k); },
    appendChild(c) { c.parentNode = node; children.push(c); return c; },
    insertBefore(c) { c.parentNode = node; children.unshift(c); return c; },
    removeChild(c) {
      const i = children.indexOf(c);
      if (i >= 0) children.splice(i, 1);
      c.parentNode = null;
      return c;
    },
    querySelector: () => null,
    querySelectorAll: () => [],
    closest: () => null,
    addEventListener: () => {},
    removeEventListener: () => {},
    get nextSibling() { return null; }
  };
  return node;
}

const domListeners = new Map();
const posted = [];
const createdStyles = new Map();
const mockChatHeader = makeEl("h3");
const mockMessageItem = makeEl("li");
mockMessageItem.id = "chat-messages-111222333-555666777";
const mockAvatar = makeEl("img");
mockAvatar.src = "https://cdn.discordapp.com/avatars/571234567890123456/abc.png";
const mockContents = makeEl("div");
const mockMsgContent = makeEl("div");
mockMsgContent.textContent = "Hello world test";
mockContents.appendChild(mockAvatar);
mockContents.appendChild(mockChatHeader);
mockContents.appendChild(mockMsgContent);
mockMessageItem.appendChild(mockContents);
const mockComposerForm = makeEl("form");
const mockPopout = makeEl("div");
const mockPopoutBody = makeEl("div");
const mockPopoutAvatar = makeEl("img");
mockPopoutAvatar.src = "https://cdn.discordapp.com/avatars/571234567890123456/abc.png";
mockPopout.appendChild(mockPopoutAvatar);
mockPopout.appendChild(mockPopoutBody);
mockPopout.querySelector = (sel) => {
  if (sel.includes("avatars")) return mockPopoutAvatar;
  if (sel.includes("profileBody") || sel.includes("body_")) return mockPopoutBody;
  if (sel.includes("cb-created-tag")) return mockPopoutBody.children.find((c) => c.className === "cb-created-tag") || null;
  return null;
};
mockMessageItem.querySelector = (sel) => {
  if (sel.includes("header_")) return mockChatHeader;
  if (sel.includes("contents_")) return mockContents;
  if (sel.includes("messageContent_")) return mockMsgContent;
  if (sel.includes("avatars")) return mockAvatar;
  if (sel.includes("cb-created-tag")) return mockChatHeader.children.find((c) => c.className === "cb-created-tag") || null;
  if (sel.includes("cb-tr-btn")) return mockContents.children.find((c) => c.className === "cb-tr-row") || null;
  return null;
};
mockMessageItem.closest = (sel) => (sel.includes("chat-messages-") ? mockMessageItem : null);
mockChatHeader.closest = (sel) => (sel.includes("chat-messages-") ? mockMessageItem : null);
mockChatHeader.querySelector = (sel) => (sel.includes("cb-created-tag") ? mockChatHeader.children.find((c) => c.className === "cb-created-tag") || null : null);
const createdById = new Map();
const mockComposerButtons = makeEl("div");
const mockTextbox = makeEl("div");
mockTextbox.setAttribute("role", "textbox");
mockTextbox.setAttribute("contenteditable", "true");
mockTextbox.textContent = "Test send msg";
const sendEvents = [];
mockTextbox.dispatchEvent = (ev) => { sendEvents.push({ type: ev.type, key: ev.key, keyCode: ev.keyCode }); return true; };
mockTextbox.focus = () => {};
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
const origMakeEl = makeEl;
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
  querySelector: (sel) => {
    if (sel.includes("buttons_")) return mockComposerButtons;
    if (sel.includes('role="textbox"')) return mockTextbox;
    if (sel.includes("form_")) return mockComposerForm;
    return null;
  },
  querySelectorAll: (sel) => {
    if (sel.includes("cb-created-tag")) return [];
    if (sel.includes('role="dialog"') && mockDialogOpen) return [mockDialog];
    if (sel.includes("h3[class*=\"header_\"]")) return [mockChatHeader];
    if (sel.includes("chat-messages-")) return [mockMessageItem];
    if (sel.includes("userPopout")) return [mockPopout];
    return [];
  },
  getElementById: (id) => createdStyles.get(id) || createdById.get(id) || null,
  getElementsByTagName: () => [],
  createElement: (tag) => {
    const el = origMakeEl(tag);
    const origAddEv = el.addEventListener;
    el._ev = new Map();
    el.addEventListener = (t, fn) => {
      if (!el._ev.has(t)) el._ev.set(t, []);
      el._ev.get(t).push(fn);
      origAddEv(t, fn);
    };
    el.click = () => {
      for (const fn of el._ev.get("click") || []) fn({ preventDefault() {}, stopPropagation() {} });
    };
    let _id = "";
    Object.defineProperty(el, "id", {
      get: () => _id,
      set: (v) => {
        _id = String(v);
        createdById.set(_id, el);
        if (tag === "style") createdStyles.set(_id, el);
      }
    });
    return el;
  }
};

const pendingTimers = [];
const ctx = {
  console,
  Symbol,
  setTimeout: (fn, ms) => { pendingTimers.push({ fn, ms }); return pendingTimers.length; },
  clearTimeout: () => {},
  setInterval: () => 1,
  clearInterval: () => {},
  location: { pathname: "/channels/@me/111222333", href: "https://discord.com/channels/@me/111222333" },
  history: { pushState: () => {}, replaceState: () => {} },
  navigator: { sendBeacon: () => true, clipboard: null },
  performance: { now: () => 12, memory: { usedJSHeapSize: 42 * 1048576 } },
  Event: function (t) { this.type = t; },
  PopStateEvent: function (t) { this.type = t; },
  MutationObserver: function (cb) { this.cb = cb; this.observe = () => {}; this.disconnect = () => {}; },
  Response: function (b, o) { this.body = b; this.status = o?.status || 200; },
  URL,
  fetch: () => Promise.resolve({ ok: true, status: 200, blob: () => Promise.resolve({ size: 256 }) }),
  addEventListener: () => {},
  removeEventListener: () => {},
  dispatchEvent: () => {},
  webpackChunkdiscord_app: mockWebpackChunk,
  CordBubbleBridge: { postMessage: (raw) => posted.push(JSON.parse(raw)) },
  getComputedStyle: () => ({ backgroundColor: "rgba(0,0,0,0)", backgroundImage: "none", fontFamily: "sans-serif", getPropertyValue: () => "#0A0A0A" }),
  document: doc
};
ctx.window = ctx;
ctx.self = ctx;
vm.createContext(ctx);

// Enable 35+ plugins including RealtimeDispatcherBridge AND include REAL patches/rules.json otaRules!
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

// Execute at DocumentStart (head=null, body=null) -> fire DOMContentLoaded -> idempotent re-inject
let uncaught = null;
try {
  vm.runInContext(combined, ctx);
  doc.head = makeEl("head");
  doc.documentElement = makeEl("html");
  doc.body = makeEl("body");
  doc.readyState = "complete";
  for (const fn of domListeners.get("DOMContentLoaded") || []) fn();
  // Trigger idempotent re-inject
  vm.runInContext(combined, ctx);
} catch (err) {
  uncaught = err;
}

check(1, "DocumentStart(head=null) + DOMContentLoaded + re-inject throw 0 exceptions", !uncaught, uncaught ? String(uncaught) : "ok");

const core = ctx.__FloatCordCore;
const bootErrors = ctx.__FLOATCORD_BOOT_ERRORS__ || [];
check(2, "__FloatCordCore.__booted === true && bootErrors.length === 0", !!(core && core.__booted === true && bootErrors.length === 0), JSON.stringify(bootErrors));

let applyErr = null;
try {
  core.applyConfig({ ...bootCfg, pinnedChannelIds: ["444555666"] });
  core.applyConfig({ ...bootCfg, notifyOnlyDmAndPinned: true });
} catch (e) {
  applyErr = e;
}
// Trigger scheduled DOM pass to verify MiniProfileExtras never leaks into chat headers,
// TimestampPicker never mounts into composerForm, and TrueBubbleLayout/InlineTranslate styles match spec.
for (const t of pendingTimers.splice(0, pendingTimers.length)) {
  if (t.ms <= 300) {
    try { t.fn(); } catch (_e) {}
  }
}
const layer4Css = createdStyles.get("fc-layer-4-plugins")?.textContent || "";
const leakedHeaderTags = mockChatHeader.children.filter((c) => c.className === "cb-created-tag").length;
const popoutCreatedTag = mockPopoutBody.children.some((c) => c.className === "cb-created-tag" && c.textContent.includes("2019"));
const leakedFormTsBtn = mockComposerForm.children.some((c) => c.className === "cb-ts-btn");
const hasTrueBubbleFixes = layer4Css.includes("padding-left:54px !important") && layer4Css.includes("var(--fc-chat-self-bg") && layer4Css.includes('display:none !important');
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
  message: {
    id: "m1",
    channel_id: "777888999",
    guild_id: "G2",
    author: { id: "OTHER_1", username: "Spammer" },
    content: "tin rac server"
  }
});
const spamNotifs = posted.filter((p) => p.type === "incoming_message_notification");
check(4, "Server channel (not DM, not pinned) sends 0 notifications", spamNotifs.length === 0, `got=${spamNotifs.length}`);

// Test 5: DM message MUST pass through with isDm=true
posted.length = 0;
mockFluxDispatcher.dispatch({
  type: "MESSAGE_CREATE",
  channelId: "111222333",
  message: {
    id: "m2",
    channel_id: "111222333",
    author: { id: "OTHER_2", username: "Minh", global_name: "Minh" },
    content: "Vao game di!"
  }
});
const dmNotifs = posted.filter((p) => p.type === "incoming_message_notification");
check(5, "DM channel sends exactly 1 notification with isDm=true", dmNotifs.length === 1 && dmNotifs[0].channelId === "111222333" && dmNotifs[0].isDm === true && dmNotifs[0].authorName === "Minh" && dmNotifs[0].content === "Vao game di!", JSON.stringify(dmNotifs));

// Test 6: Pinned server channel MUST pass through with isPinned=true
posted.length = 0;
mockFluxDispatcher.dispatch({
  type: "MESSAGE_CREATE",
  guildId: "G1",
  channelId: "444555666",
  message: {
    id: "m3",
    channel_id: "444555666",
    guild_id: "G1",
    author: { id: "OTHER_3", username: "Lan", global_name: "Lan" },
    content: "Check kenh ghim nhe"
  }
});
const pinNotifs = posted.filter((p) => p.type === "incoming_message_notification");
check(6, "Pinned server channel sends exactly 1 notification with isPinned=true", pinNotifs.length === 1 && pinNotifs[0].channelId === "444555666" && pinNotifs[0].isPinned === true, JSON.stringify(pinNotifs));

// Test 7: Changing document.title to "(661) Discord" while collapsed MUST send 0 fake notifications
posted.length = 0;
doc.title = "(661) Discord";
ctx.__cordBubbleProbeState();
// Flush any scheduled timers to prove nothing fires later either!
for (const t of pendingTimers.splice(0, pendingTimers.length)) {
  if (t.ms <= 1000) {
    try { t.fn(); } catch (_e) {}
  }
}
const fake661 = posted.filter((p) => p.type === "incoming_message_notification" || (p.type === "unread" && p.count === 661));
check(7, "document.title='(661) Discord' sends 0 fake notifications or 661 badges", fake661.length === 0, JSON.stringify(fake661));

// Test 8: dismissActiveOverlay() returns true & dispatches Escape when dialog open, false when closed
mockDialogOpen = false;
const dismissedClosed = core.dismissActiveOverlay();
mockDialogOpen = true;
escEvents.length = 0;
dialogCloseClicked = false;
const dismissedOpen = core.dismissActiveOverlay();
mockDialogOpen = false;
const hasEscKey = escEvents.some((e) => e.type === "keydown" && e.key === "Escape" && e.keyCode === 27);
check(8, "dismissActiveOverlay() returns true + Escape when dialog open, false when closed", dismissedClosed === false && dismissedOpen === true && hasEscKey && dialogCloseClicked === true, `closed=${dismissedClosed}, open=${dismissedOpen}, esc=${hasEscKey}, closeClick=${dialogCloseClicked}`);

// Test 9: fc-native-send-btn mounted in composerButtons, lights up on text, dispatches Enter cleanly on click
const sendBtn = createdById.get("fc-native-send-btn");
let sendErr = null;
sendEvents.length = 0;
try {
  if (sendBtn) sendBtn.click();
} catch (e) {
  sendErr = e;
}
const sendBtnInButtons = !!(sendBtn && mockComposerButtons.children.includes(sendBtn));
const sendBtnReady = !!(sendBtn && sendBtn.classList.contains("fc-send-ready"));
const enterSeqOk = sendEvents.some((e) => e.type === "keydown" && e.key === "Enter" && e.keyCode === 13)
  && sendEvents.some((e) => e.type === "keyup" && e.key === "Enter" && e.keyCode === 13);
check(9, "fc-native-send-btn mounts in buttons_ row, marks ready & dispatches Enter without error", !sendErr && sendBtnInButtons && sendBtnReady && enterSeqOk, `mounted=${sendBtnInButtons}, ready=${sendBtnReady}, events=${sendEvents.length}`);

if (failed > 0) {
  console.error(`\nFAILED ${failed}/9 JS runtime assertions!`);
  process.exit(1);
}
console.log("\nALL 9/9 JS RUNTIME ASSERTIONS PASSED!");
