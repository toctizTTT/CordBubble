(function () {
    "use strict";

    window.__FLOATCORD_BOOT_ERRORS__ = window.__FLOATCORD_BOOT_ERRORS__ || [];
    function recordBootErr(tag, err) {
        try {
            window.__FLOATCORD_BOOT_ERRORS__.push(tag + ": " + String((err && (err.message || err)) || "err").slice(0, 140));
            if (window.__FLOATCORD_BOOT_ERRORS__.length > 20) window.__FLOATCORD_BOOT_ERRORS__.shift();
        } catch (_e) {}
    }

    if (window.__cordBubbleInstalled && window.__cbBridgeBooted) {
        return;
    }
    window.__cordBubbleInstalled = true;

    var COMPACT_STYLE_ID = "cordbubble-compact-style";
    var DYNAMIC_UI_STYLE_ID = "cordbubble-discord-ui";
    var FREEZE_STYLE_ID = "cordbubble-freeze-style";
    var FROZEN_CLASS = "cordbubble-frozen";
    var notifHandlers = Object.create(null);
    var notifCounter = 0;
    var lastTitle = "";
    var lastPath = "";
    var lastUnreadSig = "";
    var lastUnreadCount = -1;
    var lastBadgeTotal = -1;
    var lastRealMsgNotifMs = 0;
    var titleBadgeTimer = null;
    var isFrozen = false;
    var isBubbleCollapsed = true;
    var appBootReady = false;
    var heartbeatTimer = null;
    var pendingStyleFlush = false;
    var lastSeenMessageId = "";
    var domMsgObserver = null;
    var domMsgTarget = null;
    var domMsgSeeded = false;

    function ensureStyleParent() {
        return document.head || document.documentElement || null;
    }

    // Safe rAF throttling — NEVER throttles while Discord is still booting (prevents frozen splash screen!)
    var NativeRAF = window.requestAnimationFrame ? window.requestAnimationFrame.bind(window) : null;
    var NativeCAF = window.cancelAnimationFrame ? window.cancelAnimationFrame.bind(window) : null;
    var rafQueue = [];
    var rafSeq = 100000;
    var cancelledRafIds = Object.create(null);

    if (NativeRAF) {
        window.requestAnimationFrame = function (callback) {
            if (typeof callback !== "function") return 0;
            if (!isFrozen || !appBootReady) {
                return NativeRAF(callback);
            }
            var id = ++rafSeq;
            rafQueue.push({ id: id, cb: callback });
            // Bound queue defensively so memory never grows and unfreeze never spikes
            if (rafQueue.length > 24) {
                rafQueue.shift();
            }
            return id;
        };
    }

    if (NativeCAF) {
        window.cancelAnimationFrame = function (id) {
            if (id >= 100000) {
                cancelledRafIds[id] = true;
                return;
            }
            NativeCAF(id);
        };
    }

    function flushRafQueue() {
        if (!NativeRAF || rafQueue.length === 0) return;
        var pending = rafQueue.splice(0, rafQueue.length);
        var now = (window.performance && performance.now) ? performance.now() : Date.now();
        for (var i = 0; i < pending.length; i++) {
            var item = pending[i];
            if (cancelledRafIds[item.id]) {
                delete cancelledRafIds[item.id];
                continue;
            }
            (function (fn, ts) {
                NativeRAF(function () {
                    try { fn(ts); } catch (_e) {}
                });
            })(item.cb, now);
        }
        cancelledRafIds = Object.create(null);
    }

    function postToNative(payload) {
        try {
            if (window.CordBubbleBridge && typeof window.CordBubbleBridge.postMessage === "function") {
                window.CordBubbleBridge.postMessage(JSON.stringify(payload));
            }
        } catch (_err) {
            // Silently ignore if bridge is unavailable on non-matching origin
        }
    }

    // 1. Dynamic visibilityState & hasFocus — stays "visible" while booting or panel open,
    //    flips to "hidden" + blur when appBootReady && isBubbleCollapsed so Discord fires real Notifications!
    function shouldReportHiddenToDiscord() {
        return !!(appBootReady && isBubbleCollapsed);
    }
    try {
        Object.defineProperty(document, "visibilityState", {
            configurable: true,
            get: function () { return shouldReportHiddenToDiscord() ? "hidden" : "visible"; }
        });
        Object.defineProperty(document, "hidden", {
            configurable: true,
            get: function () { return shouldReportHiddenToDiscord(); }
        });
        Object.defineProperty(document, "webkitVisibilityState", {
            configurable: true,
            get: function () { return shouldReportHiddenToDiscord() ? "hidden" : "visible"; }
        });
        Object.defineProperty(document, "webkitHidden", {
            configurable: true,
            get: function () { return shouldReportHiddenToDiscord(); }
        });
        document.hasFocus = function () {
            return !shouldReportHiddenToDiscord();
        };
    } catch (_err) {
        // Ignore on engines that lock these descriptors
    }
    function notifyDiscordFocusState() {
        try {
            document.dispatchEvent(new Event("visibilitychange"));
            window.dispatchEvent(new Event(shouldReportHiddenToDiscord() ? "blur" : "focus"));
        } catch (_e) {}
    }
    window.__cbNoteRealMsgNotif = function () {
        lastRealMsgNotifMs = Date.now();
        if (titleBadgeTimer) {
            clearTimeout(titleBadgeTimer);
            titleBadgeTimer = null;
        }
    };

    // 2. Freeze style + video/audio pause + rAF throttling when overlay panel is hidden
    function ensureFreezeStyle() {
        var root = ensureStyleParent();
        if (!root) {
            if (!pendingStyleFlush) {
                pendingStyleFlush = true;
                document.addEventListener("DOMContentLoaded", function () {
                    pendingStyleFlush = false;
                    try { ensureFreezeStyle(); } catch (_e) {}
                }, { once: true });
            }
            return;
        }
        if (document.getElementById(FREEZE_STYLE_ID)) return;
        try {
            var st = document.createElement("style");
            st.id = FREEZE_STYLE_ID;
            st.textContent =
                "html." + FROZEN_CLASS + " *, html." + FROZEN_CLASS + " *::before, html." + FROZEN_CLASS + " *::after {" +
                "  animation-play-state: paused !important;" +
                "  transition: none !important;" +
                "}" +
                "html." + FROZEN_CLASS + " video { opacity: 0.01 !important; }";
            root.appendChild(st);
        } catch (err) {
            recordBootErr("freezeStyle", err);
        }
    }

    function startHeartbeat() {
        if (heartbeatTimer !== null) return;
        heartbeatTimer = setInterval(function () {
            if (isFrozen) return;
            parseAndSendUnread();
            if (location.pathname !== lastPath) {
                sendRouteUpdate(false);
            }
        }, 3000);
    }

    function stopHeartbeat() {
        if (heartbeatTimer !== null) {
            clearInterval(heartbeatTimer);
            heartbeatTimer = null;
        }
    }

    function setFrozenState(frozen) {
        var next = !!frozen;
        if (next === isFrozen && document.documentElement && document.documentElement.classList.contains(FROZEN_CLASS) === next) {
            return;
        }
        isFrozen = next;
        var docEl = document.documentElement;
        if (!docEl) return;
        ensureFreezeStyle();
        if (isFrozen) {
            docEl.classList.add(FROZEN_CLASS);
            stopHeartbeat();
            if ((window.__FloatCordCore || window.__CordBubbleCore) && typeof (window.__FloatCordCore || window.__CordBubbleCore).setFrozen === "function") {
                try { (window.__FloatCordCore || window.__CordBubbleCore).setFrozen(true); } catch (_e) {}
            }
            var mediaEls = document.querySelectorAll("video, audio");
            for (var i = 0; i < mediaEls.length; i++) {
                try {
                    if (!mediaEls[i].paused) {
                        mediaEls[i].dataset.cbWasPlaying = "1";
                        mediaEls[i].pause();
                    }
                } catch (_e) {}
            }
        } else {
            docEl.classList.remove(FROZEN_CLASS);
            var paused = document.querySelectorAll("video[data-cb-was-playing='1'], audio[data-cb-was-playing='1']");
            for (var j = 0; j < paused.length; j++) {
                try {
                    paused[j].removeAttribute("data-cb-was-playing");
                    var p = paused[j].play();
                    if (p && typeof p.catch === "function") p.catch(function () {});
                } catch (_e) {}
            }
            flushRafQueue();
            if ((window.__FloatCordCore || window.__CordBubbleCore) && typeof (window.__FloatCordCore || window.__CordBubbleCore).setFrozen === "function") {
                try { (window.__FloatCordCore || window.__CordBubbleCore).setFrozen(false); } catch (_e) {}
            }
            startHeartbeat();
            parseAndSendUnread();
        }
    }

    // 3. Intercept Notification constructor while preserving original onclick (0ms switch)
    var NativeNotification = window.Notification;
    function CordBubbleNotification(title, options) {
        var opts = options || {};
        var self = this;
        this.title = String(title || "Discord");
        this.body = String(opts.body || "");
        this.tag = String(opts.tag || "");
        this.icon = String(opts.icon || "");
        this.data = opts.data || null;
        this.onclick = null;
        this.onclose = null;
        this.onerror = null;
        this.onshow = null;

        var id = "n_" + (++notifCounter);
        notifHandlers[id] = self;

        var keys = Object.keys(notifHandlers);
        if (keys.length > 30) {
            delete notifHandlers[keys[0]];
        }

        setTimeout(function () {
            if (typeof self.onshow === "function") {
                try { self.onshow(new Event("show")); } catch (_e) {}
            }
            var cleanSender = cleanTitleForTab(self.title);
            var rawT = String(self.title || "");
            var cfg = window.__FLOATCORD_BOOT_CONFIG__ || window.__CORDBUBBLE_BOOT_CONFIG__ || {};
            var fluxReady = !!(window.__FloatCordCore && typeof window.__FloatCordCore.isFluxReady === "function" && window.__FloatCordCore.isFluxReady());

            // Extract real channel/guild metadata ONLY from Notification options (never trust stale location.pathname!)
            var extractedChannelId = "";
            var extractedGuildId = "";
            var extractedPath = "";
            var data = self.data || {};
            if (data && typeof data === "object") {
                extractedChannelId = String(data.channel_id || data.channelId || (data.channel && data.channel.id) || "");
                extractedGuildId = String(data.guild_id || data.guildId || (data.channel && data.channel.guild_id) || "");
                if (typeof data.path === "string" && data.path.indexOf("/channels/") === 0) {
                    extractedPath = data.path;
                }
            }
            if (!extractedChannelId && self.tag) {
                var tagPathMatch = String(self.tag).match(/\/channels\/(@me|\d+)\/(\d+)/);
                if (tagPathMatch) {
                    extractedGuildId = extractedGuildId || tagPathMatch[1];
                    extractedChannelId = tagPathMatch[2];
                    extractedPath = extractedPath || tagPathMatch[0];
                } else {
                    var tagChMatch = String(self.tag).match(/channel[:_-](\d{15,22})/i);
                    if (tagChMatch) extractedChannelId = tagChMatch[1];
                }
            }
            if (!extractedPath && extractedChannelId) {
                extractedPath = "/channels/" + (extractedGuildId || "@me") + "/" + extractedChannelId;
            }

            // Strict parenthetical server/thread/stage/event check: "(Channel or Thread, Server Name)"
            var parenMatch = rawT.match(/\(([^(),]+)\s*,\s*([^()]+)\)/);
            var looksLikeServer = !!parenMatch;
            var matchedPin = false;
            if (extractedChannelId && Array.isArray(cfg.pinnedChannelIds)) {
                for (var pi = 0; pi < cfg.pinnedChannelIds.length; pi++) {
                    if (String(cfg.pinnedChannelIds[pi]) === extractedChannelId) {
                        matchedPin = true;
                        break;
                    }
                }
            }
            if (!matchedPin && parenMatch && Array.isArray(cfg.pinnedChannelNames)) {
                var chToken = String(parenMatch[1] || "").replace(/^#/, "").trim().toLowerCase();
                for (var ni = 0; ni < cfg.pinnedChannelNames.length; ni++) {
                    var pn = String(cfg.pinnedChannelNames[ni] || "").replace(/^#/, "").trim().toLowerCase();
                    if (pn && chToken === pn) {
                        matchedPin = true;
                        break;
                    }
                }
            }

            if (cfg.notifyOnlyDmAndPinned !== false) {
                if (looksLikeServer && !matchedPin) return;
                // When FluxDispatcher is healthy and notification carries no channelId/pin proof, drop so unverified server alerts never leak via stale DM path
                if (fluxReady && !extractedChannelId && !matchedPin) return;
                if (extractedGuildId && extractedGuildId !== "@me" && !matchedPin) return;
            }

            var outPath = extractedPath || "";
            var isDmOut = extractedChannelId
                ? (extractedGuildId === "@me" || extractedPath.indexOf("/channels/@me") === 0)
                : (!fluxReady && !looksLikeServer);

            window.__cbNoteRealMsgNotif();
            postToNative({
                type: "incoming_message_notification",
                source: "web_notification",
                id: id,
                title: cleanSender,
                authorName: cleanSender,
                body: self.body,
                content: self.body,
                icon: self.icon,
                tag: self.tag,
                channelId: extractedChannelId,
                guildId: extractedGuildId,
                path: outPath,
                isDm: isDmOut,
                isPinned: matchedPin
            });
        }, 0);
    }

    CordBubbleNotification.prototype.close = function () {
        if (typeof this.onclose === "function") {
            try { this.onclose(new Event("close")); } catch (_e) {}
        }
    };
    CordBubbleNotification.prototype.addEventListener = function (type, listener) {
        if (type === "click") this.onclick = listener;
        else if (type === "close") this.onclose = listener;
        else if (type === "show") this.onshow = listener;
        else if (type === "error") this.onerror = listener;
    };
    CordBubbleNotification.prototype.removeEventListener = function (type) {
        if (type === "click") this.onclick = null;
        else if (type === "close") this.onclose = null;
        else if (type === "show") this.onshow = null;
        else if (type === "error") this.onerror = null;
    };
    CordBubbleNotification.requestPermission = function (cb) {
        if (typeof cb === "function") {
            try { cb("granted"); } catch (_e) {}
        }
        return Promise.resolve("granted");
    };
    try {
        Object.defineProperty(CordBubbleNotification, "permission", {
            configurable: true,
            get: function () { return "granted"; }
        });
    } catch (_err) {
        CordBubbleNotification.permission = "granted";
    }
    try {
        Object.defineProperty(window, "Notification", {
            value: CordBubbleNotification,
            configurable: true,
            writable: true
        });
    } catch (_err) {
        try {
            window.Notification = CordBubbleNotification;
        } catch (_err2) {
            recordBootErr("notificationPolyfill", _err2);
            if (NativeNotification) {
                try { window.Notification = NativeNotification; } catch (_e3) {}
            }
        }
    }

    function cleanTitleForTab(rawTitle) {
        var cleaned = String(rawTitle || "")
            .replace(/^\(\d+\)\s*/, "")
            .replace(/^[\u2022\u25CF\*•]\s*/, "")
            .replace(/^(Discord\s*\|\s*)+/i, "")
            .replace(/\s*\|\s*Discord\s*$/i, "")
            .replace(/\s*-\s*Discord\s*$/i, "")
            .trim();
        return cleaned || "Discord";
    }

    // ZERO document.title (661!) or global server badge notifications!
    var sidebarBaselineSeeded = false;
    var sidebarBadgeBaseline = Object.create(null);

    function getFilterConfig() {
        var cfg = window.__FLOATCORD_BOOT_CONFIG__ || window.__CORDBUBBLE_BOOT_CONFIG__ || {};
        var pinnedIds = Array.isArray(cfg.pinnedChannelIds) ? cfg.pinnedChannelIds.map(String) : [];
        return {
            onlyDmPinned: cfg.notifyOnlyDmAndPinned !== false,
            pinnedIds: pinnedIds
        };
    }

    function isPathDmOrPinned(pathStr) {
        var p = String(pathStr || "");
        var fc = getFilterConfig();
        var m = p.match(/^\/channels\/(@me|\d+)\/(\d+)/);
        var guildId = m ? m[1] : "";
        var chId = m ? m[2] : "";
        var isDm = (p.indexOf("/channels/@me") === 0 || guildId === "@me");
        var isPinned = !!(chId && fc.pinnedIds.indexOf(chId) >= 0);
        return { isDm: isDm, isPinned: isPinned, channelId: chId, guildId: guildId, allowed: (!fc.onlyDmPinned || isDm || isPinned) };
    }

    function scanDmAndPinnedSidebarBadges() {
        if (!isBubbleCollapsed) return;
        try {
            var fc = getFilterConfig();
            var links = document.querySelectorAll('a[href^="/channels/@me/"]');
            var pinnedLinks = [];
            for (var pi = 0; pi < fc.pinnedIds.length; pi++) {
                var found = document.querySelectorAll('a[href$="/' + fc.pinnedIds[pi] + '"]');
                for (var fi = 0; fi < found.length; fi++) pinnedLinks.push(found[fi]);
            }
            var targets = [];
            var ti;
            for (ti = 0; ti < links.length; ti++) targets.push(links[ti]);
            for (ti = 0; ti < pinnedLinks.length; ti++) targets.push(pinnedLinks[ti]);

            for (var i = 0; i < targets.length; i++) {
                var a = targets[i];
                var href = a.getAttribute("href") || "";
                if (!href) continue;
                var badgeEl = a.querySelector('[class*="numberBadge_"]');
                var cnt = badgeEl ? (parseInt((badgeEl.textContent || "").trim(), 10) || 0) : 0;
                if (!sidebarBaselineSeeded) {
                    sidebarBadgeBaseline[href] = cnt;
                    continue;
                }
                var prev = Number(sidebarBadgeBaseline[href] || 0);
                sidebarBadgeBaseline[href] = cnt;
                if (cnt > prev && (Date.now() - lastRealMsgNotifMs) >= 1200) {
                    var info = isPathDmOrPinned(href);
                    if (!info.allowed) continue;
                    var name = cleanTitleForTab(a.getAttribute("aria-label") || a.textContent || "Discord");
                    postToNative({
                        type: "incoming_message_notification",
                        source: "dom_badge",
                        channelId: info.channelId,
                        guildId: info.guildId || "@me",
                        authorName: name,
                        content: "Có tin nhắn mới chưa đọc",
                        path: href,
                        isDm: info.isDm,
                        isPinned: info.isPinned
                    });
                }
            }
            if (!sidebarBaselineSeeded && targets.length > 0) {
                sidebarBaselineSeeded = true;
            }
        } catch (_eB) {}
    }

    setTimeout(function () {
        sidebarBaselineSeeded = false;
        scanDmAndPinnedSidebarBadges();
        sidebarBaselineSeeded = true;
    }, 3000);

    function parseAndSendUnread() {
        var fc = getFilterConfig();
        // NEVER emit global document.title (e.g. "(661) Discord") when DM/pinned-only filter is active!
        if (!fc.onlyDmPinned) {
            var t = document.title || "";
            var matchParen = t.match(/^\((\d+)\)\s*/);
            var count = matchParen ? (parseInt(matchParen[1], 10) || 0) : 0;
            var hasDot = count > 0 || /^[\u2022\u25CF\*•]\s*/.test(t);
            var sig = count + "|" + (hasDot ? "1" : "0");
            if (sig !== lastUnreadSig) {
                lastUnreadSig = sig;
                postToNative({ type: "unread", count: count, hasDot: hasDot, title: t });
            }
        }
        if (isBubbleCollapsed) {
            scanDmAndPinnedSidebarBadges();
        }
    }

    // Layer 3: Lightweight DOM observer for new incoming messages in the active channel (zero Webpack dependency!)
    function getMyDisplayNameSafe() {
        try {
            var core = window.__FloatCordCore || window.__CordBubbleCore;
            if (core && core.webpack && core.webpack.findStore) {
                var us = core.webpack.findStore("UserStore");
                var me = us && us.getCurrentUser ? us.getCurrentUser() : null;
                if (me) return String(me.globalName || me.username || "").trim();
            }
            var el = document.querySelector('[class*="panels_"] [class*="panelTitle_"], [class*="panels_"] [class*="nameTag_"] [class*="title_"], [class*="panels_"] [class*="nameTag_"] > div:first-child');
            if (el) return String(el.textContent || "").trim();
        } catch (_e) {}
        return "";
    }

    function seedLastSeenMessage() {
        try {
            var list = document.querySelector('ol[data-list-id="chat-messages"], [class*="scrollerInner_"]');
            if (!list) return;
            var items = list.querySelectorAll('li[id^="chat-messages-"]');
            if (items.length > 0) {
                lastSeenMessageId = items[items.length - 1].id || "";
                domMsgSeeded = true;
            }
        } catch (_e) {}
    }

    function inspectDomForNewMessages() {
        try {
            var list = document.querySelector('ol[data-list-id="chat-messages"], [class*="scrollerInner_"]');
            if (!list) return;
            var items = list.querySelectorAll('li[id^="chat-messages-"]');
            if (items.length === 0) return;
            var last = items[items.length - 1];
            var msgDomId = last.id || "";
            if (!domMsgSeeded || !lastSeenMessageId) {
                lastSeenMessageId = msgDomId;
                domMsgSeeded = true;
                return;
            }
            if (msgDomId === lastSeenMessageId) return;
            lastSeenMessageId = msgDomId;
            if (!isBubbleCollapsed) return;

            var myName = getMyDisplayNameSafe().toLowerCase();
            var authorEl = last.querySelector('[class*="username_"]');
            var authorName = authorEl ? (authorEl.textContent || "").trim() : "";
            if (!authorName) {
                // Grouped message inherits author from previous sibling
                var prev = last.previousElementSibling;
                var steps = 0;
                while (prev && steps < 6 && !authorName) {
                    var pa = prev.querySelector && prev.querySelector('[class*="username_"]');
                    if (pa) authorName = (pa.textContent || "").trim();
                    prev = prev.previousElementSibling;
                    steps++;
                }
            }
            if (myName && authorName && authorName.toLowerCase() === myName) return;
            if (last.getAttribute("data-cb-self") === "true") return;

            var contentEl = last.querySelector('[id^="message-content-"], [class*="messageContent_"]');
            var text = contentEl ? (contentEl.textContent || "").trim() : "";
            if (!text) {
                if (last.querySelector('img[src*="cdn.discordapp.com"], video, audio, [class*="attachment_"], [class*="embed_"]')) {
                    text = "[Ảnh/Tệp đính kèm]";
                } else {
                    return;
                }
            }
            var pInfo = isPathDmOrPinned(location.pathname || "");
            if (!pInfo.allowed) return;
            var avatarEl = last.querySelector('img[src*="/avatars/"]');
            var m = msgDomId.match(/chat-messages-(\d+)-(\d+)/);
            window.__cbNoteRealMsgNotif();
            postToNative({
                type: "incoming_message_notification",
                source: "dom_chat",
                channelId: m ? m[1] : pInfo.channelId,
                guildId: pInfo.guildId || "@me",
                messageId: m ? m[2] : msgDomId,
                authorName: authorName || cleanTitleForTab(document.title || "Discord"),
                avatarUrl: avatarEl ? String(avatarEl.src || "") : "",
                content: text.slice(0, 180),
                path: location.pathname || "/channels/@me",
                isDm: pInfo.isDm,
                isPinned: pInfo.isPinned
            });
        } catch (err) {
            recordBootErr("domMsgObserver", err);
        }
    }

    function attachDomMessageObserver() {
        try {
            var list = document.querySelector('ol[data-list-id="chat-messages"], [class*="scrollerInner_"]');
            if (!list || list === domMsgTarget) return;
            if (domMsgObserver) domMsgObserver.disconnect();
            domMsgTarget = list;
            seedLastSeenMessage();
            domMsgObserver = new MutationObserver(function () {
                inspectDomForNewMessages();
            });
            domMsgObserver.observe(list, { childList: true, subtree: false });
        } catch (err) {
            recordBootErr("attachDomMsgObs", err);
        }
    }

    window.__cbSetBubbleCollapsed = function (collapsed) {
        isBubbleCollapsed = !!collapsed;
        if (isBubbleCollapsed) {
            seedLastSeenMessage();
            attachDomMessageObserver();
        }
        notifyDiscordFocusState();
    };
    window.__setBubbleCollapsed = window.__cbSetBubbleCollapsed;
    window.__cbIsDomObserverReady = function () {
        return !!domMsgObserver;
    };

    function detectAppReady() {
        var p = location.pathname || "";
        if (p.indexOf("/channels") === 0) return true;
        if (document.querySelector('nav[aria-label]') && !p.startsWith("/login") && !p.startsWith("/register")) {
            return true;
        }
        return false;
    }

    function extractChannelId(pathname) {
        var m = (pathname || "").match(/^\/channels\/(@me|\d+)\/(\d+)/);
        return m ? m[2] : "";
    }

    function sendRouteUpdate(force) {
        var p = location.pathname || "";
        var t = document.title || "";
        var ready = detectAppReady();
        if (ready) appBootReady = true;
        if (!force && p === lastPath && t === lastTitle) return;
        lastPath = p;
        lastTitle = t;
        postToNative({
            type: "route",
            path: p,
            channelId: extractChannelId(p),
            title: cleanTitleForTab(t),
            rawTitle: t,
            isAppReady: ready
        });
        parseAndSendUnread();
    }

    function wrapHistory(methodName) {
        var orig = history[methodName];
        if (typeof orig !== "function") return;
        history[methodName] = function () {
            var res = orig.apply(this, arguments);
            setTimeout(function () { sendRouteUpdate(false); }, 60);
            setTimeout(function () { sendRouteUpdate(false); }, 360);
            return res;
        };
    }
    wrapHistory("pushState");
    wrapHistory("replaceState");
    window.addEventListener("popstate", function () {
        setTimeout(function () { sendRouteUpdate(false); }, 60);
    });

    function attachTitleObserver() {
        var titleObserver = null;
        function observeTitleNode(titleEl) {
            if (!titleEl) return;
            if (titleObserver) titleObserver.disconnect();
            titleObserver = new MutationObserver(function () {
                parseAndSendUnread();
                if (document.title !== lastTitle) {
                    sendRouteUpdate(false);
                }
            });
            titleObserver.observe(titleEl, { childList: true, characterData: true, subtree: true });
        }

        var existingTitle = document.querySelector("title");
        if (existingTitle) {
            observeTitleNode(existingTitle);
        } else if (document.head) {
            // Lightweight direct-child watch only until <title> is inserted (no head subtree spam!)
            var headWatcher = new MutationObserver(function () {
                var t = document.querySelector("title");
                if (t) {
                    headWatcher.disconnect();
                    observeTitleNode(t);
                    parseAndSendUnread();
                }
            });
            headWatcher.observe(document.head, { childList: true, subtree: false });
        }
    }

    function upsertStyleTag(styleId, enabled, cssText) {
        var existing = document.getElementById(styleId);
        if (!enabled || !cssText) {
            if (existing && existing.parentNode) {
                existing.parentNode.removeChild(existing);
            }
            return;
        }
        var root = ensureStyleParent();
        if (!root) return;
        if (!existing) {
            existing = document.createElement("style");
            existing.id = styleId;
            root.appendChild(existing);
        }
        existing.textContent = cssText;
    }

    // Public control API (called from Kotlin via evaluateJavascript)
    window.__cordBubbleSetHidden = setFrozenState;

    window.__cordBubbleSetCompactCss = function (enabled, cssText) {
        var text = typeof cssText === "string" ? cssText : "";
        var core = window.__FloatCordCore || window.__CordBubbleCore;
        if (core && core.styles) {
            if (typeof core.styles.setCompactCss === "function") {
                core.styles.setCompactCss(!!enabled, text);
            } else {
                core.styles.setLayer("fc-layer-2-base", !!enabled, text);
            }
            return;
        }
        window.__FC_PENDING_COMPACT_CSS__ = { enabled: !!enabled, text: text };
        upsertStyleTag(COMPACT_STYLE_ID, !!enabled, text);
    };

    window.__cordBubbleSetDynamicUiCss = function (enabled, cssText) {
        var text = typeof cssText === "string" ? cssText : "";
        var core = window.__FloatCordCore || window.__CordBubbleCore;
        if (core && core.styles) {
            core.styles.setLayer("fc-layer-3-layout", !!enabled, text);
            return;
        }
        window.__FC_PENDING_DYNAMIC_CSS__ = { enabled: !!enabled, text: text };
        upsertStyleTag(DYNAMIC_UI_STYLE_ID, !!enabled, text);
    };

    window.__cordBubbleApplyBootConfig = function (cfg) {
        if (!cfg || typeof cfg !== "object") return false;
        window.__FLOATCORD_BOOT_CONFIG__ = cfg;
        window.__CORDBUBBLE_BOOT_CONFIG__ = cfg;
        var core = window.__FloatCordCore || window.__CordBubbleCore;
        if (core && typeof core.applyConfig === "function") {
            try {
                core.applyConfig(cfg);
                return true;
            } catch (_e) {}
        }
        window.__FC_PENDING_BOOT_CONFIG__ = cfg;
        return false;
    };

    window.__cordBubbleTriggerNotif = function (notifId) {
        var n = notifHandlers[notifId];
        if (!n) return false;
        try {
            if (typeof n.onclick === "function") {
                n.onclick(new Event("click"));
                return true;
            }
        } catch (_e) {}
        return false;
    };
    window.__openNotificationChannel = window.__cordBubbleTriggerNotif;

    // Instant channel navigation with 350ms fallback
    window.__navigateToChannel = function (targetPath) {
        if (!targetPath || typeof targetPath !== "string") return false;
        var cleanPath = targetPath;
        var idx = cleanPath.indexOf("/channels");
        if (idx >= 0) {
            cleanPath = cleanPath.substring(idx);
        }
        if (cleanPath.charAt(0) !== "/") return false;
        if (location.pathname === cleanPath) return true;

        // Instant Flux Navigation (0ms SPA jump via NavigationRouter when available)
        if (typeof window.__cbFluxNavigate === "function") {
            try {
                if (window.__cbFluxNavigate(cleanPath)) {
                    setTimeout(function () { sendRouteUpdate(true); }, 180);
                    return true;
                }
            } catch (_e) {}
        }

        try {
            var safeSel = cleanPath.replace(/"/g, '\\"');
            var anchor = document.querySelector('a[href="' + safeSel + '"]');
            if (anchor) {
                anchor.click();
                return true;
            }
            history.pushState({}, "", cleanPath);
            window.dispatchEvent(new PopStateEvent("popstate"));
            setTimeout(function () {
                if (location.pathname !== cleanPath) {
                    window.location.assign("https://discord.com" + cleanPath);
                } else {
                    sendRouteUpdate(true);
                }
            }, 350);
            return true;
        } catch (_e) {
            try {
                window.location.assign("https://discord.com" + cleanPath);
                return true;
            } catch (_e2) {
                return false;
            }
        }
    };
    window.__cordBubbleNavigate = window.__navigateToChannel;

    // Retrieve current channel info for 1-tap pinning
    window.__getCurrentChannelInfo = function () {
        var path = location.pathname || "/channels/@me";
        var title = cleanTitleForTab(document.title || "Discord");
        var icon = "";
        try {
            var headerImg = document.querySelector('[class*="channelName_"] img, [class*="upperContainer_"] img[src*="cdn.discordapp.com"]');
            if (headerImg && headerImg.src) {
                icon = String(headerImg.src);
            }
        } catch (_e) {}
        return JSON.stringify({
            url: "https://discord.com" + path,
            path: path,
            title: title,
            icon: icon
        });
    };

    window.__cordBubbleProbeState = function () {
        sendRouteUpdate(true);
    };

    var kbTapStart = null;
    function installKeyboardDismissHooks() {
        try {
            var isEditable = function (el) {
                if (!el || el.nodeType !== 1) return false;
                var tag = String(el.tagName || "").toUpperCase();
                if (tag === "INPUT" || tag === "TEXTAREA") return true;
                if (el.getAttribute && el.getAttribute("role") === "textbox") return true;
                if (el.getAttribute && el.getAttribute("contenteditable") === "true") return true;
                return false;
            };
            document.addEventListener("focusin", function (e) {
                if (isEditable(e.target)) postToNative({ type: "input_focus_state", focused: true });
            }, true);
            document.addEventListener("focusout", function (e) {
                if (isEditable(e.target)) {
                    setTimeout(function () {
                        if (!isEditable(document.activeElement)) {
                            postToNative({ type: "input_focus_state", focused: false });
                        }
                    }, 80);
                }
            }, true);
            document.addEventListener("pointerdown", function (e) {
                if (e.pointerType === "mouse" && e.button !== 0) { kbTapStart = null; return; }
                kbTapStart = { x: e.clientX || 0, y: e.clientY || 0, t: Date.now(), target: e.target };
            }, { passive: true, capture: true });
            document.addEventListener("pointerup", function (e) {
                var st = kbTapStart;
                kbTapStart = null;
                if (!st) return;
                var dx = (e.clientX || 0) - st.x;
                var dy = (e.clientY || 0) - st.y;
                if ((dx * dx + dy * dy) >= 64 || (Date.now() - st.t) >= 260) return;
                var t = st.target;
                if (!t || !t.closest) return;
                if (!t.closest('[class*="messagesWrapper_"], [class*="scroller_"], [data-list-id="chat-messages"]')) return;
                if (t.closest('a, button, input, textarea, select, [role="textbox"], [contenteditable="true"], img, video, audio, [class*="spoiler"], [class*="channelTextArea_"], [class*="form_"], .cb-msg-bar, .cb-tr-btn, #fc-native-send-btn, .fc-overlay-close-btn')) return;
                try {
                    if (document.activeElement && typeof document.activeElement.blur === "function") {
                        document.activeElement.blur();
                    }
                    if (window.getSelection && window.getSelection().removeAllRanges) {
                        window.getSelection().removeAllRanges();
                    }
                } catch (_e) {}
                postToNative({ type: "request_hide_keyboard" });
            }, { passive: true, capture: true });
        } catch (err) {
            recordBootErr("kbHooks", err);
        }
    }

    function boot() {
        try { ensureFreezeStyle(); } catch (e) { recordBootErr("bootFreeze", e); }
        try { attachTitleObserver(); } catch (e) { recordBootErr("bootTitle", e); }
        try { attachDomMessageObserver(); } catch (e) { recordBootErr("bootDomObs", e); }
        try { installKeyboardDismissHooks(); } catch (e) { recordBootErr("bootKb", e); }
        try { sendRouteUpdate(true); } catch (e) { recordBootErr("bootRoute", e); }
        try { startHeartbeat(); } catch (e) { recordBootErr("bootHb", e); }
        window.__cbBridgeBooted = true;
        // Re-check lazy chat list attachment after SPA mounts
        setTimeout(attachDomMessageObserver, 2500);
        setTimeout(attachDomMessageObserver, 6500);
        postToNative({ type: "bridge_ready", path: location.pathname || "" });
    }

    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", boot, { once: true });
    } else {
        boot();
    }
})();
