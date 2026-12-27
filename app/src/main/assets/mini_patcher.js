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

    if (window.__cordBubbleCoreInstalled && window.__FloatCordCore) {
        var nextCfg = window.__FLOATCORD_BOOT_CONFIG__ || window.__CORDBUBBLE_BOOT_CONFIG__;
        if (nextCfg) {
            try { window.__FloatCordCore.applyConfig(nextCfg); } catch (_e) {}
        }
        return;
    }
    window.__cordBubbleCoreInstalled = true;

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
        "ContextAwareAutoProfile": true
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
        messageActions: ['[class*="buttonContainer_"] [class*="buttonsInner_"]', '[aria-label="Message Actions"]'],
        autocomplete: ['[class*="autocomplete_"]', '[class*="autocompleteInner_"]'],
        headerBar: ['[class*="chat_"] > section[class*="title_"]', 'header[class*="mobileHeader_"]', '[class*="headerBar_"][role="banner"]']
    };

    var bootConfig = mergeBootConfig({
        schemaVersion: SCHEMA_VERSION,
        safeMode: false,
        patcherEnabled: true,
        isLandscape: false,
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

    // ---- Central Selector Registry (+ OTA Rules merge) ----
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

    // ---- Diagnostics & Fail-Safe Watchdog ----
    var diagnostics = {
        schemaVersion: SCHEMA_VERSION,
        otaRulesVersion: otaRulesVersion,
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
        activePlugins: [],
        autoDisabledPlugins: [],
        mountedSlots: [],
        selectorHealth: {},
        errorCount: 0,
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
        diagnostics.errorCount += 1;
        diagnostics.recentErrors.push({
            t: Date.now(),
            src: String(source || "core"),
            msg: String((err && (err.message || err)) || "unknown").slice(0, 140)
        });
        if (diagnostics.recentErrors.length > 14) diagnostics.recentErrors.shift();
        if (diagnostics.errorCount >= MAX_PLUGIN_ERRORS && !bootConfig.safeMode) {
            enterSafeMode("auto_error_threshold");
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
        ".cb-slot-scroll-btn{position:fixed;right:12px;bottom:74px;z-index:990;height:30px;padding:0 10px;border:1px solid #262626;border-radius:4px;background:#141414;color:#FAFAFA;font-size:10.5px;font-weight:700;letter-spacing:0.05em;cursor:pointer;display:none;align-items:center;}" +
        ".cb-slot-scroll-btn.cb-visible{display:flex;}" +
        ".cb-lite-embed{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:10px 12px;margin:4px 0;background:#141414;border:1px solid #262626;border-radius:8px;color:#FAFAFA;font-size:12px;cursor:pointer;}" +
        ".cb-lite-embed-meta{display:flex;flex-direction:column;min-width:0;}" +
        ".cb-lite-embed-host{color:#FAFAFA;font-weight:700;font-size:12px;}" +
        ".cb-lite-embed-hint{color:#A1A1AA;font-size:11px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}" +
        ".cb-lite-embed-btn{border:1px solid #FFFFFF;background:#FFFFFF;color:#0A0A0A;border-radius:4px;padding:4px 8px;font-size:10.5px;font-weight:700;flex-shrink:0;}" +
        ".cb-platform-badge{display:inline-flex;align-items:center;margin-left:4px;padding:1px 4px;border:1px solid #262626;border-radius:3px;background:#141414;color:#A1A1AA;font-size:9px;font-weight:700;line-height:1.1;vertical-align:middle;}";
    var compactCssEnabled = false;
    var compactCssText = "";

    function setStyleLayer(layerId, enabled, cssText) {
        var mapped = LEGACY_LAYER_MAP[layerId] || layerId;
        if (LAYER_ORDER.indexOf(mapped) < 0) return;
        layerTexts[mapped] = (enabled && cssText) ? String(cssText) : "";
        var root = document.head || document.documentElement;
        if (!root) return;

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
            "--fc-border:" + border + ";--fc-text:" + text + ";--fc-text-secondary:" + textSec + ";" +
            "--fc-accent:" + accent + ";--fc-radius:" + radius + ";--fc-font:" + fontVar + ";" +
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
        arr.push([["__cb_p_" + Date.now()], {}, function (req) {
            captureRequire(req);
        }]);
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
    var observerTimer = null;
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
        if (slotName === "message-input-bar") return queryFirst("composerForm") || queryFirst("composerBox");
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

    function runDomPass() {
        if (bootConfig.safeMode || isFrozen || !document.body) return;
        for (var key in slots) {
            var desc = slots[key];
            if (document.querySelector('[data-cb-slot="' + key + '"]')) continue;
            var host = resolveSlotHost(desc.slotName);
            if (!host) continue;
            try {
                var el = desc.renderFn(host);
                if (el) {
                    el.setAttribute("data-cb-slot", key);
                    host.appendChild(el);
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

    function ensureMasterObserver() {
        if (masterObserver || bootConfig.safeMode || isFrozen || !document.body) return;
        masterObserver = new MutationObserver(function () {
            if (!isFrozen && !bootConfig.safeMode) scheduleDomPass();
        });
        // Scoped to chat root when available; falls back to shallow document.body watch
        var rootTarget = queryFirst("messagesWrapper") || queryFirst("chatRoot") || document.body;
        masterObserver.observe(rootTarget, { childList: true, subtree: rootTarget !== document.body });
    }

    function setFrozen(frozen) {
        isFrozen = !!frozen;
        if (isFrozen) {
            if (observerTimer) { clearTimeout(observerTimer); observerTimer = null; }
            if (masterObserver) { masterObserver.disconnect(); masterObserver = null; }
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
        return true;
    }

    function enablePlugin(id) {
        var def = plugins[id];
        if (!def || pluginActive[id] || bootConfig.safeMode) return false;
        if (diagnostics.autoDisabledPlugins.indexOf(id) >= 0) return false;
        try {
            if (typeof def.onMount === "function") def.onMount(makePluginCtx(id));
            pluginActive[id] = true;
            diagnostics.pluginStatus[id] = "matched";
            rebuildPluginStyles();
            refreshActivePluginsDiag();
            return true;
        } catch (err) {
            diagnostics.pluginStatus[id] = "error";
            diagnostics.autoDisabledPlugins.push(id);
            recordError("mount:" + id, err);
            return false;
        }
    }

    function disablePlugin(id) {
        var def = plugins[id];
        if (!def || !pluginActive[id]) {
            diagnostics.pluginStatus[id] = "off";
            return false;
        }
        try {
            if (typeof def.onUnmount === "function") def.onUnmount();
        } catch (err) {
            recordError("unmount:" + id, err);
        }
        removeDomSubscriber(id);
        pluginActive[id] = false;
        diagnostics.pluginStatus[id] = "off";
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
            '[class*="avatarDecoration_"],[class*="profileEffects_"],[class*="nameplate_"],' +
            '[class*="confetti_"],[class*="reactionInner_"] [class*="burstGlow_"],' +
            '[class*="effect_"][class*="background_"],[class*="banner_"] video{display:none !important;}' +
            '*,*::before,*::after{backdrop-filter:none !important;-webkit-backdrop-filter:none !important;box-shadow:none !important;text-shadow:none !important;}'
    });

    // 2. ZeroClutterUI (default ON)
    registerPlugin({
        id: "ZeroClutterUI",
        name: "Ẩn nút Nitro và quảng cáo",
        description: "Ẩn Gift Nitro, Nitro Shop, Quests, Merch, gợi ý nâng cấp và Active Now.",
        category: "performance",
        defaultEnabled: true,
        styles:
            '[aria-label="Send a gift"],button[aria-label*="gift" i],' +
            'a[href="/store"],a[href="/shop"],a[href="/quest-home"],' +
            '[class*="nowPlayingColumn_"],[class*="upsellBanner_"],' +
            '[class*="nitroUpsell_"],[class*="premiumBanner_"],' +
            '[class*="shopButton_"]{display:none !important;}'
    });

    // 3. SmartMediaDownscaler (default ON)
    registerPlugin({
        id: "SmartMediaDownscaler",
        name: "Thu nhỏ ảnh đại diện & biểu cảm",
        description: "Ép avatar/emoji trong khung chat về .webp tĩnh ?size=64, giữ ảnh gốc khi mở xem full.",
        category: "performance",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.addDomPass(function () {
                var imgs = document.querySelectorAll(
                    '[class*="messagesWrapper_"] img[src*="cdn.discordapp.com/avatars/"],' +
                    '[class*="messagesWrapper_"] img[src*="cdn.discordapp.com/emojis/"],' +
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
                }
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
            ctx.addDomPass(function () {
                var vids = document.querySelectorAll('[class*="messagesWrapper_"] video');
                for (var i = 0; i < vids.length; i++) {
                    var v = vids[i];
                    if (v.dataset.cbPausedInit === "1") continue;
                    v.removeAttribute("autoplay");
                    v.preload = "none";
                    try { v.pause(); } catch (_e) {}
                    v.dataset.cbPausedInit = "1";
                }
            });
            if (!mediaClickRef) {
                mediaClickRef = function (ev) {
                    var target = ev.target;
                    if (target && target.tagName === "VIDEO" && target.closest('[class*="messagesWrapper_"]')) {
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

    // 6. NoClientTelemetry (default ON)
    var origFetch = null;
    var origBeacon = null;
    registerPlugin({
        id: "NoClientTelemetry",
        name: "Chặn gửi dữ liệu đo lường",
        description: "Vô hiệu hóa tracking/analytics phía client (/science, /track, sentry.io).",
        category: "performance",
        defaultEnabled: true,
        onMount: function () {
            if (window.fetch && !origFetch) {
                origFetch = window.fetch.bind(window);
                window.fetch = function (input, init) {
                    var url = (typeof input === "string") ? input : (input && input.url ? input.url : "");
                    if (!bootConfig.safeMode && isTelemetryUrl(url)) {
                        diagnostics.telemetryBlocked += 1;
                        return Promise.resolve(new Response("", { status: 204, statusText: "No Content" }));
                    }
                    return origFetch(input, init);
                };
            }
            if (navigator && typeof navigator.sendBeacon === "function" && !origBeacon) {
                origBeacon = navigator.sendBeacon.bind(navigator);
                navigator.sendBeacon = function (url, data) {
                    if (!bootConfig.safeMode && isTelemetryUrl(url)) {
                        diagnostics.telemetryBlocked += 1;
                        return true;
                    }
                    return origBeacon(url, data);
                };
            }
        },
        onUnmount: function () {
            if (origFetch) { window.fetch = origFetch; origFetch = null; }
            if (origBeacon && navigator) { navigator.sendBeacon = origBeacon; origBeacon = null; }
        }
    });

    // --- Group 2: Zalo/Vencord UI via Flux Stores ---

    // 7. TrueBubbleLayout (default OFF)
    registerPlugin({
        id: "TrueBubbleLayout",
        name: "Tin nhắn bong bóng kiểu Zalo",
        description: "Đọc UserStore đẩy tin của mình sang phải, tin người khác sang trái.",
        category: "ui",
        defaultEnabled: false,
        styles:
            '[data-cb-self="true"] [class*="contents_"],' +
            '[data-cb-self="false"] [class*="contents_"]{display:flex !important;flex-direction:column !important;}' +
            '[data-cb-self="true"] [class*="messageContent_"]{align-self:flex-end !important;background:#1E293B !important;border:1px solid #334155 !important;border-radius:10px 10px 3px 10px !important;padding:6px 10px !important;max-width:84% !important;margin-left:auto !important;}' +
            '[data-cb-self="false"] [class*="messageContent_"]{align-self:flex-start !important;background:#141414 !important;border:1px solid #262626 !important;border-radius:10px 10px 10px 3px !important;padding:6px 10px !important;max-width:84% !important;}' +
            '[data-cb-self="true"] [class*="header_"]{text-align:right !important;margin-left:auto !important;}',
        onMount: function (ctx) {
            var lastAuthorSelf = false;
            ctx.addDomPass(function () {
                var userStore = ctx.findStore("UserStore");
                var me = null;
                try { me = userStore && userStore.getCurrentUser ? userStore.getCurrentUser() : null; } catch (_e) {}
                var myName = me ? (me.globalName || me.username || "") : "";
                var myId = me ? String(me.id || "") : "";
                if (!myName && !myId) return;

                var items = ctx.queryAll("messageItem");
                for (var i = 0; i < items.length; i++) {
                    var el = items[i];
                    var authorEl = el.querySelector('[class*="username_"]');
                    if (authorEl) {
                        var txt = (authorEl.textContent || "").trim();
                        var authorImg = el.querySelector('img[src*="/avatars/"]');
                        var imgMatch = !!(myId && authorImg && (authorImg.src || "").indexOf("/avatars/" + myId + "/") >= 0);
                        lastAuthorSelf = imgMatch || (!!myName && txt === myName);
                    }
                    el.setAttribute("data-cb-self", lastAuthorSelf ? "true" : "false");
                }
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
        onMount: function () {
            if (document.documentElement) {
                document.documentElement.setAttribute("data-cb-orientation", bootConfig.isLandscape ? "landscape" : "portrait");
            }
        },
        onConfigChange: function (cfg) {
            if (document.documentElement) {
                document.documentElement.setAttribute("data-cb-orientation", cfg.isLandscape ? "landscape" : "portrait");
            }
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
                for (var j = 0; j < replies.length; j++) {
                    var r = replies[j];
                    var rKey = (r.textContent || "").trim().replace(/^@/, "");
                    if (rKey && colorMap[rKey] && (!r.style || !r.style.color)) {
                        r.style.color = colorMap[rKey];
                    }
                }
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
            ctx.addDomPass(function () {
                var presenceStore = ctx.findStore("PresenceStore");
                if (!presenceStore || typeof presenceStore.getClientStatus !== "function") return;
                var headers = ctx.queryAll("messageHeader");
                for (var i = 0; i < headers.length; i++) {
                    var h = headers[i];
                    if (h.querySelector(".cb-platform-badge")) continue;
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
                }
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
                        return true;
                    }
                } catch (err) {
                    ctx.recordError(err);
                }
                return false;
            };
        },
        onUnmount: function () {
            try { delete window.__cbFluxNavigate; } catch (_e) {}
        }
    });

    // 12. RealtimeDispatcherBridge (default ON)
    var fluxSubscribed = false;
    var activeDispatcherRef = null;
    var onFluxMsg = null;
    var onFluxAck = null;

    registerPlugin({
        id: "RealtimeDispatcherBridge",
        name: "Đồng bộ tin mới trực tiếp",
        description: "Nghe FluxDispatcher (MESSAGE_CREATE, MESSAGE_ACK) + ReadStateStore.",
        category: "system",
        defaultEnabled: true,
        onMount: function (ctx) {
            var attach = function () {
                if (fluxSubscribed) return;
                var dispatcher = ctx.findStore("FluxDispatcher");
                var userStore = ctx.findStore("UserStore");
                var channelStore = ctx.findStore("ChannelStore");
                var readStore = ctx.findStore("ReadStateStore");
                if (!dispatcher || typeof dispatcher.subscribe !== "function") return;

                onFluxMsg = function (ev) {
                    try {
                        var msg = ev && ev.message;
                        if (!msg || !msg.channel_id) return;
                        var me = (userStore && userStore.getCurrentUser) ? userStore.getCurrentUser() : null;
                        if (me && msg.author && String(msg.author.id) === String(me.id)) return;
                        var ch = (channelStore && channelStore.getChannel) ? channelStore.getChannel(msg.channel_id) : null;
                        var guildId = (ch && ch.guild_id) ? String(ch.guild_id) : "@me";
                        var sender = (msg.author && (msg.author.global_name || msg.author.username)) || (ch && ch.name) || "Discord";
                        var body = String(msg.content || "").trim() || (msg.attachments && msg.attachments.length ? "Đã gửi tệp đính kèm" : "Tin nhắn mới");
                        var unread = (readStore && readStore.getUnreadCount) ? Number(readStore.getUnreadCount(msg.channel_id) || 0) : 0;
                        var mentioned = !!(me && Array.isArray(msg.mentions) && msg.mentions.some(function (u) { return String(u.id) === String(me.id); }));
                        ctx.postToNative({
                            type: "flux_message",
                            channelId: String(msg.channel_id),
                            path: "/channels/" + guildId + "/" + String(msg.channel_id),
                            title: sender,
                            body: body.slice(0, 180),
                            unread: unread,
                            mentioned: mentioned
                        });
                        if (mentioned && bootConfig.enabledPlugins["HapticBridge"]) {
                            ctx.postToNative({ type: "haptic", kind: "mention" });
                        }
                    } catch (_e) {}
                };

                onFluxAck = function (ev) {
                    try {
                        var chId = ev && ev.channelId;
                        var totalUnread = 0;
                        if (readStore && typeof readStore.getTotalMentionCount === "function") {
                            totalUnread = Number(readStore.getTotalMentionCount() || 0);
                        }
                        ctx.postToNative({
                            type: "flux_unread",
                            channelId: chId ? String(chId) : "",
                            count: totalUnread,
                            hasDot: totalUnread > 0
                        });
                    } catch (_e) {}
                };

                dispatcher.subscribe("MESSAGE_CREATE", onFluxMsg);
                dispatcher.subscribe("MESSAGE_ACK", onFluxAck);
                activeDispatcherRef = dispatcher;
                fluxSubscribed = true;
            };
            attach();
            // Retry lazily when chunks settle
            if (!fluxSubscribed) {
                setTimeout(attach, 4000);
                setTimeout(attach, 10000);
            }
        },
        onUnmount: function () {
            if (fluxSubscribed && activeDispatcherRef) {
                try {
                    if (onFluxMsg) activeDispatcherRef.unsubscribe("MESSAGE_CREATE", onFluxMsg);
                    if (onFluxAck) activeDispatcherRef.unsubscribe("MESSAGE_ACK", onFluxAck);
                } catch (_e) {}
            }
            fluxSubscribed = false;
            activeDispatcherRef = null;
            onFluxMsg = null;
            onFluxAck = null;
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
            window.__cbMarkCurrentRead = function () {
                try {
                    var btn = document.querySelector('[aria-label*="Mark As Read" i], [aria-label*="Mark as read" i], button[class*="markAsRead_"]');
                    if (btn) {
                        btn.click();
                        return true;
                    }
                    var sc = ctx.query("scroller");
                    if (sc) sc.scrollTop = sc.scrollHeight;
                    var dispatcher = ctx.findStore("FluxDispatcher");
                    var m = (location.pathname || "").match(/^\/channels\/(@me|\d+)\/(\d+)/);
                    if (dispatcher && m && typeof dispatcher.dispatch === "function") {
                        dispatcher.dispatch({ type: "CHANNEL_ACK", channelId: m[2] });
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
            if (!copyListenerRef) {
                copyListenerRef = function () {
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
            activePlugins: diagnostics.activePlugins.slice(),
            autoDisabledPlugins: diagnostics.autoDisabledPlugins.slice(),
            mountedSlots: diagnostics.mountedSlots.slice(),
            selectorHealth: diagnostics.selectorHealth,
            errorCount: diagnostics.errorCount,
            recentErrors: diagnostics.recentErrors.slice()
        };
    }

    // ---- Expose Unified Global Core (FloatCord primary + legacy CordBubble alias) ----
    var coreApi = {
        schemaVersion: SCHEMA_VERSION,
        registerPlugin: registerPlugin,
        selectors: SELECTORS,
        query: queryFirst,
        queryAll: queryAll,
        styles: {
            layers: LAYER_ORDER.slice(),
            setLayer: setStyleLayer,
            setCompactCss: setCompactCss,
            setPluginExtraCss: setPluginExtraCss
        },
        setOrientation: setOrientation,
        startInspector: startInspector,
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
                    return { id: p.id, name: p.name, category: p.category, enabled: !!pluginActive[id], status: diagnostics.pluginStatus[id] || "missed" };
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

    // Boot early at DocumentStart!
    if (bootConfig.patcherEnabled && !bootConfig.safeMode) {
        installChunkInterceptor();
    }
    rebuildTokensLayer();
    rebuildBaseLayer();
    if (!bootConfig.safeMode) rebuildCustomCssLayer();

    function onReady() {
        var now = (window.performance && performance.now) ? performance.now() : Date.now();
        diagnostics.bootTimeMs = Math.max(0, Math.round(now - BOOT_START_MS));
        if (!bootConfig.safeMode) {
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
