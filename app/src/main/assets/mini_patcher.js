(function () {
    "use strict";

    var SCHEMA_VERSION = 1;
    var BOOT_START_MS = (window.performance && performance.now) ? performance.now() : Date.now();
    var MAX_PLUGIN_ERRORS = 5;

    // Exact 5-tier CSS Layering (deterministic cascade — fc-layer-1..5)
    var LAYER_ORDER = [
        "fc-layer-1-tokens",
        "fc-layer-2-base",
        "fc-layer-3-layout",
        "fc-layer-4-plugins",
        "fc-layer-5-custom"
    ];
    var LEGACY_LAYER_MAP = {
        "cb-layer-1-tokens": "fc-layer-1-tokens",
        "cb-layer-2-base": "fc-layer-2-base",
        "cb-layer-3-layout": "fc-layer-3-layout",
        "cb-layer-4-plugins": "fc-layer-4-plugins",
        "cb-layer-5-custom": "fc-layer-5-custom"
    };

    window.__FLOATCORD_BOOT_ERRORS__ = window.__FLOATCORD_BOOT_ERRORS__ || [];
    function recordBootError(tag, err) {
        try {
            window.__FLOATCORD_BOOT_ERRORS__.push(tag + ": " + String((err && (err.message || err)) || "err").slice(0, 140));
            if (window.__FLOATCORD_BOOT_ERRORS__.length > 20) window.__FLOATCORD_BOOT_ERRORS__.shift();
        } catch (_e) {}
    }

    if (window.__FloatCordCore && window.__FloatCordCore.__booted) {
        var nextCfg = window.__FLOATCORD_BOOT_CONFIG__ || window.__CORDBUBBLE_BOOT_CONFIG__;
        if (nextCfg) {
            try { window.__FloatCordCore.applyConfig(nextCfg); } catch (_e) {}
        }
        return;
    }
    window.__cordBubbleCoreInstalled = true;
    var isBubbleCollapsed = true;

    var DEFAULT_ENABLED = {
        "NoHeavyCosmetics": true,
        "ZeroClutterUI": true,
        "SmartMediaDownscaler": true,
        "NoAutoPlayMedia": true,
        "LiteEmbeds": false,
        "NoClientTelemetry": true,
        "TrueBubbleLayout": false,
        "LandscapeGamingHUD": true,
        "RoleColorEverywhere": true,
        "PlatformIndicators": false,
        "InstantFluxNavigation": true,
        "RealtimeDispatcherBridge": true,
        "NativeMarkAsRead": true,
        "HapticBridge": true,
        "ContextAwareAutoProfile": true,
        "SwipeToReply": true,
        "DoubleTapAction": true,
        "QuickMessageToolbar": true,
        "NoReplyMention": true,
        "SilentTyping": false,
        "SplitLargeMessages": true,
        "QuickMacros": true,
        "TimestampPicker": true,
        "BetterCodeblocks": true,
        "ClearURLs": true,
        "FixMediaLinks": false,
        "EnhancedMediaViewer": true,
        "VoiceMessagePlus": true,
        "InlineTranslate": true,
        "SessionMessageLogger": false,
        "PrivacyBlurMode": false,
        "KeywordHighlighter": true,
        "HideBlockedMessages": true,
        "ReadOnlyLock": false,
        "LocalNicknames": true,
        "CustomTimestamps": false,
        "MiniProfileExtras": true,
        "CustomChatWallpaper": false,
        "DynamicSystemTheme": false,
        "TypographyControl": true,
        "NativeQuickSwitcher": true,
        "ClipboardImageBridge": true,
        "ChatExporter": true
    };

    var DEFAULT_SELECTORS = {
        guildsNav: ['[class*="base_"] > [class*="content_"] > nav[class*="guilds_"]', 'nav[aria-label*="Servers"]'],
        sidebar: ['[class*="base_"] > [class*="content_"] > [class*="sidebar_"]', '[class*="base_"] > [class*="content_"] > div > [class*="sidebar_"]'],
        membersWrap: ['[class*="chat_"] > [class*="content_"] > [class*="membersWrap_"]', '[class*="chat_"] [class*="membersWrap_"]'],
        chatRoot: ['[class*="chat_"]', 'main[aria-label]'],
        chatContent: ['[class*="chatContent_"]', '[class*="chat_"] main'],
        chatToolbar: ['[class*="chat_"] [class*="toolbar_"]', 'section[class*="title_"] [class*="toolbar_"]'],
        messagesWrapper: ['[class*="messagesWrapper_"]', '[role="log"]'],
        scroller: ['[class*="messagesWrapper_"] [class*="scroller_"]', '[data-list-id="chat-messages"]'],
        messageItem: ['[id^="chat-messages-"]', 'li[class*="messageListItem_"]'],
        messageHeader: ['[class*="messagesWrapper_"] h3[class*="header_"]', '[id^="chat-messages-"] [class*="headerText_"]'],
        repliedMessage: ['[class*="repliedMessage_"]', '[id^="message-reply-context-"]'],
        composerForm: ['form[class*="form_"]', '[class*="chatContent_"] form'],
        composerBox: ['[class*="channelTextArea_"]', '[class*="scrollableContainer_"]'],
        composerButtons: ['[class*="channelTextArea_"] [class*="buttons_"]', '[class*="scrollableContainer_"] [class*="buttons_"]'],
        messageActions: ['[class*="buttonContainer_"] [class*="buttonsInner_"]', '[aria-label="Message Actions"]'],
        autocomplete: ['[class*="autocomplete_"]', '[class*="autocompleteInner_"]'],
        headerBar: ['[class*="chat_"] > section[class*="title_"]', 'header[class*="mobileHeader_"]', '[class*="headerBar_"][role="banner"]']
    };

    var bootConfig = mergeBootConfig({
        schemaVersion: SCHEMA_VERSION,
        safeMode: false,
        patcherEnabled: true,
        isLandscape: false,
        notifyOnlyDmAndPinned: true,
        pinnedChannelIds: [],
        pinnedChannelNames: [],
        enabledPlugins: DEFAULT_ENABLED,
        pluginSettings: {},
        tokens: { bg: "#313338", input: "#383A40", accent: "#E31B1B", textScale: 95, density: "balanced", radius: "8px" },
        quickCss: "",
        otaRules: null
    }, window.__FLOATCORD_BOOT_CONFIG__ || window.__CORDBUBBLE_BOOT_CONFIG__ || {});

    function mergeBootConfig(base, inc) {
        var out = {
            schemaVersion: Number(inc.schemaVersion || base.schemaVersion || SCHEMA_VERSION),
            safeMode: typeof inc.safeMode === "boolean" ? inc.safeMode : !!base.safeMode,
            patcherEnabled: typeof inc.patcherEnabled === "boolean" ? inc.patcherEnabled : !!base.patcherEnabled,
            isLandscape: typeof inc.isLandscape === "boolean" ? inc.isLandscape : !!base.isLandscape,
            notifyOnlyDmAndPinned: typeof inc.notifyOnlyDmAndPinned === "boolean" ? inc.notifyOnlyDmAndPinned : (base.notifyOnlyDmAndPinned !== false),
            pinnedChannelIds: Array.isArray(inc.pinnedChannelIds) ? inc.pinnedChannelIds.map(String) : (Array.isArray(base.pinnedChannelIds) ? base.pinnedChannelIds.slice() : []),
            pinnedChannelNames: Array.isArray(inc.pinnedChannelNames) ? inc.pinnedChannelNames.map(String) : (Array.isArray(base.pinnedChannelNames) ? base.pinnedChannelNames.slice() : []),
            enabledPlugins: {},
            pluginSettings: {},
            tokens: {},
            quickCss: typeof inc.quickCss === "string" ? inc.quickCss : (base.quickCss || ""),
            otaRules: inc.otaRules || base.otaRules || null,
            theme: inc.theme || base.theme || null,
            archetype: inc.archetype || base.archetype || null
        };
        var k;
        for (k in base.enabledPlugins) out.enabledPlugins[k] = !!base.enabledPlugins[k];
        if (inc.enabledPlugins && typeof inc.enabledPlugins === "object") {
            for (k in inc.enabledPlugins) out.enabledPlugins[k] = !!inc.enabledPlugins[k];
        }
        for (k in base.pluginSettings) out.pluginSettings[k] = base.pluginSettings[k];
        if (inc.pluginSettings && typeof inc.pluginSettings === "object") {
            for (k in inc.pluginSettings) out.pluginSettings[k] = inc.pluginSettings[k];
        }
        for (k in base.tokens) out.tokens[k] = base.tokens[k];
        if (inc.tokens && typeof inc.tokens === "object") {
            for (k in inc.tokens) out.tokens[k] = inc.tokens[k];
        }
        return out;
    }

    var pinnedIdSet = Object.create(null);
    function rebuildPinnedSet() {
        pinnedIdSet = Object.create(null);
        var arr = bootConfig.pinnedChannelIds || [];
        for (var i = 0; i < arr.length; i++) {
            if (arr[i]) pinnedIdSet[String(arr[i])] = true;
        }
    }
    rebuildPinnedSet();

    function isAllowedDmOrPinned(channelId, guildId, channelObj, pathStr) {
        var chType = (channelObj && typeof channelObj.type === "number") ? channelObj.type : -1;
        var g = guildId ? String(guildId) : "";
        var p = pathStr ? String(pathStr) : "";
        var isDm = (!g || g === "@me" || chType === 1 || chType === 3 || p.indexOf("/channels/@me") === 0);
        var isPinned = !!(channelId && pinnedIdSet[String(channelId)]);
        return { isDm: isDm, isPinned: isPinned, allowed: (!bootConfig.notifyOnlyDmAndPinned || isDm || isPinned) };
    }

    // ---- Diagnostics & Fail-Safe Watchdog (INITIALIZED FIRST — fixes errorCount undefined crash!) ----
    var pluginStats = Object.create(null);
    var diagnostics = {
        bootStartedAt: Date.now(),
        bootFinishedAt: 0,
        schemaVersion: SCHEMA_VERSION,
        otaRulesVersion: 1,
        safeMode: !!bootConfig.safeMode,
        patcherEnabled: !!bootConfig.patcherEnabled,
        cspMode: "export-wrapper",
        bootTimeMs: 0,
        domNodes: 0,
        hookedChunks: 0,
        seenModules: 0,
        telemetryBlocked: 0,
        storesFound: [],
        pluginStatus: {},
        pluginStats: pluginStats,
        activePlugins: [],
        autoDisabledPlugins: [],
        mountedSlots: [],
        selectorHealth: {},
        notificationEvents: 0,
        lastNotificationAt: 0,
        lastNotificationSource: "",
        errorCount: 0,
        errors: [],
        recentErrors: []
    };

    function bridgePost(payload) {
        try {
            if (window.CordBubbleBridge && typeof window.CordBubbleBridge.postMessage === "function") {
                window.CordBubbleBridge.postMessage(JSON.stringify(payload));
            }
        } catch (_e) {}
    }

    function recordError(source, err) {
        if (!diagnostics) return;
        var msg = String((err && (err.message || err)) || "unknown").slice(0, 140);
        diagnostics.errorCount = (diagnostics.errorCount || 0) + 1;
        var entry = { t: Date.now(), src: String(source || "core"), msg: msg };
        if (Array.isArray(diagnostics.recentErrors)) {
            diagnostics.recentErrors.push(entry);
            if (diagnostics.recentErrors.length > 14) diagnostics.recentErrors.shift();
        }
        if (Array.isArray(diagnostics.errors)) {
            diagnostics.errors.push(entry.src + ": " + msg);
            if (diagnostics.errors.length > 14) diagnostics.errors.shift();
        }
        if (diagnostics.errorCount >= MAX_PLUGIN_ERRORS && bootConfig && !bootConfig.safeMode) {
            try { enterSafeMode("auto_error_threshold"); } catch (_e) {}
        }
    }

    // ---- Central Selector Registry (+ OTA Rules merge, safe AFTER diagnostics exists!) ----
    var SELECTORS = {};
    var blockedTelemetryPaths = ["/api/v9/science", "/api/v10/science", "/api/v9/track", "/api/v10/track"];
    var blockedTelemetryHosts = ["sentry.io"];
    var otaRulesVersion = 1;

    function resetSelectors() {
        SELECTORS = {};
        for (var k in DEFAULT_SELECTORS) SELECTORS[k] = DEFAULT_SELECTORS[k].slice();
    }
    resetSelectors();

    function applyRemoteRules(rulesObj) {
        if (!rulesObj || typeof rulesObj !== "object") return false;
        try {
            if (typeof rulesObj.rulesVersion === "number") otaRulesVersion = rulesObj.rulesVersion;
            if (Array.isArray(rulesObj.blockedTelemetryPaths)) {
                blockedTelemetryPaths = rulesObj.blockedTelemetryPaths.filter(function (s) { return typeof s === "string"; });
            }
            if (Array.isArray(rulesObj.blockedTelemetryHosts)) {
                blockedTelemetryHosts = rulesObj.blockedTelemetryHosts.filter(function (s) { return typeof s === "string"; });
            }
            if (rulesObj.selectors && typeof rulesObj.selectors === "object") {
                for (var key in rulesObj.selectors) {
                    var arr = rulesObj.selectors[key];
                    if (Array.isArray(arr) && arr.length > 0) {
                        SELECTORS[key] = arr.filter(function (x) { return typeof x === "string" && x.length > 0; });
                    }
                }
            }
            diagnostics.otaRulesVersion = otaRulesVersion;
            return true;
        } catch (err) {
            recordError("ota-rules", err);
            return false;
        }
    }
    if (bootConfig.otaRules) applyRemoteRules(bootConfig.otaRules);

    function setPluginStat(id, status, hits, detail) {
        if (!id) return;
        var prev = pluginStats[id] || { status: "WAITING", hits: 0, detail: "" };
        var nextHits = (typeof hits === "number" && !isNaN(hits)) ? hits : prev.hits;
        pluginStats[id] = {
            status: status || prev.status || "WAITING",
            hits: Math.max(0, nextHits),
            detail: (typeof detail === "string") ? detail.slice(0, 140) : prev.detail
        };
    }

    function bumpPluginHit(id, detail) {
        if (!id) return;
        var prev = pluginStats[id] || { status: "ACTIVE", hits: 0, detail: "" };
        pluginStats[id] = {
            status: "ACTIVE",
            hits: Math.max(0, Number(prev.hits || 0)) + 1,
            detail: (typeof detail === "string") ? detail.slice(0, 140) : prev.detail
        };
    }

    // Unified window.fetch interceptor chain (prevents NoClientTelemetry & SilentTyping clobbering each other!)
    var fetchInterceptors = Object.create(null);
    var fetchInterceptorCount = 0;
    var unifiedOrigFetch = null;
    function addFetchInterceptor(id, fn) {
        if (!id || typeof fn !== "function" || !window.fetch) return;
        if (!fetchInterceptors[id]) fetchInterceptorCount += 1;
        fetchInterceptors[id] = fn;
        if (!unifiedOrigFetch) {
            unifiedOrigFetch = window.fetch.bind(window);
            window.fetch = function (input, init) {
                if (!bootConfig.safeMode) {
                    var url = (typeof input === "string") ? input : (input && input.url ? input.url : "");
                    for (var key in fetchInterceptors) {
                        if (!Object.prototype.hasOwnProperty.call(fetchInterceptors, key)) continue;
                        try {
                            var intercepted = fetchInterceptors[key](url, input, init);
                            if (intercepted) return intercepted;
                        } catch (_e) {}
                    }
                }
                return unifiedOrigFetch(input, init);
            };
        }
    }
    function removeFetchInterceptor(id) {
        if (!id || !fetchInterceptors[id]) return;
        delete fetchInterceptors[id];
        fetchInterceptorCount = Math.max(0, fetchInterceptorCount - 1);
        if (fetchInterceptorCount === 0 && unifiedOrigFetch) {
            window.fetch = unifiedOrigFetch;
            unifiedOrigFetch = null;
        }
    }

    function queryFirst(key) {
        var list = SELECTORS[key];
        if (!list) return null;
        for (var i = 0; i < list.length; i++) {
            try {
                var el = document.querySelector(list[i]);
                if (el) return el;
            } catch (_e) {}
        }
        return null;
    }

    function queryAll(key) {
        var list = SELECTORS[key];
        if (!list) return [];
        for (var i = 0; i < list.length; i++) {
            try {
                var els = document.querySelectorAll(list[i]);
                if (els && els.length > 0) return els;
            } catch (_e) {}
        }
        return [];
    }

    function checkSelectorHealth() {
        var health = {};
        for (var k in SELECTORS) health[k] = !!queryFirst(k);
        diagnostics.selectorHealth = health;
        return health;
    }

    // ---- Layer 3: Deterministic 5-Tier Style Layering ----
    var layerTexts = {};
    var pluginExtraCssMap = Object.create(null);
    var baseStaticCss =
        "html,body,#app-mount{overscroll-behavior:contain !important;}" +
        '[class*="chatContent_"],[class*="form_"],[class*="channelTextArea_"],[class*="scrollableContainer_"]{overflow:visible !important;}' +
        '[class*="autocomplete_"],[class*="autocompleteInner_"]{display:block !important;visibility:visible !important;opacity:1 !important;max-height:45vh !important;overflow-y:auto !important;overflow-x:hidden !important;z-index:1000 !important;}' +
        '[class*="autocomplete_"] [class*="rail_"]{display:flex !important;visibility:visible !important;opacity:1 !important;}' +
        ".cb-slot-scroll-btn{position:fixed;right:12px;bottom:74px;z-index:990;height:30px;padding:0 10px;border:1px solid var(--fc-border,#262626);border-radius:var(--fc-radius,4px);background:var(--fc-surface,#141414);color:var(--fc-text,#FAFAFA);font-size:10.5px;font-weight:700;letter-spacing:0.05em;cursor:pointer;display:none;align-items:center;}" +
        ".cb-slot-scroll-btn.cb-visible{display:flex;}" +
        ".cb-lite-embed{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:10px 12px;margin:4px 0;background:var(--fc-surface,#141414);border:1px solid var(--fc-border,#262626);border-radius:var(--fc-radius,8px);color:var(--fc-text,#FAFAFA);font-size:12px;cursor:pointer;}" +
        ".cb-lite-embed-meta{display:flex;flex-direction:column;min-width:0;}" +
        ".cb-lite-embed-host{color:var(--fc-text,#FAFAFA);font-weight:700;font-size:12px;}" +
        ".cb-lite-embed-hint{color:var(--fc-text-secondary,#A1A1AA);font-size:11px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}" +
        ".cb-lite-embed-btn{border:1px solid var(--fc-accent,#E31B1B);background:var(--fc-accent,#E31B1B);color:var(--fc-accent-ink,#FFFFFF);border-radius:4px;padding:4px 8px;font-size:10.5px;font-weight:700;flex-shrink:0;}" +
        ".cb-platform-badge{display:inline-flex;align-items:center;margin-left:4px;padding:1px 4px;border:1px solid var(--fc-border,#262626);border-radius:3px;background:var(--fc-surface,#141414);color:var(--fc-text-secondary,#A1A1AA);font-size:9px;font-weight:700;line-height:1.1;vertical-align:middle;}" +
        "#fc-native-send-btn{width:30px;height:30px;min-width:30px;max-width:30px;padding:0;margin:0 0 0 4px;display:inline-flex;align-items:center;justify-content:center;align-self:center;flex:0 0 30px;border:0;border-radius:var(--fc-radius,8px);background:var(--fc-accent,#E31B1B);color:var(--fc-accent-ink,#FFFFFF);opacity:0.4;cursor:pointer;box-sizing:border-box;}" +
        "#fc-native-send-btn.fc-send-ready{opacity:1;}" +
        "#fc-native-send-btn:active{transform:scale(0.94);}" +
        "#fc-native-send-btn svg{width:16px;height:16px;fill:currentColor;pointer-events:none;display:block;}" +
        ".fc-overlay-close-btn{position:absolute;top:8px;right:8px;width:28px;height:28px;min-width:28px;min-height:28px;padding:0;display:inline-flex;align-items:center;justify-content:center;z-index:99999;border-radius:6px;background:var(--fc-surface,#141414);color:var(--fc-text,#FAFAFA);border:1px solid var(--fc-border,#262626);font-size:16px;font-weight:700;line-height:1;cursor:pointer;}" +
        ".fc-overlay-close-btn:active{opacity:0.75;}";
    var compactCssEnabled = false;
    var compactCssText = "";
    var pendingStyleFlushBound = false;

    function ensureStyleParent() {
        return document.head || document.documentElement || null;
    }

    function scheduleStyleFlush() {
        if (pendingStyleFlushBound) return;
        pendingStyleFlushBound = true;
        document.addEventListener("DOMContentLoaded", function () {
            pendingStyleFlushBound = false;
            try {
                for (var i = 0; i < LAYER_ORDER.length; i++) {
                    var lid = LAYER_ORDER[i];
                    if (layerTexts[lid]) setStyleLayer(lid, true, layerTexts[lid]);
                }
            } catch (err) {
                recordBootError("flushStyles", err);
            }
        }, { once: true });
    }

    function setStyleLayer(layerId, enabled, cssText) {
        var mapped = LEGACY_LAYER_MAP[layerId] || layerId;
        if (LAYER_ORDER.indexOf(mapped) < 0) return;
        layerTexts[mapped] = (enabled && cssText) ? String(cssText) : "";
        var root = ensureStyleParent();
        if (!root) {
            if (layerTexts[mapped]) scheduleStyleFlush();
            return;
        }

        try {
            var el = document.getElementById(mapped);
            var text = layerTexts[mapped];
            if (!text) {
                if (el && el.parentNode) el.parentNode.removeChild(el);
                return;
            }
            if (!el) {
                el = document.createElement("style");
                el.id = mapped;
                el.setAttribute("data-fc-layer", mapped);
            }
            if (el.textContent !== text) el.textContent = text;

            var idx = LAYER_ORDER.indexOf(mapped);
            var anchor = null;
            for (var j = idx + 1; j < LAYER_ORDER.length; j++) {
                var nextEl = document.getElementById(LAYER_ORDER[j]);
                if (nextEl && nextEl.parentNode === root) {
                    anchor = nextEl;
                    break;
                }
            }
            if (anchor) {
                if (el.nextSibling !== anchor) root.insertBefore(el, anchor);
            } else if (el.parentNode !== root) {
                root.appendChild(el);
            }
        } catch (err) {
            recordBootError("style:" + mapped, err);
        }
    }

    function setPluginExtraCss(id, cssText) {
        if (!id) return;
        if (cssText && String(cssText).trim()) pluginExtraCssMap[id] = String(cssText);
        else delete pluginExtraCssMap[id];
        rebuildPluginStyles();
    }

    function rebuildTokensLayer() {
        var t = bootConfig.tokens || {};
        var th = bootConfig.theme || {};
        var bg = th.canvas || t.bg || "#0A0A0A";
        var surface = th.surface || "#141414";
        var input = th.surfaceElevated || t.input || "#1C1C1C";
        var border = th.border || "#262626";
        var text = th.textPrimary || "#FAFAFA";
        var textSec = th.textSecondary || "#A1A1AA";
        var accent = th.accent || t.accent || "#E31B1B";
        var accentInk = th.accentInk || t.accentInk || "#FFFFFF";
        var chatSelfBg = th.chatSelfBg || t.chatSelfBg || input;
        var chatOtherBg = th.chatOtherBg || t.chatOtherBg || surface;
        var radius = t.radius || "8px";
        var fontUrl = t.customFontUrl || "";
        var fontFaceCss = "";
        var fontVar = "inherit";
        if (t.fontFamily === "custom" && fontUrl) {
            var fmt = fontUrl.indexOf(".otf") >= 0 ? "opentype" : "truetype";
            fontFaceCss = "@font-face{font-family:\"FloatCordCustom\";src:url(\"" + fontUrl + "\") format(\"" + fmt + "\");font-display:swap;}";
            fontVar = "\"FloatCordCustom\",sans-serif";
        } else if (t.fontFamily === "serif") {
            fontVar = "Georgia,serif";
        } else if (t.fontFamily === "mono") {
            fontVar = "ui-monospace,monospace";
        } else if (t.fontFamily === "sans") {
            fontVar = "Inter,Roboto,sans-serif";
        }
        var css = fontFaceCss + ":root{" +
            "--fc-canvas:" + bg + ";--fc-surface:" + surface + ";--fc-surface-elevated:" + input + ";" +
            "--fc-chat-self-bg:" + chatSelfBg + ";--fc-chat-other-bg:" + chatOtherBg + ";" +
            "--fc-border:" + border + ";--fc-text:" + text + ";--fc-text-secondary:" + textSec + ";" +
            "--fc-accent:" + accent + ";--fc-accent-ink:" + accentInk + ";--fc-radius:" + radius + ";--fc-font:" + fontVar + ";" +
            "--cb-bg:" + bg + ";--cb-input:" + input + ";--cb-accent:" + accent + ";" +
            "--cb-text-scale:" + Number(t.textScale || 95) + "%;--cb-radius:" + radius + ";" +
            "}";
        setStyleLayer("fc-layer-1-tokens", true, css);
    }

    function rebuildBaseLayer() {
        var combined = (compactCssEnabled && compactCssText)
            ? (baseStaticCss + "\n" + compactCssText)
            : baseStaticCss;
        setStyleLayer("fc-layer-2-base", true, combined);
    }

    function setCompactCss(enabled, cssText) {
        compactCssEnabled = !!enabled;
        compactCssText = (compactCssEnabled && typeof cssText === "string") ? cssText : "";
        rebuildBaseLayer();
    }

    function setOrientation(isLand) {
        bootConfig.isLandscape = !!isLand;
        if (document.documentElement) {
            document.documentElement.setAttribute("data-cb-orientation", bootConfig.isLandscape ? "landscape" : "portrait");
        }
    }

    function rebuildCustomCssLayer() {
        setStyleLayer("fc-layer-5-custom", !bootConfig.safeMode && !!bootConfig.quickCss, bootConfig.quickCss || "");
    }

    // ---- Layer 2: Mini Webpack/Rspack Patcher & Flux Bridge (CSP-safe, NO eval!) ----
    var moduleCache = null;
    var propCache = Object.create(null);
    var storeCache = Object.create(null);
    var chunkHookInstalled = false;
    var exportHooks = [];

    var STORE_SIGNATURES = {
        "UserStore": ["getCurrentUser", "getUser"],
        "ChannelStore": ["getChannel", "getDMFromUserId"],
        "GuildStore": ["getGuild", "getGuilds"],
        "ReadStateStore": ["getUnreadCount", "getMentionCount"],
        "PresenceStore": ["getStatus", "getClientStatus"],
        "PrivateChannelSortStore": ["getPrivateChannelIds"],
        "UserGuildSettingsStore": ["isChannelMuted"],
        "FluxDispatcher": ["dispatch", "subscribe", "unsubscribe"],
        "NavigationRouter": ["transitionTo", "back"]
    };

    function isTelemetryUrl(urlStr) {
        if (!urlStr) return false;
        var s = String(urlStr).toLowerCase();
        var i;
        for (i = 0; i < blockedTelemetryPaths.length; i++) {
            if (s.indexOf(blockedTelemetryPaths[i].toLowerCase()) >= 0) return true;
        }
        for (i = 0; i < blockedTelemetryHosts.length; i++) {
            if (s.indexOf(blockedTelemetryHosts[i].toLowerCase()) >= 0) return true;
        }
        return false;
    }

    function captureRequire(wpRequire) {
        if (!wpRequire || !wpRequire.c) return;
        moduleCache = wpRequire.c;
        diagnostics.seenModules = Object.keys(moduleCache).length;
        runExportHooks();
        refreshStoresDiag();
    }

    function probeWebpackRequire(arr) {
        if (!arr || moduleCache) return;
        try {
            var sym = (typeof Symbol === "function") ? Symbol() : ("__cb_p_" + Date.now());
            arr.push([[sym], {}, function (req) {
                captureRequire(req);
            }]);
        } catch (err) {
            recordBootError("webpackProbe", err);
        }
    }

    function ensureModuleCache() {
        if (moduleCache) return moduleCache;
        try {
            if (Array.isArray(window.webpackChunkdiscord_app)) {
                probeWebpackRequire(window.webpackChunkdiscord_app);
            }
        } catch (_e) {}
        return moduleCache;
    }

    function findModule(filterFn) {
        if (typeof filterFn !== "function") return null;
        var cache = ensureModuleCache();
        if (!cache) return null;
        var ids = Object.keys(cache);
        diagnostics.seenModules = ids.length;
        for (var i = 0; i < ids.length; i++) {
            var m = cache[ids[i]];
            if (!m || !m.exports) continue;
            var exp = m.exports;
            try {
                if (filterFn(exp)) return exp;
                if (exp.default && filterFn(exp.default)) return exp.default;
                if (exp.Z && filterFn(exp.Z)) return exp.Z;
                if (exp.ZP && filterFn(exp.ZP)) return exp.ZP;
            } catch (_e) {}
        }
        return null;
    }

    function hasProps(obj, props) {
        if (!obj || (typeof obj !== "object" && typeof obj !== "function")) return false;
        for (var i = 0; i < props.length; i++) {
            if (!(props[i] in obj)) return false;
        }
        return true;
    }

    function findByProps() {
        var props = Array.prototype.slice.call(arguments);
        if (props.length === 0) return null;
        var key = props.join("|");
        if (key in propCache) return propCache[key];
        var found = findModule(function (exp) { return hasProps(exp, props); });
        if (found) propCache[key] = found;
        return found;
    }

    function findStore(storeName) {
        if (!storeName) return null;
        if (storeName in storeCache) return storeCache[storeName];
        var sig = STORE_SIGNATURES[storeName];
        var found = findModule(function (exp) {
            if (!exp || (typeof exp !== "object" && typeof exp !== "function")) return false;
            try {
                if (typeof exp.getName === "function" && exp.getName() === storeName) return true;
            } catch (_e) {}
            if (storeName === "FluxDispatcher" && exp.dispatch && exp.subscribe && (exp._actionHandlers || exp._subscriptions || exp.unsubscribe)) {
                return true;
            }
            if (storeName === "UserStore" && typeof exp.getCurrentUser === "function") return true;
            if (storeName === "ChannelStore" && typeof exp.getChannel === "function") return true;
            if (storeName === "ReadStateStore" && (typeof exp.getUnreadCount === "function" || typeof exp.getMentionCount === "function")) return true;
            if (sig && hasProps(exp, sig)) return true;
            return false;
        });
        if (found) {
            storeCache[storeName] = found;
            refreshStoresDiag();
        }
        return found;
    }

    function refreshStoresDiag() {
        var foundList = [];
        for (var name in STORE_SIGNATURES) {
            if (storeCache[name]) foundList.push(name);
        }
        diagnostics.storesFound = foundList;
    }

    function hookExport(id, props, wrapper) {
        if (!Array.isArray(props) || typeof wrapper !== "function") return;
        exportHooks.push({ id: id, props: props, wrapper: wrapper, seen: [] });
        if (moduleCache && !bootConfig.safeMode && bootConfig.patcherEnabled) runExportHooks();
    }

    function runExportHooks() {
        if (!moduleCache || bootConfig.safeMode || !bootConfig.patcherEnabled) return;
        var ids = Object.keys(moduleCache);
        for (var i = 0; i < ids.length; i++) {
            var exp = moduleCache[ids[i]] && moduleCache[ids[i]].exports;
            if (!exp) continue;
            for (var h = 0; h < exportHooks.length; h++) {
                var hk = exportHooks[h];
                var targets = [exp, exp.default, exp.Z, exp.ZP];
                for (var t = 0; t < targets.length; t++) {
                    var target = targets[t];
                    if (!target || hk.seen.indexOf(target) >= 0) continue;
                    if (!hasProps(target, hk.props)) continue;
                    hk.seen.push(target);
                    try { hk.wrapper(target); } catch (err) { recordError("hook:" + hk.id, err); }
                }
            }
        }
    }

    function hookChunkArray(arr) {
        if (!arr || typeof arr.push !== "function" || arr.__cbHooked) return arr;
        var origPush = arr.push.bind(arr);
        arr.__cbHooked = true;
        arr.push = function () {
            var res = origPush.apply(arr, arguments);
            if (!bootConfig.safeMode && bootConfig.patcherEnabled) {
                diagnostics.hookedChunks += 1;
                if (diagnostics.hookedChunks === 1 || diagnostics.hookedChunks % 16 === 0) {
                    try { probeWebpackRequire(arr); } catch (_e) {}
                }
            }
            return res;
        };
        return arr;
    }

    function installChunkInterceptor() {
        if (chunkHookInstalled) return;
        chunkHookInstalled = true;
        try {
            var currentVal = window.webpackChunkdiscord_app;
            if (Array.isArray(currentVal)) hookChunkArray(currentVal);
            Object.defineProperty(window, "webpackChunkdiscord_app", {
                configurable: true,
                enumerable: true,
                get: function () { return currentVal; },
                set: function (nextVal) {
                    currentVal = Array.isArray(nextVal) ? hookChunkArray(nextVal) : nextVal;
                }
            });
        } catch (err) {
            diagnostics.cspMode = "dom-only";
            recordError("chunk-define", err);
        }
    }

    // ---- Layer 4: Unified Single-Observer UI Slot API & DOM Pass ----
    var slots = Object.create(null);
    var domSubscribers = [];
    var masterObserver = null;
    var masterObservedNode = null;
    var observerTimer = null;
    var spaTimers = [];
    var isFrozen = false;

    function registerSlot(slotName, id, renderFn) {
        if (!slotName || !id || typeof renderFn !== "function") return;
        slots[slotName + ":" + id] = { slotName: slotName, id: id, renderFn: renderFn };
        scheduleDomPass();
    }

    function unregisterSlot(slotName, id) {
        var key = slotName + ":" + id;
        delete slots[key];
        var existing = document.querySelectorAll('[data-cb-slot="' + key + '"]');
        for (var i = 0; i < existing.length; i++) {
            if (existing[i].parentNode) existing[i].parentNode.removeChild(existing[i]);
        }
        refreshSlotsDiag();
    }

    function resolveSlotHost(slotName) {
        if (slotName === "chat-toolbar") return queryFirst("chatToolbar") || queryFirst("chatRoot");
        if (slotName === "message-input-bar") return queryFirst("composerButtons");
        if (slotName === "message-actions") return queryFirst("messageActions");
        return queryFirst("chatRoot") || document.body;
    }

    function refreshSlotsDiag() {
        var out = [];
        var els = document.querySelectorAll("[data-cb-slot]");
        for (var i = 0; i < els.length; i++) {
            var v = els[i].getAttribute("data-cb-slot");
            if (v && out.indexOf(v) < 0) out.push(v);
        }
        diagnostics.mountedSlots = out;
    }

    // ---- Dedicated Native-Feel Send Button + Smart Overlay Escape Hatch ----
    var ACTIVE_OVERLAY_SEL =
        '[class*="layerContainer_"] [role="dialog"],' +
        '[class*="popout_"],' +
        '[class*="drawerSizingWrapper_"],' +
        '[class*="appLauncher"],' +
        '[class*="contentWrapper_"],' +
        '[class*="emojiPicker_"],' +
        '[class*="modal_"],' +
        '[class*="autocomplete_"]';
    var sendInputHooked = false;

    function isOverlayVisible(el) {
        if (!el || el.nodeType !== 1) return false;
        try {
            var cs = window.getComputedStyle ? window.getComputedStyle(el) : null;
            if (cs && (cs.display === "none" || cs.visibility === "hidden" || cs.opacity === "0")) return false;
        } catch (_e) {}
        if (typeof el.getBoundingClientRect === "function") {
            try {
                var r = el.getBoundingClientRect();
                if (r.width <= 0 || r.height <= 0) return false;
            } catch (_e) {}
        }
        return true;
    }

    function createKeyEvent(type, key, code, keyCode) {
        var opts = { key: key, code: code, keyCode: keyCode, which: keyCode, shiftKey: false, bubbles: true, cancelable: true };
        try {
            if (typeof KeyboardEvent === "function") return new KeyboardEvent(type, opts);
        } catch (_e) {}
        var ev = new Event(type, { bubbles: true, cancelable: true });
        ev.key = key; ev.code = code; ev.keyCode = keyCode; ev.which = keyCode; ev.shiftKey = false;
        return ev;
    }

    function dismissActiveOverlay() {
        try {
            var nodes = document.querySelectorAll(ACTIVE_OVERLAY_SEL);
            var active = [];
            for (var i = 0; i < nodes.length; i++) {
                if (isOverlayVisible(nodes[i])) active.push(nodes[i]);
            }
            if (active.length === 0) return false;
            var top = active[active.length - 1];
            var escTargets = [document.activeElement, top, window];
            for (var j = 0; j < escTargets.length; j++) {
                var tgt = escTargets[j];
                if (tgt && typeof tgt.dispatchEvent === "function") {
                    try { tgt.dispatchEvent(createKeyEvent("keydown", "Escape", "Escape", 27)); } catch (_e) {}
                }
            }
            var clickedClose = false;
            var closeBtn = top.querySelector ? top.querySelector('[aria-label="Close" i], [aria-label="Đóng" i], [class*="closeButton_"]') : null;
            if (closeBtn && typeof closeBtn.click === "function") {
                try { closeBtn.click(); clickedClose = true; } catch (_e) {}
            }
            if (!clickedClose) {
                var backdrop = document.querySelector('[class*="backdrop_"]');
                if (backdrop && isOverlayVisible(backdrop) && typeof backdrop.click === "function") {
                    try { backdrop.click(); } catch (_e) {}
                }
            }
            return true;
        } catch (err) {
            recordError("dismissOverlay", err);
            return false;
        }
    }

    function ensureOverlayCloseButtons() {
        try {
            var vw = Number(window.innerWidth || (document.documentElement && document.documentElement.clientWidth) || 360);
            var nodes = document.querySelectorAll(ACTIVE_OVERLAY_SEL);
            for (var i = 0; i < nodes.length; i++) {
                var ov = nodes[i];
                if (!isOverlayVisible(ov)) continue;
                var cls = String(ov.className || "");
                if (cls.indexOf("autocomplete_") >= 0) continue;
                if (ov.querySelector && ov.querySelector('.fc-overlay-close-btn, [aria-label="Close" i], [aria-label="Đóng" i], [class*="closeButton_"]')) continue;
                if (typeof ov.getBoundingClientRect === "function") {
                    var r = ov.getBoundingClientRect();
                    if (r.width < vw * 0.75 || r.height < 160) continue;
                } else {
                    continue;
                }
                try {
                    var cs = window.getComputedStyle ? window.getComputedStyle(ov) : null;
                    if (cs && cs.position === "static" && ov.style) ov.style.position = "relative";
                } catch (_e) {}
                var xBtn = document.createElement("button");
                xBtn.type = "button";
                xBtn.className = "fc-overlay-close-btn";
                xBtn.setAttribute("aria-label", "Đóng");
                xBtn.textContent = "×";
                xBtn.addEventListener("pointerdown", function (ev) { ev.preventDefault(); ev.stopPropagation(); });
                xBtn.addEventListener("click", function (ev) { ev.preventDefault(); ev.stopPropagation(); dismissActiveOverlay(); });
                ov.appendChild(xBtn);
            }
        } catch (_e) {}
    }

    function getComposerTextbox() {
        return document.querySelector('[class*="channelTextArea_"] [role="textbox"][contenteditable="true"], [role="textbox"][contenteditable="true"]');
    }

    function syncSendButtonState(btnOpt) {
        var btn = btnOpt || document.getElementById("fc-native-send-btn");
        if (!btn) return;
        var box = getComposerTextbox();
        var txt = box ? String(box.textContent || "").replace(/[\u200B-\u200D\uFEFF]/g, "").trim() : "";
        var hasFile = !!document.querySelector('form[class*="form_"] [class*="channelAttachmentArea_"], form[class*="form_"] [class*="upload_"], form[class*="form_"] [class*="attachment_"]');
        if (txt.length > 0 || hasFile) {
            if (btn.classList && btn.classList.add) btn.classList.add("fc-send-ready");
        } else {
            if (btn.classList && btn.classList.remove) btn.classList.remove("fc-send-ready");
        }
    }

    function triggerComposerSend() {
        try {
            var cands = document.querySelectorAll('[class*="channelTextArea_"] button[type="submit"], form[class*="form_"] button[type="submit"], [class*="submitButton_"], button[aria-label*="Send" i], button[aria-label*="Gửi" i]');
            for (var i = 0; i < cands.length; i++) {
                var sub = cands[i];
                if (!sub || sub.id === "fc-native-send-btn" || sub.disabled) continue;
                if (typeof sub.click === "function") {
                    sub.click();
                    setTimeout(function () { syncSendButtonState(null); }, 80);
                    return true;
                }
            }
            var box = getComposerTextbox();
            if (!box) return false;
            if (typeof box.focus === "function") box.focus();
            var seq = ["keydown", "keypress", "keyup"];
            for (var s = 0; s < seq.length; s++) {
                if (typeof box.dispatchEvent === "function") {
                    box.dispatchEvent(createKeyEvent(seq[s], "Enter", "Enter", 13));
                }
            }
            setTimeout(function () { syncSendButtonState(null); }, 60);
            setTimeout(function () { syncSendButtonState(null); }, 200);
            return true;
        } catch (err) {
            recordError("sendBtn", err);
            return false;
        }
    }

    function buildSendIconNode() {
        if (typeof document.createElementNS === "function") {
            try {
                var svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
                svg.setAttribute("viewBox", "0 0 24 24");
                svg.setAttribute("aria-hidden", "true");
                var p = document.createElementNS("http://www.w3.org/2000/svg", "path");
                p.setAttribute("d", "M2.01 21L23 12 2.01 3 2 10l15 2-15 2z");
                svg.appendChild(p);
                return svg;
            } catch (_e) {}
        }
        var sp = document.createElement("span");
        sp.textContent = "➤";
        return sp;
    }

    function ensureNativeSendButton() {
        try {
            var host = queryFirst("composerButtons");
            if (!host) return;
            var existing = document.getElementById("fc-native-send-btn");
            if (existing) {
                if (existing.parentNode !== host) host.appendChild(existing);
                syncSendButtonState(existing);
                return;
            }
            var btn = document.createElement("button");
            btn.id = "fc-native-send-btn";
            btn.type = "button";
            btn.setAttribute("aria-label", "Gửi tin nhắn");
            btn.appendChild(buildSendIconNode());
            btn.addEventListener("pointerdown", function (ev) { ev.preventDefault(); ev.stopPropagation(); });
            btn.addEventListener("mousedown", function (ev) { ev.preventDefault(); ev.stopPropagation(); });
            btn.addEventListener("click", function (ev) { ev.preventDefault(); ev.stopPropagation(); triggerComposerSend(); });
            host.appendChild(btn);
            syncSendButtonState(btn);
            if (!sendInputHooked) {
                sendInputHooked = true;
                var onEdit = function (ev) {
                    var t = ev && ev.target;
                    if (!t || !t.closest || t.closest('[class*="channelTextArea_"], form[class*="form_"]')) {
                        syncSendButtonState(null);
                    }
                };
                document.addEventListener("input", onEdit, true);
                document.addEventListener("keyup", onEdit, true);
                document.addEventListener("paste", function () { setTimeout(function () { syncSendButtonState(null); }, 40); }, true);
                document.addEventListener("compositionend", onEdit, true);
            }
        } catch (err) {
            recordError("ensureSendBtn", err);
        }
    }

    function runDomPass() {
        if (bootConfig.safeMode || isFrozen || !document.body) return;
        ensureNativeSendButton();
        ensureOverlayCloseButtons();
        for (var key in slots) {
            var desc = slots[key];
            if (document.querySelector('[data-cb-slot="' + key + '"]')) continue;
            var host = resolveSlotHost(desc.slotName);
            if (!host) continue;
            try {
                var el = desc.renderFn(host);
                if (el) {
                    el.setAttribute("data-cb-slot", key);
                    if (desc.slotName === "message-input-bar") {
                        var emojiRef = host.querySelector('[class*="emojiButton_"], button[aria-label*="emoji" i], button[aria-label*="biểu cảm" i], [class*="expression-picker"]');
                        while (emojiRef && emojiRef.parentNode && emojiRef.parentNode !== host) {
                            emojiRef = emojiRef.parentNode;
                        }
                        if (emojiRef && emojiRef.parentNode === host) {
                            host.insertBefore(el, emojiRef);
                        } else {
                            host.insertBefore(el, host.firstChild || null);
                        }
                    } else {
                        host.appendChild(el);
                    }
                }
            } catch (err) {
                recordError("slot:" + key, err);
            }
        }
        for (var i = 0; i < domSubscribers.length; i++) {
            try { domSubscribers[i].fn(); } catch (err) { recordError("dom:" + domSubscribers[i].id, err); }
        }
        refreshSlotsDiag();
    }

    function scheduleDomPass() {
        if (bootConfig.safeMode || isFrozen) return;
        if (observerTimer) clearTimeout(observerTimer);
        observerTimer = setTimeout(runDomPass, 260);
    }

    function addDomSubscriber(id, fn) {
        removeDomSubscriber(id);
        domSubscribers.push({ id: id, fn: fn });
        scheduleDomPass();
    }

    function removeDomSubscriber(id) {
        domSubscribers = domSubscribers.filter(function (s) { return s.id !== id; });
    }

    function isFcInjectedNode(n) {
        if (!n || n.nodeType !== 1) return false;
        var id = String(n.id || "");
        if (id === "fc-native-send-btn" || id.indexOf("fc-layer-") === 0) return true;
        var cls = String(n.className || "");
        if (cls.indexOf("fc-overlay-close-btn") >= 0 ||
            cls.indexOf("cb-tr-wrap") >= 0 ||
            cls.indexOf("cb-tr-row") >= 0 ||
            cls.indexOf("cb-voice-bar") >= 0 ||
            cls.indexOf("cb-code-copy") >= 0 ||
            cls.indexOf("cb-created-tag") >= 0 ||
            cls.indexOf("cb-slot-scroll-btn") >= 0) {
            return true;
        }
        if (n.getAttribute && n.getAttribute("data-cb-slot")) return true;
        return false;
    }

    function isInsideIgnoredZone(el) {
        var cur = el;
        var depth = 0;
        while (cur && cur.nodeType === 1 && depth < 16) {
            if (isFcInjectedNode(cur)) return true;
            if (cur.getAttribute && cur.getAttribute("role") === "textbox") return true;
            var cls = String(cur.className || "");
            if (cls.indexOf("typing_") >= 0) return true;
            cur = cur.parentNode;
            depth += 1;
        }
        return false;
    }

    function isRelevantMutationList(mutations) {
        if (!mutations || !mutations.length) return true;
        for (var i = 0; i < mutations.length; i++) {
            var m = mutations[i];
            if (!m) continue;
            if (isInsideIgnoredZone(m.target)) continue;
            var added = m.addedNodes;
            var removed = m.removedNodes;
            var hasAdded = added && added.length > 0;
            var hasRemoved = removed && removed.length > 0;
            if (!hasAdded && !hasRemoved) return true;
            var k;
            if (hasAdded) {
                for (k = 0; k < added.length; k++) {
                    if (!isFcInjectedNode(added[k])) return true;
                }
            }
            if (hasRemoved) {
                for (k = 0; k < removed.length; k++) {
                    if (!isFcInjectedNode(removed[k])) return true;
                }
            }
        }
        return false;
    }

    function ensureMasterObserver() {
        if (bootConfig.safeMode || isFrozen || !document.body) return;
        var desired = document.getElementById("app-mount") || document.body;
        if (masterObserver) {
            var stillConnected = !!(masterObservedNode && masterObservedNode.isConnected !== false);
            var canUpgradeFromBody = (masterObservedNode === document.body && desired !== document.body);
            if (stillConnected && !canUpgradeFromBody && masterObservedNode === desired) {
                return;
            }
            try { masterObserver.disconnect(); } catch (_e) {}
            masterObserver = null;
            masterObservedNode = null;
        }
        masterObserver = new MutationObserver(function (mutations) {
            if (isFrozen || bootConfig.safeMode) return;
            if (!isRelevantMutationList(mutations)) return;
            scheduleDomPass();
        });
        masterObservedNode = desired;
        masterObserver.observe(desired, { childList: true, subtree: true });
    }

    function onSpaNavigation() {
        if (bootConfig.safeMode || isFrozen) return;
        ensureMasterObserver();
        for (var i = 0; i < spaTimers.length; i++) clearTimeout(spaTimers[i]);
        spaTimers = [
            setTimeout(function () {
                if (!isFrozen && !bootConfig.safeMode) {
                    ensureMasterObserver();
                    scheduleDomPass();
                }
            }, 60),
            setTimeout(function () {
                if (!isFrozen && !bootConfig.safeMode) {
                    ensureMasterObserver();
                    scheduleDomPass();
                }
            }, 320)
        ];
    }

    function installSpaNavigationHooks() {
        if (window.__fcHistoryHooked) return;
        window.__fcHistoryHooked = true;
        try {
            if (window.history && typeof window.history.pushState === "function") {
                var origPush = window.history.pushState;
                window.history.pushState = function () {
                    var res = origPush.apply(this, arguments);
                    try { onSpaNavigation(); } catch (_e) {}
                    return res;
                };
            }
            if (window.history && typeof window.history.replaceState === "function") {
                var origReplace = window.history.replaceState;
                window.history.replaceState = function () {
                    var res = origReplace.apply(this, arguments);
                    try { onSpaNavigation(); } catch (_e) {}
                    return res;
                };
            }
        } catch (_e) {}
        try {
            if (typeof window.addEventListener === "function") {
                window.addEventListener("popstate", onSpaNavigation);
            }
        } catch (_e) {}
    }

    function setFrozen(frozen) {
        isFrozen = !!frozen;
        if (isFrozen) {
            if (observerTimer) { clearTimeout(observerTimer); observerTimer = null; }
            for (var i = 0; i < spaTimers.length; i++) clearTimeout(spaTimers[i]);
            spaTimers = [];
            if (masterObserver) { masterObserver.disconnect(); masterObserver = null; }
            masterObservedNode = null;
        } else if (!bootConfig.safeMode && document.body) {
            ensureMasterObserver();
            scheduleDomPass();
        }
    }

    // ---- Standardized Plugin Lifecycle ----
    var plugins = Object.create(null);
    var pluginOrder = [];
    var pluginActive = Object.create(null);

    function makePluginCtx(id) {
        return {
            id: id,
            config: bootConfig,
            selectors: SELECTORS,
            query: queryFirst,
            queryAll: queryAll,
            findModule: findModule,
            findByProps: findByProps,
            findStore: findStore,
            hookExport: function (props, fn) { hookExport(id, props, fn); },
            registerSlot: function (slotName, slotId, fn) { registerSlot(slotName, slotId, fn); },
            unregisterSlot: function (slotName, slotId) { unregisterSlot(slotName, slotId); },
            addDomPass: function (fn) { addDomSubscriber(id, fn); },
            removeDomPass: function () { removeDomSubscriber(id); },
            addFetchInterceptor: function (fn) { addFetchInterceptor(id, fn); },
            removeFetchInterceptor: function () { removeFetchInterceptor(id); },
            setStat: function (status, hits, detail) { setPluginStat(id, status, hits, detail); },
            bumpHit: function (detail) { bumpPluginHit(id, detail); },
            getStat: function () { return pluginStats[id] || { status: "WAITING", hits: 0, detail: "" }; },
            isTelemetryUrl: isTelemetryUrl,
            postToNative: bridgePost,
            recordError: function (e) { recordError("plugin:" + id, e); }
        };
    }

    function registerPlugin(def) {
        if (!def || !def.id || plugins[def.id]) return false;
        plugins[def.id] = def;
        pluginOrder.push(def.id);
        pluginActive[def.id] = false;
        diagnostics.pluginStatus[def.id] = "missed";
        var want = (def.id in bootConfig.enabledPlugins) ? !!bootConfig.enabledPlugins[def.id] : !!def.defaultEnabled;
        if (want && !bootConfig.safeMode) enablePlugin(def.id);
        else setPluginStat(def.id, "OFF", 0, "");
        return true;
    }

    function enablePlugin(id) {
        var def = plugins[id];
        if (!def || pluginActive[id] || bootConfig.safeMode) return false;
        if (diagnostics.autoDisabledPlugins.indexOf(id) >= 0) return false;
        try {
            setPluginStat(id, "WAITING", 0, "Đang chờ khớp giao diện…");
            if (typeof def.onMount === "function") def.onMount(makePluginCtx(id));
            pluginActive[id] = true;
            diagnostics.pluginStatus[id] = "matched";
            rebuildPluginStyles();
            refreshActivePluginsDiag();
            return true;
        } catch (err) {
            diagnostics.pluginStatus[id] = "error";
            setPluginStat(id, "FAILED", 0, String((err && err.message) || err || "Lỗi"));
            diagnostics.autoDisabledPlugins.push(id);
            recordError("mount:" + id, err);
            return false;
        }
    }

    function disablePlugin(id) {
        var def = plugins[id];
        if (!def || !pluginActive[id]) {
            diagnostics.pluginStatus[id] = "off";
            setPluginStat(id, "OFF", 0, "");
            return false;
        }
        try {
            if (typeof def.onUnmount === "function") def.onUnmount(makePluginCtx(id));
        } catch (err) {
            recordError("unmount:" + id, err);
        }
        removeDomSubscriber(id);
        removeFetchInterceptor(id);
        pluginActive[id] = false;
        diagnostics.pluginStatus[id] = "off";
        setPluginStat(id, "OFF", 0, "");
        rebuildPluginStyles();
        refreshActivePluginsDiag();
        return true;
    }

    function rebuildPluginStyles() {
        if (bootConfig.safeMode) {
            setStyleLayer("fc-layer-4-plugins", false, "");
            return;
        }
        var buf = [];
        for (var i = 0; i < pluginOrder.length; i++) {
            var id = pluginOrder[i];
            if (!pluginActive[id]) continue;
            var def = plugins[id];
            if (def && typeof def.styles === "string" && def.styles.trim()) {
                buf.push("/* " + id + " */\n" + def.styles);
            }
        }
        for (var ek in pluginExtraCssMap) {
            if (pluginExtraCssMap[ek]) buf.push("/* extra:" + ek + " */\n" + pluginExtraCssMap[ek]);
        }
        setStyleLayer("fc-layer-4-plugins", buf.length > 0, buf.join("\n"));
    }

    function refreshActivePluginsDiag() {
        var arr = [];
        for (var i = 0; i < pluginOrder.length; i++) {
            if (pluginActive[pluginOrder[i]]) arr.push(pluginOrder[i]);
        }
        diagnostics.activePlugins = arr;
    }

    function enterSafeMode(reason) {
        bootConfig.safeMode = true;
        diagnostics.safeMode = true;
        for (var i = 0; i < pluginOrder.length; i++) disablePlugin(pluginOrder[i]);
        pluginExtraCssMap = Object.create(null);
        setStyleLayer("fc-layer-4-plugins", false, "");
        setStyleLayer("fc-layer-5-custom", false, "");
        if (masterObserver) { masterObserver.disconnect(); masterObserver = null; }
        bridgePost({ type: "core_diag", reason: reason || "safe_mode", diagnostics: buildDiagnostics() });
    }

    // ---- Mini Element Inspector (1-tap capture, auto-disables so clicks never jam) ----
    var inspectorArmed = false;
    var inspectorHandler = null;
    function deriveStableSelector(el) {
        if (!el || el.nodeType !== 1) return "";
        var aria = el.getAttribute("aria-label");
        if (aria) return el.tagName.toLowerCase() + '[aria-label="' + aria.replace(/"/g, '\\"').slice(0, 40) + '"]';
        var role = el.getAttribute("role");
        var cls = (typeof el.className === "string" ? el.className : "").split(/\s+/);
        for (var i = 0; i < cls.length; i++) {
            var c = cls[i];
            var u = c.indexOf("_");
            if (u > 2 && c.length - u <= 9) {
                return '[class*="' + c.slice(0, u + 1) + '"]';
            }
        }
        if (role) return el.tagName.toLowerCase() + '[role="' + role + '"]';
        if (el.id) return "#" + el.id;
        return el.tagName.toLowerCase();
    }
    function startInspector() {
        if (inspectorArmed) return;
        inspectorArmed = true;
        inspectorHandler = function (ev) {
            if (!inspectorArmed) return;
            ev.preventDefault();
            ev.stopPropagation();
            inspectorArmed = false;
            document.removeEventListener("click", inspectorHandler, true);
            inspectorHandler = null;
            var sel = deriveStableSelector(ev.target);
            bridgePost({ type: "inspector_picked", selector: sel });
        };
        document.addEventListener("click", inspectorHandler, true);
    }

    function applyConfig(nextRaw) {
        if (!nextRaw || typeof nextRaw !== "object") return;
        bootConfig = mergeBootConfig(bootConfig, nextRaw);
        rebuildPinnedSet();
        diagnostics.safeMode = !!bootConfig.safeMode;
        diagnostics.patcherEnabled = !!bootConfig.patcherEnabled;
        if (bootConfig.otaRules) applyRemoteRules(bootConfig.otaRules);

        rebuildTokensLayer();
        rebuildBaseLayer();

        if (bootConfig.safeMode) {
            enterSafeMode("config_safe_mode");
            return;
        }

        rebuildCustomCssLayer();
        for (var i = 0; i < pluginOrder.length; i++) {
            var id = pluginOrder[i];
            var def = plugins[id];
            var want = (id in bootConfig.enabledPlugins) ? !!bootConfig.enabledPlugins[id] : !!def.defaultEnabled;
            if (want && !pluginActive[id]) enablePlugin(id);
            else if (!want && pluginActive[id]) disablePlugin(id);
            else if (want && pluginActive[id] && typeof def.onConfigChange === "function") {
                try { def.onConfigChange(bootConfig); } catch (err) { recordError("cfg:" + id, err); }
            }
        }
        rebuildPluginStyles();
        ensureMasterObserver();
        scheduleDomPass();
    }

    // =========================================================================
    // 15 CORE STAGE-1 PLUGINS (100% REAL CODE — NO STUBS, NO SELF-BOT, NO TOKEN)
    // =========================================================================

    // --- Group 1: Performance, RAM & Battery ---

    // 1. NoHeavyCosmetics (default ON)
    registerPlugin({
        id: "NoHeavyCosmetics",
        name: "Tắt hiệu ứng trang trí nặng",
        description: "Tắt Avatar Decorations, Profile Effects, Nameplates, Super Reactions, Confetti.",
        category: "performance",
        defaultEnabled: true,
        styles:
            '[class*="avatarDecoration_"],[class*="avatarDecoration"],[class*="profileEffects_"],[class*="nameplate_"],' +
            '[class*="confetti_"],[class*="reactionInner_"] [class*="burstGlow_"],' +
            '[class*="effect_"][class*="background_"],[class*="banner_"] video{display:none !important;}' +
            '*,*::before,*::after{backdrop-filter:none !important;-webkit-backdrop-filter:none !important;box-shadow:none !important;text-shadow:none !important;}',
        onMount: function (ctx) {
            var countFn = function () {
                var hits = document.querySelectorAll('[class*="avatarDecoration"],[class*="profileEffects_"],[class*="nameplate_"],[class*="confetti_"],[class*="burstGlow_"]').length;
                ctx.setStat("ACTIVE", hits, hits > 0 ? ("Đã ẩn " + hits + " hiệu ứng trang trí") : "Đang canh (chưa gặp hiệu ứng trên kênh này)");
            };
            countFn();
            ctx.addDomPass(countFn);
        }
    });

    // 2. ZeroClutterUI (default ON)
    registerPlugin({
        id: "ZeroClutterUI",
        name: "Ẩn nút Nitro và quảng cáo",
        description: "Ẩn Gift Nitro, Nitro Shop, Quests, Merch, gợi ý nâng cấp và Active Now.",
        category: "performance",
        defaultEnabled: true,
        styles:
            '[aria-label="Send a gift"],button[aria-label*="gift" i],button[aria-label*="quà" i],' +
            'a[href="/store"],a[href="/shop"],a[href="/quest-home"],' +
            '[aria-label*="Shop" i],[aria-label*="Cửa hàng" i],[aria-label*="Quest" i],[aria-label*="Nhiệm vụ" i],' +
            '[class*="nowPlayingColumn_"],[class*="upsellBanner_"],' +
            '[class*="nitroUpsell_"],[class*="premiumBanner_"],' +
            '[class*="shopButton_"],' +
            '[class*="channelAppLauncher_"],[class*="appLauncher_"],button[aria-label*="Apps" i],button[aria-label*="Ứng dụng" i],button[aria-label*="Activities" i]{display:none !important;}',
        onMount: function (ctx) {
            var countFn = function () {
                var hits = document.querySelectorAll('[aria-label="Send a gift"],button[aria-label*="gift" i],button[aria-label*="quà" i],a[href="/store"],a[href="/shop"],a[href="/quest-home"],[class*="nowPlayingColumn_"],[class*="upsellBanner_"],[class*="nitroUpsell_"],[class*="premiumBanner_"],[class*="shopButton_"],[class*="channelAppLauncher_"],[class*="appLauncher_"],button[aria-label*="Apps" i],button[aria-label*="Ứng dụng" i],button[aria-label*="Activities" i]').length;
                ctx.setStat("ACTIVE", hits, hits > 0 ? ("Đã ẩn " + hits + " nút/mục thừa") : "CSS đang chạy (không có nút Nitro ở màn này)");
            };
            countFn();
            ctx.addDomPass(countFn);
        }
    });

    // 3. SmartMediaDownscaler (default ON)
    registerPlugin({
        id: "SmartMediaDownscaler",
        name: "Thu nhỏ ảnh đại diện & biểu cảm",
        description: "Ép avatar/emoji trong khung chat về .webp tĩnh ?size=64, giữ ảnh gốc khi mở xem full.",
        category: "performance",
        defaultEnabled: true,
        onMount: function (ctx) {
            var totalScaled = 0;
            ctx.setStat("WAITING", 0, "Đang chờ ảnh đại diện/biểu cảm…");
            ctx.addDomPass(function () {
                var imgs = document.querySelectorAll(
                    '[class*="messagesWrapper_"] img[src*="cdn.discordapp.com/avatars/"],' +
                    '[class*="messagesWrapper_"] img[src*="cdn.discordapp.com/emojis/"],' +
                    '[class*="messagesWrapper_"] img[src*="media.discordapp.net/avatars/"],' +
                    '[role="log"] img[src*="cdn.discordapp.com/avatars/"],' +
                    '[class*="membersWrap_"] img[src*="cdn.discordapp.com/avatars/"]'
                );
                for (var i = 0; i < imgs.length; i++) {
                    var img = imgs[i];
                    if (img.dataset.cbScaled === "1") continue;
                    var src = img.getAttribute("src") || "";
                    if (!src) continue;
                    var next = src.replace(/\.(gif|png|jpg|jpeg)(\?|$)/i, ".webp$2");
                    if (next.indexOf("size=") >= 0) next = next.replace(/size=\d+/i, "size=64");
                    else next += (next.indexOf("?") >= 0 ? "&" : "?") + "size=64";
                    if (next !== src) img.setAttribute("src", next);
                    img.loading = "lazy";
                    img.decoding = "async";
                    img.dataset.cbScaled = "1";
                    totalScaled += 1;
                }
                if (totalScaled > 0) ctx.setStat("ACTIVE", totalScaled, "Đã nén " + totalScaled + " ảnh nhỏ");
            });
        }
    });

    // 4. NoAutoPlayMedia (default ON)
    var mediaClickRef = null;
    registerPlugin({
        id: "NoAutoPlayMedia",
        name: "Tắt tự chạy ảnh động & video",
        description: "Dừng tự phát GIF/video/sticker động trong khung chat, chạm vào mới phát.",
        category: "performance",
        defaultEnabled: true,
        onMount: function (ctx) {
            var totalPaused = 0;
            ctx.setStat("ACTIVE", 0, "Đang canh video/GIF trên khung chat");
            ctx.addDomPass(function () {
                var vids = document.querySelectorAll('[class*="messagesWrapper_"] video, [role="log"] video');
                for (var i = 0; i < vids.length; i++) {
                    var v = vids[i];
                    if (v.dataset.cbPausedInit === "1") continue;
                    v.removeAttribute("autoplay");
                    v.preload = "none";
                    try { v.pause(); } catch (_e) {}
                    v.dataset.cbPausedInit = "1";
                    totalPaused += 1;
                }
                if (totalPaused > 0) ctx.setStat("ACTIVE", totalPaused, "Đã dừng " + totalPaused + " video tự chạy");
            });
            if (!mediaClickRef) {
                mediaClickRef = function (ev) {
                    var target = ev.target;
                    if (target && target.tagName === "VIDEO" && target.closest('[class*="messagesWrapper_"], [role="log"]')) {
                        try {
                            if (target.paused) {
                                var p = target.play();
                                if (p && p.catch) p.catch(function () {});
                            } else {
                                target.pause();
                            }
                        } catch (_e) {}
                    }
                };
                document.addEventListener("click", mediaClickRef, true);
            }
        },
        onUnmount: function () {
            if (mediaClickRef) {
                document.removeEventListener("click", mediaClickRef, true);
                mediaClickRef = null;
            }
        }
    });

    // 5. LiteEmbeds (default OFF)
    registerPlugin({
        id: "LiteEmbeds",
        name: "Rút gọn khung video nhúng",
        description: "Đổi iframe YouTube/Spotify/TikTok nặng thành thẻ gọn nhẹ, bấm mới mở.",
        category: "performance",
        defaultEnabled: false,
        onMount: function (ctx) {
            var replaced = 0;
            ctx.setStat("WAITING", 0, "Chưa gặp khung video nhúng");
            ctx.addDomPass(function () {
                var iframes = document.querySelectorAll(
                    '[class*="messagesWrapper_"] iframe[src*="youtube"],' +
                    '[class*="messagesWrapper_"] iframe[src*="youtu.be"],' +
                    '[class*="messagesWrapper_"] iframe[src*="spotify"],' +
                    '[class*="messagesWrapper_"] iframe[src*="tiktok"]'
                );
                for (var i = 0; i < iframes.length; i++) {
                    var fr = iframes[i];
                    if (fr.dataset.cbLite === "1" || !fr.parentNode) continue;
                    var src = fr.getAttribute("src") || "";
                    var title = fr.getAttribute("title") || "Nội dung nhúng";
                    var host = "media";
                    try { host = new URL(src).hostname.replace(/^www\./, ""); } catch (_e) {}

                    var card = document.createElement("div");
                    card.className = "cb-lite-embed";
                    var meta = document.createElement("div");
                    meta.className = "cb-lite-embed-meta";
                    var hEl = document.createElement("span");
                    hEl.className = "cb-lite-embed-host";
                    hEl.textContent = host;
                    var tEl = document.createElement("span");
                    tEl.className = "cb-lite-embed-hint";
                    tEl.textContent = title;
                    meta.appendChild(hEl);
                    meta.appendChild(tEl);
                    var btn = document.createElement("span");
                    btn.className = "cb-lite-embed-btn";
                    btn.textContent = "MỞ";
                    card.appendChild(meta);
                    card.appendChild(btn);

                    (function (iframeEl, cardEl, targetUrl) {
                        cardEl.addEventListener("click", function () {
                            try {
                                window.open(targetUrl, "_blank", "noopener");
                            } catch (_e) {
                                iframeEl.style.display = "";
                                if (cardEl.parentNode) cardEl.parentNode.removeChild(cardEl);
                            }
                        });
                    })(fr, card, src);

                    fr.dataset.cbLite = "1";
                    fr.style.display = "none";
                    fr.parentNode.insertBefore(card, fr);
                    replaced += 1;
                    ctx.setStat("ACTIVE", replaced, "Đã thu gọn " + replaced + " khung nhúng");
                }
            });
        },
        onUnmount: function () {
            var cards = document.querySelectorAll(".cb-lite-embed");
            for (var i = 0; i < cards.length; i++) {
                if (cards[i].parentNode) cards[i].parentNode.removeChild(cards[i]);
            }
            var hidden = document.querySelectorAll('iframe[data-cb-lite="1"]');
            for (var j = 0; j < hidden.length; j++) {
                hidden[j].style.display = "";
                hidden[j].removeAttribute("data-cb-lite");
            }
        }
    });

    // 6. NoClientTelemetry (default ON — unified fetch chain + native interception!)
    var origBeacon = null;
    registerPlugin({
        id: "NoClientTelemetry",
        name: "Chặn gửi dữ liệu đo lường",
        description: "Vô hiệu hóa tracking/analytics phía client (/science, /track, sentry.io).",
        category: "performance",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", diagnostics.telemetryBlocked, "Chặn ở cả tầng mạng máy và JS");
            ctx.addFetchInterceptor(function (url) {
                if (isTelemetryUrl(url)) {
                    diagnostics.telemetryBlocked += 1;
                    ctx.setStat("ACTIVE", diagnostics.telemetryBlocked, "Đã chặn " + diagnostics.telemetryBlocked + " yêu cầu JS");
                    return Promise.resolve(new Response("", { status: 204, statusText: "No Content" }));
                }
                return null;
            });
            if (navigator && typeof navigator.sendBeacon === "function" && !origBeacon) {
                origBeacon = navigator.sendBeacon.bind(navigator);
                navigator.sendBeacon = function (url, data) {
                    if (!bootConfig.safeMode && isTelemetryUrl(url)) {
                        diagnostics.telemetryBlocked += 1;
                        ctx.setStat("ACTIVE", diagnostics.telemetryBlocked, "Đã chặn " + diagnostics.telemetryBlocked + " yêu cầu JS");
                        return true;
                    }
                    return origBeacon(url, data);
                };
            }
        },
        onUnmount: function (ctx) {
            ctx.removeFetchInterceptor();
            if (origBeacon && navigator) { navigator.sendBeacon = origBeacon; origBeacon = null; }
        }
    });

    // --- Group 2: Zalo/Vencord UI via Flux Stores ---

    // 7. TrueBubbleLayout (default OFF — safe fallback without touching tokens!)
    registerPlugin({
        id: "TrueBubbleLayout",
        name: "Tin nhắn bong bóng kiểu Zalo",
        description: "Đọc UserStore đẩy tin của mình sang phải, tin người khác sang trái.",
        category: "ui",
        defaultEnabled: false,
        styles:
            'li[data-cb-self="true"],li[data-cb-self="false"]{padding-left:0 !important;padding-right:0 !important;box-sizing:border-box !important;}' +
            '[data-cb-self="true"] > [class*="cozyMessage_"],[data-cb-self="true"] > [class*="message_"],[data-cb-self="true"][class*="cozyMessage_"]{position:relative !important;padding-left:48px !important;padding-right:12px !important;box-sizing:border-box !important;}' +
            '[data-cb-self="true"] [class*="contents_"] > img[class*="avatar_"],[data-cb-self="true"] [class*="contents_"] > [class*="avatar_"],[data-cb-self="true"] [class*="contents_"] > [class*="avatarDecoration_"]{display:none !important;}' +
            '[data-cb-self="true"] [class*="contents_"]{display:flex !important;flex-direction:column !important;align-items:flex-end !important;margin-left:0 !important;padding-left:0 !important;padding-right:0 !important;position:static !important;}' +
            '[data-cb-self="true"] [class*="header_"]{display:flex !important;flex-wrap:wrap !important;justify-content:flex-end !important;align-items:baseline !important;text-align:right !important;margin-left:auto !important;margin-right:0 !important;padding-left:0 !important;width:auto !important;max-width:100% !important;}' +
            '[data-cb-self="true"] [class*="messageContent_"]{align-self:flex-end !important;width:fit-content !important;max-width:82% !important;margin-left:auto !important;margin-right:0 !important;padding:6px 10px !important;box-sizing:border-box !important;background:var(--fc-chat-self-bg,var(--fc-surface-elevated,#1E293B)) !important;border:1px solid var(--fc-border,#262626) !important;border-radius:14px 14px 4px 14px !important;text-align:left !important;word-break:break-word !important;overflow-wrap:anywhere !important;}' +
            '[data-cb-self="true"] [class*="messageContent_"]:empty{display:none !important;padding:0 !important;border:0 !important;}' +
            '[data-cb-self="true"] [class*="accessories_"]{display:flex !important;flex-direction:column !important;align-items:flex-end !important;margin-left:auto !important;margin-right:0 !important;padding-left:0 !important;max-width:82% !important;}' +
            '[data-cb-self="true"] [class*="repliedMessage_"]{justify-content:flex-end !important;margin-left:auto !important;margin-right:0 !important;padding-left:0 !important;max-width:88% !important;}' +
            '[data-cb-self="true"] [class*="repliedMessage_"]::before{display:none !important;}' +
            '[data-cb-self="false"] > [class*="cozyMessage_"],[data-cb-self="false"] > [class*="message_"],[data-cb-self="false"][class*="cozyMessage_"]{position:relative !important;padding-left:54px !important;padding-right:28px !important;box-sizing:border-box !important;}' +
            '[data-cb-self="false"] [class*="contents_"] > img[class*="avatar_"],[data-cb-self="false"] [class*="contents_"] > [class*="avatar_"]{position:absolute !important;left:10px !important;top:4px !important;width:34px !important;height:34px !important;margin:0 !important;}' +
            '[data-cb-self="false"] [class*="contents_"] > [class*="avatarDecoration_"]{position:absolute !important;left:6px !important;top:0 !important;width:42px !important;height:42px !important;margin:0 !important;}' +
            '[data-cb-self="false"] [class*="hasReply_"] [class*="contents_"] > img[class*="avatar_"],[data-cb-self="false"][class*="hasReply_"] [class*="contents_"] > img[class*="avatar_"]{top:22px !important;}' +
            '[data-cb-self="false"] [class*="contents_"]{display:flex !important;flex-direction:column !important;align-items:flex-start !important;margin-left:0 !important;padding-left:0 !important;padding-right:0 !important;position:static !important;}' +
            '[data-cb-self="false"] [class*="header_"]{display:flex !important;flex-wrap:wrap !important;justify-content:flex-start !important;align-items:baseline !important;text-align:left !important;margin-left:0 !important;padding-left:0 !important;max-width:100% !important;}' +
            '[data-cb-self="false"] [class*="messageContent_"]{align-self:flex-start !important;width:fit-content !important;max-width:85% !important;margin-left:0 !important;margin-right:auto !important;padding:6px 10px !important;box-sizing:border-box !important;background:var(--fc-chat-other-bg,var(--fc-surface,#141414)) !important;border:1px solid var(--fc-border,#262626) !important;border-radius:14px 14px 14px 4px !important;text-align:left !important;word-break:break-word !important;overflow-wrap:anywhere !important;}' +
            '[data-cb-self="false"] [class*="messageContent_"]:empty{display:none !important;padding:0 !important;border:0 !important;}' +
            '[data-cb-self="false"] [class*="accessories_"]{display:flex !important;flex-direction:column !important;align-items:flex-start !important;margin-left:0 !important;margin-right:auto !important;padding-left:0 !important;max-width:85% !important;}' +
            '[data-cb-self="false"] [class*="repliedMessage_"]{margin-left:0 !important;margin-bottom:2px !important;max-width:92% !important;}' +
            '[data-cb-self="false"] [class*="repliedMessage_"]::before{left:-27px !important;width:22px !important;top:50% !important;bottom:-4px !important;}',
        onMount: function (ctx) {
            var cachedMyId = "";
            var cachedMyName = "";
            function getFiberAuthorId(el) {
                try {
                    var keys = Object.keys(el);
                    var fKey = "";
                    for (var k = 0; k < keys.length; k++) {
                        if (keys[k].indexOf("__reactFiber$") === 0 || keys[k].indexOf("__reactInternalInstance$") === 0) {
                            fKey = keys[k];
                            break;
                        }
                    }
                    if (!fKey) return "";
                    var cur = el[fKey];
                    for (var d = 0; cur && d < 5; d++) {
                        var msg = cur.memoizedProps && cur.memoizedProps.message;
                        if (msg && msg.author && msg.author.id) return String(msg.author.id);
                        cur = cur.return;
                    }
                } catch (_e) {}
                return "";
            }

            ctx.setStat("WAITING", 0, "Đang tìm tên/ID tài khoản…");
            ctx.addDomPass(function () {
                var lastAuthorSelf = false;
                var userStore = ctx.findStore("UserStore");
                var msgStore = ctx.findStore("MessageStore");
                var me = null;
                try { me = userStore && userStore.getCurrentUser ? userStore.getCurrentUser() : null; } catch (_e) {}
                var myName = me ? (me.globalName || me.username || "") : "";
                var myId = me ? String(me.id || "") : "";
                if (myId) cachedMyId = myId; else if (cachedMyId) myId = cachedMyId;
                if (myName) cachedMyName = myName; else if (cachedMyName) myName = cachedMyName;
                if (!myName && !myId) {
                    // Safe DOM fallback from bottom account panel (no token read!)
                    var panelName = document.querySelector('[class*="panels_"] [class*="nameTag_"] [class*="panelTitle_"], [class*="panels_"] [class*="title_"], [class*="panels_"] [class*="nameTag_"] > div:first-child');
                    if (panelName) myName = (panelName.textContent || "").trim();
                    var panelAvatar = document.querySelector('[class*="panels_"] img[src*="/avatars/"]');
                    var pm = panelAvatar ? String(panelAvatar.src || "").match(/\/avatars\/(\d+)\//) : null;
                    if (pm) myId = pm[1];
                    if (!myName) {
                        var avAria = document.querySelector('[class*="panels_"] [aria-label*=","]');
                        if (avAria) myName = String(avAria.getAttribute("aria-label") || "").split(",")[0].trim();
                    }
                    if (myId) cachedMyId = myId;
                    if (myName) cachedMyName = myName;
                }
                if (!myName && !myId) {
                    ctx.setStat("WAITING", 0, "Chưa tìm thấy ID/tên tài khoản hiện tại");
                    return;
                }

                var items = ctx.queryAll("messageItem");
                var aligned = 0;
                for (var i = 0; i < items.length; i++) {
                    var el = items[i];
                    var resolved = null;
                    // Priority 1: MessageStore lookup by exact chat-messages-<chId>-<msgId> (handles grouped top-of-scroller msgs!)
                    if (myId && msgStore && typeof msgStore.getMessage === "function") {
                        var idMatch = String(el.id || "").match(/chat-messages-(\d+)-(\d+)/);
                        if (idMatch) {
                            try {
                                var storeMsg = msgStore.getMessage(idMatch[1], idMatch[2]);
                                if (storeMsg && storeMsg.author && storeMsg.author.id) {
                                    resolved = String(storeMsg.author.id) === myId;
                                }
                            } catch (_eS) {}
                        }
                    }
                    // Priority 2: Shallow React Fiber message.author.id
                    if (resolved === null && myId) {
                        var fiberAuthorId = getFiberAuthorId(el);
                        if (fiberAuthorId) resolved = (fiberAuthorId === myId);
                    }
                    // Priority 3: DOM avatar Snowflake / display name fallback
                    if (resolved === null) {
                        var authorEl = el.querySelector('[class*="username_"]');
                        if (authorEl) {
                            var txt = (authorEl.textContent || "").trim();
                            var authorImg = el.querySelector('img[src*="/avatars/"]');
                            var imgMatch = !!(myId && authorImg && (authorImg.src || "").indexOf("/avatars/" + myId + "/") >= 0);
                            resolved = imgMatch || (!!myName && txt === myName);
                        }
                    }
                    if (resolved !== null) {
                        lastAuthorSelf = resolved;
                    }
                    el.setAttribute("data-cb-self", lastAuthorSelf ? "true" : "false");
                    aligned += 1;
                }
                ctx.setStat(aligned > 0 ? "ACTIVE" : "WAITING", aligned, aligned > 0 ? ("Đã căn " + aligned + " tin nhắn") : "Đang chờ tin nhắn trên kênh");
            });
        },
        onUnmount: function () {
            var tagged = document.querySelectorAll("[data-cb-self]");
            for (var i = 0; i < tagged.length; i++) tagged[i].removeAttribute("data-cb-self");
        }
    });

    // 8. LandscapeGamingHUD (default ON when landscape)
    var landscapeHudStyle =
        'html[data-cb-orientation="landscape"] [class*="message_"]{padding-top:1px !important;padding-bottom:1px !important;margin-top:1px !important;}' +
        'html[data-cb-orientation="landscape"] [class*="messageContent_"],html[data-cb-orientation="landscape"] [class*="markup_"]{font-size:92% !important;line-height:1.25 !important;}' +
        'html[data-cb-orientation="landscape"] [class*="scrollerContent_"]{padding-bottom:18px !important;}';
    registerPlugin({
        id: "LandscapeGamingHUD",
        name: "Giao diện gọn khi xoay ngang",
        description: "Gom gọn dòng tin nhắn khi chơi game màn hình ngang cùng thanh bên đóng mở.",
        category: "ui",
        defaultEnabled: true,
        styles: landscapeHudStyle,
        onMount: function (ctx) {
            if (document.documentElement) {
                document.documentElement.setAttribute("data-cb-orientation", bootConfig.isLandscape ? "landscape" : "portrait");
            }
            ctx.setStat("ACTIVE", bootConfig.isLandscape ? 1 : 0, bootConfig.isLandscape ? "Đang bật chế độ ngang" : "Sẵn sàng khi xoay ngang");
        },
        onConfigChange: function (cfg) {
            if (document.documentElement) {
                document.documentElement.setAttribute("data-cb-orientation", cfg.isLandscape ? "landscape" : "portrait");
            }
            setPluginStat("LandscapeGamingHUD", "ACTIVE", cfg.isLandscape ? 1 : 0, cfg.isLandscape ? "Đang bật chế độ ngang" : "Sẵn sàng khi xoay ngang");
        }
    });

    // 9. RoleColorEverywhere (default ON)
    registerPlugin({
        id: "RoleColorEverywhere",
        name: "Hiện màu vai trò ở khung trả lời",
        description: "Đồng bộ màu tên theo vai trò ở trích dẫn Reply và danh sách thành viên.",
        category: "ui",
        defaultEnabled: true,
        styles:
            '[class*="repliedMessage_"] [class*="username_"]{font-weight:700 !important;}',
        onMount: function (ctx) {
            ctx.setStat("WAITING", 0, "Đang chờ tin trả lời có màu vai trò");
            ctx.addDomPass(function () {
                var colorMap = Object.create(null);
                var names = document.querySelectorAll('[class*="messagesWrapper_"] [class*="username_"]');
                for (var i = 0; i < names.length; i++) {
                    var n = names[i];
                    var key = (n.textContent || "").trim();
                    var col = n.style && n.style.color;
                    if (key && col && col !== "inherit") colorMap[key] = col;
                }
                var replies = document.querySelectorAll('[class*="repliedMessage_"] [class*="username_"]');
                var colored = 0;
                for (var j = 0; j < replies.length; j++) {
                    var r = replies[j];
                    var rKey = (r.textContent || "").trim().replace(/^@/, "");
                    if (rKey && colorMap[rKey]) {
                        if (!r.style || !r.style.color) r.style.color = colorMap[rKey];
                        colored += 1;
                    }
                }
                if (colored > 0) ctx.setStat("ACTIVE", colored, "Đã tô màu " + colored + " khung trả lời");
            });
        }
    });

    // 10. PlatformIndicators (default OFF)
    registerPlugin({
        id: "PlatformIndicators",
        name: "Hiện biểu tượng thiết bị người gửi",
        description: "Đọc PresenceStore gắn nhãn PC / Web / Mobile nhỏ cạnh tên người gửi.",
        category: "ui",
        defaultEnabled: false,
        onMount: function (ctx) {
            ctx.setStat("WAITING", 0, "Đang tìm PresenceStore…");
            ctx.addDomPass(function () {
                var presenceStore = ctx.findStore("PresenceStore");
                if (!presenceStore || typeof presenceStore.getClientStatus !== "function") {
                    ctx.setStat("WAITING", 0, "Chưa tìm thấy PresenceStore trên bản Web này");
                    return;
                }
                var headers = ctx.queryAll("messageHeader");
                var count = 0;
                for (var i = 0; i < headers.length; i++) {
                    var h = headers[i];
                    if (h.querySelector(".cb-platform-badge")) { count += 1; continue; }
                    var item = h.closest('[id^="chat-messages-"]');
                    var img = item ? item.querySelector('img[src*="/avatars/"]') : null;
                    var m = img ? (img.src || "").match(/\/avatars\/(\d+)\//) : null;
                    if (!m) continue;
                    var st = null;
                    try { st = presenceStore.getClientStatus(m[1]); } catch (_e) {}
                    if (!st) continue;
                    var label = st.mobile ? "DT" : (st.desktop ? "PC" : (st.web ? "WEB" : ""));
                    if (!label) continue;
                    var badge = document.createElement("span");
                    badge.className = "cb-platform-badge";
                    badge.textContent = label;
                    h.appendChild(badge);
                    count += 1;
                }
                ctx.setStat(count > 0 ? "ACTIVE" : "WAITING", count, count > 0 ? ("Đã gắn " + count + " nhãn thiết bị") : "Chưa có dữ liệu trạng thái trực tuyến");
            });
        },
        onUnmount: function () {
            var bs = document.querySelectorAll(".cb-platform-badge");
            for (var i = 0; i < bs.length; i++) {
                if (bs[i].parentNode) bs[i].parentNode.removeChild(bs[i]);
            }
        }
    });

    // --- Group 3: Android Native ↔ Flux Bridge Privileges ---

    // 11. InstantFluxNavigation (default ON)
    registerPlugin({
        id: "InstantFluxNavigation",
        name: "Chuyển kênh tức thì không tải lại",
        description: "Gọi NavigationRouter.transitionTo('/channels/...') 0ms khi chạm tab ghim.",
        category: "system",
        defaultEnabled: true,
        onMount: function (ctx) {
            var jumps = 0;
            window.__cbFluxNavigate = function (targetPath) {
                if (!targetPath || typeof targetPath !== "string") return false;
                var cleanPath = targetPath;
                var idx = cleanPath.indexOf("/channels");
                if (idx >= 0) cleanPath = cleanPath.substring(idx);
                if (cleanPath.charAt(0) !== "/") return false;
                try {
                    var router = ctx.findStore("NavigationRouter") || ctx.findByProps("transitionTo");
                    if (router && typeof router.transitionTo === "function") {
                        router.transitionTo(cleanPath);
                        jumps += 1;
                        ctx.setStat("ACTIVE", jumps, "Đã chuyển kênh tức thì " + jumps + " lần");
                        return true;
                    }
                    ctx.setStat("WAITING", jumps, "Không tìm thấy NavigationRouter (dùng fallback URL)");
                } catch (err) {
                    ctx.recordError(err);
                }
                return false;
            };
            var hasRouter = !!(ctx.findStore("NavigationRouter") || ctx.findByProps("transitionTo"));
            ctx.setStat(hasRouter ? "ACTIVE" : "WAITING", 0, hasRouter ? "NavigationRouter đã sẵn sàng" : "Sẽ dùng fallback URL nếu không thấy router");
        },
        onUnmount: function () {
            try { delete window.__cbFluxNavigate; } catch (_e) {}
        }
    });

    // 12. RealtimeDispatcherBridge (STRICT DM & Pinned Channel Filter — Layer 1!)
    var fluxSubscribed = false;
    var activeDispatcherRef = null;
    var onFluxMsg = null;
    var onFluxAck = null;
    var onFluxChannelSelect = null;
    var fluxRetryTimers = [];

    registerPlugin({
        id: "RealtimeDispatcherBridge",
        name: "Đồng bộ tin mới trực tiếp",
        description: "Nghe FluxDispatcher chỉ lọc DM và Kênh đã ghim (không báo server ngoài).",
        category: "system",
        defaultEnabled: true,
        onMount: function (ctx) {
            var eventsSeen = 0;
            var retryDelays = [1000, 2000, 3000, 5000, 8000, 12000];
            var attemptIdx = 0;

            function recomputeDmPinnedBadge(readStore, channelStore, privStore) {
                try {
                    if (!readStore) return;
                    var seenIds = Object.create(null);
                    var total = 0;
                    var dmIds = (privStore && privStore.getPrivateChannelIds) ? (privStore.getPrivateChannelIds() || []) : [];
                    var i;
                    for (i = 0; i < dmIds.length; i++) {
                        var did = String(dmIds[i]);
                        if (seenIds[did]) continue;
                        seenIds[did] = true;
                        var m1 = readStore.getMentionCount ? Number(readStore.getMentionCount(did) || 0) : 0;
                        var u1 = readStore.getUnreadCount ? Number(readStore.getUnreadCount(did) || 0) : 0;
                        total += (m1 > 0 ? m1 : (u1 > 0 ? u1 : 0));
                    }
                    var pinned = bootConfig.pinnedChannelIds || [];
                    for (i = 0; i < pinned.length; i++) {
                        var pid = String(pinned[i]);
                        if (!pid || seenIds[pid]) continue;
                        seenIds[pid] = true;
                        var m2 = readStore.getMentionCount ? Number(readStore.getMentionCount(pid) || 0) : 0;
                        var u2 = readStore.getUnreadCount ? Number(readStore.getUnreadCount(pid) || 0) : 0;
                        total += (m2 > 0 ? m2 : (u2 > 0 ? u2 : 0));
                    }
                    ctx.postToNative({
                        type: "flux_unread",
                        count: total,
                        hasDot: total > 0
                    });
                } catch (_e) {}
            }

            var attach = function () {
                if (fluxSubscribed) return;
                var dispatcher = ctx.findStore("FluxDispatcher");
                var userStore = ctx.findStore("UserStore");
                var channelStore = ctx.findStore("ChannelStore");
                var readStore = ctx.findStore("ReadStateStore");
                var privStore = ctx.findStore("PrivateChannelSortStore");
                var settingsStore = ctx.findStore("UserGuildSettingsStore");
                if (!dispatcher || typeof dispatcher.subscribe !== "function") {
                    ctx.setStat("WAITING", 0, "Đang tìm FluxDispatcher (dùng dự phòng DM/ghim)");
                    if (attemptIdx < retryDelays.length) {
                        var tid = setTimeout(attach, retryDelays[attemptIdx++]);
                        fluxRetryTimers.push(tid);
                    }
                    return;
                }

                onFluxMsg = function (ev) {
                    try {
                        var msg = ev && ev.message;
                        if (!msg) return;
                        var chId = String(msg.channel_id || (ev && ev.channelId) || "");
                        if (!chId) return;
                        var me = (userStore && userStore.getCurrentUser) ? userStore.getCurrentUser() : null;
                        if (me && msg.author && String(msg.author.id) === String(me.id)) return;

                        var ch = (channelStore && channelStore.getChannel) ? channelStore.getChannel(chId) : null;
                        var guildId = String((ev && ev.guildId) || msg.guild_id || (ch && ch.guild_id) || "");
                        var pathStr = "/channels/" + (guildId || "@me") + "/" + chId;
                        var check = isAllowedDmOrPinned(chId, guildId, ch, pathStr);
                        // Strict filter: drop ALL non-DM, non-pinned server messages!
                        if (!check.allowed) return;

                        // Respect muted status if available (pinned channels still notify)
                        if (!check.isPinned && settingsStore && typeof settingsStore.isChannelMuted === "function") {
                            try {
                                if (settingsStore.isChannelMuted(guildId || null, chId)) return;
                            } catch (_eM) {}
                        }

                        eventsSeen += 1;
                        diagnostics.notificationEvents += 1;
                        diagnostics.lastNotificationAt = Date.now();
                        diagnostics.lastNotificationSource = "flux";
                        ctx.setStat("ACTIVE", eventsSeen, "Đã nhận " + eventsSeen + " tin DM/kênh ghim");

                        var sender = (msg.author && (msg.author.global_name || msg.author.username)) || (ch && ch.name) || "Discord";
                        var hasAttach = (msg.attachments && msg.attachments.length > 0) || (msg.stickers && msg.stickers.length > 0) || (msg.embeds && msg.embeds.length > 0);
                        var body = String(msg.content || "").trim() || (hasAttach ? "[Ảnh / Tệp đính kèm]" : "Tin nhắn mới");
                        var mentioned = !!(me && Array.isArray(msg.mentions) && msg.mentions.some(function (u) { return String(u.id) === String(me.id); }));
                        var curPathMatch = String(location.pathname || "").match(/^\/channels\/(?:@me|\d+)\/(\d+)/);
                        var viewingThisChannel = !!(curPathMatch && curPathMatch[1] === chId);
                        var avatarUrl = (msg.author && msg.author.id && msg.author.avatar)
                            ? ("https://cdn.discordapp.com/avatars/" + msg.author.id + "/" + msg.author.avatar + ".png?size=64")
                            : "";

                        if (isBubbleCollapsed || !viewingThisChannel) {
                            if (window.__cbNoteRealMsgNotif) window.__cbNoteRealMsgNotif();
                            ctx.postToNative({
                                type: "incoming_message_notification",
                                source: "flux",
                                channelId: chId,
                                guildId: guildId || "@me",
                                channelName: (ch && ch.name) ? String(ch.name) : "",
                                messageId: String(msg.id || ""),
                                authorName: sender,
                                avatarUrl: avatarUrl,
                                content: body.slice(0, 180),
                                path: pathStr,
                                isDm: check.isDm,
                                isPinned: check.isPinned,
                                isMention: mentioned
                            });
                        }
                        recomputeDmPinnedBadge(readStore, channelStore, privStore);
                        if (mentioned && bootConfig.enabledPlugins["HapticBridge"]) {
                            ctx.postToNative({ type: "haptic", kind: "mention" });
                        }
                    } catch (_e) {}
                };

                onFluxAck = function (ev) {
                    try {
                        recomputeDmPinnedBadge(readStore, channelStore, privStore);
                    } catch (_e) {}
                };

                onFluxChannelSelect = function () {
                    onSpaNavigation();
                };

                dispatcher.subscribe("MESSAGE_CREATE", onFluxMsg);
                dispatcher.subscribe("MESSAGE_ACK", onFluxAck);
                dispatcher.subscribe("CHANNEL_SELECT", onFluxChannelSelect);
                activeDispatcherRef = dispatcher;
                fluxSubscribed = true;
                ctx.setStat("ACTIVE", eventsSeen, "Đã gắn FluxDispatcher (lọc DM & kênh ghim)");
                recomputeDmPinnedBadge(readStore, channelStore, privStore);
            };
            attach();
        },
        onUnmount: function () {
            for (var ti = 0; ti < fluxRetryTimers.length; ti++) clearTimeout(fluxRetryTimers[ti]);
            fluxRetryTimers = [];
            if (fluxSubscribed && activeDispatcherRef) {
                try {
                    if (onFluxMsg) activeDispatcherRef.unsubscribe("MESSAGE_CREATE", onFluxMsg);
                    if (onFluxAck) activeDispatcherRef.unsubscribe("MESSAGE_ACK", onFluxAck);
                    if (onFluxChannelSelect) activeDispatcherRef.unsubscribe("CHANNEL_SELECT", onFluxChannelSelect);
                } catch (_e) {}
            }
            fluxSubscribed = false;
            activeDispatcherRef = null;
            onFluxMsg = null;
            onFluxAck = null;
            onFluxChannelSelect = null;
        }
    });

    // 13. NativeMarkAsRead (default ON)
    var scrollBtnBoundScroller = null;
    var scrollBtnHandler = null;
    registerPlugin({
        id: "NativeMarkAsRead",
        name: "Nút đánh dấu đã đọc nhanh",
        description: "Đánh dấu đã đọc kênh đang mở chỉ với 1 chạm từ thanh Native.",
        category: "utility",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Sẵn sàng đánh dấu đã đọc");
            window.__cbMarkCurrentRead = function () {
                try {
                    var btn = document.querySelector('[aria-label*="Mark As Read" i], [aria-label*="Mark as read" i], button[class*="markAsRead_"]');
                    if (btn) {
                        btn.click();
                        ctx.bumpHit("Đã bấm nút Đánh dấu đã đọc");
                        return true;
                    }
                    var sc = ctx.query("scroller");
                    if (sc) sc.scrollTop = sc.scrollHeight;
                    var dispatcher = ctx.findStore("FluxDispatcher");
                    var m = (location.pathname || "").match(/^\/channels\/(@me|\d+)\/(\d+)/);
                    if (dispatcher && m && typeof dispatcher.dispatch === "function") {
                        dispatcher.dispatch({ type: "CHANNEL_ACK", channelId: m[2] });
                        ctx.bumpHit("Đã gửi CHANNEL_ACK");
                        return true;
                    }
                } catch (err) {
                    ctx.recordError(err);
                }
                return false;
            };

            ctx.registerSlot("chat-toolbar", "quick-scroll-bottom", function () {
                var btn = document.createElement("button");
                btn.type = "button";
                btn.className = "cb-slot-scroll-btn";
                btn.textContent = "MỚI NHẤT";
                btn.addEventListener("click", function () {
                    var sc = ctx.query("scroller");
                    if (sc) sc.scrollTop = sc.scrollHeight;
                });
                return btn;
            });

            ctx.addDomPass(function () {
                var sc = ctx.query("scroller");
                var btn = document.querySelector('[data-cb-slot="chat-toolbar:quick-scroll-bottom"]');
                if (!sc || !btn) return;
                if (scrollBtnBoundScroller !== sc) {
                    if (scrollBtnBoundScroller && scrollBtnHandler) {
                        scrollBtnBoundScroller.removeEventListener("scroll", scrollBtnHandler);
                    }
                    scrollBtnBoundScroller = sc;
                    scrollBtnHandler = function () {
                        var b = document.querySelector('[data-cb-slot="chat-toolbar:quick-scroll-bottom"]');
                        if (!b) return;
                        var gap = sc.scrollHeight - sc.scrollTop - sc.clientHeight;
                        if (gap > 160) b.classList.add("cb-visible");
                        else b.classList.remove("cb-visible");
                    };
                    sc.addEventListener("scroll", scrollBtnHandler, { passive: true });
                }
                scrollBtnHandler();
            });
        },
        onUnmount: function () {
            if (scrollBtnBoundScroller && scrollBtnHandler) {
                scrollBtnBoundScroller.removeEventListener("scroll", scrollBtnHandler);
            }
            scrollBtnBoundScroller = null;
            scrollBtnHandler = null;
            try { delete window.__cbMarkCurrentRead; } catch (_e) {}
            unregisterSlot("chat-toolbar", "quick-scroll-bottom");
        }
    });

    // 14. HapticBridge (default ON)
    var copyListenerRef = null;
    registerPlugin({
        id: "HapticBridge",
        name: "Rung phản hồi thông minh",
        description: "Rung nhẹ Native khi sao chép tin nhắn, bấm thao tác nhanh hoặc có nhắc tên.",
        category: "utility",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Đang nghe thao tác sao chép/nhắc tên");
            if (!copyListenerRef) {
                copyListenerRef = function () {
                    ctx.bumpHit("Đã rung phản hồi");
                    ctx.postToNative({ type: "haptic", kind: "tick" });
                };
                document.addEventListener("copy", copyListenerRef, true);
            }
        },
        onUnmount: function () {
            if (copyListenerRef) {
                document.removeEventListener("copy", copyListenerRef, true);
                copyListenerRef = null;
            }
        }
    });

    // 15. ContextAwareAutoProfile (default ON)
    registerPlugin({
        id: "ContextAwareAutoProfile",
        name: "Tự đổi chế độ theo hướng xoay",
        description: "Tự bật giao diện nhẹ khi xoay ngang chơi game và trả lại khi xoay dọc.",
        category: "system",
        defaultEnabled: true,
        onMount: function (ctx) {
            var syncOrient = function () {
                var isLand = window.innerWidth > window.innerHeight;
                bootConfig.isLandscape = isLand;
                if (document.documentElement) {
                    document.documentElement.setAttribute("data-cb-orientation", isLand ? "landscape" : "portrait");
                }
                ctx.setStat("ACTIVE", isLand ? 1 : 0, isLand ? "Đang ở chế độ ngang" : "Đang ở chế độ dọc");
            };
            syncOrient();
            ctx.addDomPass(syncOrient);
        }
    });

    function buildDiagnostics() {
        checkSelectorHealth();
        refreshActivePluginsDiag();
        refreshSlotsDiag();
        refreshStoresDiag();
        var domCount = 0;
        try { domCount = document.getElementsByTagName("*").length; } catch (_e) {}
        var now = (window.performance && performance.now) ? performance.now() : Date.now();
        if (!diagnostics.bootTimeMs) {
            diagnostics.bootTimeMs = Math.max(0, Math.round(now - BOOT_START_MS));
        }
        diagnostics.domNodes = domCount;
        return {
            coreBooted: true,
            bootErrors: window.__FLOATCORD_BOOT_ERRORS__ || [],
            notifPolyfillReady: !!(window.Notification && window.Notification.permission === "granted"),
            fluxReady: !!fluxSubscribed,
            domObserverReady: !!(window.__cbIsDomObserverReady && window.__cbIsDomObserverReady()),
            realtimeMode: fluxSubscribed ? "flux" : ((window.__cbIsDomObserverReady && window.__cbIsDomObserverReady()) ? "dom_observer" : "none"),
            schemaVersion: diagnostics.schemaVersion,
            otaRulesVersion: diagnostics.otaRulesVersion,
            safeMode: diagnostics.safeMode,
            patcherEnabled: diagnostics.patcherEnabled,
            cspMode: diagnostics.cspMode,
            bootTimeMs: diagnostics.bootTimeMs,
            domNodes: diagnostics.domNodes,
            hookedChunks: diagnostics.hookedChunks,
            seenModules: diagnostics.seenModules,
            storesFound: diagnostics.storesFound.slice(),
            telemetryBlocked: diagnostics.telemetryBlocked,
            pluginStatus: diagnostics.pluginStatus,
            pluginStats: pluginStats,
            activePlugins: diagnostics.activePlugins.slice(),
            autoDisabledPlugins: diagnostics.autoDisabledPlugins.slice(),
            mountedSlots: diagnostics.mountedSlots.slice(),
            selectorHealth: diagnostics.selectorHealth,
            errorCount: diagnostics.errorCount,
            recentErrors: diagnostics.recentErrors.slice()
        };
    }

    // Real runtime verification probe (zero placebo — fetches wallpaper & inspects computed styles!)
    function verifyState(reqId) {
        function styleOf(sel) {
            var el = null;
            try { el = document.querySelector(sel); } catch (_e) {}
            if (!el) return null;
            var cs = getComputedStyle(el);
            return {
                bgColor: cs.backgroundColor,
                hasBgImage: !!(cs.backgroundImage && cs.backgroundImage !== "none")
            };
        }
        var rootCs = getComputedStyle(document.documentElement);
        var msgEl = document.querySelector('[class*="messageContent_"]');
        var s = bootConfig.pluginSettings || {};
        var wallUrl = s.chatWallpaperUrl || "";
        var wallEnabled = !bootConfig.safeMode && !!(bootConfig.enabledPlugins && bootConfig.enabledPlugins.CustomChatWallpaper);
        var report = {
            schemaVersion: SCHEMA_VERSION,
            safeMode: !!bootConfig.safeMode,
            pattern: (bootConfig.tokens && bootConfig.tokens.pattern) || "NONE",
            wallEnabled: wallEnabled,
            wallUrl: wallUrl,
            wallFetchStatus: wallUrl ? "pending" : "none",
            wallBytes: 0,
            bgBaseLowerVar: rootCs.getPropertyValue("--background-base-lower").trim(),
            bgPrimaryVar: rootCs.getPropertyValue("--background-primary").trim(),
            fcCanvasVar: rootCs.getPropertyValue("--fc-canvas").trim(),
            body: styleOf("body"),
            chat: styleOf('[class*="chat_"]'),
            chatContent: styleOf('[class*="chatContent_"]'),
            messagesWrapper: styleOf('[class*="messagesWrapper_"]'),
            scroller: styleOf('[class*="messagesWrapper_"] [class*="scroller_"]'),
            form: styleOf('[class*="chat_"] [class*="form_"]'),
            fontFamily: msgEl ? getComputedStyle(msgEl).fontFamily : "",
            jsHeapMb: (window.performance && performance.memory && performance.memory.usedJSHeapSize)
                ? Math.round(performance.memory.usedJSHeapSize / 1048576) : -1,
            layer3Present: !!document.getElementById("fc-layer-3-layout"),
            layer4Present: !!document.getElementById("fc-layer-4-plugins"),
            blockedWallByChild: false
        };
        if (wallEnabled && wallUrl) {
            var mw = report.messagesWrapper;
            var sc = report.scroller;
            var cc = report.chatContent;
            var isOpaque = function (o) {
                return !!(o && o.bgColor && o.bgColor !== "rgba(0, 0, 0, 0)" && o.bgColor !== "transparent");
            };
            report.blockedWallByChild = isOpaque(cc) || isOpaque(mw) || isOpaque(sc);
        }
        var emit = function () {
            bridgePost({ type: "core_verify", reqId: String(reqId || ""), report: report });
        };
        if (wallUrl && window.fetch) {
            window.fetch(wallUrl).then(function (res) {
                report.wallFetchStatus = res.ok ? ("HTTP " + res.status) : ("FAIL HTTP " + res.status);
                return res.ok ? res.blob() : null;
            }).then(function (blob) {
                report.wallBytes = blob ? blob.size : 0;
                emit();
            }).catch(function (err) {
                report.wallFetchStatus = "ERROR: " + String(err || "fetch");
                emit();
            });
        } else {
            emit();
        }
    }

    // ---- Expose Unified Global Core (FloatCord primary + legacy CordBubble alias) ----
    var coreApi = {
        schemaVersion: SCHEMA_VERSION,
        registerPlugin: registerPlugin,
        selectors: SELECTORS,
        query: queryFirst,
        queryAll: queryAll,
        net: {
            addFetchInterceptor: addFetchInterceptor,
            removeFetchInterceptor: removeFetchInterceptor
        },
        styles: {
            layers: LAYER_ORDER.slice(),
            setLayer: setStyleLayer,
            setCompactCss: setCompactCss,
            setPluginExtraCss: setPluginExtraCss
        },
        setOrientation: setOrientation,
        setBubbleCollapsed: function (c) { isBubbleCollapsed = !!c; },
        isBubbleCollapsed: function () { return !!isBubbleCollapsed; },
        isFluxReady: function () { return !!fluxSubscribed; },
        isAllowedDmOrPinned: isAllowedDmOrPinned,
        onChannelSelect: onSpaNavigation,
        dismissActiveOverlay: dismissActiveOverlay,
        triggerSend: triggerComposerSend,
        syncSendButtonState: syncSendButtonState,
        __booted: false,
        startInspector: startInspector,
        verifyState: verifyState,
        reportUserScriptError: function (msg) { recordError("userscript", msg); },
        webpack: {
            findModule: findModule,
            findByProps: findByProps,
            findStore: findStore,
            hookExport: hookExport
        },
        plugins: {
            register: registerPlugin,
            enable: enablePlugin,
            disable: disablePlugin,
            list: function () {
                return pluginOrder.map(function (id) {
                    var p = plugins[id];
                    return { id: p.id, name: p.name, category: p.category, enabled: !!pluginActive[id], status: diagnostics.pluginStatus[id] || "missed", stat: pluginStats[id] || null };
                });
            }
        },
        slots: {
            register: registerSlot,
            unregister: unregisterSlot,
            remount: scheduleDomPass
        },
        applyRemoteRules: applyRemoteRules,
        setFrozen: setFrozen,
        applyConfig: applyConfig,
        getConfig: function () { return bootConfig; },
        enterSafeMode: enterSafeMode,
        diagnostics: diagnostics,
        getDiagnosticsJson: function () {
            return JSON.stringify(buildDiagnostics());
        }
    };
    window.__FloatCordCore = coreApi;
    window.__CordBubbleCore = coreApi;
    window.__fcDismissActiveOverlay = dismissActiveOverlay;

    // Boot early at DocumentStart — every step strictly isolated so NO single failure breaks core!
    try {
        if (bootConfig.patcherEnabled && !bootConfig.safeMode) {
            installChunkInterceptor();
        }
    } catch (e) { recordBootError("chunkInit", e); }
    try { rebuildTokensLayer(); } catch (e) { recordBootError("tokensLayer", e); }
    try {
        if (window.__FC_PENDING_COMPACT_CSS__) {
            setCompactCss(window.__FC_PENDING_COMPACT_CSS__.enabled, window.__FC_PENDING_COMPACT_CSS__.text);
            delete window.__FC_PENDING_COMPACT_CSS__;
        } else {
            rebuildBaseLayer();
        }
    } catch (e) { recordBootError("baseLayer", e); }
    try {
        if (window.__FC_PENDING_DYNAMIC_CSS__) {
            setStyleLayer("fc-layer-3-layout", window.__FC_PENDING_DYNAMIC_CSS__.enabled, window.__FC_PENDING_DYNAMIC_CSS__.text);
            delete window.__FC_PENDING_DYNAMIC_CSS__;
        }
    } catch (e) { recordBootError("layoutLayer", e); }
    try {
        if (window.__FC_PENDING_BOOT_CONFIG__) {
            applyConfig(window.__FC_PENDING_BOOT_CONFIG__);
            delete window.__FC_PENDING_BOOT_CONFIG__;
        }
    } catch (e) { recordBootError("pendingCfg", e); }
    try { if (!bootConfig.safeMode) rebuildCustomCssLayer(); } catch (e) { recordBootError("customLayer", e); }
    coreApi.__booted = true;

    function onReady() {
        var now = (window.performance && performance.now) ? performance.now() : Date.now();
        diagnostics.bootTimeMs = Math.max(0, Math.round(now - BOOT_START_MS));
        if (!bootConfig.safeMode) {
            installSpaNavigationHooks();
            ensureMasterObserver();
            scheduleDomPass();
        }
        // Watchdog: verify Discord mounted cleanly after 18s (never false-positive on slow login pages)
        setTimeout(function () {
            var p = location.pathname || "";
            if (p.indexOf("/channels") === 0) {
                var mounted = !!document.getElementById("app-mount") && document.getElementById("app-mount").children.length > 0;
                if (!mounted) {
                    bridgePost({ type: "core_diag", reason: "watchdog_unmounted", diagnostics: buildDiagnostics() });
                }
            }
        }, 18000);
    }

    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", onReady, { once: true });
    } else {
        onReady();
    }
})();
