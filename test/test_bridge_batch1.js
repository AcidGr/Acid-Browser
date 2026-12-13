// Node regression tests for Batch-1 JS fixes (agent_bridge.js & runtime_shim.js)
const fs = require('fs');
const assert = require('assert');

global.window = global;
global.Node = { ELEMENT_NODE: 1 };
global.innerWidth = 360;
global.innerHeight = 640;
global.scrollX = 0;
global.scrollY = 0;
global.windowScrollCalls = [];
global.scrollTo = (opts) => { global.windowScrollCalls.push(opts); };
global.scrollBy = (opts) => { global.windowScrollCalls.push(opts); };

global.KeyboardEvent = class KeyboardEvent { constructor(t, o) { Object.assign(this, o, { type: t }); } };
global.Event = class Event { constructor(t, o) { Object.assign(this, o, { type: t }); } };
global.MouseEvent = class MouseEvent extends global.Event {};
global.PointerEvent = class PointerEvent extends global.Event {};
global.InputEvent = class InputEvent extends global.Event {};

function makeEl(tag, opts = {}) {
    const el = {
        nodeType: 1,
        tagName: tag.toUpperCase(),
        id: opts.id || '',
        className: opts.className || '',
        type: opts.type || '',
        value: opts.value || '',
        innerText: opts.text || '',
        textContent: opts.text || '',
        scrollTop: opts.scrollTop || 0,
        scrollLeft: 0,
        scrollHeight: opts.scrollHeight || 400,
        isConnected: true,
        children: opts.children || [],
        attributes: { ...(opts.attrs || {}) },
        style: { ...(opts.style || {}) },
        clickedCount: 0,
        control: opts.control || null,
        getAttribute(k) { return Object.prototype.hasOwnProperty.call(this.attributes, k) ? this.attributes[k] : null; },
        setAttribute(k, v) { this.attributes[k] = String(v); },
        removeAttribute(k) { delete this.attributes[k]; },
        hasAttribute(k) { return Object.prototype.hasOwnProperty.call(this.attributes, k); },
        contains(other) {
            if (other === this) return true;
            return (this.children || []).some(c => c.contains && c.contains(other));
        },
        getBoundingClientRect() {
            return opts.rect || { left: 10, top: 10, width: 120, height: 32, right: 130, bottom: 42 };
        },
        scrollIntoView() {},
        focus() {},
        click() { this.clickedCount++; },
        dispatchEvent(evt) {
            if (evt && evt.type === 'click') this.clickedCount++;
            return true;
        },
        querySelectorAll() { return []; },
        querySelector() { return null; }
    };
    return el;
}

const bodyEl = makeEl('body', {
    rect: { left: 0, top: 0, width: 360, height: 640, right: 360, bottom: 640 }
});

global.document = {
    title: 'Batch1 Test Page',
    body: bodyEl,
    documentElement: makeEl('html', {
        rect: { left: 0, top: 0, width: 360, height: 640, right: 360, bottom: 640 },
        children: [bodyEl]
    }),
    addEventListener() {},
    removeEventListener() {},
    createElement(tag) { return makeEl(tag); },
    querySelectorAll() { return []; },
    querySelector() { return null; },
    getElementById() { return null; },
    elementFromPoint() { return null; }
};
global.getComputedStyle = (el) => ({
    display: el.style.display || 'block',
    visibility: el.style.visibility || 'visible',
    opacity: el.style.opacity !== undefined ? String(el.style.opacity) : '1',
    cursor: el.style.cursor || 'auto',
    overflowY: el.style.overflowY || 'visible'
});
global.location = { href: 'https://example.test/' };

eval(fs.readFileSync('assets/agent_bridge.js', 'utf8'));
const bridge = window.__acidBridge;

console.log('[TestBridgeBatch1] Running agent_bridge & runtime_shim regression checks...');

// Case 1: Paginated observe(offset>0) numbering & refMap preservation
const btn1 = makeEl('button', {
    id: 'btn1',
    text: 'First Action',
    scrollHeight: 900,
    rect: { left: 10, top: 10, width: 100, height: 40, right: 110, bottom: 50 }
});
const btn2 = makeEl('button', {
    id: 'btn2',
    text: 'Second Action',
    rect: { left: 10, top: 70, width: 100, height: 40, right: 110, bottom: 110 }
});
bodyEl.children = [btn1, btn2];

const obsPage1 = bridge.observe({ offset: 0, limit: 1, includeSom: false });
assert.strictEqual(obsPage1.elements.length, 1);
assert.strictEqual(obsPage1.elements[0].ref, 'e1', 'First page first element is e1');

const obsPage2 = bridge.observe({ offset: 1, limit: 1, includeSom: false });
assert.strictEqual(obsPage2.elements.length, 1);
assert.strictEqual(obsPage2.elements[0].ref, 'e2', 'Offset page must continue global numbering as e2 (not reset to e1)');

// Clicking e1 after offset=1 observe must still resolve btn1 instead of overwritten refMap!
const click1 = bridge.jsClick({ ref: 'e1' });
const click2 = bridge.jsClick({ ref: 'e2' });
assert.strictEqual(click1.ok, true, 'e1 from page 1 remains clickable after offset=1 observe');
assert.strictEqual(click2.ok, true, 'e2 from page 2 is clickable');
assert.strictEqual(btn1.clickedCount >= 1 && btn2.clickedCount >= 1, true, 'Both btn1 and btn2 received click events');
console.log('✓ Case 1: Paginated observe(offset>0) preserves prior refs & numbers e2+');

// Case 2: <label> skipped when control is visible, included when control is hidden
const visibleChk = makeEl('input', {
    type: 'checkbox',
    attrs: { type: 'checkbox', 'aria-label': 'Visible Check' },
    rect: { left: 10, top: 130, width: 20, height: 20, right: 30, bottom: 150 }
});
const labelForVisible = makeEl('label', {
    text: 'Label Visible',
    control: visibleChk,
    rect: { left: 40, top: 130, width: 100, height: 24, right: 140, bottom: 154 }
});
const hiddenChk = makeEl('input', {
    type: 'checkbox',
    style: { display: 'none' },
    attrs: { type: 'checkbox' },
    rect: { left: 0, top: 0, width: 0, height: 0, right: 0, bottom: 0 }
});
const labelForHidden = makeEl('label', {
    text: 'Custom Styled Toggle',
    control: hiddenChk,
    rect: { left: 10, top: 170, width: 140, height: 28, right: 150, bottom: 198 }
});
bodyEl.children = [visibleChk, labelForVisible, hiddenChk, labelForHidden];

const obsLabels = bridge.observe({ offset: 0, limit: 20, includeSom: false });
const labels = obsLabels.elements.map(e => e.label);
assert.strictEqual(labels.includes('Label Visible'), false, 'Label paired with visible control skipped to avoid duplicate ref');
assert.strictEqual(labels.includes('Custom Styled Toggle'), true, 'Label wrapping hidden custom input remains interactive');
console.log('✓ Case 2: <label> interactivity distinguishes hidden vs visible associated controls');

// Case 3: scroll top/bottom with targetRef scrolls container, not window
const scrollBox = makeEl('button', {
    text: 'Scrollable List',
    scrollHeight: 1200,
    scrollTop: 250,
    rect: { left: 10, top: 10, width: 200, height: 150, right: 210, bottom: 160 }
});
bodyEl.children = [scrollBox];
bridge.observe({ offset: 0, limit: 10, includeSom: false });
global.windowScrollCalls = [];

const resBottom = bridge.scroll('bottom', 0.75, 'e1');
assert.strictEqual(resBottom.ok, true);
assert.strictEqual(scrollBox.scrollTop, 1200, 'scroll(bottom, targetRef) scrolls target container to scrollHeight');
assert.strictEqual(global.windowScrollCalls.length, 0, 'scroll(bottom, targetRef) must NOT call window.scrollTo');

const resTop = bridge.scroll('top', 0.75, 'e1');
assert.strictEqual(resTop.ok, true);
assert.strictEqual(scrollBox.scrollTop, 0, 'scroll(top, targetRef) scrolls target container to 0');
assert.strictEqual(global.windowScrollCalls.length, 0, 'scroll(top, targetRef) must NOT call window.scrollTo');
console.log('✓ Case 3: scroll(top/bottom, targetRef) targets container without scrolling window');

// Case 4: runtime_shim.js registers randomized dispatcher even if hostile page locks legacy __acid_dispatch_http_cb
let hostileCalled = false;
Object.defineProperty(window, '__acid_dispatch_http_cb', {
    value: () => { hostileCalled = true; },
    writable: false,
    configurable: false
});
window.__acid_gm_bridge__ = { call: () => '{}' };
const randomDispatchKey4 = '__acid_http_cb_a1b2c3d4e5f67890a1b2c3d4';
let shimCode = fs.readFileSync('assets/userscripts/runtime_shim.js', 'utf8');
shimCode = shimCode
    .replaceAll('/*__GUARD_KEY__*/', JSON.stringify('shim_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/""', JSON.stringify('shim_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/', JSON.stringify('shim_test.user.js'))
    .replaceAll('/*__SAFE_SECRET__*/""', JSON.stringify('tok'))
    .replaceAll('/*__DISPATCH_CB_KEY__*/""', JSON.stringify(randomDispatchKey4))
    .replaceAll('/*__GM_INFO__*/{}', '{}');
shimCode += '\n} catch(e) { throw e; }\n})();\n';
eval(shimCode);
assert.strictEqual(typeof window[randomDispatchKey4], 'function', 'Randomized dispatcher is registered on window');
window[randomDispatchKey4]('missing_cb', { responseText: '{}' }, true);
assert.strictEqual(hostileCalled, false, 'Hostile page-defined __acid_dispatch_http_cb is never invoked');
console.log('✓ Case 4: runtime_shim.js uses randomized dispatcher isolated from locked legacy __acid_dispatch_http_cb');

// Case 5: runtime_shim.js does NOT force 'use strict' so legacy @require scripts work,
// and @unwrap idempotency guard executes @require + body at most once across repeated injections.
let rawShim = fs.readFileSync('assets/userscripts/runtime_shim.js', 'utf8');
assert.ok(!rawShim.includes("'use strict'") && !rawShim.includes('"use strict"'),
    'runtime_shim.js must not inject top-level use strict into legacy @require closures');
let sloppyShim = rawShim
    .replaceAll('/*__GUARD_KEY__*/', JSON.stringify('shim_sloppy_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/""', JSON.stringify('shim_sloppy_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/', JSON.stringify('shim_sloppy_test.user.js'))
    .replaceAll('/*__SAFE_SECRET__*/""', JSON.stringify('tok2'))
    .replaceAll('/*__GM_INFO__*/{}', '{}');
delete global.acidSloppyGlobalFromRequire;
sloppyShim += '\nacidSloppyGlobalFromRequire = 4242;\n} catch(e) { throw e; }\n})();\n';
eval(sloppyShim);
assert.strictEqual(global.acidSloppyGlobalFromRequire, 4242,
    'Legacy sloppy-mode @require assigning undeclared variable must succeed inside runtime_shim.js');
delete global.acidSloppyGlobalFromRequire;

const unwrapGuardKey = JSON.stringify('unwrap_once_test.user.js');
const unwrapShimBlock = rawShim
    .replaceAll('/*__GUARD_KEY__*/', unwrapGuardKey)
    .replaceAll('/*__SAFE_SID__*/""', unwrapGuardKey)
    .replaceAll('/*__SAFE_SID__*/', unwrapGuardKey)
    .replaceAll('/*__SAFE_SECRET__*/""', JSON.stringify(''))
    .replaceAll('/*__GM_INFO__*/{}', '{}');
const shapedRealUnwrap =
    'if (!window.__acidInjectedUserscripts || !window.__acidInjectedUserscripts[' + unwrapGuardKey + ']) {\n' +
    unwrapShimBlock +
    '\n  try { window.GM_info = GM_info; window.unsafeWindow = window; window.wrappedJSObject = window; } catch(e){}\n' +
    '} catch(e) { throw e; }\n})();\n' +
    '/* === @require dependencies === */\n' +
    'window.__acidUnwrapReqCount = (window.__acidUnwrapReqCount || 0) + 1;\n;\n' +
    '/* === Script Body (@unwrap: page scope) === */\n' +
    'window.__acidUnwrapBodyCount = (window.__acidUnwrapBodyCount || 0) + 1;\n' +
    '}\n';
delete window.__acidUnwrapReqCount;
delete window.__acidUnwrapBodyCount;
eval(shapedRealUnwrap);
eval(shapedRealUnwrap);
assert.strictEqual(window.__acidUnwrapReqCount, 1,
    '@unwrap guard using runtime_shim.js must prevent duplicate @require execution across repeated injections');
assert.strictEqual(window.__acidUnwrapBodyCount, 1,
    '@unwrap guard using runtime_shim.js must prevent duplicate script body execution across repeated injections');
delete window.__acidUnwrapReqCount;
delete window.__acidUnwrapBodyCount;
console.log('✓ Case 5: runtime_shim.js non-strict @require compatibility & @unwrap idempotency guard');

// Case 6: paginated observe(offset>0) resets stale refMap when viewportOnly changes
const offscreenBtn = makeEl('button', {
    id: 'off_btn',
    text: 'Offscreen Button',
    rect: { left: 10, top: 2500, width: 120, height: 32, right: 130, bottom: 2532 }
});
const visibleBtn = makeEl('button', {
    id: 'vis_btn',
    text: 'Visible Button',
    rect: { left: 10, top: 20, width: 120, height: 32, right: 130, bottom: 52 }
});
bodyEl.children = [offscreenBtn, visibleBtn];
const obsAll = bridge.observe({ offset: 0, limit: 1, viewportOnly: false, includeSom: false });
assert.strictEqual(obsAll.collapsed.total, 2, 'viewportOnly=false counts both visible and offscreen buttons');
assert.strictEqual(obsAll.elements[0].ref, 'e1');
const obsVpChanged = bridge.observe({ offset: 1, limit: 10, viewportOnly: true, includeSom: false });
assert.strictEqual(obsVpChanged.collapsed.total, 1, 'viewportOnly=true excludes offscreen button');
assert.strictEqual(bridge.prepareClick({ ref: 'e1' }).ok, false, 'Changing viewportOnly with offset>0 clears stale e1 from prior refMap');
const obsVpFresh = bridge.observe({ offset: 0, limit: 10, viewportOnly: true, includeSom: false });
assert.strictEqual(obsVpFresh.elements.length, 1);
assert.strictEqual(obsVpFresh.elements[0].label, 'Visible Button');
console.log('✓ Case 6: observe() resets cached refMap when viewportOnly toggles');

// Case 7: textExcerpt slices normalized body text once without whitespace-chunk skew
bodyEl.innerText = '   Alpha\n\n\t   Beta   \n\n   Gamma   ';
bodyEl.children = [];
const obsText1 = bridge.observe({ offset: 0, limit: 10, textOffset: 0, textLimit: 10, includeSom: false });
assert.strictEqual(obsText1.textExcerpt.totalChars, 16, 'Normalized text length collapses whitespace before slicing');
assert.strictEqual(obsText1.textExcerpt.hasMore, true, 'First text slice reports remaining chars accurately');
assert.ok(obsText1.compactText.includes('Alpha Beta'), 'First slice contains exact leading normalized window');
const obsText2 = bridge.observe({ offset: 0, limit: 10, textOffset: 10, textLimit: 10, includeSom: false });
assert.strictEqual(obsText2.textExcerpt.hasMore, false, 'Second slice reaches exact end of normalized text');
assert.ok(obsText2.compactText.includes(' Gamma'), 'Second slice continues seamlessly without whitespace skew');
bodyEl.innerText = '';
console.log('✓ Case 7: observe() textExcerpt slices normalized whitespace consistently across pages');

// Case 8: Same-origin iframe coordinate propagation into observe/prepareClick
const innerBtn = makeEl('button', {
    id: 'iframe_pay_btn',
    text: 'Confirm Payment',
    rect: { left: 10, top: 20, width: 80, height: 30, right: 90, bottom: 50 }
});
const iframeDoc = {
    body: makeEl('body', {
        rect: { left: 0, top: 0, width: 200, height: 200, right: 200, bottom: 200 },
        children: [innerBtn]
    }),
    elementFromPoint() { return innerBtn; },
    querySelectorAll() { return []; },
    querySelector() { return null; }
};
const iframeEl = makeEl('iframe', {
    id: 'checkout_frame',
    rect: { left: 100, top: 200, width: 200, height: 200, right: 300, bottom: 400 }
});
iframeEl.ownerDocument = global.document;
iframeEl.contentDocument = iframeDoc;
const iframeWin = { frameElement: iframeEl, getComputedStyle: global.getComputedStyle };
iframeDoc.defaultView = iframeWin;
iframeDoc.body.ownerDocument = iframeDoc;
innerBtn.ownerDocument = iframeDoc;
bodyEl.children = [iframeEl];

const obsIframe = bridge.observe({ offset: 0, limit: 10, includeSom: false });
assert.ok(obsIframe.elements.some(e => e.label === 'Confirm Payment'), 'observe() traverses same-origin iframe content');
const iframeBtnRef = obsIframe.elements.find(e => e.label === 'Confirm Payment').ref;
const prepIframe = bridge.prepareClick({ ref: iframeBtnRef });
assert.strictEqual(prepIframe.ok, true);
assert.strictEqual(prepIframe.cssX, 150, 'prepareClick adds enclosing iframe left offset (100 + 10 + 40 = 150)');
assert.strictEqual(prepIframe.cssY, 235, 'prepareClick adds enclosing iframe top offset (200 + 20 + 15 = 235)');
console.log('✓ Case 8: Same-origin iframe offsets propagate to observe() & prepareClick()');

// Case 9: findElementByFingerprint scopes [name=...] candidates by tag and full label
const decoyInput = makeEl('input', {
    text: 'Wrong Input',
    attrs: { name: 'action_item' },
    rect: { left: 10, top: 10, width: 100, height: 30, right: 110, bottom: 40 }
});
const realBtn = makeEl('button', {
    text: 'This is a very long button label exceeding eighty characters so prefix truncation never breaks exact healing match',
    attrs: { name: 'action_item' },
    rect: { left: 10, top: 60, width: 160, height: 36, right: 170, bottom: 96 }
});
const reRenderedBtn = makeEl('button', {
    text: 'This is a very long button label exceeding eighty characters so prefix truncation never breaks exact healing match',
    attrs: { name: 'action_item' },
    rect: { left: 10, top: 60, width: 160, height: 36, right: 170, bottom: 96 }
});
const oldQuerySelectorAll = global.document.querySelectorAll;
global.document.querySelectorAll = (sel) => {
    if (sel === 'button[name="action_item"]') return [reRenderedBtn];
    if (sel === '[name="action_item"]') return [decoyInput, reRenderedBtn];
    return [];
};
bodyEl.children = [decoyInput, realBtn];
const obsHeal = bridge.observe({ offset: 0, limit: 10, includeSom: false });
const targetBtnItem = obsHeal.elements.find(e => e.tag === 'button');
// Simulate DOM re-render detaching the old element while preserving tag+name+full label
realBtn.isConnected = false;
decoyInput.isConnected = true;
reRenderedBtn.isConnected = true;
const prepHeal = bridge.prepareClick({ ref: targetBtnItem.ref });
global.document.querySelectorAll = oldQuerySelectorAll;
assert.strictEqual(prepHeal.ok, true, 'Detached element auto-heals across DOM replacement');
assert.strictEqual(prepHeal.re_resolved, true);
assert.strictEqual(prepHeal.cssY, 78, 'Auto-healing resolves the matching tag+label button rather than the [name] input decoy');
console.log('✓ Case 9: Auto-healing scopes [name] locators by tag and preserves full >80-char labels');

// Case 10: runtime_shim.js keeps _secret out of JSON.stringify/Object.defineProperty, isolates XHR/VC callbacks in closure, and delivers abort cleanly
global.navigator = global.navigator || { userAgent: 'AcidTest/1.0' };
let capturedXmlReq = null;
let capturedAbortCall = null;
let capturedCallSid = null;
let capturedCallSecret = null;
let capturedRawPayload = null;
const testSecret10 = 'nav_tok_secret_case10_deadbeef';
window.__acid_gm_host__ = {
    call: (act, sid, secret, payloadJson) => {
        capturedCallSid = sid;
        capturedCallSecret = secret;
        capturedRawPayload = payloadJson;
        const p = JSON.parse(payloadJson || '{}');
        if (act === 'xmlhttpRequest') capturedXmlReq = p;
        if (act === 'abortRequest') capturedAbortCall = p;
        return '{}';
    }
};
const randomDispatchKey10 = '__acid_http_cb_102030405060708090a0b0c0';
const randomVcKey10 = '__acid_vc_cb_a0b0c0d0e0f0102030405060';
let abortShim = fs.readFileSync('assets/userscripts/runtime_shim.js', 'utf8')
    .replaceAll('/*__GUARD_KEY__*/', JSON.stringify('shim_abort_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/""', JSON.stringify('shim_abort_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/', JSON.stringify('shim_abort_test.user.js'))
    .replaceAll('/*__SAFE_SECRET__*/""', JSON.stringify(testSecret10))
    .replaceAll('/*__DISPATCH_CB_KEY__*/""', JSON.stringify(randomDispatchKey10))
    .replaceAll('/*__VC_CB_KEY__*/""', JSON.stringify(randomVcKey10))
    .replaceAll('/*__GM_INFO__*/{}', '{}');
abortShim += `
var _abortHits = 0;
var _vcEvents = [];
GM_addValueChangeListener('theme', function(n, o, nv, r) {
    _vcEvents.push({ n: n, o: o, nv: nv, r: r });
});
global.__acidTestGetVcEvents = function() { return _vcEvents; };
global.__acidTestGetAbortHits = function() { return _abortHits; };
var reqHandle = GM_xmlhttpRequest({
    url: 'https://example.test/stream',
    anonymous: true,
    onload: function() {},
    onabort: function(res) { _abortHits++; global.__acidTestAbortFired = res && res.aborted === true; }
});
reqHandle.abort();
} catch(e) { throw e; }
})();
`;
delete global.__acidTestAbortFired;
const origJsonStringify = JSON.stringify;
const origDefineProperty = Object.defineProperty;
let stringifySawSecret = false;
let definePropertySawSecret = false;
JSON.stringify = function(val) {
    if (val && typeof val === 'object' && val.secret !== undefined) stringifySawSecret = true;
    const out = origJsonStringify.apply(this, arguments);
    if (typeof out === 'string' && out.includes(testSecret10)) stringifySawSecret = true;
    return out;
};
Object.defineProperty = function(target, prop, desc) {
    if (prop === 'secret' || (desc && desc.value === testSecret10)) definePropertySawSecret = true;
    return origDefineProperty.apply(this, arguments);
};
try {
    eval(abortShim);
} finally {
    JSON.stringify = origJsonStringify;
    Object.defineProperty = origDefineProperty;
}
assert.strictEqual(stringifySawSecret, false, '_secret never passes through page-hookable JSON.stringify');
assert.strictEqual(definePropertySawSecret, false, '_secret is never passed to Object.defineProperty');
assert.strictEqual(capturedCallSid, 'shim_abort_test.user.js', 'scriptId is passed directly as 2nd bridge argument');
assert.strictEqual(capturedCallSecret, testSecret10, '_secret is passed directly as 3rd bridge argument');
assert.strictEqual(capturedRawPayload.includes(testSecret10), false, 'Serialized JSON payload never contains _secret');
assert.ok(capturedXmlReq && capturedXmlReq.onabort && capturedXmlReq.onload, 'xmlhttpRequest registers onload and onabort keys');
assert.strictEqual(capturedXmlReq.dispatchCb, randomDispatchKey10, 'xmlhttpRequest forwards per-injection dispatchCb key');
assert.strictEqual(capturedXmlReq.anonymous, true, 'xmlhttpRequest forwards anonymous flag');
assert.ok(capturedAbortCall && capturedAbortCall.id === capturedXmlReq.id, 'abort() notifies host with matching request id');
assert.strictEqual(typeof window[capturedXmlReq.onload], 'undefined', 'onload callback is closure-private, not on window');
assert.strictEqual(typeof window[capturedXmlReq.onabort], 'undefined', 'onabort callback is closure-private, not on window');
assert.strictEqual(typeof window[capturedXmlReq.oncleanup], 'undefined', 'oncleanup callback is closure-private, not on window');
window[capturedXmlReq.dispatchCb](capturedXmlReq.onabort, { aborted: true }, true);
assert.strictEqual(global.__acidTestAbortFired, true, 'details.onabort fires cleanly after abort()');
assert.strictEqual(global.__acidTestGetAbortHits(), 1, 'onabort fires once');
window[capturedXmlReq.dispatchCb](capturedXmlReq.onabort, { aborted: true }, true);
assert.strictEqual(global.__acidTestGetAbortHits(), 1, 'onabort is cleaned up from closure map after delivery');
assert.strictEqual(typeof window.__acid_gm_vc, 'undefined', 'legacy window.__acid_gm_vc global is removed');
const vcDesc = Object.getOwnPropertyDescriptor(window, randomVcKey10);
assert.ok(vcDesc && vcDesc.writable === false && vcDesc.configurable === false && vcDesc.enumerable === false,
    'Randomized VC dispatcher property is non-writable, non-configurable, and non-enumerable');
window[randomVcKey10]('theme', 'light', 'dark', true);
assert.deepStrictEqual(global.__acidTestGetVcEvents(), [{ n: 'theme', o: 'light', nv: 'dark', r: true }],
    'Randomized VC dispatcher invokes closure-private GM_addValueChangeListener');
delete global.__acidTestAbortFired;
delete global.__acidTestGetVcEvents;
delete global.__acidTestGetAbortHits;
console.log('✓ Case 10: runtime_shim.js isolates secrets/callbacks from page globals & delivers abort/VC safely');

// Case 11: Unassociated <label> without interactive role is omitted, while role=button and visible-hidden-input label remain
const unassocLabel = makeEl('label', {
    text: 'Plain Field Label',
    rect: { left: 10, top: 10, width: 120, height: 24, right: 130, bottom: 34 }
});
const buttonRoleLabel = makeEl('label', {
    text: 'Toggle Filter',
    attrs: { role: 'button' },
    rect: { left: 10, top: 45, width: 120, height: 32, right: 130, bottom: 77 }
});
const srOnlyChk = makeEl('input', {
    id: 'sr_only_chk',
    attrs: { type: 'checkbox' },
    rect: { left: 10, top: 90, width: 0, height: 0, right: 10, bottom: 90 },
    style: { opacity: '0' }
});
const boundCustomLabel = makeEl('label', {
    text: 'Enable Alerts',
    control: srOnlyChk,
    rect: { left: 20, top: 90, width: 110, height: 28, right: 130, bottom: 118 }
});
bodyEl.children = [unassocLabel, buttonRoleLabel, srOnlyChk, boundCustomLabel];
const obsLabelFilter = bridge.observe({ offset: 0, limit: 10, includeSom: false });
assert.strictEqual(obsLabelFilter.elements.some(e => e.label === 'Plain Field Label'), false, 'Unassociated <label> without control or interactive role is omitted');
assert.strictEqual(obsLabelFilter.elements.some(e => e.label === 'Toggle Filter'), true, '<label role="button"> remains interactive');
assert.strictEqual(obsLabelFilter.elements.some(e => e.label === 'Enable Alerts'), true, '<label> bound to hidden custom checkbox remains interactive');
console.log('✓ Case 11: Unassociated <label> is excluded while role="button" and bound custom control labels remain interactive');

// Case 12: Same-origin iframe clientLeft/clientTop border offsets propagate to observe() & prepareClick()
const borderInnerBtn = makeEl('button', {
    id: 'bordered_iframe_btn',
    text: 'Bordered Frame Pay',
    rect: { left: 10, top: 20, width: 80, height: 30, right: 90, bottom: 50 }
});
const borderIframeDoc = {
    body: makeEl('body', {
        rect: { left: 0, top: 0, width: 200, height: 200, right: 200, bottom: 200 },
        children: [borderInnerBtn]
    }),
    elementFromPoint() { return borderInnerBtn; },
    querySelectorAll() { return []; },
    querySelector() { return null; }
};
const borderIframeEl = makeEl('iframe', {
    id: 'bordered_frame',
    rect: { left: 100, top: 200, width: 200, height: 200, right: 300, bottom: 400 }
});
borderIframeEl.clientLeft = 4;
borderIframeEl.clientTop = 6;
borderIframeEl.ownerDocument = global.document;
borderIframeEl.contentDocument = borderIframeDoc;
borderIframeDoc.defaultView = { frameElement: borderIframeEl, getComputedStyle: global.getComputedStyle };
borderIframeDoc.body.ownerDocument = borderIframeDoc;
borderInnerBtn.ownerDocument = borderIframeDoc;
bodyEl.children = [borderIframeEl];
const obsBorderIframe = bridge.observe({ offset: 0, limit: 10, includeSom: false });
const borderItem = obsBorderIframe.elements.find(e => e.label === 'Bordered Frame Pay');
assert.ok(borderItem, 'Button inside bordered iframe is observed');
assert.strictEqual(borderItem.box.x, 114, 'observe() box.x includes iframe clientLeft (100 + 4 + 10)');
assert.strictEqual(borderItem.box.y, 226, 'observe() box.y includes iframe clientTop (200 + 6 + 20)');
const prepBorderIframe = bridge.prepareClick({ ref: borderItem.ref });
assert.strictEqual(prepBorderIframe.ok, true);
assert.strictEqual(prepBorderIframe.cssX, 154, 'prepareClick adds iframe clientLeft (100 + 4 + 10 + 40 = 154)');
assert.strictEqual(prepBorderIframe.cssY, 241, 'prepareClick adds iframe clientTop (200 + 6 + 20 + 15 = 241)');
console.log('✓ Case 12: Same-origin iframe clientLeft/clientTop border offsets propagate to observe() & prepareClick()');

// Case 13: Detached scroll container ref auto-heals and unresolvable detached container errors without scrolling window
const scrollPanelA = makeEl('div', {
    id: 'log_scroller',
    scrollHeight: 900,
    scrollTop: 0,
    attrs: { tabindex: '0', 'aria-label': 'Log Output Panel' },
    rect: { left: 10, top: 20, width: 300, height: 200, right: 310, bottom: 220 }
});
const scrollPanelB = makeEl('div', {
    id: 'log_scroller',
    scrollHeight: 900,
    scrollTop: 0,
    attrs: { tabindex: '0', 'aria-label': 'Log Output Panel' },
    rect: { left: 10, top: 20, width: 300, height: 200, right: 310, bottom: 220 }
});
const prevGetById = global.document.getElementById;
const prevQsa = global.document.querySelectorAll;
try {
    bodyEl.children = [scrollPanelA];
    const obsScroll = bridge.observe({ offset: 0, limit: 10, includeSom: false });
    const scrollerItem = obsScroll.elements.find(e => e.label === 'Log Output Panel');
    assert.ok(scrollerItem, 'Focusable scroll panel receives a ref in observe()');

    // Simulate re-render: old container detached, replacement connected
    scrollPanelA.isConnected = false;
    scrollPanelB.isConnected = true;
    bodyEl.children = [scrollPanelB];
    global.document.getElementById = (id) => (id === 'log_scroller' ? scrollPanelB : null);
    global.document.querySelectorAll = (sel) => (sel.includes('log_scroller') || sel.includes('Log Output Panel') ? [scrollPanelB] : []);

    const winCallsBefore = global.windowScrollCalls.length;
    const healedScrollRes = bridge.scroll('down', 0.5, scrollerItem.ref);
    assert.strictEqual(healedScrollRes.ok, true, 'scroll() auto-heals detached container ref onto live replacement');
    assert.strictEqual(scrollPanelA.scrollTop, 0, 'Detached old scroll container is not mutated');
    assert.ok(scrollPanelB.scrollTop > 0, 'Replacement scroll container is scrolled');
    assert.strictEqual(global.windowScrollCalls.length, winCallsBefore, 'Healing container scroll does not fall back to window scroll');

    // Simulate total removal: detached ref cannot heal
    scrollPanelB.isConnected = false;
    bodyEl.children = [];
    global.document.getElementById = () => null;
    global.document.querySelectorAll = () => [];
    const missingScrollRes = bridge.scroll('down', 0.5, scrollerItem.ref);
    assert.strictEqual(missingScrollRes.ok, false, 'Unresolvable detached scroll container returns ok: false');
    assert.strictEqual(global.windowScrollCalls.length, winCallsBefore, 'Unresolvable targetRef does not silently scroll window');
} finally {
    global.document.getElementById = prevGetById;
    global.document.querySelectorAll = prevQsa;
}
console.log('✓ Case 13: Detached scroll() targetRef auto-heals across DOM replacement and errors cleanly when missing');

// Case 14: runtime_shim.js locks randomized dispatcher & filters GM.* Promise APIs by @grant (defaulting to local-only when omitted)
const cbDescriptor = Object.getOwnPropertyDescriptor(window, randomDispatchKey10);
assert.ok(cbDescriptor && typeof cbDescriptor.value === 'function', 'Randomized dispatcher exists on window');
assert.strictEqual(cbDescriptor.writable, false, 'Randomized dispatcher is locked writable: false');
assert.strictEqual(cbDescriptor.configurable, false, 'Randomized dispatcher is locked configurable: false');

let grantScopedShim = fs.readFileSync('assets/userscripts/runtime_shim.js', 'utf8')
    .replaceAll('/*__GUARD_KEY__*/', JSON.stringify('shim_grant_scope_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/""', JSON.stringify('shim_grant_scope_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/', JSON.stringify('shim_grant_scope_test.user.js'))
    .replaceAll('/*__SAFE_SECRET__*/""', JSON.stringify('tok4'))
    .replaceAll('/*__DISPATCH_CB_KEY__*/""', JSON.stringify(''))
    .replaceAll('/*__GM_INFO__*/{}', JSON.stringify({ script: { grant: ['GM_addStyle'] } }));
grantScopedShim += `
global.__acidGmScopeResult = {
    hasAddStyle: typeof GM.addStyle === 'function',
    hasXmlHttp: typeof GM.xmlHttpRequest !== 'undefined',
    hasGetValue: typeof GM.getValue !== 'undefined',
    hasLog: typeof GM.log !== 'undefined'
};
} catch(e) { throw e; }
})();
`;
delete global.__acidGmScopeResult;
eval(grantScopedShim);
assert.deepStrictEqual(global.__acidGmScopeResult, {
    hasAddStyle: true,
    hasXmlHttp: false,
    hasGetValue: false,
    hasLog: false
}, 'GM.* Promise namespace only exposes granted APIs while keeping dispatcher non-redefinable');

let omittedGrantShim = fs.readFileSync('assets/userscripts/runtime_shim.js', 'utf8')
    .replaceAll('/*__GUARD_KEY__*/', JSON.stringify('shim_default_grant_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/""', JSON.stringify('shim_default_grant_test.user.js'))
    .replaceAll('/*__SAFE_SID__*/', JSON.stringify('shim_default_grant_test.user.js'))
    .replaceAll('/*__SAFE_SECRET__*/""', JSON.stringify(''))
    .replaceAll('/*__DISPATCH_CB_KEY__*/""', JSON.stringify(''))
    .replaceAll('/*__GM_INFO__*/{}', JSON.stringify({ script: { grant: [] } }));
omittedGrantShim += `
global.__acidDefaultGrantScopeResult = {
    hasAddStyle: typeof GM.addStyle === 'function',
    hasAddElement: typeof GM.addElement === 'function',
    hasRegisterMenu: typeof GM.registerMenuCommand === 'function',
    hasXmlHttp: typeof GM.xmlHttpRequest !== 'undefined',
    hasGetValue: typeof GM.getValue !== 'undefined',
    hasSetClipboard: typeof GM.setClipboard !== 'undefined'
};
} catch(e) { throw e; }
})();
`;
delete global.__acidDefaultGrantScopeResult;
eval(omittedGrantShim);
assert.deepStrictEqual(global.__acidDefaultGrantScopeResult, {
    hasAddStyle: true,
    hasAddElement: true,
    hasRegisterMenu: true,
    hasXmlHttp: false,
    hasGetValue: false,
    hasSetClipboard: false
}, 'Omitting @grant defaults GM.* strictly to local-only DOM/menu APIs');
delete global.__acidGmScopeResult;
delete global.__acidDefaultGrantScopeResult;
console.log('✓ Case 14: runtime_shim.js locks randomized dispatcher and enforces default-safe @grant');

// Case 15: observe() annotates visible input(file) and label(file-trigger) with accept & multiple
{
    const visibleFile = makeEl('input', {
        id: 'doc_upload',
        type: 'file',
        attrs: { accept: '.pdf,.png' },
        rect: { left: 10, top: 20, width: 200, height: 36, right: 210, bottom: 56 }
    });
    visibleFile.multiple = true;

    const hiddenFile = makeEl('input', {
        id: 'hidden_img_upload',
        type: 'file',
        attrs: { accept: 'image/*' },
        style: { display: 'none' },
        rect: { left: 0, top: 0, width: 0, height: 0, right: 0, bottom: 0 }
    });
    const triggerLabel = makeEl('label', {
        id: 'img_trigger',
        text: '选择图片',
        attrs: { for: 'hidden_img_upload' },
        control: hiddenFile,
        rect: { left: 10, top: 80, width: 140, height: 36, right: 150, bottom: 116 }
    });

    bodyEl.children = [visibleFile, hiddenFile, triggerLabel];
    const prevGetById = global.document.getElementById;
    global.document.getElementById = (id) => (id === 'hidden_img_upload' ? hiddenFile : null);
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.strictEqual(obs.ok, true, 'observe succeeds for file upload inputs');
        assert.ok(obs.compactText.includes('input(file)'), 'compactText marks visible file input');
        assert.ok(obs.compactText.includes('accept=".pdf,.png"'), 'compactText preserves accept attribute');
        assert.ok(obs.compactText.includes('[multiple]'), 'compactText marks multiple attribute');
        assert.ok(obs.compactText.includes('label(file-trigger) "选择图片" accept="image/*"'),
            'compactText marks label backed by hidden file input with file-trigger and accept');
    } finally {
        global.document.getElementById = prevGetById;
        bodyEl.children = [];
    }
}
console.log('✓ Case 15: observe() annotates input(file) and label(file-trigger) with accept & multiple');

// Case 16: observe().viewport includes visualViewport metrics & isInViewport honors visualViewport offset
{
    const btnInZoomed = makeEl('button', {
        id: 'zoomed_btn',
        text: 'Zoom Target',
        rect: { left: 520, top: 320, width: 100, height: 40, right: 620, bottom: 360 }
    });
    bodyEl.children = [btnInZoomed];
    const prevVv = global.window.visualViewport;
    global.window.visualViewport = {
        width: 640,
        height: 960,
        offsetLeft: 200,
        offsetTop: 100,
        scale: 2.0
    };
    try {
        const obs = bridge.observe({ includeSom: false, viewportOnly: true });
        assert.strictEqual(obs.ok, true, 'observe succeeds with visualViewport');
        assert.strictEqual(obs.viewport.vvWidth, 640, 'vvWidth captured');
        assert.strictEqual(obs.viewport.vvHeight, 960, 'vvHeight captured');
        assert.strictEqual(obs.viewport.vvOffsetLeft, 200, 'vvOffsetLeft captured');
        assert.strictEqual(obs.viewport.vvOffsetTop, 100, 'vvOffsetTop captured');
        assert.strictEqual(obs.viewport.vvScale, 2.0, 'vvScale captured');
        assert.strictEqual(obs.elements.length, 1, 'Element visible in panned visualViewport included');
        assert.strictEqual(obs.elements[0].inViewport, true, 'Element inside visualViewport marked inViewport=true');
    } finally {
        global.window.visualViewport = prevVv;
        bodyEl.children = [];
    }
}
console.log('✓ Case 16: observe().viewport exports visualViewport metrics and honors pan offset');

// Case 17: display:none and hidden subtrees are pruned before getBoundingClientRect while bound label(file-trigger) resolves
{
    let hiddenDescMeasured = 0;
    const hiddenDescBtn = makeEl('button', { id: 'hidden_desc_btn', text: 'Inside Display None' });
    hiddenDescBtn.getBoundingClientRect = () => {
        hiddenDescMeasured++;
        return { left: 10, top: 10, width: 80, height: 30, right: 90, bottom: 40 };
    };
    const displayNoneWrap = makeEl('div', {
        style: { display: 'none' },
        children: [hiddenDescBtn]
    });

    const hiddenAttrChild = makeEl('a', { text: 'Inside Hidden Attr' });
    hiddenAttrChild.getBoundingClientRect = () => {
        hiddenDescMeasured++;
        return { left: 10, top: 10, width: 80, height: 30, right: 90, bottom: 40 };
    };
    const hiddenAttrWrap = makeEl('div', {
        attrs: { hidden: '' },
        children: [hiddenAttrChild]
    });
    hiddenAttrWrap.hidden = true;

    const prunedFileInput = makeEl('input', {
        id: 'pruned_file_input',
        type: 'file',
        attrs: { accept: '.json' },
        style: { display: 'none' },
        rect: { left: 0, top: 0, width: 0, height: 0, right: 0, bottom: 0 }
    });
    const visibleFileLabel = makeEl('label', {
        id: 'visible_file_label',
        text: 'Import JSON',
        attrs: { for: 'pruned_file_input' },
        control: prunedFileInput,
        rect: { left: 10, top: 20, width: 120, height: 32, right: 130, bottom: 52 }
    });

    const prevGetById = global.document.getElementById;
    global.document.getElementById = (id) => (id === 'pruned_file_input' ? prunedFileInput : null);
    bodyEl.children = [displayNoneWrap, hiddenAttrWrap, prunedFileInput, visibleFileLabel];
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.strictEqual(obs.ok, true);
        assert.strictEqual(hiddenDescMeasured, 0, 'Hidden subtree descendants must not trigger getBoundingClientRect');
        assert.strictEqual(obs.elements.length, 1, 'Only visible bound file label is emitted');
        assert.strictEqual(obs.elements[0].fileTrigger, true, 'Bound label still resolves hidden file input');
        assert.strictEqual(obs.elements[0].accept, '.json');
    } finally {
        global.document.getElementById = prevGetById;
        bodyEl.children = [];
    }
}
console.log('✓ Case 17: display:none & hidden subtrees prune cleanly without breaking label(file-trigger)');

// Case 18: Inherited cursor:pointer suppression & zero innerText reflow on childNodes-backed DOM
{
    function makeZeroReflowNode(tag, opts = {}) {
        const node = makeEl(tag, opts);
        const childNodes = opts.childNodes ? [...opts.childNodes] : [];
        if (opts.text && childNodes.length === 0 && !opts.children) {
            childNodes.push({ nodeType: 3, nodeValue: opts.text });
        }
        node.childNodes = childNodes;
        node.children = childNodes.filter(c => c.nodeType === 1);
        Object.defineProperty(node, 'innerText', {
            configurable: true,
            get() {
                throw new Error('innerText layout-thrashing getter must NOT be accessed on ' + tag);
            }
        });
        return node;
    }

    const plainDescendants = [];
    for (let i = 0; i < 50; i++) {
        plainDescendants.push(makeZeroReflowNode('div', {
            style: { cursor: 'pointer' },
            rect: { left: 10, top: 20 + i, width: 180, height: 20, right: 190, bottom: 40 + i },
            childNodes: [
                makeZeroReflowNode('span', {
                    text: 'M' + i,
                    style: { cursor: 'pointer' },
                    rect: { left: 12, top: 20 + i, width: 80, height: 18, right: 92, bottom: 38 + i }
                })
            ]
        }));
    }
    const realChildBtn = makeZeroReflowNode('button', {
        id: 'real_child_btn',
        text: 'Confirm Action',
        style: { cursor: 'pointer' },
        rect: { left: 10, top: 140, width: 140, height: 36, right: 150, bottom: 176 }
    });
    const pointerCard = makeZeroReflowNode('div', {
        id: 'pointer_card',
        style: { cursor: 'pointer' },
        rect: { left: 10, top: 10, width: 220, height: 180, right: 230, bottom: 190 },
        childNodes: [...plainDescendants, realChildBtn]
    });
    const cardInsideTallWrapper = makeZeroReflowNode('div', {
        id: 'card_in_tall_wrapper',
        text: 'Inside Tall Wrapper',
        style: { cursor: 'pointer' },
        rect: { left: 10, top: 200, width: 220, height: 60, right: 230, bottom: 260 }
    });
    const tallPointerWrapper = makeZeroReflowNode('div', {
        id: 'tall_pointer_wrapper',
        style: { cursor: 'pointer' },
        rect: { left: 0, top: 0, width: 300, height: 600, right: 300, bottom: 600 },
        childNodes: [pointerCard, cardInsideTallWrapper]
    });
    let shadowTextVisits = 0;
    const shadowBadge = makeZeroReflowNode('div', {
        id: 'shadow_badge',
        rect: { left: 10, top: 270, width: 120, height: 24, right: 130, bottom: 294 },
        childNodes: [{ nodeType: 3, get nodeValue() { shadowTextVisits++; return 'Shadow   Badge'; } }]
    });
    const shadowHost = makeZeroReflowNode('custom-panel', {
        id: 'shadow_host',
        rect: { left: 10, top: 270, width: 120, height: 24, right: 130, bottom: 294 },
        childNodes: []
    });
    shadowHost.__acidShadowRoot = { children: [shadowBadge], childNodes: [shadowBadge] };

    const prevBodyInnerDesc = Object.getOwnPropertyDescriptor(bodyEl, 'innerText');
    const prevQsa = global.document.querySelectorAll;
    bodyEl.childNodes = [tallPointerWrapper, shadowHost];
    bodyEl.children = [tallPointerWrapper, shadowHost];
    Object.defineProperty(bodyEl, 'innerText', {
        configurable: true,
        get() {
            throw new Error('body.innerText layout-thrashing getter must NOT be accessed');
        }
    });
    global.document.querySelectorAll = (sel) => {
        if (sel.includes('button')) return [realChildBtn];
        if (sel.includes('div') || sel.includes('span')) return plainDescendants;
        return [];
    };
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.strictEqual(obs.ok, true);
        assert.strictEqual(obs.elements.length, 3, 'Accepted pointer cards & real button receive refs while tall rejected wrapper does not suppress sibling card (and 50 inherited cursor children skipped)');
        assert.ok(obs.elements.some(e => e.label === 'Inside Tall Wrapper'), 'Clickable card inside >280px cursor:pointer wrapper remains observable');
        assert.ok(obs.elements.some(e => e.tag === 'button' && e.label === 'Confirm Action'), 'Real nested <button> remains observed');

        shadowTextVisits = 0;
        const condText = bridge.checkCondition('text', 'Confirm   Action', 300, true);
        assert.strictEqual(condText.ok, true);
        assert.strictEqual(condText.satisfied, true, 'checkCondition(text) normalizes whitespace and matches without reading innerText');
        assert.strictEqual(shadowTextVisits, 1, 'containsDeepText visits Shadow DOM subtree once (not quadratically)');

        const condShadowGoneMiss = bridge.checkCondition('text', 'Definitely Missing Token', 300, true);
        assert.strictEqual(condShadowGoneMiss.satisfied, false);
        assert.strictEqual(shadowTextVisits, 2, 'containsDeepText missing needle visits Shadow DOM subtree at most once per check');

        const condShadow = bridge.checkCondition('text', 'Shadow Badge', 300, true);
        assert.strictEqual(condShadow.ok, true);
        assert.strictEqual(condShadow.satisfied, true, 'checkCondition(text) finds normalized Shadow DOM text');

        const clickRes = bridge.jsClick({ text: 'Confirm Action' });
        assert.strictEqual(clickRes.ok, true, 'jsClick(text) resolves target without reading innerText');
        assert.strictEqual(realChildBtn.clickedCount >= 1, true);
    } finally {
        if (prevBodyInnerDesc) Object.defineProperty(bodyEl, 'innerText', prevBodyInnerDesc);
        delete bodyEl.childNodes;
        bodyEl.children = [];
        global.document.querySelectorAll = prevQsa;
    }
}
console.log('✓ Case 18: Inherited cursor:pointer descendants suppressed & zero innerText reflow across observe/wait/click');

// Case 19: observe({ maxNodes }) budget caps giant trees fast and emits SCAN_BUDGET_REACHED
{
    const giantChildren = [];
    for (let i = 0; i < 5000; i++) {
        giantChildren.push(makeEl('span', {
            text: 'Item ' + i,
            rect: { left: 10, top: 10, width: 60, height: 20, right: 70, bottom: 30 }
        }));
    }
    bodyEl.children = giantChildren;
    try {
        const obs = bridge.observe({ includeSom: false, maxNodes: 400 });
        assert.strictEqual(obs.ok, true);
        assert.strictEqual(obs.budgetTruncated, true, 'Observe sets budgetTruncated=true when node budget exceeded');
        assert.ok(obs.compactText.includes('[SCAN_BUDGET_REACHED]'), 'compactText reports SCAN_BUDGET_REACHED notice');
        const match = obs.compactText.match(/DOM scan capped \((\d+) nodes\)/);
        assert.ok(match, 'SCAN_BUDGET_REACHED reports capped visitedNodes count');
        const visitedCount = Number(match[1]);
        assert.ok(visitedCount >= 400 && visitedCount <= 401,
            'Scan halts deterministically right at maxNodes budget (actual: ' + visitedCount + ')');
        assert.ok(obs.collapsed.total <= 400,
            'Total collected elements stay within maxNodes budget (actual: ' + obs.collapsed.total + ')');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 19: observe() scan budget halts giant 5000-node tree deterministically at maxNodes cap');

// Case 20: Explicit observe() cancels pending post-action SoM refresh timer (no duplicate rescan)
{
    const prevSetTimeout = global.setTimeout;
    const prevClearTimeout = global.clearTimeout;
    const scheduled = [];
    const clearedIds = new Set();
    let nextTimerId = 100;

    global.setTimeout = (fn, ms) => {
        const id = ++nextTimerId;
        scheduled.push({ id, fn, ms });
        return id;
    };
    global.clearTimeout = (id) => {
        clearedIds.add(id);
    };

    const btn = makeEl('button', {
        id: 'som-debounce-btn',
        text: 'Debounce Me',
        rect: { left: 20, top: 20, width: 100, height: 32, right: 120, bottom: 52 }
    });
    const prevQsa = global.document.querySelectorAll;
    const prevCreateElement = global.document.createElement;
    const prevAppendChild = bodyEl.appendChild;
    const prevGetElById = global.document.getElementById;
    const createdOverlayNodes = new Map();
    function makeOverlayNode(tag) {
        const node = makeEl(tag);
        node.style.cssText = '';
        node.appendChild = (c) => { node.children.push(c); return c; };
        node.remove = () => {
            if (node.id) createdOverlayNodes.delete(node.id);
        };
        return node;
    }
    bodyEl.children = [btn];
    bodyEl.appendChild = (c) => {
        if (c && c.id) createdOverlayNodes.set(c.id, c);
        return c;
    };
    global.document.createElement = (tag) => makeOverlayNode(tag);
    global.document.getElementById = (id) => createdOverlayNodes.get(id) || null;
    global.document.querySelectorAll = (sel) => (sel.includes('button') ? [btn] : []);
    try {
        bridge.setSomHighlight(true);
        const clickRes = bridge.jsClick({ ref: 'e1' });
        assert.strictEqual(clickRes.ok, true);
        assert.strictEqual(scheduled.length, 1, 'jsClick schedules a debounced SoM refresh when SoM is enabled');
        const pendingId = scheduled[0].id;
        assert.strictEqual(clearedIds.has(pendingId), false);

        // Explicit observe() immediately cancels the pending timer
        const obsRes = bridge.observe({ includeSom: true });
        assert.strictEqual(obsRes.ok, true);
        assert.strictEqual(clearedIds.has(pendingId), true, 'Explicit observe() cancels pending SoM refresh timer');

        // Firing the stale timer callback manually is a safe no-op if not yet cleared by host
        scheduled[0].fn();
        bridge.setSomHighlight(false);
    } finally {
        bodyEl.children = [];
        if (prevAppendChild) bodyEl.appendChild = prevAppendChild;
        else delete bodyEl.appendChild;
        global.document.createElement = prevCreateElement;
        global.document.getElementById = prevGetElById;
        global.document.querySelectorAll = prevQsa;
        global.setTimeout = prevSetTimeout;
        global.clearTimeout = prevClearTimeout;
    }
}
console.log('✓ Case 20: Explicit observe() cancels pending post-action SoM refresh timer');

// Case 21: Priority overlay scan puts visible [role="dialog"] elements first (e1..eN) ahead of giant background DOM
{
    const prevQsa = global.document.querySelectorAll;
    const bgButtons = [];
    for (let i = 0; i < 30; i++) {
        bgButtons.push(makeEl('button', {
            id: 'bg_' + i,
            text: 'Background ' + i,
            rect: { left: 10, top: 10 + i * 20, width: 100, height: 24, right: 110, bottom: 34 + i * 20 }
        }));
    }
    const dialogSendBtn = makeEl('button', {
        id: 'dlg_send',
        text: 'Send Now',
        rect: { left: 100, top: 200, width: 100, height: 32, right: 200, bottom: 232 }
    });
    const dialogBox = makeEl('div', {
        id: 'compose_dialog',
        attrs: { role: 'dialog' },
        rect: { left: 40, top: 80, width: 280, height: 320, right: 320, bottom: 400 },
        children: [dialogSendBtn]
    });
    bodyEl.children = [...bgButtons, dialogBox];
    global.document.querySelectorAll = (sel) => (sel.includes('role="dialog"') ? [dialogBox] : []);
    try {
        const obs = bridge.observe({ includeSom: false, maxNodes: 15 });
        assert.strictEqual(obs.ok, true);
        assert.strictEqual(obs.elements[0].ref, 'e1');
        assert.strictEqual(obs.elements[0].label, 'Send Now', 'Dialog button must be promoted to e1 even under tight maxNodes cap');
        const sendMatches = obs.elements.filter(e => e.label === 'Send Now');
        assert.strictEqual(sendMatches.length, 1, 'Priority overlay elements must not be duplicated when walking body');
    } finally {
        bodyEl.children = [];
        global.document.querySelectorAll = prevQsa;
    }
}
console.log('✓ Case 21: Priority overlay scan promotes [role="dialog"] elements to e1+ without duplication');

// Case 22: observe({ offset: 0 }) on 0-element page does NOT emit OFFSET_OUT_OF_BOUNDS, while offset > 0 still does
{
    bodyEl.children = [];
    const obsZero = bridge.observe({ offset: 0, limit: 10, includeSom: false });
    assert.strictEqual(obsZero.collapsed.total, 0);
    assert.strictEqual(obsZero.compactText.includes('OFFSET_OUT_OF_BOUNDS'), false,
        'offset=0 on 0-element page must not emit OFFSET_OUT_OF_BOUNDS false alarm');

    const obsOob = bridge.observe({ offset: 5, limit: 10, includeSom: false });
    assert.strictEqual(obsOob.compactText.includes('OFFSET_OUT_OF_BOUNDS'), true,
        'offset>0 exceeding total elements must still emit OFFSET_OUT_OF_BOUNDS');
}
console.log('✓ Case 22: OFFSET_OUT_OF_BOUNDS suppressed for offset=0 on 0-element pages');

// Case 23: observe({ selector }) skips hidden/empty first match and picks visible non-empty container
{
    const prevQsa = global.document.querySelectorAll;
    const hiddenUl = makeEl('ul', {
        id: 'empty_nav_ul',
        style: { display: 'none' },
        rect: { left: 0, top: 0, width: 0, height: 0, right: 0, bottom: 0 },
        children: []
    });
    const optBtn = makeEl('button', {
        id: 'gdrive_opt',
        text: 'Google Drive OAuth2',
        rect: { left: 20, top: 100, width: 180, height: 32, right: 200, bottom: 132 }
    });
    const visibleListbox = makeEl('div', {
        id: 'real_listbox',
        attrs: { role: 'listbox' },
        rect: { left: 20, top: 80, width: 200, height: 220, right: 220, bottom: 300 },
        children: [optBtn]
    });
    bodyEl.children = [hiddenUl, visibleListbox];
    global.document.querySelectorAll = (sel) => (sel.includes('listbox') ? [hiddenUl, visibleListbox] : []);
    try {
        const obs = bridge.observe({ selector: '[role="listbox"], ul', includeSom: false });
        assert.strictEqual(obs.ok, true);
        assert.ok(obs.elements.some(e => e.label === 'Google Drive OAuth2'),
            'observe(selector) skips hidden empty match and scans visible listbox container');
    } finally {
        bodyEl.children = [];
        global.document.querySelectorAll = prevQsa;
    }
}
console.log('✓ Case 23: observe(selector) picks visible non-empty container across multi-match selectors');

// Case 24: wait(networkidle) completes on readyState='interactive' after >=1000ms DOM quiet, stays false on 'loading'
{
    const prevReadyDesc = Object.getOwnPropertyDescriptor(global.document, 'readyState');
    const prevNow = Date.now;
    let fakeNow = prevNow() + 10000;
    Date.now = () => fakeNow;
    let stateVal = 'loading';
    Object.defineProperty(global.document, 'readyState', {
        configurable: true,
        get: () => stateVal
    });
    try {
        // Trigger a mutation at fakeNow = 1000000
        const initRes = bridge.checkCondition('networkidle', null, 300, true);
        assert.strictEqual(initRes.satisfied, false, 'loading state must not satisfy networkidle');

        stateVal = 'interactive';
        fakeNow += 500; // < 1000ms
        const tooEarly = bridge.checkCondition('networkidle', null, 300, false);
        assert.strictEqual(tooEarly.satisfied, false, 'interactive state <1000ms must wait longer');

        fakeNow += 700; // 1200ms elapsed since start and since last mutation
        const settled = bridge.checkCondition('networkidle', null, 300, false);
        assert.strictEqual(settled.satisfied, true, 'interactive state >=1000ms DOM quiet satisfies networkidle');
    } finally {
        Date.now = prevNow;
        if (prevReadyDesc) Object.defineProperty(global.document, 'readyState', prevReadyDesc);
        else delete global.document.readyState;
    }
}
console.log('✓ Case 24: checkCondition(networkidle) unblocks on interactive after >=1000ms quiet');

// Case 25: scroll('down') without targetRef falls back to largest visible overflowY=auto container when window is non-scrollable
{
    const scrollPane = makeEl('div', {
        id: 'spa_scroll_pane',
        style: { overflowY: 'auto' },
        scrollHeight: 1500,
        scrollTop: 0,
        rect: { left: 0, top: 60, width: 360, height: 500, right: 360, bottom: 560 }
    });
    scrollPane.clientHeight = 500;
    bodyEl.children = [scrollPane];
    global.windowScrollCalls = [];
    try {
        const res = bridge.scroll('down', 0.5, null);
        assert.strictEqual(res.ok, true);
        assert.strictEqual(res.scrollY, 250, 'scroll(down) scrolls fallback overflowY=auto container by 50% of its clientHeight');
        assert.strictEqual(scrollPane.scrollTop, 250);
        assert.strictEqual(global.windowScrollCalls.length, 0, 'Must not call window.scrollBy when falling back to inner container');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 25: scroll(down) without targetRef falls back to largest visible scrollable container');

// Case 26: Order-independent bidirectional geometric dedupe (span before a at same rect keeps a, drops span)
{
    const prevSpan = makeEl('span', {
        id: 'dup_span',
        text: '收件箱',
        style: { cursor: 'pointer' },
        rect: { left: 20, top: 80, width: 140, height: 32, right: 160, bottom: 112 }
    });
    const realLink = makeEl('a', {
        id: 'dup_link',
        text: '收件箱',
        attrs: { href: '#inbox', 'aria-label': '收件箱有 1 封未读邮件' },
        rect: { left: 20, top: 80, width: 140, height: 32, right: 160, bottom: 112 }
    });
    bodyEl.children = [prevSpan, realLink];
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.strictEqual(obs.elements.length, 1, 'Higher-priority <a> must win over earlier <span> at matching geometry');
        assert.strictEqual(obs.elements[0].tag, 'a');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 26: Bidirectional geometric dedupe drops lower-priority overlapping span regardless of order');

// Case 27: 3-point exposure check spares element whose center is occluded when corners remain exposed
{
    const prevEfp = global.document.elementFromPoint;
    const cornerExposedInput = makeEl('input', {
        id: 'subject_input',
        type: 'text',
        attrs: { placeholder: '主题' },
        rect: { left: 20, top: 100, width: 200, height: 40, right: 220, bottom: 140 }
    });
    const fullyOccludedBtn = makeEl('button', {
        id: 'behind_modal_btn',
        text: 'Hidden Behind',
        rect: { left: 20, top: 160, width: 160, height: 40, right: 180, bottom: 200 }
    });
    const dropdownOverlay = makeEl('div', { id: 'dropdown_tip' });
    bodyEl.children = [cornerExposedInput, fullyOccludedBtn];
    // Center of cornerExposedInput is (120, 120) -> occluded; top-left inset (26, 106) -> exposed!
    global.document.elementFromPoint = (x, y) => {
        if (y >= 160) return dropdownOverlay; // fullyOccludedBtn completely covered
        if (Math.abs(x - 120) < 2 && Math.abs(y - 120) < 2) return dropdownOverlay; // center occluded
        return cornerExposedInput;
    };
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.ok(obs.elements.some(e => e.label === '主题'),
            '3-point exposure check preserves input when only center is covered');
        assert.strictEqual(obs.elements.some(e => e.label === 'Hidden Behind'), false,
            '3-point exposure check still prunes completely occluded button');
    } finally {
        bodyEl.children = [];
        global.document.elementFromPoint = prevEfp;
    }
}
console.log('✓ Case 27: 3-point occlusion sampling spares partially overlapped controls and prunes fully occluded ones');

// Case 28: Duplicate-label row context disambiguation adds (in: "...") only for duplicate controls
{
    const row1Name = makeEl('td', {
        text: '/GoogleDrive 谷歌云盘',
        rect: { left: 10, top: 40, width: 140, height: 32, right: 150, bottom: 72 }
    });
    const row1Edit = makeEl('button', {
        id: 'edit_1',
        text: '编辑',
        rect: { left: 160, top: 40, width: 60, height: 32, right: 220, bottom: 72 }
    });
    const row1 = makeEl('tr', {
        rect: { left: 10, top: 40, width: 250, height: 32, right: 260, bottom: 72 },
        children: [row1Name, makeEl('td', {
            rect: { left: 160, top: 40, width: 60, height: 32, right: 220, bottom: 72 },
            children: [row1Edit]
        })]
    });
    const row2Name = makeEl('td', {
        text: '/123云盘 开放平台',
        rect: { left: 10, top: 90, width: 140, height: 32, right: 150, bottom: 122 }
    });
    const row2Edit = makeEl('button', {
        id: 'edit_2',
        text: '编辑',
        rect: { left: 160, top: 90, width: 60, height: 32, right: 220, bottom: 122 }
    });
    const row2 = makeEl('tr', {
        rect: { left: 10, top: 90, width: 250, height: 32, right: 260, bottom: 122 },
        children: [row2Name, makeEl('td', {
            rect: { left: 160, top: 90, width: 60, height: 32, right: 220, bottom: 122 },
            children: [row2Edit]
        })]
    });
    const uniqueSave = makeEl('button', {
        id: 'unique_save',
        text: '保存',
        rect: { left: 10, top: 150, width: 80, height: 32, right: 90, bottom: 182 }
    });
    bodyEl.children = [row1, row2, uniqueSave];
    try {
        const obs = bridge.observe({ includeSom: false });
        const edits = obs.elements.filter(e => e.label === '编辑');
        assert.strictEqual(edits.length, 2);
        assert.ok(edits[0].context && edits[0].context.includes('GoogleDrive'),
            'First duplicate button receives row context: ' + edits[0].context);
        assert.ok(edits[1].context && edits[1].context.includes('123云盘'),
            'Second duplicate button receives row context: ' + edits[1].context);
        assert.ok(obs.compactText.includes('(in: "/GoogleDrive'), 'compactText prints row context for duplicate buttons');
        const saveEl = obs.elements.find(e => e.label === '保存');
        assert.strictEqual(saveEl.context, undefined, 'Unique button receives no context bloat');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 28: Duplicate-label controls automatically receive concise row context');

// Case 29: Newly appearing DOM elements are marked with *[eN]
{
    const baseBtn = makeEl('button', {
        id: 'base_btn_1',
        text: 'Existing Item',
        rect: { left: 10, top: 20, width: 120, height: 32, right: 130, bottom: 52 }
    });
    const dynamicMenuItem = makeEl('button', {
        id: 'new_btn_2',
        text: 'New Popup Item',
        rect: { left: 10, top: 70, width: 120, height: 32, right: 130, bottom: 102 }
    });
    bodyEl.children = [baseBtn];
    try {
        bridge.observe({ includeSom: false });
        bodyEl.children = [baseBtn, dynamicMenuItem];
        const obs2 = bridge.observe({ includeSom: false });
        const existingMeta = obs2.elements.find(e => e.label === 'Existing Item');
        const newMeta = obs2.elements.find(e => e.label === 'New Popup Item');
        assert.strictEqual(existingMeta.isNew, undefined, 'Previously seen element has no isNew flag');
        assert.strictEqual(newMeta.isNew, true, 'Newly appeared element is flagged isNew: true');
        assert.ok(obs2.compactText.includes('  *[e2] button "New Popup Item"'),
            'compactText prefixes newly appeared element with *');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 29: WeakSet marks newly appeared DOM controls with *[eN]');

// Case 30: Zero-width cleaning, aria/text dedupe, and row-preserving table excerpt newlines
{
    const zwBtn = makeEl('button', {
        id: 'zw_search_btn',
        text: '\u200B  搜索',
        attrs: { 'aria-label': '搜索' },
        rect: { left: 10, top: 20, width: 80, height: 32, right: 90, bottom: 52 }
    });
    const trA = makeEl('tr', {
        rect: { left: 10, top: 70, width: 200, height: 24, right: 210, bottom: 94 },
        children: [
            makeEl('td', { text: '12-06', rect: { left: 10, top: 70, width: 80, height: 24, right: 90, bottom: 94 } }),
            makeEl('td', { text: '多云 29℃', rect: { left: 95, top: 70, width: 100, height: 24, right: 195, bottom: 94 } })
        ]
    });
    const trB = makeEl('tr', {
        rect: { left: 10, top: 100, width: 200, height: 24, right: 210, bottom: 124 },
        children: [
            makeEl('td', { text: '12-07', rect: { left: 10, top: 100, width: 80, height: 24, right: 90, bottom: 124 } }),
            makeEl('td', { text: '小雨 25℃', rect: { left: 95, top: 100, width: 100, height: 24, right: 195, bottom: 124 } })
        ]
    });
    bodyEl.children = [zwBtn, trA, trB];
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.strictEqual(obs.elements[0].label, '搜索',
            'Zero-width prefix stripped and identical aria-label deduplicated cleanly');
        assert.ok(obs.compactText.includes('  12-06 多云 29℃\n  12-07 小雨 25℃'),
            'Page Text Excerpt preserves row line breaks across <tr> while keeping <td> cells together');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 30: Zero-width cleaning, aria dedupe, and row-preserving Page Text Excerpt');

// Case 31: Passive td(gridcell) with tabindex=0 or wrapping interactive children is pruned
{
    const passiveGridCell = makeEl('td', {
        id: 'passive_td',
        text: '2026-12-06',
        attrs: { role: 'gridcell', tabindex: '0' },
        rect: { left: 10, top: 20, width: 100, height: 28, right: 110, bottom: 48 }
    });
    const innerAction = makeEl('button', {
        id: 'cell_inner_btn',
        text: 'Open Mail',
        rect: { left: 130, top: 22, width: 90, height: 24, right: 220, bottom: 46 }
    });
    const wrapperTd = makeEl('td', {
        id: 'wrapper_td',
        attrs: { onclick: 'openRow()' },
        rect: { left: 120, top: 20, width: 110, height: 28, right: 230, bottom: 48 },
        children: [innerAction]
    });
    bodyEl.children = [passiveGridCell, wrapperTd];
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.strictEqual(obs.elements.length, 1, 'Passive gridcell and td wrapper dropped, leaving inner button');
        assert.strictEqual(obs.elements[0].tag, 'button');
        assert.strictEqual(obs.elements[0].label, 'Open Mail');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 31: Passive td(gridcell) and interactive td wrappers pruned cleanly');

// Case 32: Duplicate-context self-overlap suppression & middle-label stripping
{
    const longSubj = '[Org] A personal access token (classic) has been added to your account - details';
    const makeSameSubjRow = (idPrefix, topY) => makeEl('tr', {
        rect: { left: 10, top: topY, width: 320, height: 32, right: 330, bottom: topY + 32 },
        children: [
            makeEl('td', {
                text: 'Org',
                rect: { left: 10, top: topY, width: 50, height: 32, right: 60, bottom: topY + 32 }
            }),
            makeEl('td', {
                rect: { left: 65, top: topY, width: 260, height: 32, right: 325, bottom: topY + 32 },
                children: [makeEl('a', {
                    id: idPrefix + '_link',
                    text: longSubj,
                    attrs: { href: '#' + idPrefix },
                    rect: { left: 65, top: topY, width: 260, height: 32, right: 325, bottom: topY + 32 }
                })]
            })
        ]
    });
    const makeMidLinkRow = (idPrefix, sender, timeStr, topY) => makeEl('tr', {
        rect: { left: 10, top: topY, width: 320, height: 32, right: 330, bottom: topY + 32 },
        children: [
            makeEl('td', {
                text: sender,
                rect: { left: 10, top: topY, width: 70, height: 32, right: 80, bottom: topY + 32 }
            }),
            makeEl('td', {
                rect: { left: 85, top: topY, width: 150, height: 32, right: 235, bottom: topY + 32 },
                children: [makeEl('a', {
                    id: idPrefix + '_mid',
                    text: 'Weekly Sync',
                    attrs: { href: '#' + idPrefix },
                    rect: { left: 85, top: topY, width: 150, height: 32, right: 235, bottom: topY + 32 }
                })]
            }),
            makeEl('td', {
                text: timeStr,
                rect: { left: 240, top: topY, width: 80, height: 32, right: 320, bottom: topY + 32 }
            })
        ]
    });
    bodyEl.children = [
        makeSameSubjRow('org1', 20),
        makeSameSubjRow('org2', 60),
        makeMidLinkRow('mid1', 'Alice', '10:00', 110),
        makeMidLinkRow('mid2', 'Bob', '11:00', 150)
    ];
    try {
        const obs = bridge.observe({ includeSom: false });
        const longLinks = obs.elements.filter(e => e.label && e.label.startsWith('[Org] A personal access token'));
        assert.strictEqual(longLinks.length, 2);
        assert.strictEqual(longLinks[0].context, undefined, 'Self-overlapping duplicate context must be omitted');
        assert.strictEqual(longLinks[1].context, undefined, 'Second self-overlapping duplicate context must be omitted');

        const midLinks = obs.elements.filter(e => e.label === 'Weekly Sync');
        assert.strictEqual(midLinks.length, 2);
        assert.ok(midLinks[0].context && midLinks[0].context.includes('Alice') && midLinks[0].context.includes('10:00'),
            'First mid-row link keeps prefix/suffix context: ' + midLinks[0].context);
        assert.strictEqual(midLinks[0].context.includes('Weekly Sync'), false,
            'First mid-row context must not repeat the label');
        assert.ok(midLinks[1].context && midLinks[1].context.includes('Bob') && midLinks[1].context.includes('11:00'),
            'Second mid-row link keeps prefix/suffix context: ' + midLinks[1].context);
        assert.strictEqual(midLinks[1].context.includes('Weekly Sync'), false,
            'Second mid-row context must not repeat the label');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 32: Self-repeating duplicate context suppressed and mid-row label stripped cleanly');

// Case 33: Unicode bidi control character stripping (\u202A, \u202C, \u2066, \u2069, \u200E)
{
    const bidiBtn = makeEl('button', {
        id: 'bidi_send_btn',
        text: '发送 \u202A(Ctrl-Enter)\u202C\u2066\u2069\u200E',
        rect: { left: 10, top: 20, width: 140, height: 32, right: 150, bottom: 52 }
    });
    bodyEl.children = [bidiBtn];
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.strictEqual(obs.elements.length, 1);
        assert.strictEqual(obs.elements[0].label, '发送 (Ctrl-Enter)',
            'Unicode bidi control chars stripped from element label');
        assert.strictEqual(/[\u200E\u200F\u202A-\u202E\u2060\u2066-\u2069]/.test(obs.compactText), false,
            'compactText must not contain invisible bidi control characters');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 33: Unicode bidi control characters stripped from labels and snapshots');

// Case 34: W3C DOM click-listener probe promotes non-semantic mobile H5 views while excluding masks/shells
{
    const boundCard = makeEl('uni-view', {
        id: 'store_card_1',
        text: '公明餐厅 0.5km',
        rect: { left: 10, top: 40, width: 320, height: 64, right: 330, bottom: 104 }
    });
    const oversizedMask = makeEl('uni-view', {
        id: 'full_mask',
        text: '确认提交',
        rect: { left: 0, top: 0, width: 360, height: 600, right: 360, bottom: 600 }
    });
    const sectionShell = makeEl('section', {
        id: 'list_shell',
        text: '订单列表',
        rect: { left: 10, top: 120, width: 320, height: 120, right: 330, bottom: 240 }
    });
    const boundIds = new Set([boundCard, oversizedMask, sectionShell]);
    const prevProbe = global.__acidHasClickListener;
    global.__acidHasClickListener = (el) => boundIds.has(el);
    bodyEl.children = [boundCard, oversizedMask, sectionShell];
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.strictEqual(obs.elements.length, 1, 'Only compact non-shell bound element should be collected');
        assert.strictEqual(obs.elements[0].tag, 'uni-view');
        assert.strictEqual(obs.elements[0].label, '公明餐厅 0.5km');
    } finally {
        bodyEl.children = [];
        if (prevProbe === undefined) delete global.__acidHasClickListener;
        else global.__acidHasClickListener = prevProbe;
    }
}
console.log('✓ Case 34: Click-listener probe surfaces bound custom elements while rejecting masks and section shells');

// Case 35: findElementByText resolves custom elements, skips hidden subtrees, and prefers tighter inner match
{
    const hiddenModal = makeEl('uni-view', {
        id: 'hidden_opacity_modal',
        style: { opacity: '0' },
        rect: { left: 10, top: 40, width: 120, height: 36, right: 130, bottom: 76 },
        children: [makeEl('uni-view', {
            id: 'hidden_confirm_child',
            text: '确认提交',
            rect: { left: 20, top: 44, width: 90, height: 28, right: 110, bottom: 72 }
        })]
    });
    const innerConfirm = makeEl('uni-view', {
        id: 'inner_confirm',
        text: '确认提交',
        rect: { left: 180, top: 520, width: 140, height: 44, right: 320, bottom: 564 }
    });
    const outerWrap = makeEl('uni-view', {
        id: 'outer_confirm_wrap',
        rect: { left: 20, top: 400, width: 320, height: 180, right: 340, bottom: 580 },
        children: [innerConfirm]
    });
    bodyEl.children = [hiddenModal, outerWrap];
    try {
        const res = bridge.prepareClick({ text: '确认提交' });
        assert.strictEqual(res.ok, true, 'prepareClick by text succeeds on <uni-view> custom element');
        assert.strictEqual(res.tag, 'uni-view');
        assert.strictEqual(res.label, '确认提交');
        assert.ok(Math.abs(res.cssX - 250) <= 1 && Math.abs(res.cssY - 542) <= 1,
            'Clicks inner tighter match center (250,542) instead of outer wrapper: ' + res.cssX + ',' + res.cssY);
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 35: Text click resolves custom elements and picks tighter inner match');

// Case 36: Page Text Excerpt separates adjacent custom elements cleanly
{
    const row = makeEl('uni-view', {
        children: [
            makeEl('uni-view', { text: '返回修改' }),
            makeEl('uni-view', { text: '确认提交' }),
            makeEl('uni-text', { text: '取餐码' }),
            makeEl('uni-text', { text: 'A0034' })
        ]
    });
    bodyEl.children = [row];
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.ok(obs.compactText.includes('返回修改 确认提交 取餐码 A0034'),
            'Adjacent custom elements separated by spaces in Page Text Excerpt: ' + obs.compactText);
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 36: Page Text Excerpt inserts clean separators across custom elements');

// Case 37: Non-semantic wrapper pruning eliminates duplicate shells while preserving leaf cards & single-button rows
{
    const btnSing = makeEl('button', {
        id: 'btn_sing',
        text: '唱歌跳舞',
        rect: { left: 20, top: 20, width: 90, height: 32, right: 110, bottom: 52 }
    });
    const divWrapSing = makeEl('div', {
        id: 'wrap_sing',
        rect: { left: 10, top: 10, width: 110, height: 52, right: 120, bottom: 62 },
        children: [btnSing]
    });

    const spanHot = makeEl('span', {
        id: 'span_hot',
        text: '热门',
        rect: { left: 24, top: 80, width: 50, height: 24, right: 74, bottom: 104 }
    });
    const liHot = makeEl('li', {
        id: 'li_hot',
        rect: { left: 10, top: 76, width: 100, height: 32, right: 110, bottom: 108 },
        children: [spanHot]
    });

    const linkA = makeEl('a', {
        id: 'nav_a1',
        text: '首页',
        attrs: { href: '/home' },
        rect: { left: 16, top: 126, width: 60, height: 28, right: 76, bottom: 154 }
    });
    const linkB = makeEl('a', {
        id: 'nav_a2',
        text: '番剧',
        attrs: { href: '/anime' },
        rect: { left: 84, top: 126, width: 60, height: 28, right: 144, bottom: 154 }
    });
    const navWrapDiv = makeEl('div', {
        id: 'nav_wrap_div',
        rect: { left: 10, top: 120, width: 220, height: 40, right: 230, bottom: 160 },
        children: [linkA, linkB]
    });

    const leafCard = makeEl('uni-view', {
        id: 'leaf_card',
        text: '公明餐厅 0.5km',
        rect: { left: 10, top: 180, width: 260, height: 48, right: 270, bottom: 228 }
    });

    const delBtn = makeEl('button', {
        id: 'row_del_btn',
        text: '删除',
        rect: { left: 220, top: 246, width: 50, height: 28, right: 270, bottom: 274 }
    });
    const orderRow = makeEl('uni-view', {
        id: 'order_row',
        rect: { left: 10, top: 240, width: 270, height: 40, right: 280, bottom: 280 },
        children: [
            makeEl('uni-text', {
                text: '订单 #101',
                rect: { left: 16, top: 246, width: 100, height: 28, right: 116, bottom: 274 }
            }),
            delBtn
        ]
    });

    const boundSet = new Set([divWrapSing, spanHot, liHot, navWrapDiv, leafCard, orderRow]);
    const prevProbe = global.__acidHasClickListener;
    global.__acidHasClickListener = (el) => boundSet.has(el);
    bodyEl.children = [divWrapSing, liHot, navWrapDiv, leafCard, orderRow];
    try {
        const obs = bridge.observe({ includeSom: false });
        const tagsAndLabels = obs.elements.map(e => e.tag + ':' + e.label);
        assert.deepStrictEqual(
            tagsAndLabels,
            ['button:唱歌跳舞', 'li:热门', 'a:首页', 'a:番剧', 'uni-view:公明餐厅 0.5km', 'uni-view:订单 #101 删除', 'button:删除'],
            'Duplicate priority-2 wrappers & multi-control nav div pruned while leaf card & 1-button row survive: ' + JSON.stringify(tagsAndLabels)
        );
    } finally {
        bodyEl.children = [];
        if (prevProbe === undefined) delete global.__acidHasClickListener;
        else global.__acidHasClickListener = prevProbe;
    }
}
console.log('✓ Case 37: Non-semantic wrapper pruning drops duplicate shells while preserving leaf views and 1-button rows');

// Case 38: Empty <a> shells with no label and no meaningful href are filtered cleanly
{
    const blankNoAttr = makeEl('a', {
        rect: { left: 10, top: 20, width: 40, height: 24, right: 50, bottom: 44 }
    });
    const blankHashHref = makeEl('a', {
        attrs: { href: '#' },
        rect: { left: 60, top: 20, width: 40, height: 24, right: 100, bottom: 44 }
    });
    const blankJsHref = makeEl('a', {
        attrs: { href: 'javascript:;' },
        rect: { left: 110, top: 20, width: 40, height: 24, right: 150, bottom: 44 }
    });
    const iconSearchLink = makeEl('a', {
        attrs: { href: '/search' },
        rect: { left: 160, top: 20, width: 40, height: 24, right: 200, bottom: 44 }
    });
    iconSearchLink.href = '/search';
    const labeledNoHref = makeEl('a', {
        text: '首页',
        rect: { left: 210, top: 20, width: 60, height: 24, right: 270, bottom: 44 }
    });
    bodyEl.children = [blankNoAttr, blankHashHref, blankJsHref, iconSearchLink, labeledNoHref];
    try {
        const obs = bridge.observe({ includeSom: false });
        assert.strictEqual(obs.elements.length, 2, 'Only icon link with meaningful href and labeled link remain');
        assert.strictEqual(obs.elements[0].href, '/search');
        assert.strictEqual(obs.elements[1].label, '首页');
    } finally {
        bodyEl.children = [];
    }
}
console.log('✓ Case 38: Empty anchor shells without label or valid href are dropped');

// Case 39: INTERACTION_PROBE_JS cleans up { once: true } (even with stopImmediatePropagation), removeEventListener, and { signal } abort
{
    const driverJava = fs.readFileSync('src/com/acid/browser/WebAutomationDriver.java', 'utf8');
    const probeMatch = driverJava.match(/private static final String INTERACTION_PROBE_JS =\s*([\s\S]*?);\n\n\s*static String getInteractionProbeJsForTest/);
    assert.ok(probeMatch, 'Extracted INTERACTION_PROBE_JS literal from WebAutomationDriver.java');
    const probeJs = eval(probeMatch[1]);

    class MockEventTarget {
        constructor() {
            this.nodeType = 1;
            this.tagName = 'DIV';
            this._listeners = Object.create(null);
        }
        addEventListener(type, fn, opts) {
            const capture = opts === true || !!(opts && typeof opts === 'object' && opts.capture);
            const once = !!(opts && typeof opts === 'object' && opts.once);
            const signal = (opts && typeof opts === 'object') ? opts.signal : null;
            if (signal && signal.aborted) return;
            const list = this._listeners[type] || (this._listeners[type] = []);
            if (list.some(item => item.fn === fn && item.capture === capture)) return;
            const rec = { fn, capture, once };
            list.push(rec);
            if (signal) {
                signal.addEventListener('abort', () => this.removeEventListener(type, fn, opts), { once: true });
            }
        }
        removeEventListener(type, fn, opts) {
            const capture = opts === true || !!(opts && typeof opts === 'object' && opts.capture);
            const list = this._listeners[type];
            if (!list) return;
            this._listeners[type] = list.filter(item => !(item.fn === fn && item.capture === capture));
        }
        dispatchEvent(evt) {
            const list = (this._listeners[evt.type] || []).slice();
            let stoppedImmediate = false;
            evt.stopImmediatePropagation = () => { stoppedImmediate = true; };
            for (const item of list) {
                if (item.once) {
                    this.removeEventListener(evt.type, item.fn, { capture: item.capture });
                }
                item.fn.call(this, evt);
                if (stoppedImmediate) break;
            }
            return true;
        }
    }
    class MockAbortController {
        constructor() {
            const sig = new MockEventTarget();
            sig.aborted = false;
            this.signal = sig;
        }
        abort() {
            if (this.signal.aborted) return;
            this.signal.aborted = true;
            this.signal.dispatchEvent({ type: 'abort' });
        }
    }

    const prevEventTarget = global.EventTarget;
    const prevProbe = global.__acidHasClickListener;
    global.EventTarget = MockEventTarget;
    delete global.__acidHasClickListener;
    try {
        eval(probeJs);
        assert.strictEqual(typeof global.__acidHasClickListener, 'function', 'INTERACTION_PROBE_JS defines __acidHasClickListener');

        // 1. { once: true } clears after first dispatch even if fn calls stopImmediatePropagation()
        const onceEl = new MockEventTarget();
        let onceHits = 0;
        onceEl.addEventListener('click', function (e) { onceHits++; e.stopImmediatePropagation(); }, { once: true });
        assert.strictEqual(global.__acidHasClickListener(onceEl), true, '{ once: true } listener tracked before click');
        onceEl.dispatchEvent({ type: 'click' });
        assert.strictEqual(onceHits, 1, '{ once: true } listener invoked once');
        assert.strictEqual(global.__acidHasClickListener(onceEl), false, '{ once: true } listener removed after dispatch');

        // 2. Early removeEventListener on { once: true } cleans up
        const earlyEl = new MockEventTarget();
        const earlyFn = function () {};
        earlyEl.addEventListener('touchend', earlyFn, { once: true });
        assert.strictEqual(global.__acidHasClickListener(earlyEl), true);
        earlyEl.removeEventListener('touchend', earlyFn);
        assert.strictEqual(global.__acidHasClickListener(earlyEl), false, 'Early removeEventListener prunes { once: true } listener');

        // 3. { signal } cleans up on abort() and ignores already-aborted signal
        const ac = new MockAbortController();
        const sigEl = new MockEventTarget();
        sigEl.addEventListener('pointerup', function () {}, { signal: ac.signal });
        assert.strictEqual(global.__acidHasClickListener(sigEl), true, '{ signal } listener tracked before abort');
        ac.abort();
        assert.strictEqual(global.__acidHasClickListener(sigEl), false, '{ signal } listener pruned on abort()');
        sigEl.addEventListener('click', function () {}, { signal: ac.signal });
        assert.strictEqual(global.__acidHasClickListener(sigEl), false, 'Already-aborted signal is not tracked');
    } finally {
        if (prevEventTarget === undefined) delete global.EventTarget;
        else global.EventTarget = prevEventTarget;
        if (prevProbe === undefined) delete global.__acidHasClickListener;
        else global.__acidHasClickListener = prevProbe;
    }
}
console.log('✓ Case 39: INTERACTION_PROBE_JS cleans up { once: true }, removeEventListener, and { signal } listeners');

console.log('\n[TestBridgeBatch1] All 39 Batch-1/Batch-2/Bridge-V2 JS regression checks PASSED!\n');
