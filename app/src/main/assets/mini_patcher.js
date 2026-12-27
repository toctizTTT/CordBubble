(function () {
    "use strict";

    if (window.__cordBubbleCoreInstalled && window.__CordBubbleCore) {
        if (window.__CORDBUBBLE_BOOT_CONFIG__) {
            try { window.__CordBubbleCore.applyConfig(window.__CORDBUBBLE_BOOT_CONFIG__); } catch (_e) {}
        }
        return;
    }
    window.__cordBubbleCoreInstalled = true;

    var SCHEMA_VERSION = 2;
    var MAX_PLUGIN_ERRORS = 5;
    var STYLE_LAYER_ORDER = ["tokens", "base", "compact", "dynamic-ui", "plugin-overrides"];
    var STYLE_LAYER_IDS = {
        "tokens": "cordbubble-layer-tokens",
        "base": "cordbubble-layer-base",
        "compact": "cordbubble-compact-style",
        "dynamic-ui": "cordbubble-discord-ui",
        "plugin-overrides": "cordbubble-layer-plugins"
    };

    var defaultBoot = {
        schemaVersion: SCHEMA_VERSION,
        safeMode: false,
        patcherEnabled: true,
        telemetryBlockEnabled: true,
        plugins: {
            "no-telemetry": true,
            "gaming-motion-kill": true,
            "media-clamp": true,
            "clean-composer": true,
            "compact-header": true,
            "focus-chat": false,
            "hide-avatars": false,
            "quick-scroll-btn": true
        },
        tokens: {
            bg: "#313338",
            input: "#383A40",
            accent: "#E31B1B",
            textScale: 95,
            density: "balanced",
            radius: "8px"
        },
        ui: {
            focusChatOnly: false,
            hideDiscordHeader: true,
            hideMessageAvatars: false,
            compactMediaEmbeds: true,
            gamingLiteCss: true,
            syncInputAccent: true
        }
    };

    var bootConfig = mergeConfig(defaultBoot, window.__CORDBUBBLE_BOOT_CONFIG__ || {});

    function mergeConfig(base, incoming) {
        var out = {
            schemaVersion: Number(incoming.schemaVersion || base.schemaVersion || SCHEMA_VERSION),
            safeMode: typeof incoming.safeMode === "boolean" ? incoming.safeMode : base.safeMode,
            patcherEnabled: typeof incoming.patcherEnabled === "boolean" ? incoming.patcherEnabled : base.patcherEnabled,
            telemetryBlockEnabled: typeof incoming.telemetryBlockEnabled === "boolean" ? incoming.telemetryBlockEnabled : base.telemetryBlockEnabled,
            plugins: {},
            tokens: {},
            ui: {}
        };
        var k;
        for (k in base.plugins) out.plugins[k] = base.plugins[k];
        if (incoming.plugins) {
            for (k in incoming.plugins) out.plugins[k] = !!incoming.plugins[k];
        }
        for (k in base.tokens) out.tokens[k] = base.tokens[k];
        if (incoming.tokens) {
            for (k in incoming.tokens) out.tokens[k] = incoming.tokens[k];
        }
        for (k in base.ui) out.ui[k] = base.ui[k];
        if (incoming.ui) {
            for (k in incoming.ui) out.ui[k] = incoming.ui[k];
        }
        return out;
    }

    // ---- Diagnostics & Fail-Safe ----
    var diagnostics = {
        schemaVersion: SCHEMA_VERSION,
        safeMode: !!bootConfig.safeMode,
        patcherEnabled: !!bootConfig.patcherEnabled,
        cspMode: "export-wrapper",
        hookedChunks: 0,
        seenModules: 0,
        telemetryBlocked: 0,
        activePlugins: [],
        autoDisabledPlugins: [],
        mountedSlots: [],
        selectorHealth: {},
        errorCount: 0,
        recentErrors: []
    };

    function recordError(source, err) {
        var msg = String((err && (err.message || err)) || "unknown");
        diagnostics.errorCount += 1;
        diagnostics.recentErrors.push({
            t: Date.now(),
            src: String(source || "core"),
            msg: msg.slice(0, 140)
        });
        if (diagnostics.recentErrors.length > 12) {
            diagnostics.recentErrors.shift();
        }
        if (diagnostics.errorCount >= MAX_PLUGIN_ERRORS && !diagnostics.safeMode) {
            enterSafeMode("auto_error_threshold");
        }
    }

    function postCoreDiag(reason) {
        try {
            if (window.CordBubbleBridge && typeof window.CordBubbleBridge.postMessage === "function") {
                window.CordBubbleBridge.postMessage(JSON.stringify({
                    type: "core_diag",
                    reason: reason || "snapshot",
                    diagnostics: buildDiagnosticsSnapshot()
                }));
            }
        } catch (_e) {}
    }

    // ---- Layer 3: Selector Registry (Resilient to Rspack hash rotation) ----
    var SELECTORS = {
        guildsNav: ['[class*="base_"] > [class*="content_"] > nav[class*="guilds_"]', 'nav[aria-label*="Servers"]'],
        sidebar: ['[class*="base_"] > [class*="content_"] > [class*="sidebar_"]', '[class*="base_"] > [class*="content_"] > div > [class*="sidebar_"]'],
        membersWrap: ['[class*="chat_"] > [class*="content_"] > [class*="membersWrap_"]', '[class*="chat_"] [class*="membersWrap_"]'],
        chatRoot: ['[class*="chat_"]', 'main[aria-label]'],
        chatContent: ['[class*="chatContent_"]', '[class*="chat_"] main'],
        messagesWrapper: ['[class*="messagesWrapper_"]', '[role="log"]'],
        scroller: ['[class*="messagesWrapper_"] [class*="scroller_"]', '[data-list-id="chat-messages"]'],
        scrollerContent: ['[class*="scrollerContent_"]'],
        composerForm: ['form[class*="form_"]', '[class*="chatContent_"] form'],
        composerBox: ['[class*="channelTextArea_"]', '[class*="scrollableContainer_"]'],
        autocomplete: ['[class*="autocomplete_"]', '[class*="autocompleteInner_"]'],
        headerBar: ['[class*="chat_"] > section[class*="title_"]', 'header[class*="mobileHeader_"]', '[class*="headerBar_"][role="banner"]'],
        mediaWrapper: ['[class*="messagesWrapper_"] [class*="imageWrapper_"]', '[class*="messagesWrapper_"] [class*="mediaAttachmentsContainer_"]'],
        profileEffects: ['[class*="profileEffects_"]']
    };

    function querySelectorFirst(key) {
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

    function querySelectorAllKey(key) {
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
        for (var key in SELECTORS) {
            health[key] = !!querySelectorFirst(key);
        }
        diagnostics.selectorHealth = health;
        return health;
    }

    // ---- Layer 3: Deterministic 5-Tier Style Layering ----
    var styleLayerContents = {
        "tokens": "",
        "base": "",
        "compact": "",
        "dynamic-ui": "",
        "plugin-overrides": ""
    };

    function ensureStyleRoot() {
        return document.head || document.documentElement;
    }

    function applyStyleLayer(layerName, enabled, cssText) {
        if (!STYLE_LAYER_IDS[layerName]) return;
        styleLayerContents[layerName] = enabled && cssText ? String(cssText) : "";
        var root = ensureStyleRoot();
        if (!root) return;

        var id = STYLE_LAYER_IDS[layerName];
        var existing = document.getElementById(id);
        var text = styleLayerContents[layerName];

        if (!text) {
            if (existing && existing.parentNode) existing.parentNode.removeChild(existing);
            return;
        }
        if (!existing) {
            existing = document.createElement("style");
            existing.id = id;
            existing.setAttribute("data-cb-layer", layerName);
        }
        if (existing.textContent !== text) {
            existing.textContent = text;
        }

        // Maintain deterministic cascade order across all 5 tiers
        var idx = STYLE_LAYER_ORDER.indexOf(layerName);
        var nextAnchor = null;
        for (var j = idx + 1; j < STYLE_LAYER_ORDER.length; j++) {
            var nextEl = document.getElementById(STYLE_LAYER_IDS[STYLE_LAYER_ORDER[j]]);
            if (nextEl && nextEl.parentNode === root) {
                nextAnchor = nextEl;
                break;
            }
        }
        if (nextAnchor) {
            if (existing.nextSibling !== nextAnchor) {
                root.insertBefore(existing, nextAnchor);
            }
        } else if (existing.parentNode !== root) {
            root.appendChild(existing);
        }
    }

    function rebuildTokensLayer() {
        var t = bootConfig.tokens || {};
        var bg = String(t.bg || "#313338");
        var input = String(t.input || "#383A40");
        var accent = String(t.accent || "#E31B1B");
        var scale = Number(t.textScale || 95);
        var radius = String(t.radius || "8px");
        var css = ":root{" +
            "--cb-bg:" + bg + ";" +
            "--cb-input:" + input + ";" +
            "--cb-accent:" + accent + ";" +
            "--cb-text-scale:" + scale + "%;" +
            "--cb-radius:" + radius + ";" +
            "}";
        applyStyleLayer("tokens", !bootConfig.safeMode, css);
    }

    function rebuildBaseLayer() {
        var css =
            "html,body,#app-mount{overscroll-behavior:contain !important;}" +
            '[class*="chatContent_"],[class*="form_"],[class*="channelTextArea_"],[class*="scrollableContainer_"]{overflow:visible !important;}' +
            '[class*="autocomplete_"],[class*="autocompleteInner_"]{visibility:visible !important;opacity:1 !important;max-height:45vh !important;overflow-y:auto !important;z-index:1000 !important;}' +
            ".cb-slot-scroll-btn{position:fixed;right:14px;bottom:76px;z-index:990;height:32px;padding:0 10px;border:1px solid #262626;border-radius:4px;background:#141414;color:#FAFAFA;font-size:11px;font-weight:700;letter-spacing:0.04em;cursor:pointer;display:none;align-items:center;justify-content:center;}" +
            ".cb-slot-scroll-btn.cb-visible{display:flex;}";
        applyStyleLayer("base", !bootConfig.safeMode, css);
    }

    // ---- Layer 2: Mini Webpack/Rspack Chunk & Export Wrapper (100% CSP-safe, NO eval!) ----
    var moduleCache = null;
    var moduleCacheById = Object.create(null);
    var propSearchCache = Object.create(null);
    var exportHooks = [];
    var chunkHookInstalled = false;

    function isTelemetryUrl(urlStr) {
        if (!urlStr) return false;
        var s = String(urlStr).toLowerCase();
        return s.indexOf("/api/v9/science") >= 0 ||
            s.indexOf("/api/v10/science") >= 0 ||
            s.indexOf("/api/v9/track") >= 0 ||
            s.indexOf("/api/v10/track") >= 0 ||
            s.indexOf("sentry.io") >= 0;
    }

    function captureRequire(wpRequire) {
        if (!wpRequire || !wpRequire.c) return;
        moduleCache = wpRequire.c;
        var keys = Object.keys(moduleCache);
        diagnostics.seenModules = keys.length;
        runExportHooks();
    }

    function applyHookToExport(hook, exp) {
        if (!exp || (typeof exp !== "object" && typeof exp !== "function")) return;
        if (hook.appliedSet && hook.appliedSet.indexOf(exp) >= 0) return;
        for (var i = 0; i < hook.props.length; i++) {
            if (!(hook.props[i] in exp)) return;
        }
        try {
            hook.appliedSet.push(exp);
            hook.wrapper(exp);
        } catch (err) {
            recordError("hook:" + hook.id, err);
        }
    }

    function runExportHooks() {
        if (!moduleCache || exportHooks.length === 0 || bootConfig.safeMode || !bootConfig.patcherEnabled) return;
        var ids = Object.keys(moduleCache);
        diagnostics.seenModules = ids.length;
        for (var i = 0; i < ids.length; i++) {
            var mod = moduleCache[ids[i]];
            if (!mod || !mod.exports) continue;
            var exp = mod.exports;
            for (var h = 0; h < exportHooks.length; h++) {
                var hook = exportHooks[h];
                applyHookToExport(hook, exp);
                if (exp.default) applyHookToExport(hook, exp.default);
            }
        }
    }

    function hookWebpackChunkArray(arr) {
        if (!arr || typeof arr.push !== "function" || arr.__cbHooked) return arr;
        var origPush = arr.push.bind(arr);
        arr.__cbHooked = true;
        arr.push = function () {
            var res = origPush.apply(arr, arguments);
            if (!bootConfig.safeMode && bootConfig.patcherEnabled) {
                diagnostics.hookedChunks += 1;
                if (diagnostics.hookedChunks === 1 || diagnostics.hookedChunks % 12 === 0) {
                    try { probeWebpackRequire(arr); } catch (err) { recordError("chunk-probe", err); }
                }
            }
            return res;
        };
        return arr;
    }

    function probeWebpackRequire(arr) {
        if (!arr || !arr.__cbHooked || moduleCache) return;
        var probeId = "__cb_probe_" + Date.now();
        arr.push([[probeId], {}, function (req) {
            captureRequire(req);
        }]);
    }

    function installChunkInterceptor() {
        if (chunkHookInstalled) return;
        chunkHookInstalled = true;
        try {
            var currentVal = window.webpackChunkdiscord_app;
            if (Array.isArray(currentVal)) {
                hookWebpackChunkArray(currentVal);
            }
            Object.defineProperty(window, "webpackChunkdiscord_app", {
                configurable: true,
                enumerable: true,
                get: function () { return currentVal; },
                set: function (nextVal) {
                    currentVal = Array.isArray(nextVal) ? hookWebpackChunkArray(nextVal) : nextVal;
                }
            });
        } catch (err) {
            // Fallback: silently operate in DOM/CSS + fetch-guard mode if property is non-configurable
            diagnostics.cspMode = "dom-only";
            recordError("chunk-define", err);
        }
    }

    // ---- Lazy Cached Module Finders ----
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
        for (var i = 0; i < ids.length; i++) {
            var m = cache[ids[i]];
            if (!m || !m.exports) continue;
            try {
                if (filterFn(m.exports)) return m.exports;
                if (m.exports.default && filterFn(m.exports.default)) return m.exports.default;
            } catch (_e) {}
        }
        return null;
    }

    function findByProps() {
        var props = Array.prototype.slice.call(arguments);
        if (props.length === 0) return null;
        var cacheKey = props.join("|");
        if (cacheKey in propSearchCache) return propSearchCache[cacheKey];
        var found = findModule(function (exp) {
            if (!exp || (typeof exp !== "object" && typeof exp !== "function")) return false;
            for (var i = 0; i < props.length; i++) {
                if (!(props[i] in exp)) return false;
            }
            return true;
        });
        if (found) propSearchCache[cacheKey] = found;
        return found;
    }

    function findExportedClasses(hint) {
        if (!hint) return null;
        var key = "cls:" + hint;
        if (key in propSearchCache) return propSearchCache[key];
        var h = String(hint);
        var found = findModule(function (exp) {
            if (!exp || typeof exp !== "object") return false;
            if (typeof exp[h] === "string" && exp[h].indexOf(h + "_") >= 0) return true;
            return false;
        });
        if (found) propSearchCache[key] = found;
        return found;
    }

    function addExportHook(id, props, wrapper) {
        if (!Array.isArray(props) || typeof wrapper !== "function") return;
        exportHooks.push({ id: id, props: props, wrapper: wrapper, appliedSet: [] });
        if (moduleCache && !bootConfig.safeMode && bootConfig.patcherEnabled) {
            runExportHooks();
        }
    }

    // ---- Layer 4: UI Slot API (Paused automatically when collapsed) ----
    var slots = Object.create(null);
    var slotObserver = null;
    var slotMountTimer = null;
    var isFrozen = false;

    function registerSlot(slotId, descriptor) {
        if (!slotId || !descriptor || typeof descriptor.render !== "function") return;
        slots[slotId] = descriptor;
        scheduleSlotMount();
    }

    function unmountSlot(slotId) {
        var existing = document.querySelectorAll('[data-cordbubble-slot="' + slotId + '"]');
        for (var i = 0; i < existing.length; i++) {
            if (existing[i].parentNode) existing[i].parentNode.removeChild(existing[i]);
        }
        delete slots[slotId];
        refreshMountedSlotsDiag();
    }

    function refreshMountedSlotsDiag() {
        var list = [];
        var els = document.querySelectorAll("[data-cordbubble-slot]");
        for (var i = 0; i < els.length; i++) {
            var id = els[i].getAttribute("data-cordbubble-slot");
            if (id && list.indexOf(id) < 0) list.push(id);
        }
        diagnostics.mountedSlots = list;
    }

    function mountSlots() {
        if (bootConfig.safeMode || isFrozen || !document.body) return;
        for (var slotId in slots) {
            var desc = slots[slotId];
            if (document.querySelector('[data-cordbubble-slot="' + slotId + '"]')) continue;
            var host = desc.targetSelector ? querySelectorFirst(desc.targetSelector) : document.body;
            if (!host) continue;
            try {
                var el = desc.render(host);
                if (el) {
                    el.setAttribute("data-cordbubble-slot", slotId);
                    host.appendChild(el);
                }
            } catch (err) {
                recordError("slot:" + slotId, err);
            }
        }
        refreshMountedSlotsDiag();
    }

    function scheduleSlotMount() {
        if (isFrozen || bootConfig.safeMode) return;
        if (slotMountTimer) clearTimeout(slotMountTimer);
        slotMountTimer = setTimeout(mountSlots, 250);
    }

    function setFrozen(frozen) {
        isFrozen = !!frozen;
        if (isFrozen) {
            if (slotMountTimer) { clearTimeout(slotMountTimer); slotMountTimer = null; }
            if (slotObserver) { slotObserver.disconnect(); slotObserver = null; }
        } else if (!bootConfig.safeMode && Object.keys(slots).length > 0 && document.body) {
            ensureSlotObserver();
            scheduleSlotMount();
        }
    }

    function ensureSlotObserver() {
        if (slotObserver || isFrozen || bootConfig.safeMode || !document.body) return;
        slotObserver = new MutationObserver(function () {
            if (isFrozen) return;
            scheduleSlotMount();
        });
        slotObserver.observe(document.body, { childList: true, subtree: false });
    }

    // ---- Layer 2: Standardized Plugin Lifecycle ----
    var plugins = Object.create(null);
    var pluginOrder = [];
    var pluginEnabledState = Object.create(null);

    function createPluginContext(pluginId) {
        return {
            pluginId: pluginId,
            config: bootConfig,
            selectors: SELECTORS,
            query: querySelectorFirst,
            queryAll: querySelectorAllKey,
            findModule: findModule,
            findByProps: findByProps,
            findExportedClasses: findExportedClasses,
            hookExport: function (props, fn) { addExportHook(pluginId, props, fn); },
            registerSlot: registerSlot,
            unmountSlot: unmountSlot,
            isTelemetryUrl: isTelemetryUrl,
            recordError: function (e) { recordError("plugin:" + pluginId, e); }
        };
    }

    function registerPlugin(def) {
        if (!def || !def.id) return false;
        if (plugins[def.id]) return true;
        plugins[def.id] = def;
        pluginOrder.push(def.id);
        var wanted = (def.id in bootConfig.plugins) ? !!bootConfig.plugins[def.id] : !!def.defaultEnabled;
        pluginEnabledState[def.id] = false;
        if (wanted && !bootConfig.safeMode) {
            enablePlugin(def.id);
        }
        return true;
    }

    function enablePlugin(id) {
        var def = plugins[id];
        if (!def || pluginEnabledState[id] || bootConfig.safeMode) return false;
        if (diagnostics.autoDisabledPlugins.indexOf(id) >= 0) return false;
        try {
            if (typeof def.onMount === "function") {
                def.onMount(createPluginContext(id));
            }
            pluginEnabledState[id] = true;
            rebuildPluginStyles();
            refreshActivePluginsDiag();
            return true;
        } catch (err) {
            diagnostics.autoDisabledPlugins.push(id);
            recordError("mount:" + id, err);
            return false;
        }
    }

    function disablePlugin(id) {
        var def = plugins[id];
        if (!def || !pluginEnabledState[id]) return false;
        try {
            if (typeof def.onUnmount === "function") {
                def.onUnmount();
            }
        } catch (err) {
            recordError("unmount:" + id, err);
        }
        pluginEnabledState[id] = false;
        rebuildPluginStyles();
        refreshActivePluginsDiag();
        return true;
    }

    function rebuildPluginStyles() {
        if (bootConfig.safeMode) {
            applyStyleLayer("plugin-overrides", false, "");
            return;
        }
        var chunks = [];
        for (var i = 0; i < pluginOrder.length; i++) {
            var id = pluginOrder[i];
            if (!pluginEnabledState[id]) continue;
            var def = plugins[id];
            if (def && typeof def.styles === "string" && def.styles.trim().length > 0) {
                chunks.push("/* plugin:" + id + " */\n" + def.styles);
            }
        }
        applyStyleLayer("plugin-overrides", chunks.length > 0, chunks.join("\n"));
    }

    function refreshActivePluginsDiag() {
        var active = [];
        for (var i = 0; i < pluginOrder.length; i++) {
            var id = pluginOrder[i];
            if (pluginEnabledState[id]) active.push(id);
        }
        diagnostics.activePlugins = active;
    }

    function enterSafeMode(reason) {
        bootConfig.safeMode = true;
        diagnostics.safeMode = true;
        for (var i = 0; i < pluginOrder.length; i++) {
            disablePlugin(pluginOrder[i]);
        }
        applyStyleLayer("tokens", false, "");
        applyStyleLayer("base", false, "");
        applyStyleLayer("compact", false, "");
        applyStyleLayer("dynamic-ui", false, "");
        applyStyleLayer("plugin-overrides", false, "");
        if (slotObserver) { slotObserver.disconnect(); slotObserver = null; }
        postCoreDiag(reason || "safe_mode");
    }

    function applyConfig(nextRaw) {
        if (!nextRaw || typeof nextRaw !== "object") return;
        bootConfig = mergeConfig(bootConfig, nextRaw);
        diagnostics.safeMode = !!bootConfig.safeMode;
        diagnostics.patcherEnabled = !!bootConfig.patcherEnabled;

        if (bootConfig.safeMode) {
            enterSafeMode("config_safe_mode");
            return;
        }

        rebuildTokensLayer();
        rebuildBaseLayer();

        for (var i = 0; i < pluginOrder.length; i++) {
            var id = pluginOrder[i];
            var def = plugins[id];
            var want = (id in bootConfig.plugins) ? !!bootConfig.plugins[id] : !!def.defaultEnabled;
            if (want && !pluginEnabledState[id]) {
                enablePlugin(id);
            } else if (!want && pluginEnabledState[id]) {
                disablePlugin(id);
            } else if (want && pluginEnabledState[id] && typeof def.onConfigChange === "function") {
                try { def.onConfigChange(bootConfig); } catch (err) { recordError("cfg:" + id, err); }
            }
        }
        rebuildPluginStyles();
        ensureSlotObserver();
        scheduleSlotMount();
    }

    // ---- Built-in Lightweight Client-Only Plugins (ZERO token/REST spoofing!) ----
    var origFetch = null;
    var origSendBeacon = null;

    registerPlugin({
        id: "no-telemetry",
        name: "Chặn dữ liệu đo lường",
        description: "Chặn yêu cầu telemetry (/science, /track, sentry.io) phía trình duyệt.",
        category: "performance",
        defaultEnabled: true,
        onMount: function (ctx) {
            if (!ctx.config.telemetryBlockEnabled) return;
            if (window.fetch && !origFetch) {
                origFetch = window.fetch.bind(window);
                window.fetch = function (input, init) {
                    var url = (typeof input === "string") ? input : (input && input.url ? input.url : "");
                    if (bootConfig.telemetryBlockEnabled && !bootConfig.safeMode && isTelemetryUrl(url)) {
                        diagnostics.telemetryBlocked += 1;
                        return Promise.resolve(new Response("", { status: 204, statusText: "No Content" }));
                    }
                    return origFetch(input, init);
                };
            }
            if (navigator && typeof navigator.sendBeacon === "function" && !origSendBeacon) {
                origSendBeacon = navigator.sendBeacon.bind(navigator);
                navigator.sendBeacon = function (url, data) {
                    if (bootConfig.telemetryBlockEnabled && !bootConfig.safeMode && isTelemetryUrl(url)) {
                        diagnostics.telemetryBlocked += 1;
                        return true;
                    }
                    return origSendBeacon(url, data);
                };
            }
        },
        onUnmount: function () {
            if (origFetch) { window.fetch = origFetch; origFetch = null; }
            if (origSendBeacon && navigator) { navigator.sendBeacon = origSendBeacon; origSendBeacon = null; }
        }
    });

    registerPlugin({
        id: "gaming-motion-kill",
        name: "Giảm hiệu ứng chơi game",
        description: "Tắt hiệu ứng động nặng, blur, đổ bóng và video banner (không dùng content-visibility).",
        category: "performance",
        defaultEnabled: true,
        styles:
            '*,*::before,*::after{backdrop-filter:none !important;-webkit-backdrop-filter:none !important;box-shadow:none !important;text-shadow:none !important;transition:none !important;animation-duration:0.001ms !important;animation-iteration-count:1 !important;}' +
            '[class*="profileEffects_"],[class*="banner_"] video{display:none !important;}'
    });

    registerPlugin({
        id: "media-clamp",
        name: "Thu gọn ảnh & video",
        description: "Giới hạn chiều cao ảnh/video trong đoạn chat ở 220px, vẫn phóng to đầy đủ khi chạm.",
        category: "performance",
        defaultEnabled: true,
        styles:
            '[class*="messagesWrapper_"] [class*="imageWrapper_"],' +
            '[class*="messagesWrapper_"] [class*="mediaAttachmentsContainer_"] img,' +
            '[class*="messagesWrapper_"] [class*="mediaAttachmentsContainer_"] video,' +
            '[class*="messagesWrapper_"] [class*="embedMedia_"],' +
            '[class*="messagesWrapper_"] [class*="embedImage_"]{max-height:220px !important;width:auto !important;object-fit:contain !important;}'
    });

    registerPlugin({
        id: "clean-composer",
        name: "Bảo vệ thanh gõ & lệnh /",
        description: "Giữ popup gợi ý lệnh / và thanh bot hiển thị đầy đủ trên màn hình nhỏ.",
        category: "ui",
        defaultEnabled: true,
        styles:
            '[class*="autocomplete_"],[class*="autocompleteInner_"]{display:block !important;visibility:visible !important;opacity:1 !important;max-height:45vh !important;overflow-y:auto !important;overflow-x:hidden !important;z-index:1000 !important;}' +
            '[class*="autocomplete_"] [class*="rail_"]{display:flex !important;visibility:visible !important;opacity:1 !important;}'
    });

    registerPlugin({
        id: "compact-header",
        name: "Ẩn thanh tiêu đề Discord",
        description: "Ẩn thanh đầu trang bị trùng lặp ở cả bản điện thoại lẫn máy tính.",
        category: "ui",
        defaultEnabled: true,
        styles:
            '[class*="chat_"] > section[class*="title_"],' +
            '[class*="container_"] > section[class*="title_"][aria-label],' +
            '[class*="subtitleContainer_"] > section[class*="title_"],' +
            'header[class*="mobileHeader_"],' +
            '[class*="page_"] > [class*="titleBar_"],' +
            '[class*="headerBar_"][role="banner"],' +
            '[class*="chat_"] [role="banner"]{display:none !important;height:0 !important;min-height:0 !important;overflow:hidden !important;}'
    });

    registerPlugin({
        id: "focus-chat",
        name: "Chỉ hiện khung tin nhắn",
        description: "Ẩn cột danh sách máy chủ và thành viên để ưu tiên 100% bề rộng cho tin nhắn.",
        category: "ui",
        defaultEnabled: false,
        styles:
            '[class*="base_"] > [class*="content_"] > nav[class*="guilds_"],' +
            '[class*="app_"] > div > nav[class*="guilds_"],' +
            '[class*="base_"] > [class*="content_"] > [class*="sidebar_"],' +
            '[class*="base_"] > [class*="content_"] > div > [class*="sidebar_"],' +
            '[class*="chat_"] > [class*="content_"] > [class*="membersWrap_"],' +
            '[class*="chat_"] [class*="membersWrap_"]{display:none !important;width:0 !important;min-width:0 !important;visibility:hidden !important;}'
    });

    registerPlugin({
        id: "hide-avatars",
        name: "Ẩn ảnh đại diện tin nhắn",
        description: "Tăng không gian đọc chữ trên khung nhỏ.",
        category: "ui",
        defaultEnabled: false,
        styles:
            '[class*="messagesWrapper_"] img[class*="avatar_"],' +
            '[class*="messagesWrapper_"] [class*="avatarDecoration_"]{display:none !important;}' +
            '[class*="messagesWrapper_"] [class*="cozy_"][class*="wrapper_"]{padding-left:12px !important;}' +
            '[class*="messagesWrapper_"] [class*="contents_"]{margin-left:0 !important;}'
    });

    var scrollListenerRef = null;
    registerPlugin({
        id: "quick-scroll-btn",
        name: "Nút cuộn nhanh xuống đáy",
        description: "Hiện nút tối giản ở góc dưới khung chat khi bạn cuộn lên đọc tin cũ.",
        category: "utility",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.registerSlot("quick-scroll-bottom", {
                targetSelector: "chatRoot",
                render: function () {
                    var btn = document.createElement("button");
                    btn.type = "button";
                    btn.className = "cb-slot-scroll-btn";
                    btn.textContent = "MỚI NHẤT";
                    btn.addEventListener("click", function () {
                        var sc = querySelectorFirst("scroller");
                        if (sc) sc.scrollTop = sc.scrollHeight;
                    });
                    if (!scrollListenerRef) {
                        scrollListenerRef = function () {
                            if (isFrozen) return;
                            var activeBtn = document.querySelector('[data-cordbubble-slot="quick-scroll-bottom"]');
                            if (!activeBtn) return;
                            var sc = querySelectorFirst("scroller");
                            if (!sc) return;
                            var dist = sc.scrollHeight - sc.scrollTop - sc.clientHeight;
                            if (dist > 280) activeBtn.classList.add("cb-visible");
                            else activeBtn.classList.remove("cb-visible");
                        };
                        document.addEventListener("scroll", scrollListenerRef, { capture: true, passive: true });
                    }
                    return btn;
                }
            });
        },
        onUnmount: function () {
            if (scrollListenerRef) {
                document.removeEventListener("scroll", scrollListenerRef, true);
                scrollListenerRef = null;
            }
            unmountSlot("quick-scroll-bottom");
        }
    });

    function buildDiagnosticsSnapshot() {
        checkSelectorHealth();
        refreshActivePluginsDiag();
        refreshMountedSlotsDiag();
        return {
            schemaVersion: diagnostics.schemaVersion,
            safeMode: diagnostics.safeMode,
            patcherEnabled: diagnostics.patcherEnabled,
            cspMode: diagnostics.cspMode,
            hookedChunks: diagnostics.hookedChunks,
            seenModules: diagnostics.seenModules,
            telemetryBlocked: diagnostics.telemetryBlocked,
            activePlugins: diagnostics.activePlugins.slice(),
            autoDisabledPlugins: diagnostics.autoDisabledPlugins.slice(),
            mountedSlots: diagnostics.mountedSlots.slice(),
            selectorHealth: diagnostics.selectorHealth,
            errorCount: diagnostics.errorCount,
            recentErrors: diagnostics.recentErrors.slice()
        };
    }

    // ---- Expose Unified Global Core ----
    window.__CordBubbleCore = {
        schemaVersion: SCHEMA_VERSION,
        selectors: SELECTORS,
        query: querySelectorFirst,
        queryAll: querySelectorAllKey,
        styles: {
            layers: STYLE_LAYER_ORDER.slice(),
            setLayer: applyStyleLayer
        },
        webpack: {
            findModule: findModule,
            findByProps: findByProps,
            findExportedClasses: findExportedClasses,
            hookExport: addExportHook
        },
        plugins: {
            register: registerPlugin,
            enable: enablePlugin,
            disable: disablePlugin,
            list: function () {
                return pluginOrder.map(function (id) {
                    var p = plugins[id];
                    return {
                        id: p.id,
                        name: p.name,
                        category: p.category,
                        enabled: !!pluginEnabledState[id]
                    };
                });
            }
        },
        slots: {
            register: registerSlot,
            unmount: unmountSlot,
            remount: scheduleSlotMount
        },
        setFrozen: setFrozen,
        applyConfig: applyConfig,
        enterSafeMode: enterSafeMode,
        diagnostics: diagnostics,
        getDiagnosticsJson: function () {
            return JSON.stringify(buildDiagnosticsSnapshot());
        }
    };

    // Boot early at DocumentStart!
    if (bootConfig.patcherEnabled && !bootConfig.safeMode) {
        installChunkInterceptor();
    }
    rebuildTokensLayer();
    rebuildBaseLayer();

    function onDomReady() {
        if (!bootConfig.safeMode) {
            ensureSlotObserver();
            scheduleSlotMount();
        }
        checkSelectorHealth();
    }
    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", onDomReady, { once: true });
    } else {
        onDomReady();
    }
})();
