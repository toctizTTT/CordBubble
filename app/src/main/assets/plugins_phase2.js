(function () {
    "use strict";

    var core = window.__FloatCordCore || window.__CordBubbleCore;
    if (!core || typeof core.registerPlugin !== "function") return;
    if (window.__fcPhase2Loaded) return;
    window.__FLOATCORD_BOOT_ERRORS__ = window.__FLOATCORD_BOOT_ERRORS__ || [];
    var _origReg = core.registerPlugin;
    function safeReg(def) {
        try { _origReg(def); }
        catch (err) {
            try { window.__FLOATCORD_BOOT_ERRORS__.push("p2:" + (def && def.id) + ": " + String((err && err.message) || err)); } catch (_e) {}
        }
    }
    // Keep legacy call sites routed through safeReg without infinite recursion
    core = Object.create(core);
    core.registerPlugin = safeReg;

    function getCfg() {
        try { return (core.getConfig && core.getConfig()) || window.__FLOATCORD_BOOT_CONFIG__ || window.__CORDBUBBLE_BOOT_CONFIG__ || {}; }
        catch (_e) { return {}; }
    }
    function getSettings() {
        var c = getCfg();
        return (c && c.pluginSettings && typeof c.pluginSettings === "object") ? c.pluginSettings : {};
    }
    function post(payload) {
        try {
            if (window.CordBubbleBridge && typeof window.CordBubbleBridge.postMessage === "function") {
                window.CordBubbleBridge.postMessage(JSON.stringify(payload));
            }
        } catch (_e) {}
    }
    function copyTextSafe(text) {
        var s = String(text || "");
        if (!s) return;
        try {
            if (navigator.clipboard && navigator.clipboard.writeText) {
                navigator.clipboard.writeText(s).catch(function () { post({ type: "copy_text", text: s }); });
            } else {
                post({ type: "copy_text", text: s });
            }
        } catch (_e) {
            post({ type: "copy_text", text: s });
        }
        post({ type: "haptic", kind: "tick" });
    }
    function parseCsv(val) {
        return String(val || "").split(/[,;\n]/).map(function (x) { return x.trim().toLowerCase(); }).filter(Boolean);
    }
    function parseJsonMap(raw) {
        if (raw && typeof raw === "object") return raw;
        try {
            var o = JSON.parse(String(raw || "{}"));
            return (o && typeof o === "object") ? o : {};
        } catch (_e) { return {}; }
    }
    function getComposer() {
        return document.querySelector('[role="textbox"][contenteditable="true"], [class*="slateTextArea_"][contenteditable="true"]');
    }
    var internalPasteFlag = false;
    function notifySendBtnSync() {
        try {
            if (typeof core.syncSendButtonState === "function") core.syncSendButtonState(null);
        } catch (_e) {}
    }
    function insertIntoComposer(text) {
        var box = getComposer();
        if (!box) return false;
        var s = String(text || "");
        try {
            box.focus();
            var beforeTxt = String(box.textContent || "");
            // 1. Standard Slate InputEvent("beforeinput")
            if (typeof InputEvent === "function" && typeof box.dispatchEvent === "function") {
                try {
                    box.dispatchEvent(new InputEvent("beforeinput", {
                        inputType: "insertText",
                        data: s,
                        bubbles: true,
                        cancelable: true
                    }));
                } catch (_eIn) {}
            }
            // 2. Synthetic ClipboardEvent("paste") with internal flag so ClearURLs never loops
            if (String(box.textContent || "") === beforeTxt && typeof DataTransfer === "function" && typeof ClipboardEvent === "function") {
                try {
                    var dt = new DataTransfer();
                    dt.setData("text/plain", s);
                    internalPasteFlag = true;
                    box.dispatchEvent(new ClipboardEvent("paste", {
                        clipboardData: dt,
                        bubbles: true,
                        cancelable: true
                    }));
                } catch (_eCp) {
                } finally {
                    internalPasteFlag = false;
                }
            }
            // 3. Final fallback for legacy Chromium WebViews
            if (String(box.textContent || "") === beforeTxt && typeof document.execCommand === "function") {
                document.execCommand("insertText", false, s);
            }
            notifySendBtnSync();
            return true;
        } catch (_e) {
            return false;
        }
    }
    function getMessageText(itemEl) {
        if (!itemEl) return "";
        var content = itemEl.querySelector('[id^="message-content-"], [class*="messageContent_"]');
        return content ? (content.textContent || "").trim() : "";
    }
    function getMessageMeta(itemEl) {
        var id = "";
        var chId = "";
        var m = String((itemEl && itemEl.id) || "").match(/chat-messages-(\d+)-(\d+)/);
        if (m) { chId = m[1]; id = m[2]; }
        var guildMatch = String(location.pathname || "").match(/^\/channels\/(@me|\d+)\//);
        var guildId = guildMatch ? guildMatch[1] : "@me";
        var img = itemEl ? itemEl.querySelector('img[src*="/avatars/"]') : null;
        var um = img ? String(img.src || "").match(/\/avatars\/(\d+)\//) : null;
        var authorEl = itemEl ? itemEl.querySelector('[class*="username_"]') : null;
        return {
            messageId: id,
            channelId: chId,
            guildId: guildId,
            userId: um ? um[1] : "",
            author: authorEl ? (authorEl.textContent || "").trim() : "",
            link: (id && chId) ? ("https://discord.com/channels/" + guildId + "/" + chId + "/" + id) : location.href
        };
    }

    // 1. SwipeToReply
    var swipeStart = null;
    var swipeTouchStart = null, swipeTouchEnd = null;
    core.registerPlugin({
        id: "SwipeToReply",
        name: "Vuốt ngang để trả lời",
        description: "Vuốt trên khối tin nhắn để mở trả lời kèm rung nhẹ.",
        category: "messaging",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Vuốt ngang tin nhắn để trả lời");
            swipeTouchStart = function (e) {
                if (!e.touches || e.touches.length !== 1) { swipeStart = null; return; }
                var msg = e.target && e.target.closest ? e.target.closest('[id^="chat-messages-"]') : null;
                if (!msg) { swipeStart = null; return; }
                swipeStart = { el: msg, x: e.touches[0].clientX, y: e.touches[0].clientY };
            };
            swipeTouchEnd = function (e) {
                if (!swipeStart || !e.changedTouches || !e.changedTouches.length) return;
                var dx = e.changedTouches[0].clientX - swipeStart.x;
                var dy = Math.abs(e.changedTouches[0].clientY - swipeStart.y);
                var msgEl = swipeStart.el;
                swipeStart = null;
                if (Math.abs(dx) < 56 || dy > 28) return;
                var meta = getMessageMeta(msgEl);
                try {
                    var dispatcher = ctx.findStore("FluxDispatcher");
                    var channelStore = ctx.findStore("ChannelStore");
                    var ch = channelStore && channelStore.getChannel ? channelStore.getChannel(meta.channelId) : null;
                    var replyBtn = msgEl.querySelector('[aria-label*="Reply" i], [aria-label*="Trả lời" i]');
                    if (replyBtn) {
                        replyBtn.click();
                    } else if (dispatcher && ch && meta.messageId) {
                        dispatcher.dispatch({
                            type: "CREATE_PENDING_REPLY",
                            channel: ch,
                            message: { id: meta.messageId, channel_id: meta.channelId, author: { id: meta.userId, username: meta.author } },
                            shouldMention: false,
                            showMentionToggle: true
                        });
                    }
                    post({ type: "haptic", kind: "tick" });
                    ctx.bumpHit("Đã vuốt trả lời");
                } catch (err) { ctx.recordError(err); }
            };
            document.addEventListener("touchstart", swipeTouchStart, { passive: true });
            document.addEventListener("touchend", swipeTouchEnd, { passive: true });
        },
        onUnmount: function () {
            if (swipeTouchStart) document.removeEventListener("touchstart", swipeTouchStart);
            if (swipeTouchEnd) document.removeEventListener("touchend", swipeTouchEnd);
            swipeTouchStart = null; swipeTouchEnd = null;
        }
    });

    // 2. DoubleTapAction
    var dblTapHandler = null;
    var lastTap = { id: "", t: 0 };
    core.registerPlugin({
        id: "DoubleTapAction",
        name: "Chạm đúp sửa tin hoặc thả cảm xúc",
        description: "Chạm 2 lần tin của mình để sửa, tin người khác để thả emoji nhanh.",
        category: "messaging",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Chạm đúp tin để sửa hoặc thả emoji");
            dblTapHandler = function (e) {
                var target = e.target;
                if (!target || !target.closest || target.closest("button,a,input,textarea,.cb-msg-bar,.cb-tr-btn")) return;
                var msgEl = target.closest('[id^="chat-messages-"]');
                if (!msgEl) return;
                var now = Date.now();
                var meta = getMessageMeta(msgEl);
                if (!meta.messageId) return;
                if (lastTap.id === meta.messageId && (now - lastTap.t) < 320) {
                    lastTap = { id: "", t: 0 };
                    var userStore = ctx.findStore("UserStore");
                    var me = userStore && userStore.getCurrentUser ? userStore.getCurrentUser() : null;
                    var isSelf = !!(me && meta.userId && String(me.id) === meta.userId);
                    if (isSelf) {
                        var editBtn = msgEl.querySelector('[aria-label*="Edit" i], [aria-label*="Chỉnh sửa" i]');
                        if (editBtn) { editBtn.click(); post({ type: "haptic", kind: "tick" }); ctx.bumpHit("Đã chạm đúp sửa tin"); }
                    } else {
                        var emoji = String(getSettings().quickReactEmoji || "👍");
                        var reactBtn = msgEl.querySelector('[aria-label*="Add Reaction" i], [aria-label*="thêm biểu cảm" i]');
                        if (reactBtn) {
                            reactBtn.click();
                            setTimeout(function () {
                                var cand = document.querySelector('[aria-label*="' + emoji.replace(/"/g, "") + '"], [data-name*="' + emoji.replace(/"/g, "") + '"]');
                                if (cand) cand.click();
                            }, 180);
                        } else {
                            copyTextSafe(emoji);
                        }
                        post({ type: "haptic", kind: "tick" });
                        ctx.bumpHit("Đã chạm đúp thả cảm xúc");
                    }
                } else {
                    lastTap = { id: meta.messageId, t: now };
                }
            };
            document.addEventListener("click", dblTapHandler, true);
        },
        onUnmount: function () {
            if (dblTapHandler) document.removeEventListener("click", dblTapHandler, true);
            dblTapHandler = null;
        }
    });

    // 3. QuickMessageToolbar (supports BOTH Android touch long-press 520ms AND contextmenu!)
    var msgBarClick = null;
    var msgBarTouchStart = null, msgBarTouchMove = null, msgBarTouchEnd = null;
    var msgBarLpTimer = null, msgBarLpStart = null;
    core.registerPlugin({
        id: "QuickMessageToolbar",
        name: "Thanh sao chép nhanh trên tin nhắn",
        description: "Nhấn giữ tin nhắn để mở nút chép chữ, chép gốc, liên kết tin hoặc ID.",
        category: "messaging",
        defaultEnabled: true,
        styles:
            ".cb-msg-bar{display:inline-flex;gap:4px;margin-top:4px;flex-wrap:wrap;}" +
            ".cb-msg-btn{background:var(--fc-surface,#141414);color:var(--fc-text,#FAFAFA);border:1px solid var(--fc-border,#262626);border-radius:4px;font-size:10px;font-weight:700;padding:3px 7px;cursor:pointer;}" +
            ".cb-msg-btn:active{background:var(--fc-accent,#E31B1B);color:var(--fc-accent-ink,#FFFFFF);}",
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Nhấn giữ tin nhắn để hiện thanh chép");
            function openBarForTarget(target) {
                if (!target || !target.closest || target.closest("button,a,input,textarea,.cb-msg-bar,.cb-tr-btn")) return;
                var msgEl = target.closest('[id^="chat-messages-"]');
                if (!msgEl) return;
                var prev = document.querySelectorAll(".cb-msg-bar");
                for (var i = 0; i < prev.length; i++) {
                    if (prev[i].parentNode && prev[i].parentNode !== msgEl) prev[i].parentNode.removeChild(prev[i]);
                }
                var existing = msgEl.querySelector(".cb-msg-bar");
                if (existing) { existing.parentNode.removeChild(existing); return; }
                var meta = getMessageMeta(msgEl);
                var text = getMessageText(msgEl);
                var bar = document.createElement("div");
                bar.className = "cb-msg-bar";
                [
                    { label: "Chép", val: text },
                    { label: "Gốc", val: (msgEl.querySelector('[class*="messageContent_"]') ? (msgEl.querySelector('[class*="messageContent_"]').innerText || text) : text) },
                    { label: "Link", val: meta.link },
                    { label: "ID", val: meta.userId || meta.messageId }
                ].forEach(function (act) {
                    var b = document.createElement("button");
                    b.type = "button";
                    b.className = "cb-msg-btn";
                    b.textContent = act.label;
                    b.addEventListener("click", function (ev) {
                        ev.stopPropagation();
                        copyTextSafe(act.val);
                        b.textContent = "Đã chép";
                        ctx.bumpHit("Đã sao chép " + act.label);
                        setTimeout(function () { b.textContent = act.label; }, 900);
                    });
                    bar.appendChild(b);
                });
                msgEl.appendChild(bar);
                ctx.bumpHit("Đã mở thanh thao tác tin nhắn");
            }
            msgBarClick = function (e) { openBarForTarget(e.target); };
            msgBarTouchStart = function (e) {
                if (!e.touches || e.touches.length !== 1) return;
                var t = e.target;
                if (!t || !t.closest || !t.closest('[id^="chat-messages-"]')) return;
                msgBarLpStart = { x: e.touches[0].clientX, y: e.touches[0].clientY };
                if (msgBarLpTimer) clearTimeout(msgBarLpTimer);
                msgBarLpTimer = setTimeout(function () {
                    msgBarLpTimer = null;
                    openBarForTarget(t);
                    post({ type: "haptic", kind: "tick" });
                }, 520);
            };
            msgBarTouchMove = function (e) {
                if (!msgBarLpTimer || !msgBarLpStart || !e.touches || !e.touches.length) return;
                if (Math.abs(e.touches[0].clientX - msgBarLpStart.x) > 12 || Math.abs(e.touches[0].clientY - msgBarLpStart.y) > 12) {
                    clearTimeout(msgBarLpTimer);
                    msgBarLpTimer = null;
                }
            };
            msgBarTouchEnd = function () {
                if (msgBarLpTimer) { clearTimeout(msgBarLpTimer); msgBarLpTimer = null; }
            };
            document.addEventListener("contextmenu", msgBarClick, true);
            document.addEventListener("touchstart", msgBarTouchStart, { passive: true });
            document.addEventListener("touchmove", msgBarTouchMove, { passive: true });
            document.addEventListener("touchend", msgBarTouchEnd, { passive: true });
            document.addEventListener("touchcancel", msgBarTouchEnd, { passive: true });
        },
        onUnmount: function () {
            if (msgBarLpTimer) { clearTimeout(msgBarLpTimer); msgBarLpTimer = null; }
            if (msgBarClick) document.removeEventListener("contextmenu", msgBarClick, true);
            if (msgBarTouchStart) document.removeEventListener("touchstart", msgBarTouchStart);
            if (msgBarTouchMove) document.removeEventListener("touchmove", msgBarTouchMove);
            if (msgBarTouchEnd) {
                document.removeEventListener("touchend", msgBarTouchEnd);
                document.removeEventListener("touchcancel", msgBarTouchEnd);
            }
            msgBarClick = null; msgBarTouchStart = null; msgBarTouchMove = null; msgBarTouchEnd = null;
            var bars = document.querySelectorAll(".cb-msg-bar");
            for (var i = 0; i < bars.length; i++) if (bars[i].parentNode) bars[i].parentNode.removeChild(bars[i]);
        }
    });

    // 4. NoReplyMention
    core.registerPlugin({
        id: "NoReplyMention",
        name: "Tự tắt nhắc tên khi trả lời",
        description: "Gạt @BẬT thành @TẮT khi trả lời tin nhắn, trừ ngoại lệ.",
        category: "messaging",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Sẵn sàng tự tắt @ON khi trả lời");
            ctx.addDomPass(function () {
                var toggle = document.querySelector('[class*="mentionButton_"][aria-checked="true"], [class*="replyBar_"] [class*="mentionButton_"]');
                if (!toggle || toggle.dataset.cbNoMention === "1") return;
                var exceptions = parseCsv(getSettings().noReplyMentionExceptions);
                var barText = ((toggle.closest('[class*="replyBar_"]') || document.body).textContent || "").toLowerCase();
                for (var i = 0; i < exceptions.length; i++) {
                    if (exceptions[i] && barText.indexOf(exceptions[i]) >= 0) return;
                }
                if (toggle.getAttribute("aria-checked") === "true" || /on|bật/i.test(toggle.textContent || "")) {
                    toggle.dataset.cbNoMention = "1";
                    try { toggle.click(); ctx.bumpHit("Đã tự tắt nhắc tên khi trả lời"); } catch (_e) {}
                }
            });
        }
    });

    // 5. SilentTyping (uses unified fetch interceptor chain — never clobbers NoClientTelemetry!)
    var stOrigXhrOpen = null, stOrigXhrSend = null;
    core.registerPlugin({
        id: "SilentTyping",
        name: "Ẩn trạng thái đang nhập",
        description: "Chặn lời gọi startTyping để không hiện đang nhập...",
        category: "privacy",
        defaultEnabled: false,
        onMount: function (ctx) {
            var blocked = 0;
            ctx.setStat("ACTIVE", 0, "Đã gắn bộ chặn /typing");
            ctx.hookExport(["startTyping"], function (mod) {
                if (mod.__cbSilentWrapped) return;
                mod.__cbSilentWrapped = true;
                var orig = mod.startTyping;
                mod.startTyping = function () {
                    if (getCfg().enabledPlugins && getCfg().enabledPlugins.SilentTyping && !getCfg().safeMode) {
                        blocked += 1;
                        ctx.setStat("ACTIVE", blocked, "Đã chặn " + blocked + " tín hiệu đang nhập");
                        return;
                    }
                    return orig && orig.apply(this, arguments);
                };
            });
            ctx.addFetchInterceptor(function (url) {
                if (/\/channels\/\d+\/typing/i.test(url)) {
                    blocked += 1;
                    ctx.setStat("ACTIVE", blocked, "Đã chặn " + blocked + " tín hiệu đang nhập");
                    return Promise.resolve(new Response("", { status: 204 }));
                }
                return null;
            });
            if (window.XMLHttpRequest && !stOrigXhrOpen) {
                stOrigXhrOpen = XMLHttpRequest.prototype.open;
                stOrigXhrSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function (method, url) {
                    this.__cbBlockTyping = !getCfg().safeMode && /\/channels\/\d+\/typing/i.test(String(url || ""));
                    return stOrigXhrOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function () {
                    if (this.__cbBlockTyping) {
                        blocked += 1;
                        ctx.setStat("ACTIVE", blocked, "Đã chặn " + blocked + " tín hiệu đang nhập");
                        return;
                    }
                    return stOrigXhrSend.apply(this, arguments);
                };
            }
        },
        onUnmount: function (ctx) {
            ctx.removeFetchInterceptor();
            if (stOrigXhrOpen) { XMLHttpRequest.prototype.open = stOrigXhrOpen; stOrigXhrOpen = null; }
            if (stOrigXhrSend) { XMLHttpRequest.prototype.send = stOrigXhrSend; stOrigXhrSend = null; }
        }
    });

    // 6. SplitLargeMessages (manual confirm per chunk OR attach .txt — IME-safe!)
    var splitQueue = [];
    var splitListener = null;
    var splitBeforeInput = null;
    core.registerPlugin({
        id: "SplitLargeMessages",
        name: "Tự tách tin nhắn quá dài",
        description: "Khi vượt 2000 ký tự, cho chọn chèn từng đoạn hoặc đính kèm tệp .txt.",
        category: "messaging",
        defaultEnabled: true,
        styles:
            ".cb-split-bar{display:flex;align-items:center;gap:6px;padding:6px 8px;background:var(--fc-surface,#141414);border:1px solid var(--fc-border,#262626);border-radius:6px;margin:4px 8px;font-size:11px;color:var(--fc-text,#FAFAFA);}" +
            ".cb-split-bar button{background:var(--fc-accent,#E31B1B);color:var(--fc-accent-ink,#FFFFFF);border:0;border-radius:4px;padding:4px 8px;font-size:10.5px;font-weight:700;cursor:pointer;}",
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Sẵn sàng canh tin vượt 2000 ký tự");
            function showSplitBar(fullText) {
                var old = document.querySelector(".cb-split-bar");
                if (old && old.parentNode) old.parentNode.removeChild(old);
                var form = document.querySelector('form[class*="form_"]');
                if (!form) return;
                ctx.bumpHit("Đã mở thanh tách tin dài");
                var bar = document.createElement("div");
                bar.className = "cb-split-bar";
                var info = document.createElement("span");
                info.style.flex = "1";
                var chunks = [];
                var rem = fullText;
                while (rem.length > 0) {
                    if (rem.length <= 1900) { chunks.push(rem); break; }
                    var cut = rem.lastIndexOf("\n", 1900);
                    if (cut < 800) cut = rem.lastIndexOf(" ", 1900);
                    if (cut < 800) cut = 1900;
                    chunks.push(rem.slice(0, cut));
                    rem = rem.slice(cut).trimStart();
                }
                splitQueue = chunks;
                info.textContent = "Tin dài " + fullText.length + " ký tự (" + chunks.length + " đoạn).";
                var btnNext = document.createElement("button");
                btnNext.type = "button";
                btnNext.textContent = "Chèn đoạn 1/" + chunks.length;
                var idx = 0;
                btnNext.addEventListener("click", function () {
                    var box = getComposer();
                    if (!box || idx >= splitQueue.length) return;
                    box.focus();
                    if (typeof document.execCommand === "function") document.execCommand("selectAll", false, null);
                    insertIntoComposer(splitQueue[idx]);
                    idx += 1;
                    if (idx >= splitQueue.length) {
                        if (bar.parentNode) bar.parentNode.removeChild(bar);
                    } else {
                        btnNext.textContent = "Chèn đoạn " + (idx + 1) + "/" + splitQueue.length;
                    }
                });
                var btnTxt = document.createElement("button");
                btnTxt.type = "button";
                btnTxt.textContent = "Gửi .txt";
                btnTxt.addEventListener("click", function () {
                    try {
                        var file = new File([fullText], "message_" + Date.now() + ".txt", { type: "text/plain" });
                        var dt = new DataTransfer();
                        dt.items.add(file);
                        var box = getComposer();
                        if (box) box.dispatchEvent(new ClipboardEvent("paste", { clipboardData: dt, bubbles: true, cancelable: true }));
                        if (bar.parentNode) bar.parentNode.removeChild(bar);
                    } catch (_e) {}
                });
                var btnClose = document.createElement("button");
                btnClose.type = "button";
                btnClose.style.background = "var(--fc-surface-elevated,#262626)";
                btnClose.style.color = "var(--fc-text,#FAFAFA)";
                btnClose.textContent = "Đóng";
                btnClose.addEventListener("click", function () {
                    if (bar.parentNode) bar.parentNode.removeChild(bar);
                });
                bar.appendChild(info);
                bar.appendChild(btnNext);
                bar.appendChild(btnTxt);
                bar.appendChild(btnClose);
                form.insertBefore(bar, form.firstChild);
            }
            splitListener = function (e) {
                if (e.key !== "Enter" || e.shiftKey) return;
                var box = getComposer();
                if (!box || (e.target !== box && !box.contains(e.target))) return;
                var txt = (box.innerText || box.textContent || "").trim();
                if (txt.length > 2000) {
                    e.preventDefault();
                    e.stopPropagation();
                    showSplitBar(txt);
                }
            };
            splitBeforeInput = function (e) {
                if (e.inputType !== "insertParagraph") return;
                var box = getComposer();
                if (!box || (e.target !== box && !box.contains(e.target))) return;
                var txt = (box.innerText || box.textContent || "").trim();
                if (txt.length > 2000) {
                    e.preventDefault();
                    showSplitBar(txt);
                }
            };
            document.addEventListener("keydown", splitListener, true);
            document.addEventListener("beforeinput", splitBeforeInput, true);
        },
        onUnmount: function () {
            if (splitListener) document.removeEventListener("keydown", splitListener, true);
            if (splitBeforeInput) document.removeEventListener("beforeinput", splitBeforeInput, true);
            splitListener = null; splitBeforeInput = null;
            var old = document.querySelector(".cb-split-bar");
            if (old && old.parentNode) old.parentNode.removeChild(old);
        }
    });

    // 7. QuickMacros (supports BOTH keydown AND Android IME input!)
    var macroListener = null, macroInputListener = null;
    core.registerPlugin({
        id: "QuickMacros",
        name: "Gõ tắt tự bung câu",
        description: "Tự thay thế câu tắt (;dc, /shrug, ;ok) trước khi gửi.",
        category: "messaging",
        defaultEnabled: true,
        onMount: function (ctx) {
            var macrosCount = Object.keys(parseJsonMap(getSettings().quickMacros)).length;
            ctx.setStat(macrosCount > 0 ? "ACTIVE" : "WAITING", macrosCount, macrosCount > 0 ? ("Đã nạp " + macrosCount + " phím tắt") : "Chưa có câu tắt nào");
            function tryExpandMacro(box, trailingChar) {
                var macros = parseJsonMap(getSettings().quickMacros);
                var txt = (box.textContent || "");
                var baseTxt = trailingChar && txt.endsWith(trailingChar) ? txt.slice(0, -trailingChar.length) : txt;
                for (var key in macros) {
                    if (!key || !Object.prototype.hasOwnProperty.call(macros, key)) continue;
                    if (baseTxt.endsWith(key)) {
                        var val = String(macros[key] || "");
                        try {
                            var delCount = key.length + (trailingChar && txt.endsWith(trailingChar) ? trailingChar.length : 0);
                            for (var d = 0; d < delCount; d++) document.execCommand("delete", false, null);
                            insertIntoComposer(val + trailingChar);
                            ctx.bumpHit("Đã bung " + key);
                        } catch (_e) {}
                        return true;
                    }
                }
                return false;
            }
            macroListener = function (e) {
                if (e.isComposing || e.keyCode === 229) return;
                if (e.key !== " " && e.key !== "Enter") return;
                var box = getComposer();
                if (!box || (e.target !== box && !box.contains(e.target))) return;
                if (tryExpandMacro(box, e.key === " " ? " " : "")) {
                    e.preventDefault();
                }
            };
            macroInputListener = function (e) {
                if (e.isComposing) return;
                if (e.inputType !== "insertText" || e.data !== " ") return;
                var box = getComposer();
                if (!box || (e.target !== box && !box.contains(e.target))) return;
                tryExpandMacro(box, " ");
            };
            document.addEventListener("keydown", macroListener, true);
            document.addEventListener("input", macroInputListener, true);
        },
        onUnmount: function () {
            if (macroListener) document.removeEventListener("keydown", macroListener, true);
            if (macroInputListener) document.removeEventListener("input", macroInputListener, true);
            macroListener = null; macroInputListener = null;
        }
    });

    // 8. TimestampPicker (UI Slot)
    core.registerPlugin({
        id: "TimestampPicker",
        name: "Chọn giờ tự đổi theo múi giờ",
        description: "Nút nhỏ cạnh ô nhập chèn <t:unix:R>.",
        category: "messaging",
        defaultEnabled: true,
        styles:
            ".cb-ts-btn{width:28px;height:28px;min-width:28px;max-width:28px;padding:0;margin:0 2px;display:inline-flex;align-items:center;justify-content:center;align-self:center;flex:0 0 28px;border:1px solid var(--fc-border,#262626);border-radius:6px;background:transparent;color:var(--fc-text-secondary,#A1A1AA);font-size:12px;font-weight:700;line-height:1;cursor:pointer;}" +
            ".cb-ts-btn:active{background:var(--fc-surface-elevated,#1C1C1C);color:var(--fc-text,#FAFAFA);}" +
            ".cb-ts-pop{position:fixed;bottom:68px;left:12px;right:12px;z-index:1200;background:var(--fc-surface,#141414);border:1px solid var(--fc-border,#262626);border-radius:8px;padding:12px;display:flex;flex-direction:column;gap:8px;color:var(--fc-text,#FAFAFA);font-size:12px;}" +
            ".cb-ts-row{display:flex;gap:6px;flex-wrap:wrap;}" +
            ".cb-ts-row button{background:var(--fc-accent,#E31B1B);color:var(--fc-accent-ink,#FFFFFF);border:0;border-radius:4px;padding:6px 10px;font-weight:700;font-size:11px;cursor:pointer;}",
        onMount: function (ctx) {
            ctx.setStat("WAITING", 0, "Đang chờ hàng nút trong ô nhập");
            ctx.registerSlot("message-input-bar", "ts-picker", function () {
                ctx.setStat("ACTIVE", 1, "Đã gắn nút T vào thanh công cụ ô nhập");
                var btn = document.createElement("button");
                btn.type = "button";
                btn.className = "cb-ts-btn";
                btn.textContent = "T";
                btn.title = "Chèn mốc thời gian";
                btn.addEventListener("click", function (ev) {
                    ev.stopPropagation();
                    var old = document.querySelector(".cb-ts-pop");
                    if (old && old.parentNode) { old.parentNode.removeChild(old); return; }
                    var pop = document.createElement("div");
                    pop.className = "cb-ts-pop";
                    var inp = document.createElement("input");
                    inp.type = "datetime-local";
                    inp.style.background = "var(--fc-canvas,#0A0A0A)";
                    inp.style.color = "var(--fc-text,#FAFAFA)";
                    inp.style.border = "1px solid var(--fc-border,#262626)";
                    inp.style.colorScheme = "light dark";
                    inp.style.padding = "6px";
                    var d = new Date(Date.now() - new Date().getTimezoneOffset() * 60000);
                    inp.value = d.toISOString().slice(0, 16);
                    var row = document.createElement("div");
                    row.className = "cb-ts-row";
                    [
                        { label: "Tương đối", fmt: "R" },
                        { label: "Đầy đủ", fmt: "F" },
                        { label: "Giờ", fmt: "t" },
                        { label: "Ngày", fmt: "d" }
                    ].forEach(function (f) {
                        var b = document.createElement("button");
                        b.type = "button";
                        b.textContent = f.label;
                        b.addEventListener("click", function () {
                            var unix = Math.floor((new Date(inp.value).getTime() || Date.now()) / 1000);
                            insertIntoComposer("<t:" + unix + ":" + f.fmt + ">");
                            if (pop.parentNode) pop.parentNode.removeChild(pop);
                        });
                        row.appendChild(b);
                    });
                    var closeBtn = document.createElement("button");
                    closeBtn.type = "button";
                    closeBtn.style.background = "var(--fc-surface-elevated,#262626)";
                    closeBtn.style.color = "var(--fc-text,#FAFAFA)";
                    closeBtn.textContent = "Đóng";
                    closeBtn.addEventListener("click", function () {
                        if (pop.parentNode) pop.parentNode.removeChild(pop);
                    });
                    row.appendChild(closeBtn);
                    pop.appendChild(inp);
                    pop.appendChild(row);
                    document.body.appendChild(pop);
                });
                return btn;
            });
        },
        onUnmount: function (ctx) {
            if (ctx && ctx.unregisterSlot) ctx.unregisterSlot("message-input-bar", "ts-picker");
            var old = document.querySelector(".cb-ts-pop");
            if (old && old.parentNode) old.parentNode.removeChild(old);
        }
    });

    // 9. BetterCodeblocks
    core.registerPlugin({
        id: "BetterCodeblocks",
        name: "Khung mã có nút chép nhanh",
        description: "Nút Copy Code 1 chạm và cuộn ngang mượt không vỡ khung.",
        category: "messaging",
        defaultEnabled: true,
        styles:
            '[class*="messagesWrapper_"] pre{position:relative !important;max-width:100% !important;overflow-x:auto !important;white-space:pre !important;padding-top:26px !important;border:1px solid var(--fc-border,#262626) !important;border-radius:6px !important;}' +
            ".cb-code-copy{position:absolute;top:4px;right:4px;z-index:5;background:var(--fc-surface,#141414);color:var(--fc-text,#FAFAFA);border:1px solid var(--fc-border,#262626);border-radius:4px;font-size:10px;font-weight:700;padding:2px 6px;cursor:pointer;}",
        onMount: function (ctx) {
            var attached = 0;
            ctx.setStat("WAITING", 0, "Chưa gặp khung mã trên kênh này");
            ctx.addDomPass(function () {
                var pres = document.querySelectorAll('[class*="messagesWrapper_"] pre');
                for (var i = 0; i < pres.length; i++) {
                    var pre = pres[i];
                    if (pre.querySelector(".cb-code-copy")) continue;
                    var btn = document.createElement("button");
                    btn.type = "button";
                    btn.className = "cb-code-copy";
                    btn.textContent = "Chép mã";
                    (function (p, b) {
                        b.addEventListener("click", function (ev) {
                            ev.stopPropagation();
                            var code = p.querySelector("code");
                            copyTextSafe(code ? code.textContent : p.textContent);
                            b.textContent = "Đã chép";
                            setTimeout(function () { b.textContent = "Chép mã"; }, 1000);
                        });
                    })(pre, btn);
                    pre.appendChild(btn);
                    attached += 1;
                    ctx.setStat("ACTIVE", attached, "Đã gắn nút cho " + attached + " khung mã");
                }
            });
        },
        onUnmount: function () {
            var btns = document.querySelectorAll(".cb-code-copy");
            for (var i = 0; i < btns.length; i++) if (btns[i].parentNode) btns[i].parentNode.removeChild(btns[i]);
        }
    });

    // Shared URL rewriter for ClearURLs & FixMediaLinks
    function rewriteUrlsInText(text, doClear, doFix) {
        return String(text || "").replace(/https?:\/\/[^\s<>]+/g, function (raw) {
            try {
                var u = new URL(raw);
                if (doFix) {
                    var h = u.hostname.toLowerCase().replace(/^www\./, "");
                    if (h === "x.com" || h === "twitter.com") u.hostname = "fxtwitter.com";
                    else if (h === "tiktok.com") u.hostname = "vxtiktok.com";
                    else if (h === "instagram.com") u.hostname = "ddinstagram.com";
                }
                if (doClear) {
                    var dropKeys = ["si", "fbclid", "gclid", "dclid", "msclkid", "igsh", "igshid", "ref", "ref_src", "ref_url", "spm", "feature", "share_id", "ab_channel"];
                    var toDel = [];
                    u.searchParams.forEach(function (_, k) {
                        var kl = k.toLowerCase();
                        if (dropKeys.indexOf(kl) >= 0 || kl.indexOf("utm_") === 0 || kl.indexOf("mc_") === 0 || kl.indexOf("mtm_") === 0) {
                            toDel.push(k);
                        }
                    });
                    for (var i = 0; i < toDel.length; i++) u.searchParams.delete(toDel[i]);
                }
                return u.toString();
            } catch (_e) { return raw; }
        });
    }

    var urlPasteListener = null;
    function ensureUrlPasteHook() {
        if (urlPasteListener) return;
        urlPasteListener = function (e) {
            if (internalPasteFlag) return;
            var en = getCfg().enabledPlugins || {};
            var doClear = !!en.ClearURLs && !getCfg().safeMode;
            var doFix = !!en.FixMediaLinks && !getCfg().safeMode;
            if (!doClear && !doFix) return;
            var box = getComposer();
            if (!box || (e.target !== box && !box.contains(e.target))) return;
            var raw = e.clipboardData ? e.clipboardData.getData("text/plain") : "";
            if (!raw || raw.indexOf("http") < 0) return;
            var next = rewriteUrlsInText(raw, doClear, doFix);
            if (next !== raw) {
                e.preventDefault();
                insertIntoComposer(next);
            }
        };
        document.addEventListener("paste", urlPasteListener, true);
    }

    // 10. ClearURLs
    core.registerPlugin({
        id: "ClearURLs",
        name: "Xóa mã theo dõi khỏi liên kết",
        description: "Loại bỏ ?si=, utm_*, fbclid khi dán hoặc mở link.",
        category: "privacy",
        defaultEnabled: true,
        onMount: function (ctx) {
            ensureUrlPasteHook();
            ctx.setStat("ACTIVE", 0, "Sẵn sàng lọc khi dán/mở liên kết");
        }
    });

    // 11. FixMediaLinks
    core.registerPlugin({
        id: "FixMediaLinks",
        name: "Sửa liên kết xem trước video/ảnh",
        description: "Đổi x.com -> fxtwitter, tiktok -> vxtiktok, instagram -> ddinstagram.",
        category: "messaging",
        defaultEnabled: false,
        onMount: function (ctx) {
            ensureUrlPasteHook();
            ctx.setStat("ACTIVE", 0, "Sẵn sàng đổi link khi dán/mở");
        }
    });

    // 12. EnhancedMediaViewer (Touch Double-Tap + Desktop dblclick, Pinch-to-zoom + Save)
    var mediaViewerClick = null, mediaTouchEnd = null;
    var lastImgTap = { src: "", t: 0 };
    core.registerPlugin({
        id: "EnhancedMediaViewer",
        name: "Phóng to và tải ảnh 1 chạm",
        description: "Chạm đúp ảnh để zoom 2 ngón ngay trong khung chat và lưu ảnh về bộ nhớ.",
        category: "messaging",
        defaultEnabled: true,
        styles:
            ".cb-mv-backdrop{position:fixed;inset:0;z-index:2000;background:var(--fc-canvas,#0A0A0A);display:flex;flex-direction:column;}" +
            ".cb-mv-top{display:flex;justify-content:space-between;padding:8px 12px;background:var(--fc-surface,#141414);border-bottom:1px solid var(--fc-border,#262626);gap:8px;}" +
            ".cb-mv-top button{background:var(--fc-accent,#E31B1B);color:var(--fc-accent-ink,#FFFFFF);border:0;border-radius:4px;padding:6px 12px;font-weight:700;font-size:12px;}" +
            ".cb-mv-stage{flex:1;overflow:hidden;display:flex;align-items:center;justify-content:center;touch-action:none;}" +
            ".cb-mv-stage img{max-width:100%;max-height:100%;transform-origin:center center;}",
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Chạm đúp ảnh trong chat để phóng to");
            function openViewerForImg(img) {
                if (!img || img.tagName !== "IMG") return;
                if (!img.closest('[class*="messagesWrapper_"], [role="log"]')) return;
                if (img.src.indexOf("/avatars/") >= 0 || img.src.indexOf("/emojis/") >= 0) return;
                var fullUrl = img.currentSrc || img.src || "";
                if (fullUrl.indexOf("https://") !== 0) return;
                ctx.bumpHit("Đã mở trình phóng to ảnh");
                var wrap = document.createElement("div");
                wrap.className = "cb-mv-backdrop";
                var top = document.createElement("div");
                top.className = "cb-mv-top";
                var btnSave = document.createElement("button");
                btnSave.type = "button";
                btnSave.textContent = "Tải về";
                btnSave.addEventListener("click", function () {
                    post({ type: "save_media", url: fullUrl, fileName: "floatcord_" + Date.now() + ".png" });
                });
                var btnClose = document.createElement("button");
                btnClose.type = "button";
                btnClose.style.background = "var(--fc-surface-elevated,#262626)";
                btnClose.style.color = "var(--fc-text,#FAFAFA)";
                btnClose.textContent = "Đóng";
                btnClose.addEventListener("click", function () {
                    if (wrap.parentNode) wrap.parentNode.removeChild(wrap);
                });
                top.appendChild(btnSave);
                top.appendChild(btnClose);
                var stage = document.createElement("div");
                stage.className = "cb-mv-stage";
                var viewImg = document.createElement("img");
                viewImg.src = fullUrl;
                var scale = 1, tx = 0, ty = 0, lastDist = 0, dragX = 0, dragY = 0;
                function applyT() { viewImg.style.transform = "translate(" + tx + "px," + ty + "px) scale(" + scale + ")"; }
                stage.addEventListener("touchstart", function (e) {
                    if (e.touches.length === 2) {
                        lastDist = Math.hypot(e.touches[0].clientX - e.touches[1].clientX, e.touches[0].clientY - e.touches[1].clientY);
                    } else if (e.touches.length === 1) {
                        dragX = e.touches[0].clientX - tx;
                        dragY = e.touches[0].clientY - ty;
                    }
                }, { passive: true });
                stage.addEventListener("touchmove", function (e) {
                    if (e.touches.length === 2 && lastDist > 0) {
                        var dist = Math.hypot(e.touches[0].clientX - e.touches[1].clientX, e.touches[0].clientY - e.touches[1].clientY);
                        scale = Math.max(1, Math.min(4, scale * (dist / lastDist)));
                        lastDist = dist;
                        applyT();
                    } else if (e.touches.length === 1 && scale > 1.05) {
                        tx = e.touches[0].clientX - dragX;
                        ty = e.touches[0].clientY - dragY;
                        applyT();
                    }
                }, { passive: true });
                stage.appendChild(viewImg);
                wrap.appendChild(top);
                wrap.appendChild(stage);
                document.body.appendChild(wrap);
            }
            mediaViewerClick = function (ev) { openViewerForImg(ev.target); };
            mediaTouchEnd = function (ev) {
                var img = ev.target;
                if (!img || img.tagName !== "IMG") return;
                var src = img.currentSrc || img.src || "";
                var now = Date.now();
                if (lastImgTap.src === src && (now - lastImgTap.t) < 320) {
                    lastImgTap = { src: "", t: 0 };
                    openViewerForImg(img);
                } else {
                    lastImgTap = { src: src, t: now };
                }
            };
            document.addEventListener("dblclick", mediaViewerClick, true);
            document.addEventListener("touchend", mediaTouchEnd, { passive: true });
        },
        onUnmount: function () {
            if (mediaViewerClick) document.removeEventListener("dblclick", mediaViewerClick, true);
            if (mediaTouchEnd) document.removeEventListener("touchend", mediaTouchEnd);
            mediaViewerClick = null; mediaTouchEnd = null;
            var mv = document.querySelectorAll(".cb-mv-backdrop");
            for (var i = 0; i < mv.length; i++) if (mv[i].parentNode) mv[i].parentNode.removeChild(mv[i]);
        }
    });

    // 13. VoiceMessagePlus
    var voiceSpeeds = [1, 1.25, 1.5, 2];
    core.registerPlugin({
        id: "VoiceMessagePlus",
        name: "Tăng tốc và tải tin nhắn thoại",
        description: "Chỉnh tốc độ 1x / 1.25x / 1.5x / 2x và lưu tệp .ogg.",
        category: "messaging",
        defaultEnabled: true,
        styles:
            ".cb-voice-bar{display:inline-flex;gap:4px;margin-top:4px;}" +
            ".cb-voice-btn{background:var(--fc-surface,#141414);color:var(--fc-text,#FAFAFA);border:1px solid var(--fc-border,#262626);border-radius:4px;font-size:10px;font-weight:700;padding:3px 7px;cursor:pointer;}",
        onMount: function (ctx) {
            var count = 0;
            ctx.setStat("WAITING", 0, "Chưa gặp tin nhắn thoại trên kênh");
            ctx.addDomPass(function () {
                var audios = document.querySelectorAll('[class*="messagesWrapper_"] audio');
                for (var i = 0; i < audios.length; i++) {
                    var aud = audios[i];
                    if (aud.dataset.cbVoicePlus === "1" || !aud.parentNode) continue;
                    aud.dataset.cbVoicePlus = "1";
                    count += 1;
                    ctx.setStat("ACTIVE", count, "Đã gắn điều khiển cho " + count + " tin thoại");
                    var bar = document.createElement("div");
                    bar.className = "cb-voice-bar";
                    var sIdx = 0;
                    var btnSpd = document.createElement("button");
                    btnSpd.type = "button";
                    btnSpd.className = "cb-voice-btn";
                    btnSpd.textContent = "1x";
                    var btnSave = document.createElement("button");
                    btnSave.type = "button";
                    btnSave.className = "cb-voice-btn";
                    btnSave.textContent = "Lưu .ogg";
                    (function (a, bs, bl) {
                        bs.addEventListener("click", function (ev) {
                            ev.stopPropagation();
                            sIdx = (sIdx + 1) % voiceSpeeds.length;
                            a.playbackRate = voiceSpeeds[sIdx];
                            bs.textContent = voiceSpeeds[sIdx] + "x";
                        });
                        bl.addEventListener("click", function (ev) {
                            ev.stopPropagation();
                            var src = a.currentSrc || a.src || (a.querySelector("source") && a.querySelector("source").src) || "";
                            if (src) post({ type: "save_media", url: src, fileName: "voice_" + Date.now() + ".ogg" });
                        });
                    })(aud, btnSpd, btnSave);
                    bar.appendChild(btnSpd);
                    bar.appendChild(btnSave);
                    aud.parentNode.appendChild(bar);
                }
            });
        },
        onUnmount: function () {
            var bs = document.querySelectorAll(".cb-voice-bar");
            for (var i = 0; i < bs.length; i++) if (bs[i].parentNode) bs[i].parentNode.removeChild(bs[i]);
        }
    });

    // 14. InlineTranslate (CSP-safe via Native bridge)
    var trCallbacks = Object.create(null);
    var trSeq = 0;
    window.__cbOnTranslateResult = function (reqId, ok, translatedText) {
        var box = trCallbacks[reqId];
        delete trCallbacks[reqId];
        if (!box) return;
        box.textContent = ok ? String(translatedText || "") : "Không dịch được tin này.";
    };
    core.registerPlugin({
        id: "InlineTranslate",
        name: "Dịch tin nhắn ngay bên dưới",
        description: "Nút Dịch gọn hiện bản dịch tiếng Việt ngay dưới tin gốc.",
        category: "messaging",
        defaultEnabled: true,
        styles:
            ".cb-tr-row{display:flex;justify-content:flex-start;width:100%;margin-top:2px;line-height:1.1;}" +
            '[data-cb-self="true"] .cb-tr-row{justify-content:flex-end;}' +
            '[data-cb-self="false"] .cb-tr-row{justify-content:flex-start;}' +
            ".cb-tr-btn{display:inline-flex;align-items:center;background:transparent;border:0;padding:0 2px;margin:0;color:var(--fc-text-secondary,#A1A1AA);font-size:10.5px;font-weight:500;line-height:1.2;opacity:0.65;cursor:pointer;text-align:left;}" +
            ".cb-tr-btn:active{opacity:1;color:var(--fc-text,#FAFAFA);}" +
            ".cb-tr-box{display:inline-block;max-width:85%;margin-top:3px;padding:4px 8px;border-left:2px solid var(--fc-accent,#E31B1B);border-radius:4px;background:var(--fc-surface,#141414);color:var(--fc-text,#FAFAFA);font-size:11.5px;line-height:1.35;text-align:left;}" +
            '[data-cb-self="true"] .cb-tr-box{align-self:flex-end;margin-left:auto;border-left:0;border-right:2px solid var(--fc-accent,#E31B1B);}' +
            '[data-cb-self="false"] .cb-tr-box{align-self:flex-start;margin-right:auto;}',
        onMount: function (ctx) {
            var attached = 0;
            ctx.setStat("WAITING", 0, "Đang chờ tin nhắn trên kênh");
            ctx.addDomPass(function () {
                var items = ctx.queryAll("messageItem");
                for (var i = 0; i < items.length; i++) {
                    var el = items[i];
                    if (el.querySelector(".cb-tr-btn")) continue;
                    var text = getMessageText(el).trim();
                    if (text.length < 2) continue;
                    if (!/[a-zA-Z0-9\u00C0-\u024F\u1E00-\u1EFF\u3000-\u9FFF\uAC00-\uD7AF\u0400-\u04FF]/.test(text)) continue;
                    var contents = el.querySelector('[class*="contents_"]');
                    var contentNode = el.querySelector('[id^="message-content-"], [class*="messageContent_"]');
                    var host = contents || el;
                    var row = document.createElement("div");
                    row.className = "cb-tr-row";
                    var btn = document.createElement("button");
                    btn.type = "button";
                    btn.className = "cb-tr-btn";
                    btn.textContent = "Dịch";
                    (function (msgEl, parentHost, trRow, b, t) {
                        b.addEventListener("click", function (ev) {
                            ev.stopPropagation();
                            var old = msgEl.querySelector(".cb-tr-box");
                            if (old && old.parentNode) { old.parentNode.removeChild(old); return; }
                            var box = document.createElement("div");
                            box.className = "cb-tr-box";
                            box.textContent = "Đang dịch…";
                            if (trRow.nextSibling && parentHost.insertBefore) {
                                parentHost.insertBefore(box, trRow.nextSibling);
                            } else {
                                parentHost.appendChild(box);
                            }
                            var reqId = "tr_" + (++trSeq);
                            trCallbacks[reqId] = box;
                            post({ type: "translate_text", reqId: reqId, text: t, targetLang: "vi" });
                        });
                    })(el, host, row, btn, text);
                    row.appendChild(btn);
                    if (contentNode && contentNode.parentNode === host && contentNode.nextSibling && host.insertBefore) {
                        host.insertBefore(row, contentNode.nextSibling);
                    } else {
                        host.appendChild(row);
                    }
                    attached += 1;
                    ctx.setStat("ACTIVE", attached, "Đã gắn nút Dịch lên " + attached + " tin nhắn");
                }
            });
        },
        onUnmount: function () {
            var a = document.querySelectorAll(".cb-tr-row,.cb-tr-btn,.cb-tr-box");
            for (var i = 0; i < a.length; i++) if (a[i].parentNode) a[i].parentNode.removeChild(a[i]);
        }
    });

    // 15. SessionMessageLogger (RAM-only, default OFF)
    var ramMsgCache = Object.create(null);
    var logDisp = null, logUpdateFn = null, logDelFn = null;
    core.registerPlugin({
        id: "SessionMessageLogger",
        name: "Giữ tin vừa xóa hoặc sửa trong RAM",
        description: "Chỉ lưu trong RAM phiên hiện tại, mất khi tải lại hoặc tắt bóng.",
        category: "privacy",
        defaultEnabled: false,
        styles:
            ".cb-log-tag{display:inline-block;margin-left:6px;padding:1px 5px;border-radius:3px;background:var(--fc-surface-elevated,#262626);color:var(--fc-danger,#E31B1B);font-size:9.5px;font-weight:700;}" +
            ".cb-log-old{opacity:0.62;font-style:italic;border-left:2px solid var(--fc-danger,#E31B1B);padding-left:6px;margin-top:2px;font-size:11.5px;}",
        onMount: function (ctx) {
            var disp = ctx.findStore("FluxDispatcher");
            if (disp && disp.subscribe) {
                logUpdateFn = function (ev) {
                    var m = ev && ev.message;
                    if (!m || !m.id || !m.content) return;
                    var prev = ramMsgCache[m.id];
                    if (prev && prev !== m.content) {
                        var el = document.getElementById("chat-messages-" + m.channel_id + "-" + m.id);
                        if (el && !el.querySelector(".cb-log-old")) {
                            var old = document.createElement("div");
                            old.className = "cb-log-old";
                            old.textContent = "Đã sửa (bản cũ): " + prev;
                            el.appendChild(old);
                        }
                    }
                    ramMsgCache[m.id] = m.content;
                };
                logDelFn = function (ev) {
                    var id = ev && ev.id;
                    if (!id) return;
                    var chId = ev.channelId || "";
                    var el = document.getElementById("chat-messages-" + chId + "-" + id);
                    if (el && !el.querySelector(".cb-log-tag")) {
                        el.style.opacity = "0.58";
                        var tag = document.createElement("span");
                        tag.className = "cb-log-tag";
                        tag.textContent = "Đã xóa";
                        el.appendChild(tag);
                    }
                };
                disp.subscribe("MESSAGE_UPDATE", logUpdateFn);
                disp.subscribe("MESSAGE_DELETE", logDelFn);
                logDisp = disp;
                ctx.setStat("ACTIVE", 0, "Đang ghi nhớ tin sửa/xóa trong RAM");
            } else {
                ctx.setStat("WAITING", 0, "Chưa tìm thấy FluxDispatcher (chỉ đệm DOM)");
            }
            ctx.addDomPass(function () {
                var items = ctx.queryAll("messageItem");
                for (var i = 0; i < items.length; i++) {
                    var meta = getMessageMeta(items[i]);
                    if (meta.messageId && !ramMsgCache[meta.messageId]) {
                        var txt = getMessageText(items[i]);
                        if (txt) ramMsgCache[meta.messageId] = txt;
                    }
                }
            });
        },
        onUnmount: function () {
            if (logDisp) {
                try {
                    if (logUpdateFn) logDisp.unsubscribe("MESSAGE_UPDATE", logUpdateFn);
                    if (logDelFn) logDisp.unsubscribe("MESSAGE_DELETE", logDelFn);
                } catch (_e) {}
            }
            ramMsgCache = Object.create(null);
            logDisp = null; logUpdateFn = null; logDelFn = null;
        }
    });

    // 16. PrivacyBlurMode (hold to peek)
    var peekDown = null, peekUp = null;
    core.registerPlugin({
        id: "PrivacyBlurMode",
        name: "Làm mờ nhanh chống nhìn trộm",
        description: "Làm mờ ảnh, tên và nội dung. Chạm giữ để xem tạm.",
        category: "privacy",
        defaultEnabled: false,
        styles:
            'html[data-cb-privacy-blur="1"] [class*="messagesWrapper_"] [class*="messageContent_"],' +
            'html[data-cb-privacy-blur="1"] [class*="messagesWrapper_"] [class*="username_"],' +
            'html[data-cb-privacy-blur="1"] [class*="messagesWrapper_"] img[class*="avatar_"]{filter:blur(7px) !important;transition:filter 120ms ease;}' +
            'html[data-cb-privacy-blur="1"] .cb-peek-clear,html[data-cb-privacy-blur="1"] .cb-peek-clear *{filter:none !important;}',
        onMount: function (ctx) {
            var active = getSettings().privacyBlurActive !== false;
            if (document.documentElement) document.documentElement.setAttribute("data-cb-privacy-blur", active ? "1" : "0");
            ctx.setStat(active ? "ACTIVE" : "WAITING", active ? 1 : 0, active ? "Đang làm mờ (giữ để xem)" : "Đã tắt tạm thời");
            peekDown = function (ev) {
                var m = ev.target && ev.target.closest ? ev.target.closest('[id^="chat-messages-"]') : null;
                if (m) m.classList.add("cb-peek-clear");
            };
            peekUp = function () {
                var ps = document.querySelectorAll(".cb-peek-clear");
                for (var i = 0; i < ps.length; i++) ps[i].classList.remove("cb-peek-clear");
            };
            document.addEventListener("pointerdown", peekDown, true);
            document.addEventListener("pointerup", peekUp, true);
            document.addEventListener("pointercancel", peekUp, true);
        },
        onConfigChange: function () {
            var active = !!getSettings().privacyBlurActive;
            if (document.documentElement) document.documentElement.setAttribute("data-cb-privacy-blur", active ? "1" : "0");
        },
        onUnmount: function () {
            if (document.documentElement) document.documentElement.removeAttribute("data-cb-privacy-blur");
            if (peekDown) document.removeEventListener("pointerdown", peekDown, true);
            if (peekUp) {
                document.removeEventListener("pointerup", peekUp, true);
                document.removeEventListener("pointercancel", peekUp, true);
            }
        }
    });

    // 17. KeywordHighlighter (DOM highlight ONLY in addDomPass; alerts fire strictly on real-time new messages!)
    var seenKeywordIds = Object.create(null);
    var kwSeededPath = "";
    var kwSeededIds = Object.create(null);
    var kwDispatcher = null;
    var kwFluxHandler = null;
    var kwRetryTimers = [];

    function noteKeywordId(id) {
        if (!id) return false;
        if (seenKeywordIds[id]) return false;
        seenKeywordIds[id] = true;
        var keys = Object.keys(seenKeywordIds);
        if (keys.length > 120) delete seenKeywordIds[keys[0]];
        return true;
    }

    core.registerPlugin({
        id: "KeywordHighlighter",
        name: "Tô sáng và báo từ khóa riêng",
        description: "Tô sáng tin chứa từ khóa tự chọn và báo nổi trên bóng.",
        category: "privacy",
        defaultEnabled: true,
        styles: ".cb-kw-hit{border-left:3px solid #E31B1B !important;background:rgba(227,27,27,0.12) !important;padding-left:6px !important;}",
        onMount: function (ctx) {
            kwSeededPath = "";
            kwSeededIds = Object.create(null);

            var retryDelays = [1000, 2000, 4000, 8000];
            var attemptIdx = 0;
            function attachKwFlux() {
                if (kwDispatcher) return;
                var dispatcher = ctx.findStore("FluxDispatcher");
                var userStore = ctx.findStore("UserStore");
                var channelStore = ctx.findStore("ChannelStore");
                if (!dispatcher || typeof dispatcher.subscribe !== "function") {
                    if (attemptIdx < retryDelays.length) {
                        kwRetryTimers.push(setTimeout(attachKwFlux, retryDelays[attemptIdx++]));
                    }
                    return;
                }
                kwFluxHandler = function (ev) {
                    try {
                        var msg = ev && ev.message;
                        if (!msg) return;
                        var kws = parseCsv(getSettings().keywords);
                        if (!kws.length) return;
                        var content = String(msg.content || "");
                        var contentLow = content.toLowerCase();
                        if (!contentLow || !kws.some(function (k) { return contentLow.indexOf(k) >= 0; })) return;
                        var me = (userStore && userStore.getCurrentUser) ? userStore.getCurrentUser() : null;
                        if (me && msg.author && String(msg.author.id) === String(me.id)) return;
                        var chId = String(msg.channel_id || (ev && ev.channelId) || "");
                        if (!chId) return;
                        var ch = (channelStore && channelStore.getChannel) ? channelStore.getChannel(chId) : null;
                        var guildId = String((ev && ev.guildId) || msg.guild_id || (ch && ch.guild_id) || "");
                        var pathStr = "/channels/" + (guildId || "@me") + "/" + chId;
                        var check = (typeof core.isAllowedDmOrPinned === "function")
                            ? core.isAllowedDmOrPinned(chId, guildId, ch, pathStr)
                            : { isDm: (!guildId || guildId === "@me"), isPinned: false, allowed: true };
                        if (!check.allowed) return;
                        var collapsed = (typeof core.isBubbleCollapsed === "function") ? core.isBubbleCollapsed() : true;
                        var curPathMatch = String(location.pathname || "").match(/^\/channels\/(?:@me|\d+)\/(\d+)/);
                        var viewingThisChannel = !!(curPathMatch && curPathMatch[1] === chId);
                        if (!collapsed && viewingThisChannel) return;
                        var msgId = String(msg.id || "");
                        if (msgId && !noteKeywordId(msgId)) return;
                        var sender = (msg.author && (msg.author.global_name || msg.author.username)) || (ch && ch.name) || "Từ khóa";
                        var avatarUrl = (msg.author && msg.author.id && msg.author.avatar)
                            ? ("https://cdn.discordapp.com/avatars/" + msg.author.id + "/" + msg.author.avatar + ".png?size=64")
                            : "";
                        if (window.__cbNoteRealMsgNotif) window.__cbNoteRealMsgNotif();
                        post({
                            type: "incoming_message_notification",
                            source: "keyword",
                            channelId: chId,
                            guildId: guildId || "@me",
                            channelName: (ch && ch.name) ? String(ch.name) : "",
                            messageId: msgId,
                            authorName: sender,
                            avatarUrl: avatarUrl,
                            content: content.slice(0, 180),
                            path: pathStr,
                            isDm: check.isDm,
                            isPinned: check.isPinned,
                            isMention: true
                        });
                        ctx.bumpHit("Báo từ khóa mới");
                    } catch (_e) {}
                };
                dispatcher.subscribe("MESSAGE_CREATE", kwFluxHandler);
                kwDispatcher = dispatcher;
            }
            attachKwFlux();

            ctx.addDomPass(function () {
                var kws = parseCsv(getSettings().keywords);
                var items = ctx.queryAll("messageItem");
                var curPath = String(location.pathname || "");
                if (curPath !== kwSeededPath) {
                    kwSeededPath = curPath;
                    kwSeededIds = Object.create(null);
                    for (var s = 0; s < items.length; s++) {
                        var sm = getMessageMeta(items[s]);
                        if (sm.messageId) kwSeededIds[sm.messageId] = true;
                    }
                }
                if (!kws.length) {
                    for (var c = 0; c < items.length; c++) items[c].classList.remove("cb-kw-hit");
                    ctx.setStat("WAITING", 0, "Chưa đặt từ khóa nào");
                    return;
                }
                var hits = 0;
                for (var i = 0; i < items.length; i++) {
                    var el = items[i];
                    var txt = getMessageText(el).toLowerCase();
                    var hit = !!txt && kws.some(function (k) { return txt.indexOf(k) >= 0; });
                    if (hit) {
                        hits += 1;
                        el.classList.add("cb-kw-hit");
                    } else {
                        el.classList.remove("cb-kw-hit");
                    }
                }
                // DOM-tail fallback ONLY when FluxDispatcher is unavailable and bubble is collapsed
                var collapsed = (typeof core.isBubbleCollapsed === "function") ? core.isBubbleCollapsed() : false;
                if (!kwDispatcher && collapsed && items.length > 0) {
                    var lastEl = items[items.length - 1];
                    var lastMeta = getMessageMeta(lastEl);
                    var lastTxt = getMessageText(lastEl);
                    if (lastMeta.messageId && !kwSeededIds[lastMeta.messageId]) {
                        kwSeededIds[lastMeta.messageId] = true;
                        var isSelf = lastEl.getAttribute("data-cb-self") === "true";
                        var lLow = lastTxt.toLowerCase();
                        if (!isSelf && lLow && kws.some(function (k) { return lLow.indexOf(k) >= 0; }) && noteKeywordId(lastMeta.messageId)) {
                            var gm = curPath.match(/^\/channels\/(@me|\d+)\/(\d+)/);
                            var gId = gm ? gm[1] : "@me";
                            var chIdFb = lastMeta.channelId || (gm ? gm[2] : "");
                            var chkFb = (typeof core.isAllowedDmOrPinned === "function")
                                ? core.isAllowedDmOrPinned(chIdFb, gId, null, curPath)
                                : { isDm: gId === "@me", isPinned: false, allowed: true };
                            if (chkFb.allowed) {
                                post({
                                    type: "incoming_message_notification",
                                    source: "keyword",
                                    channelId: chIdFb,
                                    guildId: gId,
                                    messageId: lastMeta.messageId,
                                    authorName: lastMeta.author || "Từ khóa",
                                    content: lastTxt.slice(0, 180),
                                    path: curPath,
                                    isDm: chkFb.isDm,
                                    isPinned: chkFb.isPinned,
                                    isMention: true
                                });
                            }
                        }
                    }
                }
                ctx.setStat("ACTIVE", hits, hits > 0 ? ("Tô sáng " + hits + " tin khớp từ khóa") : ("Đang canh " + kws.length + " từ khóa"));
            });
        },
        onUnmount: function () {
            for (var ti = 0; ti < kwRetryTimers.length; ti++) clearTimeout(kwRetryTimers[ti]);
            kwRetryTimers = [];
            if (kwDispatcher && kwFluxHandler) {
                try { kwDispatcher.unsubscribe("MESSAGE_CREATE", kwFluxHandler); } catch (_e) {}
            }
            kwDispatcher = null;
            kwFluxHandler = null;
            var hs = document.querySelectorAll(".cb-kw-hit");
            for (var i = 0; i < hs.length; i++) hs[i].classList.remove("cb-kw-hit");
        }
    });

    // 18. HideBlockedMessages (plus local Soft-Ignore with clean unmount restore)
    core.registerPlugin({
        id: "HideBlockedMessages",
        name: "Ẩn gọn tin nhắn đã chặn",
        description: "Ẩn dòng X tin nhắn bị chặn và hỗ trợ danh sách ẩn cục bộ.",
        category: "privacy",
        defaultEnabled: true,
        styles: '[class*="blockedSystemMessage_"],[class*="groupStart_"]:has([class*="blockedSystemMessage_"]){display:none !important;}',
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Đang ẩn tin bị chặn");
            ctx.addDomPass(function () {
                var cssHits = document.querySelectorAll('[class*="blockedSystemMessage_"]').length;
                var ignore = parseCsv(getSettings().softIgnoreList);
                var softHits = 0;
                if (ignore.length) {
                    var items = ctx.queryAll("messageItem");
                    for (var i = 0; i < items.length; i++) {
                        var meta = getMessageMeta(items[i]);
                        var nameLow = (meta.author || "").toLowerCase();
                        var hide = ignore.some(function (x) { return x === meta.userId || (nameLow && nameLow.indexOf(x) >= 0); });
                        if (hide) {
                            items[i].style.display = "none";
                            items[i].dataset.cbSoftHidden = "1";
                            softHits += 1;
                        }
                    }
                }
                var total = cssHits + softHits;
                ctx.setStat("ACTIVE", total, total > 0 ? ("Đã ẩn " + total + " tin nhắn") : "CSS đang chạy (chưa gặp tin bị chặn)");
            });
        },
        onUnmount: function () {
            var hidden = document.querySelectorAll('[data-cb-soft-hidden="1"]');
            for (var i = 0; i < hidden.length; i++) {
                hidden[i].style.display = "";
                hidden[i].removeAttribute("data-cb-soft-hidden");
            }
        }
    });

    // 19. ReadOnlyLock
    core.registerPlugin({
        id: "ReadOnlyLock",
        name: "Khóa tạm ô nhập khi chơi game",
        description: "Khóa ô gõ chữ, nút gửi ảnh và nút gọi tránh bấm nhầm.",
        category: "privacy",
        defaultEnabled: false,
        styles:
            'html[data-cb-readonly-lock="1"] form[class*="form_"],' +
            'html[data-cb-readonly-lock="1"] [aria-label*="Call" i],' +
            'html[data-cb-readonly-lock="1"] [aria-label*="Gọi" i],' +
            'html[data-cb-readonly-lock="1"] [class*="attachButton_"]{pointer-events:none !important;opacity:0.35 !important;}',
        onMount: function (ctx) {
            var active = getSettings().readOnlyLockActive !== false;
            if (document.documentElement) document.documentElement.setAttribute("data-cb-readonly-lock", active ? "1" : "0");
            ctx.setStat(active ? "ACTIVE" : "WAITING", active ? 1 : 0, active ? "Đang khóa ô nhập & nút gọi" : "Đã mở khóa tạm thời");
        },
        onConfigChange: function () {
            var active = !!getSettings().readOnlyLockActive;
            if (document.documentElement) document.documentElement.setAttribute("data-cb-readonly-lock", active ? "1" : "0");
        },
        onUnmount: function () {
            if (document.documentElement) document.documentElement.removeAttribute("data-cb-readonly-lock");
        }
    });

    // 20. LocalNicknames (restores original usernames on unmount!)
    core.registerPlugin({
        id: "LocalNicknames",
        name: "Biệt danh hiển thị trên máy",
        description: "Đặt biệt danh gợi nhớ cục bộ cho bạn bè.",
        category: "ui",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.addDomPass(function () {
                var nicks = parseJsonMap(getSettings().localNicknames);
                var keys = Object.keys(nicks);
                if (!keys.length) {
                    ctx.setStat("WAITING", 0, "Chưa đặt biệt danh nào");
                    return;
                }
                var items = ctx.queryAll("messageItem");
                var applied = 0;
                for (var i = 0; i < items.length; i++) {
                    var authorEl = items[i].querySelector('[class*="username_"]');
                    if (!authorEl) continue;
                    var meta = getMessageMeta(items[i]);
                    var orig = authorEl.dataset.cbOrigName || (authorEl.textContent || "").trim();
                    var mapped = nicks[meta.userId] || nicks[orig];
                    if (mapped && authorEl.textContent !== mapped) {
                        authorEl.dataset.cbOrigName = orig;
                        authorEl.textContent = String(mapped);
                        authorEl.title = orig;
                        applied += 1;
                    } else if (mapped) {
                        applied += 1;
                    }
                }
                ctx.setStat("ACTIVE", applied, applied > 0 ? ("Đã đổi " + applied + " tên hiển thị") : ("Đang chờ khớp " + keys.length + " biệt danh"));
            });
        },
        onUnmount: function () {
            var els = document.querySelectorAll("[data-cb-orig-name]");
            for (var i = 0; i < els.length; i++) {
                els[i].textContent = els[i].dataset.cbOrigName;
                els[i].removeAttribute("data-cb-orig-name");
            }
        }
    });

    // 21. CustomTimestamps (restores original timestamps on unmount!)
    core.registerPlugin({
        id: "CustomTimestamps",
        name: "Định dạng giờ 24h hoặc tương đối",
        description: "Đổi thời gian tin nhắn sang 24h hoặc dạng tương đối.",
        category: "ui",
        defaultEnabled: false,
        onMount: function (ctx) {
            ctx.addDomPass(function () {
                var mode = String(getSettings().timestampMode || "24h");
                var times = document.querySelectorAll('[class*="messagesWrapper_"] time[datetime]');
                var now = Date.now();
                var changed = 0;
                for (var i = 0; i < times.length; i++) {
                    var tEl = times[i];
                    var dt = new Date(tEl.getAttribute("datetime") || "");
                    if (isNaN(dt.getTime())) continue;
                    if (!tEl.dataset.cbOrigTime) tEl.dataset.cbOrigTime = tEl.textContent || "";
                    var out;
                    if (mode === "relative") {
                        var mins = Math.max(0, Math.floor((now - dt.getTime()) / 60000));
                        out = mins < 1 ? "vừa xong" : (mins < 60 ? (mins + "p trước") : (mins < 1440 ? (Math.floor(mins / 60) + "g trước") : (Math.floor(mins / 1440) + "n trước")));
                    } else {
                        var hh = String(dt.getHours()).padStart(2, "0");
                        var mm = String(dt.getMinutes()).padStart(2, "0");
                        var nowD = new Date(now);
                        var isToday = (nowD.getFullYear() === dt.getFullYear() && nowD.getMonth() === dt.getMonth() && nowD.getDate() === dt.getDate());
                        if (isToday) {
                            out = hh + ":" + mm;
                        } else {
                            var dd = String(dt.getDate()).padStart(2, "0");
                            var mo = String(dt.getMonth() + 1).padStart(2, "0");
                            out = hh + ":" + mm + " " + dd + "/" + mo;
                        }
                    }
                    if (tEl.textContent !== out) tEl.textContent = out;
                    changed += 1;
                }
                ctx.setStat(changed > 0 ? "ACTIVE" : "WAITING", changed, changed > 0 ? ("Đã định dạng " + changed + " nhãn giờ") : "Đang chờ nhãn giờ tin nhắn");
            });
        },
        onUnmount: function () {
            var ts = document.querySelectorAll("[data-cb-orig-time]");
            for (var i = 0; i < ts.length; i++) {
                ts[i].textContent = ts[i].dataset.cbOrigTime;
                ts[i].removeAttribute("data-cb-orig-time");
            }
        }
    });

    // 22. MiniProfileExtras (Snowflake creation date — ONLY inside Profile Popout/Modal, NEVER chat headers!)
    function snowflakeToDateStr(idStr) {
        if (!/^\d{15,21}$/.test(String(idStr || ""))) return "";
        try {
            var ms = (typeof BigInt === "function")
                ? Number((BigInt(idStr) >> BigInt(22)) + BigInt(1420070400000))
                : (Math.floor(Number(idStr) / 4194304) + 1420070400000);
            var d = new Date(ms);
            if (isNaN(d.getTime())) return "";
            return String(d.getDate()).padStart(2, "0") + "/" + String(d.getMonth() + 1).padStart(2, "0") + "/" + d.getFullYear();
        } catch (_e) { return ""; }
    }
    function extractProfileUserId(profileEl) {
        if (!profileEl) return "";
        var attrId = profileEl.getAttribute ? (profileEl.getAttribute("data-user-id") || "") : "";
        if (/^\d{15,21}$/.test(attrId)) return attrId;
        var nested = profileEl.querySelector ? profileEl.querySelector("[data-user-id]") : null;
        if (nested && nested.getAttribute) {
            var nid = nested.getAttribute("data-user-id") || "";
            if (/^\d{15,21}$/.test(nid)) return nid;
        }
        var media = profileEl.querySelector ? profileEl.querySelector('img[src*="/avatars/"], img[src*="/banners/"]') : null;
        if (media) {
            var mm = String(media.src || "").match(/\/(?:avatars|banners)\/(\d{15,21})\//);
            if (mm) return mm[1];
        }
        return "";
    }
    core.registerPlugin({
        id: "MiniProfileExtras",
        name: "Hiện ngày tạo tài khoản",
        description: "Giải mã ngày lập tài khoản khi mở thẻ hồ sơ (Popout/Modal).",
        category: "ui",
        defaultEnabled: true,
        styles: ".cb-created-tag{display:block;margin:6px 0 2px;color:var(--fc-text-secondary,#A1A1AA);font-size:11px;font-weight:500;}",
        onMount: function (ctx) {
            var count = 0;
            ctx.setStat("WAITING", 0, "Mở hồ sơ người dùng để hiện ngày tạo");
            ctx.addDomPass(function () {
                var leaked = document.querySelectorAll('[class*="messagesWrapper_"] .cb-created-tag, [id^="chat-messages-"] .cb-created-tag');
                for (var k = 0; k < leaked.length; k++) {
                    if (leaked[k].parentNode) leaked[k].parentNode.removeChild(leaked[k]);
                }
                var popouts = document.querySelectorAll('[class*="userPopout"], [class*="userProfileModal"], [class*="userProfileOuter"]');
                for (var i = 0; i < popouts.length; i++) {
                    var pop = popouts[i];
                    if (pop.closest && pop.closest('[class*="messagesWrapper_"], [id^="chat-messages-"]')) continue;
                    if (pop.querySelector(".cb-created-tag")) { count += 1; continue; }
                    var userId = extractProfileUserId(pop);
                    var dateStr = snowflakeToDateStr(userId);
                    if (!dateStr) continue;
                    var host = pop.querySelector('[class*="profileBody_"], [class*="body_"], [class*="container_"], [class*="section_"]') || pop;
                    var tag = document.createElement("div");
                    tag.className = "cb-created-tag";
                    tag.textContent = "Ngày tạo tài khoản: " + dateStr;
                    host.appendChild(tag);
                    count += 1;
                }
                if (count > 0) ctx.setStat("ACTIVE", count, "Đã gắn " + count + " ngày tạo vào hồ sơ");
            });
        },
        onUnmount: function () {
            var ts = document.querySelectorAll(".cb-created-tag");
            for (var i = 0; i < ts.length; i++) if (ts[i].parentNode) ts[i].parentNode.removeChild(ts[i]);
        }
    });

    // 23. CustomChatWallpaper (renders cleanly via opaque root layer in fc-layer-3-layout — zero fixed ::before bug!)
    function refreshWallpaperStat(ctx) {
        var s = getSettings();
        var wallUrl = s.chatWallpaperUrl || "";
        // Remove any legacy extra CSS rule so it can never conflict with fc-layer-3-layout
        if (core.styles && core.styles.setPluginExtraCss) core.styles.setPluginExtraCss("wallpaper", "");
        if (!ctx || !ctx.setStat) return;
        if (!wallUrl) {
            ctx.setStat("WAITING", 0, "Chưa chọn ảnh nền chat");
        } else {
            ctx.setStat("ACTIVE", 1, "Đã gắn ảnh nền (tối " + (s.wallpaperDimPercent || 0) + "%, mờ " + (s.wallpaperBlurPx || 0) + "px)");
        }
    }
    core.registerPlugin({
        id: "CustomChatWallpaper",
        name: "Ảnh nền tùy chỉnh cho khung chat",
        description: "Chọn ảnh nền kèm độ tối và độ mờ nhẹ.",
        category: "ui",
        defaultEnabled: false,
        onMount: refreshWallpaperStat,
        onConfigChange: function () {
            if (core.styles && core.styles.setPluginExtraCss) core.styles.setPluginExtraCss("wallpaper", "");
        },
        onUnmount: function () {
            if (core.styles && core.styles.setPluginExtraCss) core.styles.setPluginExtraCss("wallpaper", "");
        }
    });

    // 24. DynamicSystemTheme (strictly inside fc-layer-4-plugins!)
    function applyDynamicAccent(ctx) {
        var hex = getSettings().dynamicAccentHex || "";
        var inkHex = getSettings().dynamicAccentInkHex || "";
        var setExtra = core.styles && core.styles.setPluginExtraCss;
        if (!setExtra) return;
        if (!hex || getCfg().safeMode || !(getCfg().enabledPlugins || {}).DynamicSystemTheme) {
            setExtra("dyn-theme", "");
            if (ctx && ctx.setStat) ctx.setStat("WAITING", 0, "Chưa có màu nhấn từ hệ thống");
            return;
        }
        var inkDecl = inkHex ? ("--fc-accent-ink:" + inkHex + " !important;") : "";
        setExtra("dyn-theme", ":root{--fc-accent:" + hex + " !important;" + inkDecl + "--cb-accent:" + hex + " !important;}[class*=\"channelTextArea_\"]:focus-within{outline:1.5px solid " + hex + " !important;}");
        if (ctx && ctx.setStat) ctx.setStat("ACTIVE", 1, "Đang đồng bộ màu nhấn " + hex);
    }
    core.registerPlugin({
        id: "DynamicSystemTheme",
        name: "Đồng bộ màu hệ thống Android 12+",
        description: "Đồng bộ màu nhấn từ hình nền Material You.",
        category: "ui",
        defaultEnabled: false,
        onMount: applyDynamicAccent,
        onConfigChange: function () { applyDynamicAccent(null); },
        onUnmount: function () {
            if (core.styles && core.styles.setPluginExtraCss) core.styles.setPluginExtraCss("dyn-theme", "");
        }
    });

    // 25. TypographyControl (strictly inside fc-layer-4-plugins!)
    function applyTypography(ctx) {
        var s = getSettings();
        var t = getCfg().tokens || {};
        var famKey = String(s.fontFamily || t.fontFamily || "system");
        var stack = (famKey === "custom" && s.customFontUrl) ? '"FloatCordCustom",sans-serif'
            : (famKey === "serif" ? "Georgia,serif"
            : (famKey === "mono" ? "ui-monospace,monospace"
            : (famKey === "sans" ? "Inter,Roboto,sans-serif" : "inherit")));
        var rad = Math.max(0, Math.min(20, Number(s.messageRadiusPx || 8)));
        var setExtra = core.styles && core.styles.setPluginExtraCss;
        if (!setExtra) return;
        if (getCfg().safeMode || !(getCfg().enabledPlugins || {}).TypographyControl) {
            setExtra("typography", "");
            return;
        }
        setExtra(
            "typography",
            '[class*="messageContent_"],[class*="markup_"],[class*="slateTextArea_"]{font-family:' + stack + ' !important;}' +
            '[class*="channelTextArea_"],[class*="scrollableContainer_"],[class*="embedFull_"],[class*="imageWrapper_"]{border-radius:' + rad + 'px !important;}'
        );
        if (ctx && ctx.setStat) ctx.setStat("ACTIVE", 1, "Font: " + famKey + " • Bo: " + rad + "px");
    }
    core.registerPlugin({
        id: "TypographyControl",
        name: "Kiểu chữ và bo góc khung tin",
        description: "Tùy chỉnh font chữ và độ bo góc.",
        category: "ui",
        defaultEnabled: true,
        onMount: applyTypography,
        onConfigChange: function () { applyTypography(null); },
        onUnmount: function () {
            if (core.styles && core.styles.setPluginExtraCss) core.styles.setPluginExtraCss("typography", "");
        }
    });

    // 26. NativeQuickSwitcher (exposes Flux cached channels list)
    core.registerPlugin({
        id: "NativeQuickSwitcher",
        name: "Tìm nhanh kênh trên lớp gốc",
        description: "Liệt kê nhanh kênh ghim, kênh gần đây và DM.",
        category: "utility",
        defaultEnabled: true,
        onMount: function (ctx) {
            window.__cbListCachedChannels = function () {
                var out = [];
                try {
                    var cs = ctx.findStore("ChannelStore");
                    var ps = ctx.findStore("PrivateChannelSortStore");
                    if (cs && ps && ps.getPrivateChannelIds) {
                        var ids = ps.getPrivateChannelIds() || [];
                        for (var i = 0; i < Math.min(ids.length, 30); i++) {
                            var ch = cs.getChannel(ids[i]);
                            if (!ch) continue;
                            var name = ch.name || (ch.rawRecipients && ch.rawRecipients.map(function (u) { return u.global_name || u.username; }).join(", ")) || "DM";
                            out.push({ path: "/channels/@me/" + String(ch.id), title: name });
                        }
                    }
                } catch (_e) {}
                return JSON.stringify(out);
            };
            ctx.setStat("ACTIVE", 0, "Sẵn sàng liệt kê kênh DM/ghim");
        },
        onUnmount: function () { try { delete window.__cbListCachedChannels; } catch (_e) {} }
    });

    // 27. ClipboardImageBridge
    core.registerPlugin({
        id: "ClipboardImageBridge",
        name: "Gợi ý dán ảnh vừa chụp",
        description: "Dán nhanh ảnh từ bộ nhớ tạm khi bấm nút gợi ý.",
        category: "utility",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Sẵn sàng dán ảnh từ khay nhớ tạm");
            window.__cbPasteBase64Image = function (b64, mime, fileName) {
                try {
                    var bin = atob(String(b64 || ""));
                    var arr = new Uint8Array(bin.length);
                    for (var i = 0; i < bin.length; i++) arr[i] = bin.charCodeAt(i);
                    var file = new File([arr], fileName || ("clipboard_" + Date.now() + ".jpg"), { type: mime || "image/jpeg" });
                    var dt = new DataTransfer();
                    dt.items.add(file);
                    var box = getComposer();
                    if (!box) return false;
                    box.focus();
                    box.dispatchEvent(new ClipboardEvent("paste", { clipboardData: dt, bubbles: true, cancelable: true }));
                    ctx.bumpHit("Đã dán ảnh chụp");
                    return true;
                } catch (_e) { return false; }
            };
        },
        onUnmount: function () { try { delete window.__cbPasteBase64Image; } catch (_e) {} }
    });

    // 28. ChatExporter (DOM-only, zero REST/token)
    core.registerPlugin({
        id: "ChatExporter",
        name: "Xuất lịch sử kênh ra tệp",
        description: "Lưu các tin đang mở ra .txt hoặc .md.",
        category: "utility",
        defaultEnabled: true,
        onMount: function (ctx) {
            ctx.setStat("ACTIVE", 0, "Sẵn sàng xuất các tin đang hiển thị");
            window.__cbExportChannelMessages = function (fmt) {
                var items = ctx.queryAll("messageItem");
                var lines = [];
                var isMd = String(fmt || "txt").toLowerCase() === "md";
                var title = (document.title || "discord-chat").replace(/^(Discord\s*\|\s*)+/i, "").trim() || "discord-chat";
                if (isMd) lines.push("# " + title + "\n");
                for (var i = 0; i < items.length; i++) {
                    var el = items[i];
                    var author = (el.querySelector('[class*="username_"]') || {}).textContent || "";
                    var t = (el.querySelector("time") || {}).getAttribute ? (el.querySelector("time").getAttribute("datetime") || "") : "";
                    var txt = getMessageText(el);
                    if (!txt) continue;
                    if (isMd) lines.push("**" + (author || "...") + "**" + (t ? " (" + t + ")" : "") + ": " + txt);
                    else lines.push("[" + (t || "--") + "] " + (author || "...") + ": " + txt);
                }
                ctx.setStat("ACTIVE", lines.length, "Đã xuất " + lines.length + " dòng tin nhắn");
                return JSON.stringify({ title: title, format: isMd ? "md" : "txt", content: lines.join("\n") });
            };
        },
        onUnmount: function () { try { delete window.__cbExportChannelMessages; } catch (_e) {} }
    });
    window.__fcPhase2Loaded = true;
})();
