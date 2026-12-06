/*
 * Click shield. Injected by the app with addDocumentStartJavaScript into every frame (main page
 * and iframes, any origin), only while "Block ads" is on.
 *
 * It hides invisible click catchers: a transparent, positioned <a> or <iframe> laid over the page
 * or over the player, so that the first click opens an ad instead of reaching the player. Hiding
 * means display:none and pointer-events:none (both !important) plus a data-vwb-shielded marker;
 * an <iframe> only gets pointer-events:none, and is released again if it becomes visible (a player
 * that fades in). Nodes are never removed, because page scripts may check that they exist.
 *
 * An element is a catcher only if ALL of these hold:
 *   - it is an <a href> with an http(s) URL that is target=_blank or points to another origin, or
 *     it is an <iframe>;
 *   - its position is fixed or absolute;
 *   - it covers at least 50% of the viewport, or at least 80% of a visible <video>/<iframe> of the
 *     same document;
 *   - it is visually empty: opacity <= 0.1 or, for an <a>, a transparent background with no
 *     background image, no text and no sized img/video/canvas/svg inside (an <iframe>'s content
 *     can't be inspected, so for it only opacity counts);
 *   - it doesn't contain a <video>.
 *
 * Player control layers are <div>s and visible banners have content, so neither is touched.
 *
 * It scans on DOMContentLoaded and after DOM mutations (debounced). A capture-phase click listener
 * covers a catcher that appeared since the last scan: that one click opens nothing, and the next
 * one reaches the player.
 */
(function () {
  'use strict';

  // Capture what we rely on now, before page scripts can replace globals or prototypes.
  var MARKER = 'data-vwb-shielded';
  var SCAN_DELAY_MS = 250;
  var VIEWPORT_COVER = 0.5;
  var TARGET_COVER = 0.8;
  var MAX_OPACITY = 0.1;
  var RECHECK_DELAY_MS = 500;
  var RELEASE_WINDOW_MS = 20000;
  var getStyle = window.getComputedStyle.bind(window);
  var setTimer = window.setTimeout.bind(window);
  var elementProto = Element.prototype;
  var queryAll = Document.prototype.querySelectorAll;
  var rectOf = elementProto.getBoundingClientRect;
  var closest = elementProto.closest;
  var setAttr = elementProto.setAttribute;
  var getAttr = elementProto.getAttribute;
  var removeAttr = elementProto.removeAttribute;
  var setProp = CSSStyleDeclaration.prototype.setProperty;
  var removeProp = CSSStyleDeclaration.prototype.removeProperty;
  var now = Date.now.bind(Date);
  var hasAttr = elementProto.hasAttribute;
  var queryIn = elementProto.querySelectorAll;
  var scanTimer = 0;

  function rect(el) { return rectOf.call(el); }

  function isHttpOtherOrigin(a) {
    try {
      if (a.protocol !== 'http:' && a.protocol !== 'https:') return false; // javascript: play overlays stay
      return a.target === '_blank' || (a.origin && a.origin !== window.location.origin);
    } catch (e) {
      return false;
    }
  }

  function overlapArea(a, b) {
    var w = Math.min(a.right, b.right) - Math.max(a.left, b.left);
    var h = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
    return w > 0 && h > 0 ? w * h : 0;
  }

  function coversEnough(el, box) {
    var area = box.width * box.height;
    if (area <= 0) return false;
    var viewport = window.innerWidth * window.innerHeight;
    if (viewport > 0 && area >= viewport * VIEWPORT_COVER) return true;
    var targets = queryAll.call(document, 'video, iframe');
    for (var i = 0; i < targets.length; i++) {
      var target = targets[i];
      if (target === el) continue;
      var tBox = rect(target);
      var tArea = tBox.width * tBox.height;
      if (tArea > 0 && overlapArea(box, tBox) >= tArea * TARGET_COVER) return true;
    }
    return false;
  }

  function isTransparentColor(color) {
    return color === 'transparent' || /^rgba\(\s*\d+,\s*\d+,\s*\d+,\s*0\s*\)$/.test(color);
  }

  function hasVisibleContent(a, style) {
    if (!isTransparentColor(style.backgroundColor) || style.backgroundImage !== 'none') return true;
    if ((a.textContent || '').replace(/\s+/g, '') !== '') return true;
    var inner = queryIn.call(a, 'img, video, canvas, svg');
    for (var i = 0; i < inner.length; i++) {
      var box = rect(inner[i]);
      if (box.width > 1 && box.height > 1) return true;
    }
    return false;
  }

  function isCatcher(el) {
    if (hasAttr.call(el, MARKER)) return false;
    var tag = el.tagName;
    var isLink = tag === 'A' && el.hasAttribute('href') && isHttpOtherOrigin(el);
    if (!isLink && tag !== 'IFRAME') return false;
    var box = rect(el);
    if (!coversEnough(el, box)) return false;
    var style = getStyle(el);
    if (style.display === 'none') return false;
    if (style.position !== 'fixed' && style.position !== 'absolute') return false;
    if (queryIn.call(el, 'video').length > 0) return false;
    if (parseFloat(style.opacity) <= MAX_OPACITY) return true;
    return isLink && !hasVisibleContent(el, style);
  }

  // An iframe may be a real player that fades in (opacity 0 -> 1), so it is only made click-through
  // and let go again once it is visible, within its own time window; links are hidden for good.
  // An iframe that is still transparent when its window ends stays click-through.
  var shieldedFrames = []; // {frame, until}
  var recheckTimer = 0;

  // The window can be shortened with data-vwb-shield-window-ms on <html> (used by the UI tests).
  function releaseWindowMs() {
    var root = document.documentElement;
    var custom = root ? Number(getAttr.call(root, 'data-vwb-shield-window-ms')) : 0;
    return custom > 0 ? custom : RELEASE_WINDOW_MS;
  }

  function hide(el) {
    setProp.call(el.style, 'pointer-events', 'none', 'important');
    setAttr.call(el, MARKER, '1');
    if (el.tagName === 'IFRAME') {
      shieldedFrames.push({ frame: el, until: now() + releaseWindowMs() });
      scheduleRecheck();
    } else {
      setProp.call(el.style, 'display', 'none', 'important');
    }
  }

  function recheck() {
    recheckTimer = 0;
    try {
      var t = now();
      shieldedFrames = shieldedFrames.filter(function (entry) {
        if (parseFloat(getStyle(entry.frame).opacity) > MAX_OPACITY) {
          removeProp.call(entry.frame.style, 'pointer-events');
          removeAttr.call(entry.frame, MARKER);
          return false;
        }
        return entry.until > t;
      });
    } catch (e) { /* never break the page */ }
    if (shieldedFrames.length > 0) scheduleRecheck();
  }

  function scheduleRecheck() {
    if (!recheckTimer) recheckTimer = setTimer(recheck, RECHECK_DELAY_MS);
  }

  function scan() {
    scanTimer = 0;
    try {
      var candidates = queryAll.call(document, 'a[href], iframe');
      for (var i = 0; i < candidates.length; i++) {
        if (isCatcher(candidates[i])) hide(candidates[i]);
      }
    } catch (e) { /* never break the page */ }
  }

  function scheduleScan() {
    if (!scanTimer) scanTimer = setTimer(scan, SCAN_DELAY_MS);
  }

  document.addEventListener('click', function (event) {
    try {
      var el = event.target && event.target.nodeType === 1 ? closest.call(event.target, 'a[href], iframe') : null;
      if (el && isCatcher(el)) {
        event.preventDefault();
        event.stopImmediatePropagation();
        hide(el);
      }
    } catch (e) { /* never break the page */ }
  }, true);

  document.addEventListener('DOMContentLoaded', scan);
  if (typeof MutationObserver === 'function') {
    new MutationObserver(scheduleScan).observe(document, { childList: true, subtree: true });
  }
})();
