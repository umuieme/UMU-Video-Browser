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
 *     background image, no text, no sized img/video/canvas/svg inside, no element inside with a
 *     background, and no ::before/::after with one (an <iframe>'s content can't be inspected, so
 *     for it only opacity counts);
 *   - it doesn't contain a <video>.
 *
 * Player control layers are <div>s and visible banners have content, so neither is touched.
 *
 * It scans on DOMContentLoaded and after DOM mutations that add elements (debounced; right away
 * when an <iframe> is added), or that change the style or class of an <iframe>, a link or an
 * element holding an <iframe> (debounced): an ad iframe inserted small can be stretched over the
 * page later. A capture-phase click listener covers an <a> catcher that appeared
 * since the last scan: that one click opens nothing, and the next one reaches the player. It can't
 * cover an <iframe>: a click on one is dispatched in the iframe's own document, which is why added
 * iframes are scanned without the delay.
 *
 * A shielded <iframe> is watched for as long as it is on the page: every 0.5 s during its release
 * window, then every 2 s, so a player that fades in late still gets its clicks back.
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
  var SLOW_RECHECK_DELAY_MS = 2000;
  var MAX_CONTENT_SCAN = 50;
  var getStyle = window.getComputedStyle.bind(window);
  var setTimer = window.setTimeout.bind(window);
  var clearTimer = window.clearTimeout.bind(window);
  var elementProto = Element.prototype;
  var queryAll = Document.prototype.querySelectorAll;
  var rectOf = elementProto.getBoundingClientRect;
  var closest = elementProto.closest;
  var setAttr = elementProto.setAttribute;
  var getAttr = elementProto.getAttribute;
  var removeAttr = elementProto.removeAttribute;
  var setProp = CSSStyleDeclaration.prototype.setProperty;
  var removeProp = CSSStyleDeclaration.prototype.removeProperty;
  var getProp = CSSStyleDeclaration.prototype.getPropertyValue;
  var getPriority = CSSStyleDeclaration.prototype.getPropertyPriority;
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

  function paintsBackground(style) {
    return !isTransparentColor(style.backgroundColor) || style.backgroundImage !== 'none';
  }

  // A ::before/::after that draws something (a poster as its background, say).
  function hasPaintedPseudo(a) {
    var sides = ['::before', '::after'];
    for (var i = 0; i < sides.length; i++) {
      var pseudo = getStyle(a, sides[i]);
      if (pseudo.content && pseudo.content !== 'none' && pseudo.content !== 'normal' && paintsBackground(pseudo)) {
        return true;
      }
    }
    return false;
  }

  function hasVisibleContent(a, style) {
    if (paintsBackground(style)) return true;
    if ((a.textContent || '').replace(/\s+/g, '') !== '') return true;
    var inner = queryIn.call(a, 'img, video, canvas, svg');
    for (var i = 0; i < inner.length; i++) {
      // An image still loading has no size yet but will show (a poster link scanned at
      // DOMContentLoaded). Links are hidden for good, so when unsure, leave it alone.
      if (inner[i].tagName === 'IMG' && !inner[i].complete) return true;
      var box = rect(inner[i]);
      if (box.width > 1 && box.height > 1) return true;
    }
    // A child that paints a background, e.g. <div style="background-image: url(poster.jpg)">.
    var all = queryIn.call(a, '*');
    for (var j = 0; j < all.length && j < MAX_CONTENT_SCAN; j++) {
      if (!paintsBackground(getStyle(all[j]))) continue;
      var childBox = rect(all[j]);
      if (childBox.width > 1 && childBox.height > 1) return true;
    }
    return hasPaintedPseudo(a);
  }

  function isCatcher(el) {
    if (hasAttr.call(el, MARKER)) return false;
    var tag = el.tagName;
    var isLink = tag === 'A' && el.hasAttribute('href') && isHttpOtherOrigin(el);
    if (!isLink && tag !== 'IFRAME') return false;
    // Cheap checks first: most links on a page are in the flow, and measuring each one would
    // force layout on every scan.
    var style = getStyle(el);
    if (style.display === 'none') return false;
    if (style.position !== 'fixed' && style.position !== 'absolute') return false;
    var box = rect(el);
    if (!coversEnough(el, box)) return false;
    if (queryIn.call(el, 'video').length > 0) return false;
    if (parseFloat(style.opacity) <= MAX_OPACITY) return true;
    return isLink && !hasVisibleContent(el, style);
  }

  // An iframe may be a real player that fades in (opacity 0 -> 1), so it is only made click-through
  // and let go again once it is visible; links are hidden for good. During its release window it is
  // checked often, then less often, for as long as it is on the page.
  var shieldedFrames = []; // {frame, until, value, priority}: value/priority = its own inline pointer-events
  var recheckTimer = 0;
  var recheckAt = 0;

  // The window can be shortened with data-vwb-shield-window-ms on <html> (used by the UI tests).
  function releaseWindowMs() {
    var root = document.documentElement;
    var custom = root ? Number(getAttr.call(root, 'data-vwb-shield-window-ms')) : 0;
    return custom > 0 ? custom : RELEASE_WINDOW_MS;
  }

  function hide(el) {
    // The page's own inline pointer-events, put back on release.
    var value = getProp.call(el.style, 'pointer-events');
    var priority = getPriority.call(el.style, 'pointer-events');
    setProp.call(el.style, 'pointer-events', 'none', 'important');
    setAttr.call(el, MARKER, '1');
    if (el.tagName === 'IFRAME') {
      shieldedFrames.push({ frame: el, until: now() + releaseWindowMs(), value: value, priority: priority });
      scheduleRecheck(RECHECK_DELAY_MS);
    } else {
      setProp.call(el.style, 'display', 'none', 'important');
    }
  }

  function release(entry) {
    var frame = entry.frame;
    if (entry.value) setProp.call(frame.style, 'pointer-events', entry.value, entry.priority);
    else removeProp.call(frame.style, 'pointer-events');
    removeAttr.call(frame, MARKER);
  }

  function recheck() {
    recheckTimer = 0;
    var t = now();
    var inWindow = false;
    try {
      shieldedFrames = shieldedFrames.filter(function (entry) {
        // Removed from the page: unmark it, so a scan judges it afresh if it is put back.
        if (!entry.frame.isConnected || parseFloat(getStyle(entry.frame).opacity) > MAX_OPACITY) {
          release(entry);
          return false;
        }
        if (entry.until > t) inWindow = true;
        return true;
      });
    } catch (e) { /* never break the page */ }
    if (shieldedFrames.length > 0) scheduleRecheck(inWindow ? RECHECK_DELAY_MS : SLOW_RECHECK_DELAY_MS);
  }

  // Runs recheck after `delay`, or sooner if one is already due earlier.
  function scheduleRecheck(delay) {
    var at = now() + delay;
    if (recheckTimer && recheckAt <= at) return;
    if (recheckTimer) clearTimer(recheckTimer);
    recheckAt = at;
    recheckTimer = setTimer(recheck, delay);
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

  function isOrHasIframe(node) {
    return node.tagName === 'IFRAME' || queryIn.call(node, 'iframe').length > 0;
  }

  // A style or class change that can turn something into a catcher: on an iframe or a link, or on
  // an element holding an iframe (its wrapper stretched over the page). Our own changes (marked
  // elements) are skipped, so hiding one doesn't trigger another scan.
  function mayBecomeCatcher(el) {
    if (el.nodeType !== 1 || hasAttr.call(el, MARKER)) return false;
    return el.tagName === 'A' || isOrHasIframe(el);
  }

  // Only added elements, and style or class changes that mayBecomeCatcher, can make new catchers:
  // text changes (a player's clock ticking) and removals are ignored. An added iframe is scanned
  // right away, since the click listener can't catch it; style changes are debounced, since
  // players restyle their controls many times a second.
  function onMutations(records) {
    var added = false;
    try {
      for (var i = 0; i < records.length; i++) {
        if (records[i].type === 'attributes') {
          if (!added && mayBecomeCatcher(records[i].target)) added = true;
          continue;
        }
        var nodes = records[i].addedNodes;
        for (var j = 0; j < nodes.length; j++) {
          if (nodes[j].nodeType !== 1) continue;
          if (isOrHasIframe(nodes[j])) {
            if (scanTimer) clearTimer(scanTimer);
            scan();
            return;
          }
          added = true;
        }
      }
    } catch (e) { /* never break the page */ }
    if (added) scheduleScan();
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
    new MutationObserver(onMutations).observe(document, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ['style', 'class']
    });
  }
})();
