/**
 * Acid-browser In-Page Agent Bridge Runtime (v0.1.0)
 * Combines DOM semantic distillation, Set-of-Marks (SoM) overlay,
 * anti-occlusion top-element verification, React/Vue-safe form filling,
 * and Desktop/Mobile viewport spoofing.
 */
(function () {
    if (window.__acidBridge && window.__acidBridge.__initialized) {
        return;
    }

    const SOM_OVERLAY_ID = '__acid_som_overlay__';
    const seenElements = typeof WeakSet !== 'undefined' ? new WeakSet() : null;
    let hasCompletedInitialObserve = false;
    let refMap = {};
    let refMetaMap = {};
    let lastObserveSignature = '';
    let documentRevision = 1;
    let lastMutationTime = Date.now();
    let somEnabled = false;
    let somRefreshTimer = null;
    let desktopSpoofEnabled = false;
    let viewportObserver = null;

    function cancelPendingSomRefresh() {
        if (somRefreshTimer !== null) {
            clearTimeout(somRefreshTimer);
            somRefreshTimer = null;
        }
    }

    function scheduleSomRefresh(delayMs) {
        if (!somEnabled) return;
        cancelPendingSomRefresh();
        somRefreshTimer = setTimeout(() => {
            somRefreshTimer = null;
            if (somEnabled) {
                observe({ includeSom: true });
            }
        }, delayMs || 350);
    }

    // 3. Track DOM mutations for postcondition verification and DOM quiet checks
    try {
        const mutObserver = new MutationObserver(function (mutations) {
            let hasExternalChange = false;
            for (let i = 0; i < mutations.length; i++) {
                const m = mutations[i];
                const target = m.target;
                if (target) {
                    if (target.id === SOM_OVERLAY_ID || (target.closest && target.closest('#' + SOM_OVERLAY_ID))) continue;
                    if (target.getAttribute && target.getAttribute('data-acid-internal') === 'true') continue;
                }
                if (m.addedNodes && m.addedNodes.length > 0) {
                    let allInternal = true;
                    for (let j = 0; j < m.addedNodes.length; j++) {
                        const n = m.addedNodes[j];
                        if (!n.getAttribute || n.getAttribute('data-acid-internal') !== 'true') {
                            allInternal = false;
                            break;
                        }
                    }
                    if (allInternal) continue;
                }
                if (m.removedNodes && m.removedNodes.length > 0) {
                    let allRemovedInternal = true;
                    for (let j = 0; j < m.removedNodes.length; j++) {
                        const n = m.removedNodes[j];
                        if (n.id !== SOM_OVERLAY_ID && (!n.getAttribute || n.getAttribute('data-acid-internal') !== 'true')) {
                            allRemovedInternal = false;
                            break;
                        }
                    }
                    if (allRemovedInternal) continue;
                }
                hasExternalChange = true;
                break;
            }
            if (hasExternalChange) {
                documentRevision++;
                lastMutationTime = Date.now();
            }
        });
        if (document.documentElement) {
            mutObserver.observe(document.documentElement, {
                childList: true,
                subtree: true,
                attributes: true,
                characterData: true
            });
        }
    } catch (e) {}

    // 4. Desktop Mode Viewport & Hardware Fingerprint Spoofer
    function enforceDesktopViewport(enable) {
        desktopSpoofEnabled = !!enable;
        if (!desktopSpoofEnabled) {
            if (viewportObserver) {
                viewportObserver.disconnect();
                viewportObserver = null;
            }
            if (window.__acid_desktop_observer) {
                try { window.__acid_desktop_observer.disconnect(); } catch (e) {}
                window.__acid_desktop_observer = null;
            }
            const desktopMetas = document.querySelectorAll('meta[data-acid-viewport="desktop"]');
            desktopMetas.forEach((m) => m.remove());
            if (!document.querySelector('meta[name="viewport"]')) {
                const head = document.head || document.getElementsByTagName('head')[0] || document.documentElement;
                if (head) {
                    const meta = document.createElement('meta');
                    meta.name = 'viewport';
                    meta.content = 'width=device-width, initial-scale=1.0, user-scalable=yes';
                    head.appendChild(meta);
                }
            }
            return { ok: true, mode: 'mobile' };
        }

        function lockViewportMeta() {
            const head = document.head || document.getElementsByTagName('head')[0] || document.documentElement;
            if (!head) return;
            const targetContent = 'width=1280, initial-scale=0.32, minimum-scale=0.1, maximum-scale=5.0, user-scalable=yes';
            const metas = document.querySelectorAll('meta[name="viewport"]');
            let alreadyLocked = false;
            metas.forEach((m) => {
                if (m.getAttribute('data-acid-viewport') === 'desktop' && m.content === targetContent) {
                    alreadyLocked = true;
                } else {
                    m.remove();
                }
            });
            if (!alreadyLocked) {
                const meta = document.createElement('meta');
                meta.name = 'viewport';
                meta.content = targetContent;
                meta.setAttribute('data-acid-viewport', 'desktop');
                head.insertBefore(meta, head.firstChild);
            }
        }

        lockViewportMeta();
        if (!window.__acid_desktop_observer) {
            const head = document.head || document.getElementsByTagName('head')[0] || document.documentElement;
            if (head) {
                viewportObserver = new MutationObserver(() => {
                    if (desktopSpoofEnabled) lockViewportMeta();
                });
                window.__acid_desktop_observer = viewportObserver;
                viewportObserver.observe(head, { childList: true, subtree: false });
            }
        }
        return { ok: true, mode: 'desktop' };
    }

    // 5. Element Visibility, 3-Point Exposure & Priority Classification
    const INTERACTIVE_TAGS = new Set([
        'a', 'button', 'input', 'select', 'textarea', 'summary', 'details'
    ]);
    const INTERACTIVE_ROLES = new Set([
        'button', 'link', 'textbox', 'searchbox', 'combobox', 'listbox',
        'option', 'checkbox', 'radio', 'switch', 'tab', 'menuitem',
        'menuitemcheckbox', 'menuitemradio', 'slider', 'spinbutton',
        'treeitem'
    ]);
    const IGNORED_TAGS = new Set([
        'script', 'style', 'noscript', 'meta', 'link', 'head', 'svg', 'path', 'defs', 'symbol', 'template'
    ]);
    const LABELABLE_TAGS = new Set([
        'input', 'select', 'textarea', 'button', 'meter', 'output', 'progress'
    ]);
    const LINE_BREAK_TAGS = new Set([
        'div', 'p', 'li', 'tr', 'dt', 'dd', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6',
        'section', 'article', 'header', 'footer', 'nav', 'aside', 'main', 'br', 'hr', 'option'
    ]);
    const INLINE_SEP_TAGS = new Set([
        'td', 'th', 'button', 'label'
    ]);
    const LISTENER_SHELL_TAGS = new Set([
        'html', 'body', 'main', 'header', 'footer', 'nav', 'aside', 'section', 'form', 'table', 'tbody', 'thead', 'tfoot'
    ]);
    const CONTEXT_CONTAINER_TAGS = new Set(['tr', 'li', 'article', 'form']);
    const CONTEXT_CONTAINER_ROLES = new Set(['row', 'listitem', 'article', 'region', 'group']);
    const ZERO_WIDTH_RE = /[\u200B-\u200F\u202A-\u202E\u2060\u2066-\u2069\uFEFF\u00AD]/g;

    function isElementVisible(el, rect, style) {
        if (!style) return false;
        if (style.display === 'none' || style.visibility === 'hidden' || style.visibility === 'collapse') {
            return false;
        }
        if (parseFloat(style.opacity) <= 0.02) {
            return false;
        }
        if (rect.width < 4 || rect.height < 4) {
            return false;
        }
        return true;
    }

    function isInViewport(rect, marginPx) {
        const vv = (typeof window !== 'undefined' && window.visualViewport) ? window.visualViewport : null;
        const vw = (vv && vv.width) ? vv.width : (window.innerWidth || document.documentElement.clientWidth || 360);
        const vh = (vv && vv.height) ? vv.height : (window.innerHeight || document.documentElement.clientHeight || 640);
        const offL = (vv && typeof vv.offsetLeft === 'number') ? vv.offsetLeft : 0;
        const offT = (vv && typeof vv.offsetTop === 'number') ? vv.offsetTop : 0;
        return (
            rect.bottom >= offT - marginPx &&
            rect.top <= offT + vh + marginPx &&
            rect.right >= offL - marginPx &&
            rect.left <= offL + vw + marginPx
        );
    }

    function isPointHittingElement(root, el, x, y) {
        const hit = root.elementFromPoint(x, y);
        if (!hit) return true;
        if (hit === el || (el.contains && el.contains(hit)) || (hit.contains && hit.contains(el))) {
            return true;
        }
        return !!(hit.tagName && hit.tagName.toLowerCase() === 'label' && hit.control === el);
    }

    /**
     * Checks center first; only if occluded by a partial overlap (e.g. autocomplete dropdown edge),
     * samples top-left and bottom-right inset corners so exposed targets are not falsely dropped.
     */
    function isElementExposed(el, rect) {
        const doc = el.ownerDocument || document;
        const win = doc.defaultView || window;
        const vw = win.innerWidth || (doc.documentElement ? doc.documentElement.clientWidth : 0) || 360;
        const vh = win.innerHeight || (doc.documentElement ? doc.documentElement.clientHeight : 0) || 640;

        if (rect.right <= 0 || rect.bottom <= 0 || rect.left >= vw || rect.top >= vh) {
            return true;
        }

        let root = el.getRootNode ? el.getRootNode() : doc;
        if (!root || typeof root.elementFromPoint !== 'function') {
            root = doc;
        }
        const clampX = (x) => Math.min(Math.max(x, 1), vw - 1);
        const clampY = (y) => Math.min(Math.max(y, 1), vh - 1);
        if (isPointHittingElement(root, el, clampX(rect.left + rect.width / 2), clampY(rect.top + rect.height / 2))) {
            return true;
        }
        const insetX = Math.min(6, Math.max(1, rect.width / 4));
        const insetY = Math.min(6, Math.max(1, rect.height / 4));
        return isPointHittingElement(root, el, clampX(rect.left + insetX), clampY(rect.top + insetY))
            || isPointHittingElement(root, el, clampX(rect.right - insetX), clampY(rect.bottom - insetY));
    }

    /**
     * Semantic interaction strength (0 = non-interactive, 1 = cursor:pointer card,
     * 2 = explicit onclick/data-action/tabindex, 3 = ARIA widget role, 4 = native form/link control).
     */
    function getInteractionPriority(el, style, rect, pointerCapturedByAncestor, hiddenSet) {
        const tag = (el.tagName || '').toLowerCase();
        if (!tag || IGNORED_TAGS.has(tag)) return 0;
        if (tag === 'input' && (el.type || '').toLowerCase() === 'hidden') return 0;

        if (tag === 'label') {
            if (el.control) {
                try {
                    const ctrlStyle = window.getComputedStyle(el.control);
                    const ctrlRect = el.control.getBoundingClientRect();
                    if (isElementVisible(el.control, ctrlRect, ctrlStyle)) {
                        return 0;
                    }
                    return 4;
                } catch (e) {}
            }
        }
        if (INTERACTIVE_TAGS.has(tag) || el.isContentEditable || el.getAttribute('contenteditable') === 'true') {
            return 4;
        }

        const role = (el.getAttribute('role') || '').toLowerCase().trim();
        if (role && INTERACTIVE_ROLES.has(role)) {
            return 3;
        }

        if (el.hasAttribute('onclick') || typeof el.onclick === 'function' || el.hasAttribute('data-action')) {
            return 2;
        }

        const isPassiveTableCell = (tag === 'td' || tag === 'th') && (!role || role === 'gridcell' || role === 'cell');
        const tabIdx = el.getAttribute('tabindex');
        if (tabIdx !== null && tabIdx !== '-1' && tag !== 'body' && tag !== 'main' && !isPassiveTableCell) {
            return 2;
        }

        const hasBoundClick = typeof window !== 'undefined'
            && typeof window.__acidHasClickListener === 'function'
            && window.__acidHasClickListener(el);
        if (hasBoundClick && !isPassiveTableCell && !LISTENER_SHELL_TAGS.has(tag)) {
            if (rect && rect.height > 0 && rect.height <= 280 && rect.width > 0) {
                const vw = window.innerWidth || (document.documentElement ? document.documentElement.clientWidth : 0) || 360;
                const vh = window.innerHeight || (document.documentElement ? document.documentElement.clientHeight : 0) || 640;
                if ((rect.width * rect.height) <= Math.max(vw * vh, 1) * 0.55) {
                    const textLen = extractVisibleText(el, 360, hiddenSet, false).length;
                    if (textLen > 0 && textLen <= 350) {
                        return 2;
                    }
                }
            }
        }

        if (style && style.cursor === 'pointer' && !pointerCapturedByAncestor && !isPassiveTableCell) {
            if (rect && rect.height > 0 && rect.height <= 280 && rect.width > 0) {
                const textLen = extractVisibleText(el, 360, hiddenSet, false).length;
                if (textLen > 0 && textLen <= 350) {
                    return 1;
                }
            }
        }
        return 0;
    }

    function isSensitiveInput(el) {
        const tag = (el.tagName || '').toLowerCase();
        if (tag !== 'input') return false;
        const type = (el.type || '').toLowerCase();
        const auto = (el.getAttribute('autocomplete') || '').toLowerCase();
        const name = (el.name || el.id || '').toLowerCase();
        if (type === 'password') return true;
        if (auto.includes('password') || auto.includes('cc-') || auto.includes('one-time-code')) return true;
        if (name.includes('password') || name.includes('passwd') || name.includes('cvv')) return true;
        return false;
    }

    function cleanText(str, maxLen) {
        if (!str) return '';
        const cleaned = String(str).replace(ZERO_WIDTH_RE, '').replace(/\s+/g, ' ').trim();
        if (maxLen && cleaned.length > maxLen) {
            return cleaned.slice(0, maxLen) + '…';
        }
        return cleaned;
    }

    function requestBreak(state, ch) {
        if (state.buf.length === 0) return;
        if (ch === '\n' || state.pendingBreak !== '\n') {
            state.pendingBreak = ch;
        }
    }

    function appendCollapsedText(str, state, cap) {
        if (!str || state.buf.length >= cap) return;
        const cleaned = String(str).replace(ZERO_WIDTH_RE, '');
        for (let i = 0; i < cleaned.length; i++) {
            const ch = cleaned[i];
            const code = cleaned.charCodeAt(i);
            const isWs = code <= 32 || code === 160 || (code >= 0x2000 && /\s/.test(ch));
            if (isWs) {
                requestBreak(state, ' ');
            } else {
                if (state.pendingBreak && state.buf.length > 0) {
                    state.buf += state.pendingBreak;
                    if (state.buf.length >= cap) break;
                }
                state.pendingBreak = '';
                state.buf += ch;
                if (state.buf.length >= cap) break;
            }
        }
    }

    /**
     * Zero-reflow visible text extractor: reads textContent/childNodes instead of el.innerText
     * so Chromium Blink never triggers synchronous layout recalculation while scanning.
     */
    function extractVisibleText(root, maxChars, hiddenSet, preserveLines) {
        if (!root) return '';
        const cap = (typeof maxChars === 'number' && maxChars > 0) ? Math.floor(maxChars) : 32768;
        const state = { buf: '', pendingBreak: '' };

        if (typeof root.childNodes === 'undefined' &&
            (!root.children || root.children.length === 0) &&
            !root.shadowRoot && !root.__acidShadowRoot) {
            const leafRaw = (typeof root.textContent === 'string' && root.textContent.length > 0)
                ? root.textContent
                : (typeof root.innerText === 'string' ? root.innerText : '');
            appendCollapsedText(leafRaw, state, cap);
            return state.buf;
        }

        const maxSteps = Math.min(120000, Math.max(cap * 8, 4096));
        let steps = 0;
        const stack = [root];
        while (stack.length > 0 && state.buf.length < cap && ++steps <= maxSteps) {
            const cur = stack.pop();
            if (!cur) continue;
            if (cur.__breakAfter) {
                requestBreak(state, cur.__breakAfter);
                continue;
            }
            if (cur.nodeType === 3) {
                appendCollapsedText(cur.nodeValue || '', state, cap);
                continue;
            }
            if (cur.nodeType === 11 || cur.nodeType === 9 || (!cur.nodeType && (cur.childNodes || cur.children))) {
                const fcn = cur.childNodes;
                if (fcn && fcn.length > 0) {
                    for (let i = fcn.length - 1; i >= 0; i--) stack.push(fcn[i]);
                } else if (cur.children && cur.children.length > 0) {
                    for (let i = cur.children.length - 1; i >= 0; i--) stack.push(cur.children[i]);
                }
                continue;
            }
            if (cur.nodeType !== 1) continue;
            if (cur.id === SOM_OVERLAY_ID) continue;

            const tag = (cur.tagName || '').toLowerCase();
            if (IGNORED_TAGS.has(tag)) continue;
            if (cur.hidden === true || (cur.hasAttribute && cur.hasAttribute('hidden'))) continue;
            if (hiddenSet && hiddenSet.has(cur)) continue;
            if (cur.style && (cur.style.display === 'none' || cur.style.visibility === 'hidden')) continue;

            const isLineBreak = LINE_BREAK_TAGS.has(tag);
            const isInlineSep = !isLineBreak && (INLINE_SEP_TAGS.has(tag) || tag.indexOf('-') > 0);
            if (isLineBreak || isInlineSep) {
                const sep = (preserveLines && isLineBreak) ? '\n' : ' ';
                requestBreak(state, sep);
                if (tag !== 'br' && tag !== 'hr') {
                    stack.push({ __breakAfter: sep });
                }
            }

            const cn = cur.childNodes;
            if (cn && cn.length > 0) {
                for (let i = cn.length - 1; i >= 0; i--) {
                    stack.push(cn[i]);
                }
            } else if (!cn) {
                if (cur.children && cur.children.length > 0) {
                    for (let i = cur.children.length - 1; i >= 0; i--) {
                        stack.push(cur.children[i]);
                    }
                } else {
                    const mockLeaf = (typeof cur.textContent === 'string' && cur.textContent.length > 0)
                        ? cur.textContent
                        : (typeof cur.innerText === 'string' ? cur.innerText : '');
                    if (mockLeaf) stack.push({ nodeType: 3, nodeValue: mockLeaf });
                }
            }

            const shadow = cur.shadowRoot || cur.__acidShadowRoot;
            if (shadow) {
                stack.push(shadow);
            }
        }
        return state.buf;
    }

    function extractElementLabel(el, labelLookupFn, hiddenSet) {
        let labelText = '';
        const doc = el.ownerDocument || document;
        const labelledBy = el.getAttribute('aria-labelledby');
        if (labelledBy) {
            const parts = labelledBy.trim().split(/\s+/);
            const collected = [];
            for (let p = 0; p < parts.length; p++) {
                const target = (doc && typeof doc.getElementById === 'function')
                    ? doc.getElementById(parts[p])
                    : document.getElementById(parts[p]);
                if (target) {
                    const t = cleanText(extractVisibleText(target, 60, hiddenSet, false), 50);
                    if (t) collected.push(t);
                }
            }
            if (collected.length > 0) {
                labelText = cleanText(collected.join(' - '), 80);
            }
        }

        if (!labelText && el.labels && el.labels.length > 0) {
            labelText = cleanText(extractVisibleText(el.labels[0], 70, hiddenSet, false), 60);
        } else if (!labelText && el.id) {
            try {
                let lbl = null;
                if (typeof labelLookupFn === 'function') {
                    lbl = labelLookupFn(doc, el.id);
                } else if (LABELABLE_TAGS.has((el.tagName || '').toLowerCase()) && doc && typeof doc.querySelector === 'function') {
                    lbl = doc.querySelector('label[for="' + el.id.replace(/"/g, '\\"') + '"]');
                }
                if (lbl) labelText = cleanText(extractVisibleText(lbl, 70, hiddenSet, false), 60);
            } catch (e) {}
        }

        const aria = cleanText(
            el.getAttribute('aria-label') || el.getAttribute('title') || el.getAttribute('placeholder') || el.getAttribute('alt'),
            90
        );

        const tag = (el.tagName || '').toLowerCase();
        let inner = tag === 'select'
            ? ''
            : cleanText(extractVisibleText(el, 100, hiddenSet, false), 90);

        if (!inner && !aria && !labelText && el.querySelector) {
            const svgTitle = el.querySelector('svg title, svg[aria-label]');
            if (svgTitle) {
                inner = cleanText(svgTitle.textContent || svgTitle.getAttribute('aria-label'), 60);
            }
        }

        const primary = cleanText(inner || labelText || aria || el.name || el.id || '', 90);
        if (primary && aria) {
            const pLower = primary.toLowerCase();
            const aLower = aria.toLowerCase();
            if (pLower === aLower || pLower.includes(aLower)) {
                return primary;
            }
            if (aLower.includes(pLower)) {
                return aria;
            }
            return cleanText(primary + ' (' + aria + ')', 100);
        }
        return primary;
    }

    // 6. Set-of-Marks (SoM) Overlay Renderer
    function clearSomOverlay() {
        const existing = document.getElementById(SOM_OVERLAY_ID);
        if (existing && existing.parentNode) {
            existing.parentNode.removeChild(existing);
        }
    }

    function renderSomOverlay(items) {
        clearSomOverlay();
        if (!document.body || !items || items.length === 0) return;

        const container = document.createElement('div');
        container.id = SOM_OVERLAY_ID;
        container.setAttribute('data-acid-internal', 'true');
        container.style.cssText = 'position:fixed;top:0;left:0;width:100%;height:100%;pointer-events:none;z-index:2147483647;overflow:hidden;';

        const palette = ['#00FF88', '#00E5FF', '#FFB300', '#FF4081', '#B388FF'];

        for (let i = 0; i < items.length; i++) {
            const item = items[i];
            if (!item.inViewport) continue;
            const b = item.box;
            if (b.width <= 0 || b.height <= 0) continue;

            const color = palette[i % palette.length];
            const box = document.createElement('div');
            box.style.cssText =
                'position:fixed;' +
                'left:' + Math.round(b.x) + 'px;' +
                'top:' + Math.round(b.y) + 'px;' +
                'width:' + Math.round(b.width) + 'px;' +
                'height:' + Math.round(b.height) + 'px;' +
                'border:1.5px solid ' + color + ';' +
                'background:' + color + '14;' +
                'border-radius:3px;' +
                'box-sizing:border-box;' +
                'pointer-events:none;';

            const badge = document.createElement('span');
            badge.textContent = item.ref;
            badge.style.cssText =
                'position:absolute;' +
                'left:-1px;top:-15px;' +
                'background:' + color + ';' +
                'color:#0A0E14;' +
                'font:bold 10px/13px monospace;' +
                'padding:0 3px;' +
                'border-radius:2px;' +
                'white-space:nowrap;' +
                'pointer-events:none;';

            box.appendChild(badge);
            container.appendChild(box);
        }
        document.body.appendChild(container);
    }

    // 7. Four-Stage Semantic Observation Pipeline
    function createLabelLookup(hiddenSet) {
        const cache = [];
        return function lookupLabelByFor(doc, forId) {
            if (!doc || !forId) return null;
            let entry = null;
            for (let i = 0; i < cache.length; i++) {
                if (cache[i].doc === doc) {
                    entry = cache[i];
                    break;
                }
            }
            if (!entry) {
                const map = Object.create(null);
                try {
                    if (typeof doc.querySelectorAll === 'function') {
                        const lbls = doc.querySelectorAll('label[for]');
                        if (lbls) {
                            for (let j = 0; j < lbls.length; j++) {
                                const l = lbls[j];
                                const f = l && l.getAttribute ? l.getAttribute('for') : null;
                                if (f && !map[f]) map[f] = l;
                            }
                        }
                    }
                } catch (e) {}
                entry = { doc: doc, map: map };
                cache.push(entry);
            }
            return entry.map[forId] || null;
        };
    }

    function isOverlayElementMatch(el) {
        if (!el || el.nodeType !== Node.ELEMENT_NODE) return false;
        const tag = (el.tagName || '').toLowerCase();
        if (tag === 'dialog' && el.hasAttribute && el.hasAttribute('open')) return true;
        const role = el.getAttribute ? (el.getAttribute('role') || '').toLowerCase().trim() : '';
        if (role === 'dialog' || role === 'alertdialog') return true;
        return !!(el.getAttribute && el.getAttribute('aria-modal') === 'true');
    }

    function findPriorityOverlays() {
        const found = [];
        if (!document || typeof document.querySelectorAll !== 'function') return found;
        let rawList = null;
        try {
            rawList = document.querySelectorAll('dialog[open], [role="dialog"], [role="alertdialog"], [aria-modal="true"]');
        } catch (e) {
            return found;
        }
        if (!rawList || rawList.length === 0) return found;
        const visible = [];
        for (let i = 0; i < rawList.length; i++) {
            const el = rawList[i];
            if (!el || el.isConnected === false || !isOverlayElementMatch(el)) continue;
            if (el.getAttribute && el.getAttribute('aria-hidden') === 'true') continue;
            try {
                const ownerWin = (el.ownerDocument && el.ownerDocument.defaultView) ? el.ownerDocument.defaultView : window;
                const style = (ownerWin && typeof ownerWin.getComputedStyle === 'function' ? ownerWin : window).getComputedStyle(el);
                if (!style || style.display === 'none' || style.visibility === 'hidden' || parseFloat(style.opacity) <= 0.02) continue;
                const r = el.getBoundingClientRect();
                if (!r || r.width < 20 || r.height < 20) continue;
                visible.push(el);
            } catch (ignored) {}
        }
        for (let i = visible.length - 1; i >= 0; i--) {
            const cand = visible[i];
            let containedByOther = false;
            for (let j = 0; j < visible.length; j++) {
                if (i !== j && visible[j].contains && visible[j].contains(cand)) {
                    containedByOther = true;
                    break;
                }
            }
            if (!containedByOther) found.push(cand);
        }
        return found;
    }

    function resolveObserveRoot(selector) {
        let rootNode = document.body;
        let scopedSelector = null;
        if (selector) {
            try {
                const sel = String(selector).trim();
                const matches = typeof document.querySelectorAll === 'function'
                    ? document.querySelectorAll(sel)
                    : (document.querySelector(sel) ? [document.querySelector(sel)] : []);
                if (matches && matches.length > 0) {
                    let bestVisibleNonEmpty = null;
                    let bestVisible = null;
                    for (let m = 0; m < matches.length; m++) {
                        const cand = matches[m];
                        if (!cand) continue;
                        try {
                            const cWin = (cand.ownerDocument && cand.ownerDocument.defaultView) ? cand.ownerDocument.defaultView : window;
                            const cStyle = (cWin && typeof cWin.getComputedStyle === 'function' ? cWin : window).getComputedStyle(cand);
                            const cRect = cand.getBoundingClientRect ? cand.getBoundingClientRect() : null;
                            const isVis = cStyle && cStyle.display !== 'none' && cStyle.visibility !== 'hidden'
                                && cRect && cRect.width > 0 && cRect.height > 0;
                            if (isVis) {
                                if (!bestVisible) bestVisible = cand;
                                if ((cand.children && cand.children.length > 0) || extractVisibleText(cand, 20, null, false).length > 0) {
                                    bestVisibleNonEmpty = cand;
                                    break;
                                }
                            }
                        } catch (ignored) {}
                    }
                    rootNode = bestVisibleNonEmpty || bestVisible || matches[0];
                    scopedSelector = sel;
                }
            } catch (e) {}
        }
        return { rootNode: rootNode, scopedSelector: scopedSelector };
    }

    function collectCandidates(rootNode, scopedSelector, viewportOnly, marginPx, maxNodes, maxMs, hiddenSet, labelLookup) {
        const scanStartMs = Date.now();
        const rawCandidates = [];
        let visitedNodes = 0;
        let budgetTruncated = false;

        function walk(node, parentCandIdx, frameOffsetX, frameOffsetY, pointerCapturedByAncestor, skipSet, rowContainer) {
            if (!node || budgetTruncated) return;
            if (node.nodeType !== Node.ELEMENT_NODE) return;
            if (node.id === SOM_OVERLAY_ID) return;
            if (skipSet && skipSet.has(node)) return;

            visitedNodes++;
            if (visitedNodes > maxNodes || ((visitedNodes & 63) === 0 && (Date.now() - scanStartMs) > maxMs)) {
                budgetTruncated = true;
                return;
            }

            const el = node;
            const tag = (el.tagName || '').toLowerCase();
            if (!tag || IGNORED_TAGS.has(tag) || el.hidden === true || (el.hasAttribute && el.hasAttribute('hidden'))) {
                if (hiddenSet) hiddenSet.add(el);
                return;
            }

            const fx = frameOffsetX || 0;
            const fy = frameOffsetY || 0;
            const ownerWin = (el.ownerDocument && el.ownerDocument.defaultView) ? el.ownerDocument.defaultView : window;
            const style = (ownerWin && typeof ownerWin.getComputedStyle === 'function' ? ownerWin : window).getComputedStyle(el);
            if (!style || style.display === 'none' || style.contentVisibility === 'hidden') {
                if (hiddenSet) hiddenSet.add(el);
                return;
            }

            let nextPointerCaptured = !!(pointerCapturedByAncestor && style.cursor === 'pointer');
            const roleAttr = el.getAttribute ? (el.getAttribute('role') || '').toLowerCase().trim() : '';
            const nextRowContainer = (CONTEXT_CONTAINER_TAGS.has(tag) || CONTEXT_CONTAINER_ROLES.has(roleAttr))
                ? el
                : rowContainer;

            const localRect = el.getBoundingClientRect();
            const rect = {
                left: localRect.left + fx,
                top: localRect.top + fy,
                right: localRect.right + fx,
                bottom: localRect.bottom + fy,
                width: localRect.width,
                height: localRect.height
            };
            let nextParentCandIdx = parentCandIdx;

            if (isElementVisible(el, rect, style)) {
                const inVp = isInViewport(rect, 0);
                const inExtendedVp = isInViewport(rect, marginPx);
                const priority = (!viewportOnly || inExtendedVp)
                    ? getInteractionPriority(el, style, localRect, pointerCapturedByAncestor, hiddenSet)
                    : 0;

                if (priority > 0 && (!inVp || isElementExposed(el, localRect))) {
                    const role = roleAttr || tag;
                    const label = extractElementLabel(el, labelLookup, hiddenSet);
                    const rawHref = tag === 'a' ? (el.getAttribute('href') || el.href || '').trim() : '';
                    const hasUsefulHref = !!(rawHref && rawHref !== '#' && !rawHref.toLowerCase().startsWith('javascript:'));
                    if (label || (tag === 'a' ? hasUsefulHref : (tag !== 'div' && tag !== 'span')) || role !== tag) {
                        if (style.cursor === 'pointer') {
                            nextPointerCaptured = true;
                        }
                        const candIdx = rawCandidates.length;
                        rawCandidates.push({
                            el: el,
                            tag: tag,
                            role: role,
                            priority: priority,
                            label: label,
                            inVp: inVp,
                            parentCandIdx: parentCandIdx,
                            rowContainer: rowContainer,
                            rect: rect,
                            box: {
                                x: Math.round(rect.left),
                                y: Math.round(rect.top),
                                width: Math.round(rect.width),
                                height: Math.round(rect.height)
                            }
                        });
                        nextParentCandIdx = candIdx;
                    }
                }
            }

            const shadow = el.shadowRoot || el.__acidShadowRoot;
            if (shadow && shadow.children) {
                for (let s = 0; s < shadow.children.length && !budgetTruncated; s++) {
                    walk(shadow.children[s], nextParentCandIdx, fx, fy, nextPointerCaptured, skipSet, nextRowContainer);
                }
            }

            if (tag === 'iframe' && !budgetTruncated) {
                try {
                    const doc = el.contentDocument;
                    if (doc && doc.body) {
                        const cl = typeof el.clientLeft === 'number' ? el.clientLeft : 0;
                        const ct = typeof el.clientTop === 'number' ? el.clientTop : 0;
                        walk(doc.body, nextParentCandIdx, rect.left + cl, rect.top + ct, false, skipSet, null);
                    }
                } catch (e) {}
            }

            const children = el.children;
            if (children) {
                for (let i = 0; i < children.length && !budgetTruncated; i++) {
                    walk(children[i], nextParentCandIdx, fx, fy, nextPointerCaptured, skipSet, nextRowContainer);
                }
            }
        }

        if (rootNode) {
            let skipOverlaySet = null;
            if (!scopedSelector && rootNode === document.body) {
                const priorityOverlays = findPriorityOverlays();
                if (priorityOverlays.length > 0) {
                    skipOverlaySet = new Set(priorityOverlays);
                    for (let o = 0; o < priorityOverlays.length && !budgetTruncated; o++) {
                        walk(priorityOverlays[o], -1, 0, 0, false, null, null);
                    }
                }
            }
            if (!budgetTruncated) {
                walk(rootNode, -1, 0, 0, false, skipOverlaySet, null);
            }
        }

        return {
            candidates: rawCandidates,
            visitedNodes: visitedNodes,
            budgetTruncated: budgetTruncated
        };
    }

    function pruneCandidates(candidates) {
        const n = candidates.length;
        if (n === 0) return [];
        const dropped = new Array(n);

        // Pass A: Suppress redundant low-priority child wrappers inside an ancestor candidate
        for (let i = 0; i < n; i++) {
            const c = candidates[i];
            if (c.priority > 2 || c.parentCandIdx < 0 || !c.label) continue;
            let pIdx = c.parentCandIdx;
            while (pIdx >= 0 && dropped[pIdx]) {
                pIdx = candidates[pIdx].parentCandIdx;
            }
            if (pIdx < 0) continue;
            const p = candidates[pIdx];
            if (!p.label) continue;
            const labelDup = (c.priority <= 1 && (p.label === c.label || p.label.includes(c.label)))
                || (c.priority <= p.priority && p.label.toLowerCase() === c.label.toLowerCase());
            if (labelDup) {
                const pb = p.box;
                const cr = c.rect;
                if (cr.left >= pb.x - 4 && cr.top >= pb.y - 4 &&
                    cr.right <= pb.x + pb.width + 4 && cr.bottom <= pb.y + pb.height + 4) {
                    dropped[i] = true;
                }
            }
        }

        // Pass B: Order-independent spatial geometric deduplication (higher semantic priority wins)
        const buckets = Object.create(null);
        for (let i = 0; i < n; i++) {
            if (dropped[i]) continue;
            const b = Math.floor(candidates[i].box.y / 48);
            if (!buckets[b]) buckets[b] = [];
            buckets[b].push(i);
        }
        for (let i = 0; i < n; i++) {
            if (dropped[i]) continue;
            const a = candidates[i];
            const bKey = Math.floor(a.box.y / 48);
            for (let bk = bKey - 1; bk <= bKey + 1 && !dropped[i]; bk++) {
                const list = buckets[bk];
                if (!list) continue;
                for (let k = 0; k < list.length && !dropped[i]; k++) {
                    const j = list[k];
                    if (j <= i || dropped[j]) continue;
                    const b = candidates[j];
                    const samePos = Math.abs(a.box.x - b.box.x) <= 4 &&
                                    Math.abs(a.box.y - b.box.y) <= 4 &&
                                    Math.abs(a.box.width - b.box.width) <= 6 &&
                                    Math.abs(a.box.height - b.box.height) <= 6;
                    if (!samePos) continue;
                    const relatedOrSimilar = (a.el.contains && a.el.contains(b.el))
                        || (b.el.contains && b.el.contains(a.el))
                        || !a.label || !b.label
                        || a.label === b.label || a.label.includes(b.label) || b.label.includes(a.label);
                    if (!relatedOrSimilar) continue;

                    if (a.priority !== b.priority) {
                        if (a.priority < b.priority) dropped[i] = true;
                        else dropped[j] = true;
                    } else if ((a.el.contains && a.el.contains(b.el)) || (b.el.contains && b.el.contains(a.el))) {
                        // Prefer nested inner widget when both are strong controls, else keep outer
                        if (a.el.contains(b.el)) {
                            if (b.priority >= 3) dropped[i] = true;
                            else dropped[j] = true;
                        } else {
                            if (a.priority >= 3) dropped[j] = true;
                            else dropped[i] = true;
                        }
                    }
                }
            }
        }

        // Pass C: Drop table cell wrappers (td/th) and redundant non-semantic wrappers (priority <= 2)
        // that wrap a higher-priority identical-label control or >=2 strong interactive descendants (priority >= 3).
        const surviving = [];
        for (let i = 0; i < n; i++) {
            if (!dropped[i]) surviving.push(candidates[i]);
        }
        const finalList = [];
        for (let i = 0; i < surviving.length; i++) {
            const cur = surviving[i];
            if (cur.tag === 'td' || cur.tag === 'th') {
                let wrapsSurvivor = false;
                for (let j = 0; j < surviving.length; j++) {
                    if (i !== j && cur.el.contains && cur.el.contains(surviving[j].el)) {
                        wrapsSurvivor = true;
                        break;
                    }
                }
                if (wrapsSurvivor) continue;
            } else if (cur.priority <= 2) {
                let strongChildCount = 0;
                let sameLabelHigherChild = false;
                const curLabelLower = (cur.label || '').toLowerCase();
                for (let j = 0; j < surviving.length; j++) {
                    if (i === j) continue;
                    const other = surviving[j];
                    if (other.priority <= cur.priority && other.priority < 3) continue;
                    if (!cur.el.contains || !cur.el.contains(other.el)) continue;
                    if (other.priority >= 3) strongChildCount++;
                    if (curLabelLower && other.priority > cur.priority && (other.label || '').toLowerCase() === curLabelLower) {
                        sameLabelHigherChild = true;
                        break;
                    }
                    if (strongChildCount >= 2) break;
                }
                if (sameLabelHigherChild || strongChildCount >= 2) continue;
            }
            finalList.push(cur);
        }
        return finalList;
    }

    function normalizeForOverlap(str) {
        return String(str || '')
            .replace(/…+$/, '')
            .toLowerCase()
            .replace(/[\s,，:：;；\-–—|·•]+/g, ' ')
            .trim();
    }

    function resolveDuplicateContext(cand, hiddenSet) {
        let container = cand.rowContainer;
        let hops = 0;
        let rawCtx = container ? cleanText(extractVisibleText(container, 110, hiddenSet, false), 90) : '';
        if (!rawCtx || rawCtx === cand.label) {
            let p = cand.el ? cand.el.parentElement : null;
            while (p && p.tagName && p.tagName.toLowerCase() !== 'body' && hops < 3) {
                const candidateTxt = cleanText(extractVisibleText(p, 110, hiddenSet, false), 90);
                if (candidateTxt && candidateTxt !== cand.label) {
                    rawCtx = candidateTxt;
                    break;
                }
                p = p.parentElement;
                hops++;
            }
        }
        if (!rawCtx) return '';

        let ctx = rawCtx;
        const labelCore = (cand.label || '').replace(/…+$/, '').trim();
        if (labelCore.length >= 2) {
            const ctxLower = ctx.toLowerCase();
            const labelLower = labelCore.toLowerCase();
            const exactIdx = ctxLower.indexOf(labelLower);
            if (exactIdx >= 0) {
                ctx = (ctx.slice(0, exactIdx) + ' ' + ctx.slice(exactIdx + labelCore.length)).replace(/\s+/g, ' ').trim();
            } else if (labelCore.length >= 16) {
                const probe = labelLower.slice(0, 16);
                const probeIdx = ctxLower.indexOf(probe);
                if (probeIdx >= 0) {
                    const tail = ctxLower.slice(probeIdx).replace(/…+$/, '').trim();
                    if (tail && labelLower.startsWith(tail)) {
                        ctx = ctx.slice(0, probeIdx).trim();
                    }
                }
            }
        }

        ctx = cleanText(ctx, 45);
        const normCtx = normalizeForOverlap(ctx);
        if (!normCtx) return '';
        const normLabel = normalizeForOverlap(cand.label);
        if (normLabel && (normCtx === normLabel || normLabel.includes(normCtx))) {
            return '';
        }
        return ctx;
    }

    function buildElementMeta(cand, ref) {
        const el = cand.el;
        const tag = cand.tag;
        const inputType = tag === 'input' ? (el.type || 'text').toLowerCase() : undefined;

        let associatedFileInput = null;
        if (tag === 'label') {
            let ctrl = el.control || null;
            if (!ctrl && el.getAttribute) {
                const forId = el.getAttribute('for');
                if (forId) {
                    const docRoot = el.getRootNode ? el.getRootNode() : (el.ownerDocument || document);
                    if (docRoot && typeof docRoot.getElementById === 'function') {
                        ctrl = docRoot.getElementById(forId);
                    } else if (document && typeof document.getElementById === 'function') {
                        ctrl = document.getElementById(forId);
                    }
                }
            }
            if (ctrl && ctrl.tagName && ctrl.tagName.toLowerCase() === 'input' &&
                (ctrl.type || '').toLowerCase() === 'file') {
                associatedFileInput = ctrl;
            }
        }
        const fileInputEl = (tag === 'input' && inputType === 'file') ? el : associatedFileInput;
        const fileTrigger = associatedFileInput ? true : undefined;
        const acceptTypes = fileInputEl ? (cleanText(fileInputEl.getAttribute('accept') || '', 60) || undefined) : undefined;
        const fileMultiple = (fileInputEl && fileInputEl.multiple) ? true : undefined;

        let val = undefined;
        if (tag === 'input' || tag === 'textarea' || tag === 'select') {
            val = isSensitiveInput(el) ? '***' : cleanText(el.value, 60);
        } else if (el.isContentEditable || el.getAttribute('contenteditable') === 'true') {
            val = cleanText(extractVisibleText(el, 80, null, false), 60);
        } else if (el.hasAttribute('aria-valuenow')) {
            val = el.getAttribute('aria-valuenow');
        }

        let href = undefined;
        if (tag === 'a' && el.href) {
            let rawHref = el.getAttribute('href') || el.href;
            if (rawHref && rawHref !== '#' && !rawHref.startsWith('javascript:')) {
                if (rawHref.includes('?') && rawHref.length > 45) {
                    try {
                        const u = new URL(rawHref, location.href);
                        const q = u.searchParams.get('q') || u.searchParams.get('query') || u.searchParams.get('wd');
                        rawHref = q ? (u.pathname + '?q=' + encodeURIComponent(q)) : u.pathname;
                    } catch (e) {
                        rawHref = rawHref.split('?')[0];
                    }
                }
                href = cleanText(rawHref, 75);
            }
        }

        let optionsList = undefined;
        if (tag === 'select' && el.options) {
            optionsList = [];
            for (let k = 0; k < Math.min(el.options.length, 15); k++) {
                const opt = el.options[k];
                optionsList.push(cleanText(opt.value + ':' + opt.text, 40));
            }
        }

        const ariaExp = el.getAttribute('aria-expanded');
        const ariaSel = el.getAttribute('aria-selected');
        return {
            ref: ref,
            tag: tag,
            role: cand.role,
            type: inputType,
            fileTrigger: fileTrigger,
            accept: acceptTypes,
            fileMultiple: fileMultiple,
            label: cand.label,
            value: val,
            href: href,
            options: optionsList,
            disabled: !!el.disabled || el.getAttribute('aria-disabled') === 'true',
            readonly: (!!el.readOnly || el.getAttribute('aria-readonly') === 'true') ? true : undefined,
            checked: (tag === 'input' && (inputType === 'checkbox' || inputType === 'radio')) ? !!el.checked : undefined,
            expanded: ariaExp !== null ? ariaExp === 'true' : undefined,
            selected: ariaSel !== null ? ariaSel === 'true' : undefined,
            inViewport: cand.inVp,
            box: cand.box
        };
    }

    function annotateAndSlice(pruned, offset, limit, hiddenSet) {
        const items = [];
        const sliceEnd = Math.min(pruned.length, offset + limit);
        const dupCounts = Object.create(null);

        for (let i = offset; i < sliceEnd; i++) {
            const cand = pruned[i];
            const ref = 'e' + (i + 1);
            refMap[ref] = cand.el;
            refMetaMap[ref] = {
                tag: cand.tag,
                role: cand.role,
                label: cand.label,
                id: cand.el.id || '',
                className: (cand.el.className || '').toString().trim(),
                name: cand.el.getAttribute('name') || '',
                href: cand.el.getAttribute('href') || '',
                inViewport: cand.inVp,
                box: cand.box
            };
            const meta = buildElementMeta(cand, ref);
            if (hasCompletedInitialObserve && seenElements && !seenElements.has(cand.el)) {
                meta.isNew = true;
            }
            if (meta.label) {
                const key = meta.tag + '|' + meta.label.toLowerCase();
                dupCounts[key] = (dupCounts[key] || 0) + 1;
            }
            items.push({ meta: meta, cand: cand });
        }

        const outItems = [];
        for (let i = 0; i < items.length; i++) {
            const meta = items[i].meta;
            if (meta.label && dupCounts[meta.tag + '|' + meta.label.toLowerCase()] >= 2) {
                const ctx = resolveDuplicateContext(items[i].cand, hiddenSet);
                if (ctx) meta.context = ctx;
            }
            outItems.push(meta);
        }

        if (seenElements) {
            for (let i = 0; i < pruned.length; i++) {
                seenElements.add(pruned[i].el);
            }
            hasCompletedInitialObserve = true;
        }
        return outItems;
    }

    function formatSnapshotText(opts) {
        const items = opts.items;
        const totalCandidates = opts.totalCandidates;
        const offset = opts.offset;
        const limit = opts.limit;
        const vw = opts.vw;
        const vh = opts.vh;
        const scrollY = opts.scrollY;
        const scrollHeight = opts.scrollHeight;
        const scrollPct = opts.scrollPct;
        const lines = [];

        lines.push('Page: ' + cleanText(document.title, 100));
        lines.push('URL: ' + location.href);
        if (opts.scopedSelector) {
            lines.push('Scope: ' + opts.scopedSelector);
        }
        lines.push('Mode: ' + (desktopSpoofEnabled ? 'Desktop(1280px)' : 'Mobile') +
            ' | Viewport: ' + vw + 'x' + vh +
            ' | Scroll: ' + scrollY + '/' + scrollHeight + ' (' + scrollPct + '%)' +
            ' | Rev: ' + documentRevision);

        const endIdx = offset + items.length;
        let elementsHeader = 'Interactive Elements (' + items.length;
        if (items.length === 0) {
            if (offset > 0 || totalCandidates > 0) {
                elementsHeader += ' | offset=' + offset + ', total=' + totalCandidates;
            }
        } else if (totalCandidates > items.length || offset > 0) {
            elementsHeader += ' | showing ' + (offset + 1) + '-' + endIdx + ' of ' + totalCandidates;
        }
        elementsHeader += '):';
        lines.push(elementsHeader);

        for (let i = 0; i < items.length; i++) {
            const it = items[i];
            let desc = (it.isNew ? '*' : '') + '[' + it.ref + '] ' + it.tag;
            if (it.type) desc += '(' + it.type + ')';
            else if (it.fileTrigger) desc += '(file-trigger)';
            else if (it.role && it.role !== it.tag) desc += '(' + it.role + ')';
            if (it.label) desc += ' "' + it.label + '"';
            if (it.context) desc += ' (in: "' + it.context + '")';
            if (it.accept) desc += ' accept="' + it.accept + '"';
            if (it.fileMultiple) desc += ' [multiple]';
            if (it.value !== undefined && it.value !== '') desc += ' value="' + it.value + '"';
            if (it.checked !== undefined) desc += ' checked=' + it.checked;
            if (it.expanded !== undefined) desc += ' expanded=' + it.expanded;
            if (it.selected !== undefined) desc += ' selected=' + it.selected;
            if (it.disabled) desc += ' [disabled]';
            if (it.readonly) desc += ' [readonly]';
            if (it.href) desc += ' -> ' + it.href;
            if (it.options && it.options.length > 0) desc += ' options=[' + it.options.join(', ') + ']';
            if (!it.inViewport) desc += ' [offscreen]';
            if (opts.includeCoords) {
                desc += ' @(' + it.box.x + ',' + it.box.y + ',' + it.box.width + 'x' + it.box.height + ')';
            }
            lines.push('  ' + desc);
        }

        if (offset > 0 && totalCandidates <= offset) {
            const isMobile = !desktopSpoofEnabled && vw < 600;
            let outNotice = 'Notice: [OFFSET_OUT_OF_BOUNDS] offset=' + offset + ' exceeds total elements (' + totalCandidates + '). ';
            if (isMobile) {
                outNotice += 'Current page is in Mobile mode (' + vw + 'x' + vh + ') with only ' + totalCandidates + ' elements. If you need the full PC layout/table, use browser(action="set_mode", mode="desktop") first.';
            } else {
                outNotice += 'End of element stream reached (total=' + totalCandidates + '). Use observe(offset=' + Math.max(0, totalCandidates - limit) + ') to see the final slice.';
            }
            lines.push(outNotice);
        } else if (totalCandidates > endIdx) {
            const remaining = totalCandidates - endIdx;
            lines.push('Notice: [COLLAPSED_ELEMENTS] ' + remaining + ' elements omitted (offset=' + offset + ', limit=' + limit + ', total=' + totalCandidates + '). Use observe(offset=' + endIdx + ') to view next slice, or observe(selector="...") to inspect a specific sub-tree.');
        }
        if (opts.budgetTruncated) {
            lines.push('Notice: [SCAN_BUDGET_REACHED] DOM scan capped (' + opts.visitedNodes + ' nodes) to keep page responsive. Use observe(selector="...") to inspect a specific container.');
        }

        if (opts.slicedText) {
            let textHeader = 'Page Text Excerpt';
            if (opts.totalTextChars > opts.textLimit || opts.textOffset > 0) {
                textHeader += ' (chars ' + opts.textOffset + '-' + Math.min(opts.totalTextChars, opts.textOffset + opts.slicedText.length) + ' of ' + opts.totalTextChars + ')';
            }
            textHeader += ':';
            lines.push(textHeader);
            const excerptLines = opts.slicedText.split('\n');
            for (let li = 0; li < excerptLines.length; li++) {
                if (excerptLines[li]) lines.push('  ' + excerptLines[li]);
            }
            if (opts.textOffset + opts.slicedText.length < opts.totalTextChars) {
                const remChars = opts.totalTextChars - (opts.textOffset + opts.slicedText.length);
                lines.push('  [... ' + remChars + ' chars remaining. Use observe(text_offset=' + (opts.textOffset + opts.slicedText.length) + ') to read more]');
            }
        }
        return lines.join('\n');
    }

    function observe(options) {
        cancelPendingSomRefresh();
        options = options || {};
        const offset = typeof options.offset === 'number' && options.offset >= 0 ? Math.floor(options.offset) : 0;
        const limit = typeof options.limit === 'number' && options.limit > 0 ? Math.floor(options.limit) : 180;
        const viewportOnly = options.viewportOnly !== undefined ? !!options.viewportOnly : false;
        const marginPx = typeof options.marginPx === 'number' ? options.marginPx : 240;
        const showSom = options.includeSom !== undefined ? !!options.includeSom : somEnabled;
        const currentSig = JSON.stringify([viewportOnly, String(options.selector || '')]);

        if (offset === 0 || currentSig !== lastObserveSignature) {
            refMap = {};
            refMetaMap = {};
        }
        lastObserveSignature = currentSig;

        const hiddenSet = typeof WeakSet !== 'undefined' ? new WeakSet() : null;
        const labelLookup = createLabelLookup(hiddenSet);
        const maxNodes = (typeof options.maxNodes === 'number' && options.maxNodes > 0) ? Math.floor(options.maxNodes) : 8000;
        const maxMs = (typeof options.maxMs === 'number' && options.maxMs > 0) ? options.maxMs : 220;

        // Stage 1: Collect candidates
        const resolved = resolveObserveRoot(options.selector);
        const collected = collectCandidates(
            resolved.rootNode, resolved.scopedSelector, viewportOnly, marginPx, maxNodes, maxMs, hiddenSet, labelLookup
        );

        // Stage 2: Global order-independent pruning
        const pruned = pruneCandidates(collected.candidates);
        const totalCandidates = pruned.length;

        // Stage 3: Slice, allocate refs, disambiguate duplicate labels & tag new elements
        const items = annotateAndSlice(pruned, offset, limit, hiddenSet);

        try {
            window.__refs = new Proxy(refMap, {
                get: function(target, prop) {
                    if (typeof prop !== 'string') return target[prop];
                    const el = target[prop];
                    if (el && el.isConnected) return el;
                    const res = resolveTargetElement({ ref: prop });
                    return res.ok ? res.el : undefined;
                }
            });
            window.__refMeta = refMetaMap;
        } catch (e) {}

        clearSomOverlay();
        const textOffset = typeof options.textOffset === 'number' && options.textOffset >= 0 ? Math.floor(options.textOffset) : 0;
        const textLimit = typeof options.textLimit === 'number' && options.textLimit > 0 ? Math.floor(options.textLimit) : 1200;
        const textCap = Math.max(textOffset + textLimit + 4096, 32768);
        const effectiveTextCap = collected.budgetTruncated ? Math.min(textCap, textOffset + textLimit + 2048) : textCap;
        const normalizedBodyText = document.body ? extractVisibleText(document.body, effectiveTextCap, hiddenSet, true) : '';
        const totalTextChars = normalizedBodyText.length;
        const slicedText = normalizedBodyText.slice(textOffset, textOffset + textLimit);

        if (showSom) {
            renderSomOverlay(items);
        }

        const scrollY = Math.round(window.scrollY || document.documentElement.scrollTop || 0);
        const vh = Math.round(window.innerHeight || document.documentElement.clientHeight || 0);
        const vw = Math.round(window.innerWidth || document.documentElement.clientWidth || 0);
        const scrollHeight = Math.round(Math.max(
            document.body ? document.body.scrollHeight : 0,
            document.documentElement ? document.documentElement.scrollHeight : 0,
            vh
        ));
        const maxScroll = Math.max(scrollHeight - vh, 1);
        const scrollPct = Math.min(100, Math.round((scrollY / maxScroll) * 100));

        // Stage 4: Format compact LLM-ready outline
        const compactText = formatSnapshotText({
            items: items,
            totalCandidates: totalCandidates,
            offset: offset,
            limit: limit,
            scopedSelector: resolved.scopedSelector,
            vw: vw,
            vh: vh,
            scrollY: scrollY,
            scrollHeight: scrollHeight,
            scrollPct: scrollPct,
            budgetTruncated: collected.budgetTruncated,
            visitedNodes: collected.visitedNodes,
            slicedText: slicedText,
            totalTextChars: totalTextChars,
            textOffset: textOffset,
            textLimit: textLimit,
            includeCoords: !!(options.includeCoords || showSom)
        });

        const vv = (typeof window !== 'undefined' && window.visualViewport) ? window.visualViewport : null;
        const vvWidth = (vv && vv.width) ? vv.width : vw;
        const vvHeight = (vv && vv.height) ? vv.height : vh;
        const vvOffsetLeft = (vv && typeof vv.offsetLeft === 'number') ? vv.offsetLeft : 0;
        const vvOffsetTop = (vv && typeof vv.offsetTop === 'number') ? vv.offsetTop : 0;
        const vvScale = (vv && typeof vv.scale === 'number') ? vv.scale : 1;
        const endIdx = offset + items.length;

        return {
            ok: true,
            url: location.href,
            title: document.title || '',
            scope: resolved.scopedSelector,
            mode: desktopSpoofEnabled ? 'desktop' : 'mobile',
            revision: documentRevision,
            msSinceLastMutation: Date.now() - lastMutationTime,
            viewport: {
                width: vw,
                height: vh,
                vvWidth: vvWidth,
                vvHeight: vvHeight,
                vvOffsetLeft: vvOffsetLeft,
                vvOffsetTop: vvOffsetTop,
                vvScale: vvScale,
                dpr: window.devicePixelRatio || 1,
                scrollY: scrollY,
                scrollHeight: scrollHeight,
                scrollPercent: scrollPct
            },
            elementCount: items.length,
            elements: items,
            collapsed: {
                total: totalCandidates,
                offset: offset,
                limit: limit,
                shown: items.length,
                remaining: Math.max(0, totalCandidates - endIdx),
                hasMore: totalCandidates > endIdx
            },
            budgetTruncated: collected.budgetTruncated,
            textExcerpt: {
                totalChars: totalTextChars,
                offset: textOffset,
                limit: textLimit,
                hasMore: textOffset + slicedText.length < totalTextChars
            },
            compactText: compactText
        };
    }

    // 8. Fingerprint & Semantic Target Resolver (Auto-Healing & Semantic Locators)
    function collectAllSearchRoots() {
        const roots = [];
        const hasSet = typeof Set === 'function';
        const visitedDocs = hasSet ? new Set() : [];
        const visitedRoots = hasSet ? new Set() : [];
        const hasItem = (col, item) => (hasSet ? col.has(item) : col.indexOf(item) >= 0);
        const addItem = (col, item) => { if (hasSet) col.add(item); else col.push(item); };
        let scannedNodes = 0;
        const MAX_ROOT_SCAN_NODES = 12000;
        function scanRoot(root) {
            if (!root || hasItem(visitedRoots, root)) return;
            addItem(visitedRoots, root);
            roots.push(root);
            try {
                const startEl = root.body || root.documentElement || root;
                const stack = [startEl];
                while (stack.length > 0 && scannedNodes < MAX_ROOT_SCAN_NODES) {
                    const node = stack.pop();
                    if (!node) continue;
                    scannedNodes++;
                    const shadow = node.shadowRoot || node.__acidShadowRoot;
                    if (shadow && !hasItem(visitedRoots, shadow)) {
                        scanRoot(shadow);
                    }
                    const tag = (node.tagName || '').toLowerCase();
                    if (tag === 'iframe') {
                        try {
                            const doc = node.contentDocument;
                            if (doc && !hasItem(visitedDocs, doc)) {
                                addItem(visitedDocs, doc);
                                scanRoot(doc);
                            }
                        } catch (ignored) {}
                    }
                    const ch = node.children;
                    if (ch) {
                        for (let i = ch.length - 1; i >= 0; i--) {
                            stack.push(ch[i]);
                        }
                    }
                }
            } catch (ignored) {}
        }
        addItem(visitedDocs, document);
        scanRoot(document);
        return roots;
    }

    function querySelectorAllDeep(selector) {
        const results = [];
        const roots = collectAllSearchRoots();
        for (let r = 0; r < roots.length; r++) {
            const root = roots[r];
            if (!root || typeof root.querySelectorAll !== 'function') continue;
            try {
                const matched = root.querySelectorAll(selector);
                if (matched) {
                    for (let i = 0; i < matched.length; i++) {
                        results.push(matched[i]);
                    }
                }
            } catch (ignored) {}
        }
        return results;
    }

    function querySelectorDeep(selector) {
        const roots = collectAllSearchRoots();
        for (let r = 0; r < roots.length; r++) {
            const root = roots[r];
            if (!root || typeof root.querySelector !== 'function') continue;
            try {
                const found = root.querySelector(selector);
                if (found) return found;
            } catch (ignored) {}
        }
        return null;
    }

    function findElementByIdDeep(id) {
        if (!id) return null;
        const roots = collectAllSearchRoots();
        for (let r = 0; r < roots.length; r++) {
            const root = roots[r];
            try {
                if (typeof root.getElementById === 'function') {
                    const byId = root.getElementById(id);
                    if (byId && byId.isConnected) return byId;
                } else if (typeof root.querySelector === 'function') {
                    const bySel = root.querySelector('[id=' + JSON.stringify(id) + ']');
                    if (bySel && bySel.isConnected) return bySel;
                }
            } catch (ignored) {}
        }
        return null;
    }

    function containsDeepText(needle) {
        const normNeedle = cleanText(needle);
        if (!normNeedle) return false;
        const roots = collectAllSearchRoots();
        for (let r = 0; r < roots.length; r++) {
            const root = roots[r];
            // extractVisibleText already traverses shadowRoot/__acidShadowRoot in one O(N) pass;
            // only start from document roots so Shadow DOMs are never re-walked quadratically.
            if (!root || (!root.body && !root.documentElement)) continue;
            const target = root.body || root.documentElement;
            const txt = extractVisibleText(target, 150000, null);
            if (txt && txt.includes(normNeedle)) return true;
        }
        return false;
    }

    function getDeepActiveElement() {
        let ae = document.activeElement;
        while (ae) {
            if (ae.contentDocument && ae.contentDocument.activeElement) {
                ae = ae.contentDocument.activeElement;
            } else if ((ae.shadowRoot || ae.__acidShadowRoot) && (ae.shadowRoot || ae.__acidShadowRoot).activeElement) {
                ae = (ae.shadowRoot || ae.__acidShadowRoot).activeElement;
            } else {
                break;
            }
        }
        return ae || null;
    }

    function findElementByFingerprint(meta) {
        if (!meta) return null;
        if (meta.id) {
            try {
                const byId = findElementByIdDeep(meta.id);
                if (byId && byId.isConnected) return byId;
            } catch (e) {}
        }
        const validTag = meta.tag && /^[a-z0-9-]+$/i.test(meta.tag) ? meta.tag : '';
        if (meta.href) {
            try {
                const sel = (validTag || '') + '[href=' + JSON.stringify(meta.href) + ']';
                const candidates = querySelectorAllDeep(sel);
                for (let i = 0; i < candidates.length; i++) {
                    const byHref = candidates[i];
                    if (!byHref || !byHref.isConnected) continue;
                    if (!meta.label || extractElementLabel(byHref) === meta.label) return byHref;
                }
                if (candidates.length === 1 && candidates[0].isConnected) return candidates[0];
            } catch (e) {}
        }
        if (meta.name) {
            try {
                const sel = (validTag || '') + '[name=' + JSON.stringify(meta.name) + ']';
                const candidates = querySelectorAllDeep(sel);
                for (let i = 0; i < candidates.length; i++) {
                    const byName = candidates[i];
                    if (!byName || !byName.isConnected) continue;
                    if (!meta.label || extractElementLabel(byName) === meta.label) return byName;
                }
                if (candidates.length === 1 && candidates[0].isConnected) return candidates[0];
            } catch (e) {}
        }
        if (meta.label && meta.label.length >= 2) {
            const candidates = querySelectorAllDeep(validTag || 'button, a, div, span, input');
            const want = cleanText(meta.label, 80);
            for (let i = 0; i < candidates.length; i++) {
                const c = candidates[i];
                if (!c.isConnected) continue;
                const cLabel = extractElementLabel(c).trim();
                if (cLabel === meta.label || (want && cleanText(cLabel, 80) === want)) {
                    return c;
                }
            }
        }
        return null;
    }

    function findElementByText(query, exact) {
        if (!query) return null;
        const text = String(query).trim();
        if (!text) return null;

        const isStyleHidden = (el) => {
            const elWin = (el.ownerDocument && el.ownerDocument.defaultView && typeof el.ownerDocument.defaultView.getComputedStyle === 'function')
                ? el.ownerDocument.defaultView : window;
            const style = elWin.getComputedStyle(el);
            return !style || style.display === 'none' || style.visibility === 'hidden' || parseFloat(style.opacity) <= 0.02;
        };

        const interactives = querySelectorAllDeep(
            'button, a, input, select, textarea, [role="button"], [role="link"], [role="tab"], [role="menuitem"], [onclick], [tabindex]'
        );
        let partialMatch = null;
        for (let i = 0; i < interactives.length; i++) {
            const el = interactives[i];
            if (!el.isConnected || isStyleHidden(el)) continue;
            const rect = typeof el.getBoundingClientRect === 'function' ? el.getBoundingClientRect() : null;
            if (rect && (rect.width < 2 || rect.height < 2)) continue;
            const label = extractElementLabel(el).trim();
            if (label === text) {
                return el;
            }
            if (!exact && label && label.includes(text) && !partialMatch) {
                partialMatch = el;
            }
        }
        if (partialMatch) return partialMatch;

        // Pass 2: Iterative scan across all non-ignored visible elements (including HTML custom elements)
        const hasListenerFn = typeof window !== 'undefined' && typeof window.__acidHasClickListener === 'function'
            ? window.__acidHasClickListener
            : null;
        const roots = collectAllSearchRoots();
        const visited = typeof Set === 'function' ? new Set() : null;
        let scanned = 0;
        const MAX_TEXT_SCAN = 12000;
        let bestExact = null;
        let bestExactArea = Infinity;
        let bestExactHasListener = false;
        let bestPartial = null;
        let bestPartialLen = Infinity;
        let bestPartialArea = Infinity;

        for (let r = 0; r < roots.length && scanned < MAX_TEXT_SCAN; r++) {
            const root = roots[r];
            if (!root) continue;
            const startNode = root.body || root.documentElement || root;
            const stack = [startNode];
            while (stack.length > 0 && scanned < MAX_TEXT_SCAN) {
                const el = stack.pop();
                if (!el) continue;
                if (visited) {
                    if (visited.has(el)) continue;
                    visited.add(el);
                }
                scanned++;
                if (el.nodeType !== 1) {
                    const rch = el.children;
                    if (rch && rch.length > 0) {
                        for (let i = rch.length - 1; i >= 0; i--) {
                            stack.push(rch[i]);
                        }
                    }
                    continue;
                }
                if (el.isConnected === false || el.id === SOM_OVERLAY_ID) continue;
                const tag = (el.tagName || '').toLowerCase();
                if (!tag || IGNORED_TAGS.has(tag) || isStyleHidden(el)) continue;

                const ch = el.children;
                if (ch && ch.length > 0) {
                    for (let i = ch.length - 1; i >= 0; i--) {
                        stack.push(ch[i]);
                    }
                }
                if (tag === 'html' || tag === 'body') continue;

                const rect = typeof el.getBoundingClientRect === 'function' ? el.getBoundingClientRect() : null;
                if (rect && (rect.width < 2 || rect.height < 2)) continue;

                const label = extractVisibleText(el, text.length + 60, null, false);
                if (!label) continue;
                const area = (rect && rect.width > 0 && rect.height > 0) ? (rect.width * rect.height) : Infinity;

                if (label === text) {
                    const hasLst = !!(hasListenerFn && hasListenerFn(el));
                    if (!bestExact ||
                        area < bestExactArea - 1 ||
                        (Math.abs(area - bestExactArea) <= 1 && (hasLst && !bestExactHasListener || hasLst === bestExactHasListener))) {
                        bestExact = el;
                        bestExactArea = area;
                        bestExactHasListener = hasLst;
                    }
                } else if (!exact && label.includes(text) && label.length < text.length + 30) {
                    if (!bestPartial ||
                        label.length < bestPartialLen ||
                        (label.length === bestPartialLen && area <= bestPartialArea)) {
                        bestPartial = el;
                        bestPartialLen = label.length;
                        bestPartialArea = area;
                    }
                }
            }
        }
        return bestExact || bestPartial;
    }

    function resolveTargetElement(opts) {
        if (!opts) return { ok: false, error: 'NO_TARGET_SPECIFIED', message: 'No target ref, text, or selector specified.' };
        if (typeof opts === 'string') {
            opts = { ref: opts };
        }

        const ref = (opts.ref || '').trim();
        const text = (opts.text || '').trim();
        const selector = (opts.selector || '').trim();
        let reResolved = false;
        let matchedBy = 'ref';
        let matchedEl = null;

        // 1. Ref match with auto-healing
        if (ref) {
            const el = refMap[ref];
            if (el && el.isConnected) {
                matchedEl = el;
            } else {
                const meta = refMetaMap[ref];
                if (meta) {
                    matchedEl = findElementByFingerprint(meta);
                    if (matchedEl) {
                        reResolved = true;
                        refMap[ref] = matchedEl;
                    }
                }
            }
        }

        // 2. Selector fallback
        if (!matchedEl && selector) {
            try {
                const el = querySelectorDeep(selector);
                if (el && el.isConnected) {
                    matchedEl = el;
                    matchedBy = 'selector';
                }
            } catch (ignored) {}
        }

        // 3. Text semantic fallback
        if (!matchedEl && text) {
            matchedEl = findElementByText(text, opts.exact);
            if (matchedEl) {
                matchedBy = 'text';
            }
        }

        if (!matchedEl) {
            if (ref && refMap[ref] && !refMap[ref].isConnected) {
                return {
                    ok: false,
                    error: 'STALE_ELEMENT_REF',
                    message: 'Element ' + ref + ' detached from DOM and fingerprint auto-healing could not relocate it.',
                    ref: ref
                };
            }
            return {
                ok: false,
                error: 'ELEMENT_NOT_FOUND',
                message: 'Could not resolve element with ' + (ref ? 'ref="' + ref + '" ' : '') + (text ? 'text="' + text + '" ' : '') + (selector ? 'selector="' + selector + '"' : '')
            };
        }

        return {
            ok: true,
            el: matchedEl,
            ref: ref || undefined,
            matchedBy: matchedBy,
            re_resolved: reResolved
        };
    }

    function getElementViewportRect(el) {
        let rect = el.getBoundingClientRect();
        let left = rect.left;
        let top = rect.top;
        let curWin = el.ownerDocument ? el.ownerDocument.defaultView : window;
        while (curWin && curWin !== window) {
            let frameEl = null;
            try {
                frameEl = curWin.frameElement;
            } catch (e) {
                break;
            }
            if (!frameEl) break;
            const fRect = frameEl.getBoundingClientRect();
            const cl = typeof frameEl.clientLeft === 'number' ? frameEl.clientLeft : 0;
            const ct = typeof frameEl.clientTop === 'number' ? frameEl.clientTop : 0;
            left += fRect.left + cl;
            top += fRect.top + ct;
            curWin = frameEl.ownerDocument ? frameEl.ownerDocument.defaultView : null;
        }
        return {
            left: left,
            top: top,
            right: left + rect.width,
            bottom: top + rect.height,
            width: rect.width,
            height: rect.height
        };
    }

    // 9. Prepare Element for Native Touch / Click
    function prepareClick(targetOpts) {
        const resolved = resolveTargetElement(targetOpts);
        if (!resolved.ok) {
            return resolved;
        }
        const el = resolved.el;
        const ref = resolved.ref || 'target';

        const vh = window.innerHeight || document.documentElement.clientHeight || 640;
        let rect = getElementViewportRect(el);
        if (rect.top < vh * 0.1 || rect.bottom > vh * 0.9) {
            try {
                el.scrollIntoView({ block: 'center', inline: 'center', behavior: 'instant' });
            } catch (e) {
                el.scrollIntoView(true);
            }
            rect = getElementViewportRect(el);
        }

        const localRect = el.getBoundingClientRect();
        const cssX = rect.left + rect.width / 2;
        const cssY = rect.top + rect.height / 2;
        const vv = window.visualViewport;
        const scale = vv ? vv.scale : 1;
        const offsetLeft = vv ? vv.offsetLeft : 0;
        const offsetTop = vv ? vv.offsetTop : 0;
        const label = extractElementLabel(el);

        const doc = el.ownerDocument || document;
        const hitEl = doc.elementFromPoint(localRect.left + localRect.width / 2, localRect.top + localRect.height / 2);
        const occluded = !!(hitEl && hitEl !== el && !el.contains(hitEl) && !hitEl.contains(el));
        const activeElBefore = getDeepActiveElement();
        const activeTagBefore = activeElBefore ? (activeElBefore.tagName || '').toLowerCase() : '';
        const activeIdBefore = activeElBefore ? (activeElBefore.id || '') : '';

        return {
            ok: true,
            ref: ref,
            label: label,
            tag: (el.tagName || '').toLowerCase(),
            cssX: cssX,
            cssY: cssY,
            vvScale: scale,
            vvOffsetLeft: offsetLeft,
            vvOffsetTop: offsetTop,
            dpr: window.devicePixelRatio || 1,
            revisionBefore: documentRevision,
            urlBefore: location.href,
            activeTagBefore: activeTagBefore,
            activeIdBefore: activeIdBefore,
            occluded: occluded,
            re_resolved: resolved.re_resolved,
            matchedBy: resolved.matchedBy,
            hit: {
                tag: el.tagName || '',
                text: cleanText(label, 60),
                occluded: occluded,
                rect: [Math.round(rect.left), Math.round(rect.top), Math.round(rect.width), Math.round(rect.height)]
            }
        };
    }

    // 10. JS Synthetic Click Fallback
    function jsClick(targetOpts) {
        const resolved = resolveTargetElement(targetOpts);
        if (!resolved.ok) {
            return resolved;
        }
        const el = resolved.el;
        const elDoc = el.ownerDocument || document;
        const elWin = elDoc.defaultView || window;
        const ref = resolved.ref || 'target';
        const revBefore = documentRevision;
        const urlBefore = location.href;
        const activeElBefore = getDeepActiveElement();
        const activeBefore = (activeElBefore ? (activeElBefore.tagName || '').toLowerCase() : '') +
            '#' + (activeElBefore ? (activeElBefore.id || '') : '');
        try {
            el.scrollIntoView({ block: 'center', inline: 'center', behavior: 'instant' });
        } catch (e) {}

        const rect = el.getBoundingClientRect();
        const cx = rect.left + rect.width / 2;
        const cy = rect.top + rect.height / 2;

        const opts = { bubbles: true, cancelable: true, view: elWin, clientX: cx, clientY: cy };
        try { el.dispatchEvent(new PointerEvent('pointerdown', opts)); } catch (e) {}
        try { el.dispatchEvent(new MouseEvent('mousedown', opts)); } catch (e) {}
        try { el.focus(); } catch (e) {}
        try { el.dispatchEvent(new PointerEvent('pointerup', opts)); } catch (e) {}
        try { el.dispatchEvent(new MouseEvent('mouseup', opts)); } catch (e) {}
        try { el.click(); } catch (e) {
            el.dispatchEvent(new MouseEvent('click', opts));
        }

        scheduleSomRefresh(350);

        const revAfter = documentRevision;
        const urlAfter = location.href;
        const activeElAfter = getDeepActiveElement();
        const activeAfter = (activeElAfter ? (activeElAfter.tagName || '').toLowerCase() : '') +
            '#' + (activeElAfter ? (activeElAfter.id || '') : '');
        const domChanged = revAfter > revBefore;
        const urlChanged = urlBefore !== urlAfter;
        const focusChanged = activeBefore !== activeAfter;
        const effectChanged = domChanged || urlChanged || focusChanged;

        return {
            ok: true,
            ref: ref,
            label: extractElementLabel(el),
            strategy: 'DOM_SYNTHETIC',
            verified: effectChanged,
            revisionBefore: revBefore,
            revisionAfter: revAfter,
            re_resolved: resolved.re_resolved,
            matchedBy: resolved.matchedBy,
            hit: {
                ok: true,
                tag: el.tagName || '',
                text: cleanText(extractElementLabel(el), 60),
                occluded: false,
                strategy: 'DOM_SYNTHETIC'
            },
            effect: {
                changed: effectChanged,
                dom_mutations: Math.max(0, revAfter - revBefore),
                url_changed: urlChanged,
                focus_changed: focusChanged
            }
        };
    }

    // 10. React / Vue Safe Form Input Setter (Zero Soft-Keyboard Popup)
    function setSingleFieldValue(el, text, clear) {
        const tag = (el.tagName || '').toLowerCase();
        const finalText = clear === false ? ((el.value || '') + text) : String(text);

        if (tag === 'input' || tag === 'textarea') {
            const elDoc = el.ownerDocument || document;
            const elWin = elDoc.defaultView || window;
            const ctorName = tag === 'textarea' ? 'HTMLTextAreaElement' : 'HTMLInputElement';
            const ctor = (elWin && elWin[ctorName]) ? elWin[ctorName] : window[ctorName];
            const proto = ctor ? ctor.prototype : null;
            const descriptor = proto ? Object.getOwnPropertyDescriptor(proto, 'value') : null;
            const previousValue = el.value;

            // 1. Dispatch beforeinput (for modern React, Vue, Lexical, and Web components)
            try {
                el.dispatchEvent(new InputEvent('beforeinput', {
                    bubbles: true,
                    cancelable: true,
                    inputType: clear === false ? 'insertText' : 'insertReplacementText',
                    data: finalText
                }));
            } catch (e) {}

            // 2. Set value via prototype descriptor or direct assignment
            try {
                if (descriptor && descriptor.set) {
                    descriptor.set.call(el, finalText);
                } else {
                    el.value = finalText;
                }
            } catch (e) {
                try {
                    el.value = finalText;
                } catch (e2) {}
            }

            // 3. Reset React 16-19 internal _valueTracker so controlled inputs detect the change
            if (el._valueTracker) {
                try {
                    el._valueTracker.setValue(previousValue);
                } catch (e) {}
            }

            // 4. Dispatch standard input & change events
            try {
                el.dispatchEvent(new Event('input', { bubbles: true, cancelable: true }));
                el.dispatchEvent(new Event('change', { bubbles: true, cancelable: true }));
            } catch (e) {}
            return true;
        } else if (el.isContentEditable || el.getAttribute('contenteditable') === 'true' || el.getAttribute('role') === 'textbox') {
            try {
                el.focus();
            } catch (e) {}

            // 1. Dispatch beforeinput
            try {
                el.dispatchEvent(new InputEvent('beforeinput', {
                    bubbles: true,
                    cancelable: true,
                    inputType: clear === false ? 'insertText' : 'insertReplacementText',
                    data: finalText
                }));
            } catch (e) {}

            let applied = false;
            const elDoc = el.ownerDocument || document;
            try {
                if (clear !== false) {
                    elDoc.execCommand('selectAll', false, null);
                }
                applied = elDoc.execCommand('insertText', false, finalText);
            } catch (e) {}

            const currentVal = (el.innerText !== undefined ? el.innerText : (el.textContent || '')).trim();
            if (!applied || (!currentVal.includes(finalText.trim()) && currentVal !== finalText)) {
                try {
                    if (clear === false) {
                        el.innerText = (el.innerText || '') + finalText;
                    } else {
                        el.innerText = finalText;
                    }
                } catch (e) {}
            }

            try {
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
            } catch (e) {}
            return true;
        }
        return false;
    }

    function fill(targetOpts, text, clear, submit) {
        const resolved = resolveTargetElement(targetOpts);
        if (!resolved.ok) {
            return resolved;
        }
        const el = resolved.el;
        const ref = resolved.ref || 'target';
        const revBefore = documentRevision;

        // 1. Pre-check: Reject disabled elements
        if (el.disabled || el.getAttribute('aria-disabled') === 'true') {
            return {
                ok: false,
                error: 'ELEMENT_DISABLED',
                ref: ref,
                message: 'Element ' + ref + ' is disabled and cannot accept input.'
            };
        }

        // 2. Pre-check: Reject read-only elements
        if (el.readOnly || el.getAttribute('aria-readonly') === 'true' || el.getAttribute('readonly') !== null) {
            return {
                ok: false,
                error: 'ELEMENT_READONLY',
                ref: ref,
                message: 'Element ' + ref + ' is read-only and cannot be modified.'
            };
        }

        // 3. Pre-check: Reject non-fillable input types (file, checkbox, radio, buttons)
        const tag = (el.tagName || '').toLowerCase();
        if (tag === 'input') {
            const inputType = (el.type || 'text').toLowerCase();
            if (inputType === 'file') {
                return {
                    ok: false,
                    error: 'FILE_INPUT_NOT_SUPPORTED',
                    ref: ref,
                    message: 'Element ' + ref + ' is a file input. Use browser(action="upload") instead of fill.'
                };
            }
            if (inputType === 'checkbox' || inputType === 'radio') {
                return {
                    ok: false,
                    error: 'INVALID_INPUT_TYPE',
                    ref: ref,
                    message: 'Element ' + ref + ' is a ' + inputType + '. Use click instead of fill.'
                };
            }
            if (inputType === 'button' || inputType === 'submit' || inputType === 'reset') {
                return {
                    ok: false,
                    error: 'BUTTON_NOT_EDITABLE',
                    ref: ref,
                    message: 'Element ' + ref + ' is a ' + inputType + ' button. Use click instead of fill.'
                };
            }
        }

        // 4. Pre-check: Target must be input, textarea, or contenteditable
        const isContentEditable = !!(el.isContentEditable || el.getAttribute('contenteditable') === 'true' || el.getAttribute('role') === 'textbox');
        if (tag !== 'input' && tag !== 'textarea' && !isContentEditable) {
            return {
                ok: false,
                error: 'NOT_EDITABLE',
                ref: ref,
                message: 'Element ' + ref + ' (<' + tag + '>) is not an input, textarea, or contenteditable element.'
            };
        }

        try {
            el.scrollIntoView({ block: 'center', inline: 'center', behavior: 'instant' });
        } catch (e) {}

        const expectedText = clear === false ? ((el.value || el.innerText || '') + text) : String(text);
        const applied = setSingleFieldValue(el, text, clear !== false);
        if (!applied) {
            return {
                ok: false,
                error: 'NOT_EDITABLE',
                ref: ref,
                message: 'Element ' + ref + ' failed to accept input setter.'
            };
        }

        // 5. Readback Verification: Read actual value from the element and compare with expected input
        let actualValue = '';
        if (tag === 'input' || tag === 'textarea') {
            actualValue = el.value !== undefined ? String(el.value) : '';
        } else {
            actualValue = (el.innerText !== undefined ? el.innerText : (el.textContent || '')).trim();
        }

        const isSensitive = isSensitiveInput(el);
        let verified = false;

        if (isSensitive) {
            // Sensitive fields (passwords): verify value is present if non-empty expected, mask in receipt
            verified = (expectedText === '') ? (actualValue === '') : (actualValue.length > 0);
        } else if (expectedText === '') {
            // Clearing field
            verified = (actualValue === '');
        } else {
            // Robust multi-mode matching:
            // - Exact match: actualValue === expectedText
            // - Trimmed match: actualValue.trim() === expectedText.trim()
            // - Whitespace-normalized match (handles rich text editors inserting non-breaking spaces or linebreaks)
            // - Substring containment (for auto-formatting inputs e.g. phone masks "+86 138-0000" containing "1380000")
            // - MaxLength truncation match
            const normActual = actualValue.replace(/\s+/g, ' ').trim();
            const normExpected = expectedText.replace(/\s+/g, ' ').trim();
            const compactActual = actualValue.replace(/[\s\-_()+]/g, '');
            const compactExpected = expectedText.replace(/[\s\-_()+]/g, '');

            if (actualValue === expectedText || normActual === normExpected) {
                verified = true;
            } else if (compactExpected.length > 0 && (compactActual === compactExpected || compactActual.includes(compactExpected))) {
                verified = true;
            } else if (normActual.includes(normExpected) || actualValue.includes(expectedText)) {
                verified = true;
            } else if (el.maxLength > 0 && normActual === normExpected.substring(0, el.maxLength)) {
                verified = true;
            }
        }

        if (!verified) {
            return {
                ok: false,
                error: 'VERIFICATION_FAILED',
                ref: ref,
                expected: isSensitive ? '***' : (expectedText.length > 80 ? expectedText.substring(0, 77) + '...' : expectedText),
                actual: isSensitive ? '***' : (actualValue.length > 80 ? actualValue.substring(0, 77) + '...' : actualValue),
                message: 'Fill verification failed on ' + ref + ': expected "' +
                    (isSensitive ? '***' : expectedText) + '", but read back "' + (isSensitive ? '***' : actualValue) + '".'
            };
        }

        if (submit) {
            const keyOpts = { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true };
            el.dispatchEvent(new KeyboardEvent('keydown', keyOpts));
            el.dispatchEvent(new KeyboardEvent('keypress', keyOpts));
            el.dispatchEvent(new KeyboardEvent('keyup', keyOpts));
            if (el.form) {
                try {
                    if (typeof el.form.requestSubmit === 'function') {
                        el.form.requestSubmit();
                    } else {
                        el.form.submit();
                    }
                } catch (e) {}
            }
        }

        scheduleSomRefresh(350);

        return {
            ok: true,
            ref: ref,
            value: isSensitive ? '***' : actualValue,
            verified: true,
            submitted: !!submit,
            revisionBefore: revBefore,
            revisionAfter: documentRevision,
            re_resolved: resolved.re_resolved,
            matchedBy: resolved.matchedBy
        };
    }

    // 11. Select Option in <select> Dropdown
    function selectOption(targetOpts, valueOrLabel) {
        const resolved = resolveTargetElement(targetOpts);
        if (!resolved.ok) {
            return resolved;
        }
        const el = resolved.el;
        const ref = resolved.ref || 'target';
        if ((el.tagName || '').toLowerCase() !== 'select') {
            return { ok: false, error: 'NOT_SELECT_ELEMENT', ref: ref };
        }
        const target = String(valueOrLabel).trim();
        let matchedIdx = -1;
        for (let i = 0; i < el.options.length; i++) {
            const opt = el.options[i];
            if (opt.value === target || opt.text.trim() === target || String(i) === target) {
                matchedIdx = i;
                break;
            }
        }
        if (matchedIdx === -1) {
            return { ok: false, error: 'OPTION_NOT_FOUND', target: target };
        }
        el.selectedIndex = matchedIdx;
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
        return {
            ok: true,
            ref: ref,
            selectedValue: el.options[matchedIdx].value,
            selectedText: el.options[matchedIdx].text,
            re_resolved: resolved.re_resolved,
            matchedBy: resolved.matchedBy
        };
    }

    function findLargestScrollableContainer(vh) {
        if (!document || !document.body) return null;
        const queue = [document.body];
        let visited = 0;
        let best = null;
        let bestArea = 0;
        while (queue.length > 0 && visited < 2000) {
            const el = queue.shift();
            if (!el || el.nodeType !== Node.ELEMENT_NODE) continue;
            visited++;
            if (el !== document.body && el.id !== SOM_OVERLAY_ID) {
                try {
                    const ownerWin = (el.ownerDocument && el.ownerDocument.defaultView) ? el.ownerDocument.defaultView : window;
                    const style = (ownerWin && typeof ownerWin.getComputedStyle === 'function' ? ownerWin : window).getComputedStyle(el);
                    if (!style || style.display === 'none' || style.visibility === 'hidden') continue;
                    const oy = (style.overflowY || '').toLowerCase();
                    if (oy === 'auto' || oy === 'scroll') {
                        const rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                        const rw = rect ? rect.width : 0;
                        const rh = rect ? rect.height : 0;
                        const ch = (typeof el.clientHeight === 'number' && el.clientHeight > 0) ? el.clientHeight : Math.round(rh);
                        if (rw >= 100 && rh >= 100 && typeof el.scrollHeight === 'number' && el.scrollHeight > ch + 8) {
                            const area = rw * Math.min(rh, vh || rh);
                            if (area > bestArea) {
                                bestArea = area;
                                best = el;
                            }
                        }
                    }
                } catch (ignored) {}
            }
            const children = el.children;
            if (children) {
                for (let i = 0; i < children.length; i++) {
                    queue.push(children[i]);
                }
            }
        }
        return best;
    }

    // 12. Page & Container Scroll
    function scroll(direction, amount, targetRef) {
        const dir = (direction || 'down').toLowerCase();
        const factor = typeof amount === 'number' ? amount : 0.75;
        let container = window;
        if (targetRef) {
            const refStr = String(targetRef).trim();
            const resolved = /^e\d+$/.test(refStr)
                ? resolveTargetElement({ ref: refStr })
                : resolveTargetElement({ selector: refStr });
            if (resolved.ok && resolved.el) {
                container = resolved.el;
            } else {
                return {
                    ok: false,
                    error: resolved.error || 'ELEMENT_NOT_FOUND',
                    message: resolved.message || ('Could not resolve scroll container: ' + refStr)
                };
            }
        }
        const vh = window.innerHeight || 640;
        const vw = window.innerWidth || 360;

        if (!targetRef && (dir === 'down' || dir === 'up' || dir === 'top' || dir === 'bottom')) {
            const docEl = document.documentElement;
            const docScrollH = Math.max(
                docEl ? docEl.scrollHeight : 0,
                document.body ? document.body.scrollHeight : 0
            );
            if (docScrollH <= vh + 4) {
                const fallback = findLargestScrollableContainer(vh);
                if (fallback) {
                    container = fallback;
                }
            }
        }

        const stepH = container === window
            ? vh
            : Math.min(vh, (typeof container.clientHeight === 'number' && container.clientHeight > 0) ? container.clientHeight : vh);
        let dx = 0;
        let dy = 0;
        if (dir === 'down') dy = Math.round(stepH * factor);
        else if (dir === 'up') dy = -Math.round(stepH * factor);
        else if (dir === 'right') dx = Math.round(vw * factor);
        else if (dir === 'left') dx = -Math.round(vw * factor);
        else if (dir === 'top') {
            if (container === window) {
                window.scrollTo({ top: 0, behavior: 'instant' });
            } else {
                container.scrollTop = 0;
            }
        } else if (dir === 'bottom') {
            if (container === window) {
                const fullH = Math.max(
                    document.documentElement ? document.documentElement.scrollHeight : 0,
                    document.body ? document.body.scrollHeight : 0
                );
                window.scrollTo({ top: fullH, behavior: 'instant' });
            } else {
                container.scrollTop = container.scrollHeight;
            }
        } else if (container === window) {
            // No-op for unrecognized direction
        }

        if (dir !== 'top' && dir !== 'bottom') {
            if (container === window) {
                window.scrollBy({ left: dx, top: dy, behavior: 'instant' });
            } else {
                container.scrollLeft += dx;
                container.scrollTop += dy;
            }
        }

        scheduleSomRefresh(350);

        return {
            ok: true,
            direction: dir,
            scrollY: Math.round(container === window
                ? (window.scrollY || (document.documentElement ? document.documentElement.scrollTop : 0) || 0)
                : container.scrollTop)
        };
    }

    function setSomHighlight(enable) {
        somEnabled = !!enable;
        if (somEnabled) {
            return observe({ includeSom: true });
        } else {
            cancelPendingSomRefresh();
            clearSomOverlay();
            return { ok: true, somEnabled: false };
        }
    }

    function getState() {
        const activeEl = getDeepActiveElement();
        return {
            ok: true,
            url: location.href,
            title: document.title || '',
            revision: documentRevision,
            msSinceLastMutation: Date.now() - lastMutationTime,
            activeTag: activeEl ? (activeEl.tagName || '').toLowerCase() : '',
            activeId: activeEl ? (activeEl.id || '') : '',
            somEnabled: somEnabled,
            desktopSpoofEnabled: desktopSpoofEnabled
        };
    }

    let waitBaselineStartTime = 0;

    function checkCondition(cond, target, quietMs, isFirst) {
        cond = (cond || '').toLowerCase();
        const now = Date.now();
        const effectiveQuietMs = Math.max(50, typeof quietMs === 'number' ? quietMs : 300);

        if (isFirst || !waitBaselineStartTime) {
            waitBaselineStartTime = now;
        }

        const elapsedSinceStart = now - waitBaselineStartTime;
        const elapsedSinceMutation = now - lastMutationTime;

        if (cond === 'stable') {
            const windowElapsedSatisfied = elapsedSinceStart >= effectiveQuietMs;
            const quietSatisfied = elapsedSinceMutation >= effectiveQuietMs;
            const satisfied = windowElapsedSatisfied && quietSatisfied;

            return {
                ok: true,
                satisfied: satisfied,
                msSinceMutation: elapsedSinceMutation,
                windowElapsed: elapsedSinceStart,
                quietMs: effectiveQuietMs,
                revision: documentRevision
            };
        }

        if (cond === 'networkidle' || cond === 'load' || cond === 'complete') {
            const interactiveQuietThreshold = Math.max(effectiveQuietMs, 1000);
            const ready = document.readyState === 'complete'
                || (document.readyState === 'interactive'
                    && elapsedSinceMutation >= interactiveQuietThreshold
                    && elapsedSinceStart >= interactiveQuietThreshold);
            const windowElapsedSatisfied = elapsedSinceStart >= effectiveQuietMs;
            const quietSatisfied = elapsedSinceMutation >= effectiveQuietMs;
            return {
                ok: true,
                satisfied: ready && windowElapsedSatisfied && quietSatisfied,
                readyState: document.readyState,
                msSinceMutation: elapsedSinceMutation,
                windowElapsed: elapsedSinceStart,
                quietMs: effectiveQuietMs
            };
        }
        if (cond === 'selector') {
            if (!target) return { ok: false, error: 'Target selector required' };
            try {
                const el = querySelectorDeep(target);
                const satisfied = !!(el && (el.offsetWidth > 0 || el.offsetHeight > 0 || (el.getClientRects && el.getClientRects().length > 0)));
                return { ok: true, satisfied: satisfied };
            } catch (e) {
                return { ok: false, error: String(e) };
            }
        }
        if (cond === 'text') {
            if (!target) return { ok: false, error: 'Target text required' };
            return { ok: true, satisfied: containsDeepText(target) };
        }
        if (cond === 'gone') {
            if (!target) return { ok: false, error: 'Target required for gone condition' };
            let found = false;
            try {
                const el = querySelectorDeep(target);
                if (el && (el.offsetWidth > 0 || el.offsetHeight > 0 || (el.getClientRects && el.getClientRects().length > 0))) {
                    found = true;
                }
            } catch (ignored) {}
            if (!found && containsDeepText(target)) {
                found = true;
            }
            return { ok: true, satisfied: !found };
        }
        return { ok: false, error: 'Unknown condition: ' + cond };
    }

    window.__acidBridge = {
        __initialized: true,
        observe: observe,
        prepareClick: prepareClick,
        jsClick: jsClick,
        fill: fill,
        selectOption: selectOption,
        scroll: scroll,
        setSomHighlight: setSomHighlight,
        setSomEnabled: setSomHighlight,
        enforceDesktopViewport: enforceDesktopViewport,
        clearSomOverlay: clearSomOverlay,
        getState: getState,
        checkCondition: checkCondition
    };
})();
