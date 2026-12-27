(function () {
    "use strict";

    if (window.__cordBubbleInstalled) {
        return;
    }
    window.__cordBubbleInstalled = true;

    var STYLE_ID = "cordbubble-compact-style";
    var FREEZE_STYLE_ID = "cordbubble-freeze-style";
    var HIDDEN_CLASS = "cordbubble-hidden";
    var notifHandlers = Object.create(null);
    var notifCounter = 0;
    var lastTitle = "";
    var lastPath = "";
    var lastUnreadSig = "";
    var isCurrentlyHidden = false;

    function postToNative(payload) {
        try {
            if (window.CordBubbleBridge && typeof window.CordBubbleBridge.postMessage === "function") {
                window.CordBubbleBridge.postMessage(JSON.stringify(payload));
            }
        } catch (_err) {
            // Silently ignore if bridge is unavailable on non-matching frame
        }
    }

    // 1. Keep page logically visible so Discord Web keeps sockets & notifications responsive
    try {
        Object.defineProperty(document, "visibilityState", {
            configurable: true,
            get: function () { return "visible"; }
        });
        Object.defineProperty(document, "hidden", {
            configurable: true,
            get: function () { return false; }
        });
        Object.defineProperty(document, "webkitVisibilityState", {
            configurable: true,
            get: function () { return "visible"; }
        });
        Object.defineProperty(document, "webkitHidden", {
            configurable: true,
            get: function () { return false; }
        });
    } catch (_err) {
        // Ignore on engines that lock these descriptors
    }

    // 2. Freeze GIF/video/CSS animation when overlay panel is hidden
    function ensureFreezeStyle() {
        var root = document.head || document.documentElement;
        if (!root || document.getElementById(FREEZE_STYLE_ID)) return;
        var st = document.createElement("style");
        st.id = FREEZE_STYLE_ID;
        st.textContent =
            "html." + HIDDEN_CLASS + " *, html." + HIDDEN_CLASS + " *::before, html." + HIDDEN_CLASS + " *::after {" +
            "  animation-play-state: paused !important;" +
            "  transition: none !important;" +
            "}" +
            "html." + HIDDEN_CLASS + " video { opacity: 0.01 !important; }";
        root.appendChild(st);
    }

    function setHiddenState(hidden) {
        isCurrentlyHidden = !!hidden;
        var docEl = document.documentElement;
        if (!docEl) return;
        ensureFreezeStyle();
        if (isCurrentlyHidden) {
            docEl.classList.add(HIDDEN_CLASS);
            var videos = document.querySelectorAll("video");
            for (var i = 0; i < videos.length; i++) {
                try {
                    if (!videos[i].paused) {
                        videos[i].dataset.cbWasPlaying = "1";
                        videos[i].pause();
                    }
                } catch (_e) {}
            }
        } else {
            docEl.classList.remove(HIDDEN_CLASS);
            var paused = document.querySelectorAll("video[data-cb-was-playing='1']");
            for (var j = 0; j < paused.length; j++) {
                try {
                    paused[j].removeAttribute("data-cb-was-playing");
                    var playPromise = paused[j].play();
                    if (playPromise && typeof playPromise.catch === "function") {
                        playPromise.catch(function () {});
                    }
                } catch (_e) {}
            }
        }
    }

    // 3. Intercept Notification constructor while preserving original onclick for 0ms channel switch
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

        // Keep map bounded
        var keys = Object.keys(notifHandlers);
        if (keys.length > 30) {
            delete notifHandlers[keys[0]];
        }

        setTimeout(function () {
            if (typeof self.onshow === "function") {
                try { self.onshow(new Event("show")); } catch (_e) {}
            }
            postToNative({
                type: "notification",
                id: id,
                title: self.title,
                body: self.body,
                tag: self.tag,
                path: location.pathname || ""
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
        window.Notification = CordBubbleNotification;
    } catch (_err) {
        if (NativeNotification) {
            window.Notification = NativeNotification;
        }
    }

    // 4. Parse unread indicator from <title> (works even with DND enabled)
    function parseAndSendUnread() {
        var t = document.title || "";
        var matchParen = t.match(/^\((\d+)\)\s*/);
        var count = 0;
        var hasDot = false;
        if (matchParen) {
            count = parseInt(matchParen[1], 10) || 0;
            hasDot = count > 0;
        } else if (/^[\u2022\u25CF\*•]\s*/.test(t) || t.indexOf("•") === 0) {
            hasDot = true;
        }
        var sig = count + "|" + (hasDot ? "1" : "0");
        if (sig !== lastUnreadSig) {
            lastUnreadSig = sig;
            postToNative({
                type: "unread",
                count: count,
                hasDot: hasDot,
                title: t
            });
        }
    }

    function detectAppReady() {
        var p = location.pathname || "";
        if (p.indexOf("/channels") === 0) {
            return true;
        }
        if (document.querySelector('nav[aria-label]') && !p.startsWith("/login") && !p.startsWith("/register")) {
            return true;
        }
        return false;
    }

    function extractChannelId(pathname) {
        var m = (pathname || "").match(/^\/channels\/(@me|\d+)\/(\d+)/);
        return m ? m[2] : "";
    }

    function cleanTitleForTab(rawTitle) {
        var cleaned = (rawTitle || "")
            .replace(/^\(\d+\)\s*/, "")
            .replace(/^[\u2022\u25CF•\*]\s*/, "")
            .replace(/\s*\|\s*Discord\s*$/i, "")
            .replace(/\s*-\s*Discord\s*$/i, "")
            .trim();
        return cleaned || "Discord";
    }

    function sendRouteUpdate(force) {
        var p = location.pathname || "";
        var t = document.title || "";
        if (!force && p === lastPath && t === lastTitle) return;
        lastPath = p;
        lastTitle = t;
        postToNative({
            type: "route",
            path: p,
            channelId: extractChannelId(p),
            title: cleanTitleForTab(t),
            rawTitle: t,
            isAppReady: detectAppReady()
        });
        parseAndSendUnread();
    }

    // 5. Hook SPA navigation (pushState / replaceState / popstate)
    function wrapHistory(methodName) {
        var orig = history[methodName];
        if (typeof orig !== "function") return;
        history[methodName] = function () {
            var res = orig.apply(this, arguments);
            setTimeout(function () { sendRouteUpdate(false); }, 60);
            setTimeout(function () { sendRouteUpdate(false); }, 350);
            return res;
        };
    }
    wrapHistory("pushState");
    wrapHistory("replaceState");
    window.addEventListener("popstate", function () {
        setTimeout(function () { sendRouteUpdate(false); }, 60);
    });

    // 6. Observe <title> changes continuously
    function attachTitleObserver() {
        var head = document.head || document.documentElement;
        if (!head) return;
        var observer = new MutationObserver(function () {
            parseAndSendUnread();
            if (document.title !== lastTitle) {
                sendRouteUpdate(false);
            }
        });
        observer.observe(head, {
            childList: true,
            subtree: true,
            characterData: true
        });
    }

    // 7. Public control API called by Kotlin via evaluateJavascript (no secrets exposed)
    window.__cordBubbleSetHidden = setHiddenState;

    window.__cordBubbleSetCompactCss = function (enabled, cssText) {
        var existing = document.getElementById(STYLE_ID);
        if (!enabled) {
            if (existing && existing.parentNode) {
                existing.parentNode.removeChild(existing);
            }
            return;
        }
        var root = document.head || document.documentElement;
        if (!root) return;
        if (!existing) {
            existing = document.createElement("style");
            existing.id = STYLE_ID;
            root.appendChild(existing);
        }
        if (typeof cssText === "string" && cssText.length > 0) {
            existing.textContent = cssText;
        }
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

    window.__cordBubbleNavigate = function (targetPath) {
        if (!targetPath || typeof targetPath !== "string") return false;
        if (targetPath.charAt(0) !== "/") return false;
        if (location.pathname === targetPath) return true;
        try {
            var anchor = document.querySelector('a[href="' + targetPath.replace(/"/g, '\\"') + '"]');
            if (anchor) {
                anchor.click();
                return true;
            }
            history.pushState({}, "", targetPath);
            window.dispatchEvent(new PopStateEvent("popstate"));
            setTimeout(function () { sendRouteUpdate(true); }, 100);
            return true;
        } catch (_e) {
            return false;
        }
    };

    window.__cordBubbleProbeState = function () {
        sendRouteUpdate(true);
    };

    function boot() {
        ensureFreezeStyle();
        attachTitleObserver();
        sendRouteUpdate(true);
        postToNative({ type: "bridge_ready", path: location.pathname || "" });
    }

    if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", boot, { once: true });
    } else {
        boot();
    }

    // Periodic safety heartbeat for SPA title changes missed by early boot
    setInterval(function () {
        parseAndSendUnread();
        if (location.pathname !== lastPath) {
            sendRouteUpdate(false);
        }
    }, 2500);
})();
