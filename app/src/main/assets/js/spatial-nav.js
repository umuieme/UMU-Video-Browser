// D-pad mode: the page-side half of spatial navigation. Run on demand with evaluateJavascript
// (main frame only), together with modals.js, one entry function per call:
//
//   vwbSpatialQuery({ dir, skipPlayers })
//     -> { vw, vh, scope: "page"|"modal", current: rect|null, candidates: [rect...],
//          scroll: { fx, fy }|null }
//        Everything clickable that is at least partly on screen (inside the open popup, if
//        there is one). A candidate's index in the list is its id for vwbSpatialFocus. `current`
//        is the highlighted element (it may be off-screen) and is not repeated in the list.
//        `scroll` is where native wheel events should go to scroll further in `dir`, or null.
//        With `skipPlayers`, large video/iframe players are left out (the ring is on a
//        player's own buttons). In real full screen the full-screen element is the scope,
//        like an open popup, and the ring is drawn inside it.
//   vwbSpatialFocus({ i, reveal, marginFraction })
//     -> { l, t, r, b, vw, vh, player } of candidate `i` of the last query, or null if it is
//        gone. Moves the ring to it, focuses it, and optionally scrolls it into view. `player`
//        is true for a large video or iframe player (see vwbIsPlayer).
//   vwbSpatialCurrent({ flash })
//     -> { l, t, r, b, vw, vh, player } of the highlighted element, or null if it is gone,
//        hidden, covered or off-screen. With `flash` the ring pulses (the OK feedback).
//   vwbSpatialClear()
//     -> true. Removes the ring and forgets the highlighted element.
//   vwbPagePlayer()
//     -> true when a video or iframe player fills most of the viewport (see vwbIsPagePlayer):
//        a player the site stretched over the page without real full screen. The app then
//        gives the remote to the video, like in full screen.
//
// Rects are viewport-relative CSS px: the page's own measurements. The scroll point is a
// fraction of the viewport, like scroll-locator.js: CSS px, device px and the WebView's view px
// differ by page zoom and devicePixelRatio, but a fraction is the same number on both sides.
//
// This script never clicks or scrolls to move the highlight's "tap": OK is a native tap from
// Kotlin, because only a real touch event is trusted (isTrusted) and counts as a user gesture
// (video with sound, full screen, the keyboard). All decisions (which item is next, scroll
// instead) are made in Kotlin; this file only measures, draws the ring and scrolls into view.

// ---- State -------------------------------------------------------------------------------
// Each call is a fresh function, so what must survive between calls lives on the page in one
// object. A Symbol.for key is skipped by Object.keys and for...in, so site scripts don't trip
// over it, and it disappears with the document: a new page always starts without a highlight.
var VWB_SPATIAL_KEY = Symbol.for('vwb.spatial');

function vwbSpatialState() {
  var state = window[VWB_SPATIAL_KEY];
  if (!state) {
    state = {
      current: null,      // the highlighted element
      candidates: [],     // elements of the last query, by index
      host: null,         // ring host element (carries data-vwb-ring)
      ring: null,         // the visible box inside the host's closed shadow root
      placedKey: '',      // last rect written to the ring, to skip redundant writes
      muted: null,        // { el, value, priority }: the element whose own focus outline is hidden
      tracking: false,    // a requestAnimationFrame loop is running
      trackUntil: 0
    };
    window[VWB_SPATIAL_KEY] = state;
    // The ring has to follow its element while the page scrolls or resizes.
    var follow = function () { vwbPlaceRing(state, false); };
    document.addEventListener('scroll', follow, { capture: true, passive: true });
    window.addEventListener('resize', follow, { passive: true });
  }
  return state;
}

// ---- Clickable detection -----------------------------------------------------------------
// Clickable by meaning. Elements matching STRONG are items on their own; WEAK ones (an explicit
// tabindex, or the root of a `cursor: pointer` subtree) are only items when no strong item
// contains them, so a link's inner span doesn't become a second stop.
var VWB_STRONG = [
  'a[href]', 'button', 'input:not([type="hidden"])', 'select', 'textarea', 'summary', '[onclick]',
  '[role="button"]', '[role="link"]', '[role="tab"]', '[role="menuitem"]',
  '[role="menuitemcheckbox"]', '[role="menuitemradio"]', '[role="option"]', '[role="checkbox"]',
  '[role="radio"]', '[role="switch"]', '[role="treeitem"]',
  '[contenteditable]:not([contenteditable="false"])', 'video', 'audio[controls]', 'iframe'
].join(',');
var VWB_TABINDEX = '[tabindex]:not([tabindex="-1"])';
var VWB_MAX_SCANNED = 4000;   // on-screen elements put through the expensive checks
var VWB_MAX_WALKED = 30000;   // safety cap on the cheap walk over the whole document
var VWB_MAX_WEAK_VIEWPORT_SHARE = 0.6; // a weak candidate bigger than this is a page wrapper, not an item
var VWB_MAX_CANDIDATES = 400;
var VWB_NEAR_EQUAL = 0.9; // overlap share at which a nested candidate counts as its parent

// Every element of the document in document order, piercing open shadow roots. The cap is high
// and only a safety net: the cheap on-screen test happens per element afterwards, so a long
// page's off-screen elements never use up the budget of the visible ones.
function vwbScanElements() {
  var out = [];
  function collect(root) {
    var all = root.querySelectorAll('*');
    for (var i = 0; i < all.length && out.length < VWB_MAX_WALKED; i++) {
      out.push(all[i]);
      if (all[i].shadowRoot) collect(all[i].shadowRoot);
    }
  }
  collect(document);
  return out;
}

function vwbIsDisabled(el) {
  if (el.getAttribute('aria-disabled') === 'true') return true;
  if (el.closest('[inert]')) return true;
  try { return el.matches(':disabled'); } catch (e) { return false; }
}

// The root of a `cursor: pointer` subtree. The cursor is inherited, so comparing with the
// parent finds the clickable div and not every child inside it.
function vwbIsPointerRoot(el) {
  if (getComputedStyle(el).cursor !== 'pointer') return false;
  var parent = vwbParentOf(el);
  return !parent || getComputedStyle(parent).cursor !== 'pointer';
}

// Is `el` inside `root` (or `root` itself), looking through shadow roots?
function vwbWithin(el, root) {
  for (var e = el; e; e = vwbParentOf(e)) {
    if (e === root) return true;
  }
  return false;
}

// Is something else painted over the element? Sampled at the centre of its visible part and 25%
// in from each corner. Also drops items clipped away by an `overflow: hidden` carousel, where
// the element's box is on screen but its pixels are not.
function vwbIsReachable(el) {
  var v = vwbVisibleRect(el);
  if (!v) return false;
  var w = v.right - v.left, h = v.bottom - v.top;
  var points = [
    [v.left + w / 2, v.top + h / 2],
    [v.left + w * 0.25, v.top + h * 0.25], [v.left + w * 0.75, v.top + h * 0.25],
    [v.left + w * 0.25, v.top + h * 0.75], [v.left + w * 0.75, v.top + h * 0.75]
  ];
  var root = el.getRootNode && el.getRootNode().elementFromPoint ? el.getRootNode() : document;
  for (var i = 0; i < points.length; i++) {
    var hit = root.elementFromPoint(points[i][0], points[i][1]);
    if (hit && (hit === el || el.contains(hit))) return true;
  }
  return false;
}

function vwbRectArea(r) {
  return Math.max(r.right - r.left, 0) * Math.max(r.bottom - r.top, 0);
}

function vwbIntersectionArea(a, b) {
  return vwbRectArea({
    left: Math.max(a.left, b.left), top: Math.max(a.top, b.top),
    right: Math.min(a.right, b.right), bottom: Math.min(a.bottom, b.bottom)
  });
}

// Removes the weaker of nested candidates: a weak one inside a strong one, and a child that is
// (almost) the same box as its candidate ancestor. A card link and its separate "save" button
// stay two items, because the button is much smaller than the card.
function vwbDropNested(items) {
  var byElement = new Map();
  items.forEach(function (item) { byElement.set(item.el, item); });
  var dropped = new Set();
  items.forEach(function (item) {
    for (var a = vwbParentOf(item.el); a; a = vwbParentOf(a)) {
      var ancestor = byElement.get(a);
      if (!ancestor) continue;
      if (item.weak && !ancestor.weak) { dropped.add(item); break; }
      var shared = vwbIntersectionArea(item.rect, ancestor.rect);
      var nearEqual = shared >= VWB_NEAR_EQUAL * vwbRectArea(item.rect) &&
                      shared >= VWB_NEAR_EQUAL * vwbRectArea(ancestor.rect);
      if (!nearEqual) continue;
      // Keep the strong one; between equals keep the ancestor.
      dropped.add(ancestor.weak && !item.weak ? ancestor : item);
      if (dropped.has(item)) break;
    }
  });
  return items.filter(function (item) { return !dropped.has(item); });
}

// ---- Focus trap --------------------------------------------------------------------------
// vwbTopModal() (shared with Back and scroll mode) finds anything that looks like a popup,
// including small role=dialog widgets such as a chat bubble or a toast. Back may close those, but
// the ring must not be trapped inside them: it could never reach the page again. So spatial
// navigation traps only for a popup that says it is modal (a modal <dialog> or aria-modal="true")
// or that covers a large part of the viewport, which is how hand-made consent popups look.
var VWB_TRAP_MIN_VIEWPORT_SHARE = 0.3;

// The popup the ring is confined to, or null for the whole page.
function vwbFocusTrapScope() {
  // Real full screen: only the full-screen element is visible (it sits in the top layer), so
  // the ring stays inside it, unless a popup opened inside it traps the ring further.
  var fullscreen = vwbFullscreenScope();
  var modal = vwbTopModal();
  if (fullscreen && !(modal && fullscreen.contains(modal))) return fullscreen;
  if (!modal) return null;
  var isModalDialog = false;
  try { isModalDialog = modal.matches(':modal'); } catch (e) { /* :modal needs a newer WebView */ }
  if (isModalDialog || modal.getAttribute('aria-modal') === 'true') return modal;
  var v = vwbVisibleRect(modal);
  var area = v ? (v.right - v.left) * (v.bottom - v.top) : 0;
  if (area >= VWB_TRAP_MIN_VIEWPORT_SHARE * window.innerWidth * window.innerHeight) return modal;
  // A small popup inside the full-screen element (a player's quality menu) doesn't trap the ring,
  // but the ring must stay in the full-screen element: anything outside it is drawn underneath the
  // top layer, so a ring on <html> would be invisible.
  return fullscreen;
}

// The element in real full screen, if it can hold buttons (a bare <video> can't).
function vwbFullscreenScope() {
  var el = document.fullscreenElement || document.webkitFullscreenElement || null;
  return el && el.tagName !== 'VIDEO' ? el : null;
}

// All items on screen within `modal` (or the whole page when null), in document order.
function vwbCollectCandidates(modal, host) {
  var vw = window.innerWidth, vh = window.innerHeight;
  var items = [];
  var onScreen = 0;
  vwbScanElements().forEach(function (el) {
    if (el === host || onScreen >= VWB_MAX_SCANNED) return;
    // A page-wide click handler on <html> or <body> would otherwise become a page-sized first stop.
    if (el === document.documentElement || el === document.body) return;
    var r = el.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return;
    if (r.bottom <= 0 || r.right <= 0 || r.top >= vh || r.left >= vw) return;
    onScreen++;
    var strong = el.matches(VWB_STRONG);
    var weak = !strong && (el.matches(VWB_TABINDEX) || vwbIsPointerRoot(el));
    if (!strong && !weak) return;
    if (weak && r.width * r.height > VWB_MAX_WEAK_VIEWPORT_SHARE * vw * vh) return;
    if (modal && !vwbWithin(el, modal)) return;
    if (vwbIsDisabled(el) || !vwbIsVisible(el)) return;
    items.push({ el: el, rect: { left: r.left, top: r.top, right: r.right, bottom: r.bottom }, weak: weak });
  });
  return vwbDropNested(items)
    .filter(function (item) { return vwbIsReachable(item.el); })
    .slice(0, VWB_MAX_CANDIDATES)
    .map(function (item) { return item.el; });
}

// ---- Scroll point ------------------------------------------------------------------------
// Where native wheel events should go to scroll further in (dx, dy): the first scrollable
// ancestor of the current element that can still move that way, else the popup's scrollable
// part, else the page. Null if nothing can.
function vwbScrollPoint(current, modal, dx, dy) {
  var vw = window.innerWidth, vh = window.innerHeight;

  function pointOf(el) {
    var v = vwbVisibleRect(el);
    return v ? { fx: (v.left + v.right) / 2 / vw, fy: (v.top + v.bottom) / 2 / vh } : null;
  }

  for (var el = current; el && el !== document.body && el !== document.documentElement; el = vwbParentOf(el)) {
    if (vwbCanScroll(el, dx, dy) && pointOf(el)) return pointOf(el);
  }

  if (modal) {
    var parts = [modal].concat(Array.prototype.slice.call(modal.querySelectorAll('*'), 0, VWB_MAX_SCANNED));
    var best = null, bestArea = 0;
    parts.forEach(function (part) {
      if (!vwbCanScroll(part, dx, dy)) return;
      var v = vwbVisibleRect(part);
      var area = v ? vwbRectArea(v) : 0;
      if (area > bestArea) { best = part; bestArea = area; }
    });
    if (best && pointOf(best)) return pointOf(best);
  }

  var doc = document.scrollingElement;
  if (!doc) return null;
  var canScrollPage = dy > 0 ? doc.scrollTop + doc.clientHeight < doc.scrollHeight - 1
    : dy < 0 ? doc.scrollTop > 0
    : dx > 0 ? Math.abs(doc.scrollLeft) + doc.clientWidth < doc.scrollWidth - 1
    : Math.abs(doc.scrollLeft) > 0;
  if (!canScrollPage) return null;
  return (current && pointOf(current)) || { fx: 0.5, fy: 0.5 };
}

// ---- The ring ----------------------------------------------------------------------------
// A fixed, click-through box in a closed shadow root (so page CSS can't restyle it and page
// scripts can't see inside). White border plus a dark outer shadow, so it shows on light and
// dark pages alike.
function vwbEnsureRing(state, parent) {
  if (!state.host) {
    var host = document.createElement('div');
    host.setAttribute('data-vwb-ring', '');
    host.style.cssText = 'all:initial;position:fixed;left:0;top:0;width:0;height:0;' +
      'z-index:2147483647;pointer-events:none;';
    var ring = document.createElement('div');
    ring.style.cssText = 'position:fixed;box-sizing:border-box;pointer-events:none;' +
      'border:3px solid #fff;box-shadow:0 0 0 2px rgba(0,0,0,0.7),0 0 14px 3px rgba(0,0,0,0.5);';
    host.attachShadow({ mode: 'closed' }).appendChild(ring);
    state.host = host;
    state.ring = ring;
  }
  // A modal <dialog> sits in the browser's top layer, above any z-index: the ring must live
  // inside it to be visible.
  if (state.host.parentNode !== parent) parent.appendChild(state.host);
}

function vwbRingParent(modal) {
  var topLayer = !!modal && modal === vwbFullscreenScope();
  try { topLayer = topLayer || (!!modal && modal.tagName === 'DIALOG' && modal.matches(':modal')); } catch (e) { /* old engine */ }
  return topLayer ? modal : document.documentElement;
}

// Puts the ring around the current element. `animate` slides it from where it was (a jump to a
// new element); following a scroll or layout change snaps, so the ring never lags its element.
function vwbPlaceRing(state, animate) {
  var el = state.current;
  if (!el || !state.ring) return;
  if (!el.isConnected) { state.host.style.display = 'none'; return; }
  var r = el.getBoundingClientRect();
  var key = [r.left, r.top, r.width, r.height].join(',');
  if (key === state.placedKey && state.host.style.display !== 'none') return;
  var shown = state.placedKey !== '' && state.host.style.display !== 'none';
  state.placedKey = key;
  // CSS zoom on <html> (page zoom) would scale the ring too; counter it so it lines up.
  var zoom = parseFloat(getComputedStyle(document.documentElement).zoom) || 1;
  state.host.style.setProperty('zoom', String(1 / zoom));
  state.host.style.display = '';
  var s = state.ring.style;
  s.transition = animate && shown ? 'left .12s, top .12s, width .12s, height .12s' : 'none';
  s.left = (r.left - 3) + 'px';
  s.top = (r.top - 3) + 'px';
  s.width = (r.width + 6) + 'px';
  s.height = (r.height + 6) + 'px';
  s.borderRadius = getComputedStyle(el).borderRadius;
}

// Keeps the ring on its element for a moment after a jump: smooth scrolling and transitions
// move it without any event we listen to.
function vwbTrackRing(state) {
  state.trackUntil = performance.now() + 600;
  if (state.tracking) return;
  state.tracking = true;
  (function frame() {
    vwbPlaceRing(state, false);
    if (performance.now() < state.trackUntil) {
      requestAnimationFrame(frame);
    } else {
      state.tracking = false;
    }
  })();
}

// ---- Focus outline -----------------------------------------------------------------------
// focus() makes the engine draw its own focus ring on top of ours: the WebView default (yellow
// on Android) on links and buttons without a style of their own, or the site's :focus-visible
// outline. Items that can't take focus showed only our ring, so the highlight looked different
// from item to item. While the ring is on an element its outline is hidden with an inline
// !important rule (stronger than any site stylesheet), and the previous inline value is put back
// when the ring moves on.
function vwbMuteOutline(state, el) {
  if (state.muted && state.muted.el === el) return;
  vwbRestoreOutline(state);
  state.muted = {
    el: el,
    value: el.style.getPropertyValue('outline'),
    priority: el.style.getPropertyPriority('outline')
  };
  el.style.setProperty('outline', 'none', 'important');
}

function vwbRestoreOutline(state) {
  var muted = state.muted;
  if (!muted) return;
  state.muted = null;
  if (muted.value) muted.el.style.setProperty('outline', muted.value, muted.priority);
  else muted.el.style.removeProperty('outline');
}

// ---- Helpers shared by the entry points --------------------------------------------------
function vwbRectOf(el) {
  var r = el.getBoundingClientRect();
  return { l: r.left, t: r.top, r: r.right, b: r.bottom };
}

function vwbRectWithViewport(el) {
  var rect = vwbRectOf(el);
  rect.vw = window.innerWidth;
  rect.vh = window.innerHeight;
  rect.player = vwbIsPlayer(el);
  return rect;
}

// A video, or an iframe (embedded players are almost always one), whose visible part covers a
// large share of the viewport: a player page or a big inline player. With the ring on it, the
// app sends OK and Left/Right to the video instead (play/pause and seek), because the player's
// own buttons inside a cross-origin iframe can't be highlighted.
var VWB_PLAYER_MIN_VIEWPORT_SHARE = 0.4;

function vwbIsPlayer(el) {
  if (el.tagName !== 'VIDEO' && el.tagName !== 'IFRAME') return false;
  var v = vwbVisibleRect(el);
  if (!v) return false;
  return vwbRectArea(v) >= VWB_PLAYER_MIN_VIEWPORT_SHARE * window.innerWidth * window.innerHeight;
}

// A player fills the page (the site's own "full screen" without the Fullscreen API) when it is
// laid over the page (position: fixed, itself or an ancestor) and covers at least this share of
// the viewport. Higher than VWB_PLAYER_MIN_VIEWPORT_SHARE.
var VWB_PAGE_PLAYER_MIN_VIEWPORT_SHARE = 0.75;

// A player in the page's flow must cover nearly all of the viewport: a full-width 16:9 player under
// a header covers about 80-94% of a 16:9 screen, and with the episode list below it, it should keep
// normal D-pad navigation. It must do so both now and with the page scrolled to the top (see
// vwbUnscrolledVisibleArea): scrolled so its header is gone, that same player fills a 16:9 screen.
var VWB_PAGE_PLAYER_FLOW_VIEWPORT_SHARE = 0.95;

// The area of the element inside the viewport if the page were scrolled to its top-left corner.
// Revealing the ring scrolls a player into view, so the current position says nothing about whether
// the site laid the player out to fill the page. Only the page's own scroll is undone, not scrolling
// inside an inner container.
function vwbUnscrolledVisibleArea(el) {
  var r = el.getBoundingClientRect();
  var top = Math.max(r.top + window.scrollY, 0);
  var bottom = Math.min(r.bottom + window.scrollY, window.innerHeight);
  var left = Math.max(r.left + window.scrollX, 0);
  var right = Math.min(r.right + window.scrollX, window.innerWidth);
  return right > left && bottom > top ? (right - left) * (bottom - top) : 0;
}

// True if the element or an ancestor is position: sticky. A stuck element's rect doesn't move with
// the scroll, so vwbUnscrolledVisibleArea can't tell where it would be at the top.
function vwbIsSticky(el) {
  for (var e = el; e && e.nodeType === 1; e = e.parentElement) {
    if (getComputedStyle(e).position === 'sticky') return true;
  }
  return false;
}

// True when el or an ancestor is position: fixed: laid over the page, not part of its flow.
function vwbIsFixed(el) {
  for (var e = el; e && e.nodeType === 1; e = e.parentElement) {
    if (getComputedStyle(e).position === 'fixed') return true;
  }
  return false;
}

// At or below this opacity (its own times its ancestors') an element is see-through: an ad's
// click catcher laid over the page, not a player. Same threshold as click-shield.js.
var VWB_PAGE_PLAYER_MIN_OPACITY = 0.1;

// The opacity the element is actually drawn with: opacity is not inherited, but it multiplies.
function vwbEffectiveOpacity(el) {
  var opacity = 1;
  for (var e = el; e && e.nodeType === 1; e = e.parentElement) {
    var own = parseFloat(getComputedStyle(e).opacity);
    if (!isNaN(own)) opacity *= own;
  }
  return opacity;
}

// A muted, looping video is a page background (a hero banner), not something to watch. A
// see-through or click-through iframe (click-shield.js marks the ones it made click-through) is an
// ad's click catcher. A <video> with pointer-events: none is still a player: many custom players
// set it so clicks reach their control overlay.
function vwbIsPagePlayer(el) {
  if (el.tagName === 'VIDEO' && el.muted && el.loop) return false;
  if (el.hasAttribute('data-vwb-shielded')) return false;
  if (!vwbIsVisible(el)) return false;
  if (el.tagName === 'IFRAME' && getComputedStyle(el).pointerEvents === 'none') return false;
  if (vwbEffectiveOpacity(el) <= VWB_PAGE_PLAYER_MIN_OPACITY) return false;
  var v = vwbVisibleRect(el);
  if (!v) return false;
  var viewport = window.innerWidth * window.innerHeight;
  if (vwbIsFixed(el)) return vwbRectArea(v) >= VWB_PAGE_PLAYER_MIN_VIEWPORT_SHARE * viewport;
  var min = VWB_PAGE_PLAYER_FLOW_VIEWPORT_SHARE * viewport;
  return vwbRectArea(v) >= min && (vwbIsSticky(el) || vwbUnscrolledVisibleArea(el) >= min);
}

// The largest page-filling player (see vwbIsPagePlayer), or null.
function vwbPagePlayerElement() {
  var list = document.querySelectorAll('video, iframe');
  var best = null, bestArea = 0;
  for (var i = 0; i < list.length; i++) {
    if (!vwbIsPagePlayer(list[i])) continue;
    var area = vwbRectArea(vwbVisibleRect(list[i]));
    if (area > bestArea) { best = list[i]; bestArea = area; }
  }
  return best;
}

// On a page-filling player's controls (no real full screen to confine the ring): only items whose
// centre lies on the player count, so the ring never lands on the site's own links around it.
// Rect-based, not DOM-based: player buttons are often siblings laid over the <video>.
function vwbOnPagePlayer(list) {
  if (vwbFullscreenScope()) return list;
  var player = vwbPagePlayerElement();
  var p = player && vwbVisibleRect(player);
  if (!p) return list;
  return list.filter(function (el) {
    var r = el.getBoundingClientRect();
    var cx = (r.left + r.right) / 2, cy = (r.top + r.bottom) / 2;
    return cx >= p.left && cx <= p.right && cy >= p.top && cy <= p.bottom;
  });
}

// Text fields are highlighted but never focus()ed: on some WebView versions focusing one from
// script opens the keyboard. OK taps them natively, which focuses them and opens it on purpose.
function vwbIsTextField(el) {
  if (el.tagName === 'TEXTAREA' || el.isContentEditable) return true;
  if (el.tagName !== 'INPUT') return false;
  return ['button', 'checkbox', 'radio', 'submit', 'reset', 'image', 'file', 'range', 'color']
    .indexOf((el.type || '').toLowerCase()) < 0;
}

// The highlighted element, or null once it is gone (removed, display: none) or outside the open
// popup. It may be off-screen: that is still "the place the user was".
function vwbLiveCurrent(state, modal) {
  var el = state.current;
  if (el && (!el.isConnected || el.getClientRects().length === 0 || (modal && !vwbWithin(el, modal)))) {
    vwbRestoreOutline(state);
    state.current = null;
    el = null;
  }
  return el;
}

// ---- Entry points ------------------------------------------------------------------------
function vwbSpatialQuery(args) {
  var state = vwbSpatialState();
  var modal = vwbFocusTrapScope();
  var current = vwbLiveCurrent(state, modal);
  if (current) vwbPlaceRing(state, false); // Catches layout changes that fired no scroll event.

  var list = vwbCollectCandidates(modal, state.host);
  // On a player's controls: the video (or player iframe) itself is no stop, the buttons are.
  if (args.skipPlayers) list = vwbOnPagePlayer(list.filter(function (el) { return !vwbIsPlayer(el); }));
  var at = list.indexOf(current);
  if (at >= 0) list.splice(at, 1);
  state.candidates = list;

  var dx = args.dir === 'left' ? -1 : args.dir === 'right' ? 1 : 0;
  var dy = args.dir === 'up' ? -1 : args.dir === 'down' ? 1 : 0;
  return {
    vw: window.innerWidth,
    vh: window.innerHeight,
    scope: modal ? 'modal' : 'page',
    current: current ? vwbRectOf(current) : null,
    candidates: list.map(vwbRectOf),
    scroll: vwbScrollPoint(current, modal, dx, dy)
  };
}

function vwbSpatialFocus(args) {
  var state = vwbSpatialState();
  var el = state.candidates[args.i];
  if (!el || !el.isConnected) return null;
  state.current = el;
  vwbMuteOutline(state, el);

  var active = document.activeElement;
  if (vwbIsTextField(el)) {
    // Leave a previously focused field, so its keyboard doesn't stay up behind the ring.
    if (active && active !== document.body && active !== el) active.blur();
  } else {
    try { el.focus({ preventScroll: true }); } catch (e) { /* not focusable */ }
  }

  if (args.reveal) {
    // A temporary scroll-margin keeps the item off the very edge. Smooth scrolling reads it
    // when it starts, so it can be put back straight away.
    var margin = el.style.getPropertyValue('scroll-margin');
    var priority = el.style.getPropertyPriority('scroll-margin');
    el.style.setProperty('scroll-margin',
      (args.marginFraction * window.innerHeight) + 'px ' + (args.marginFraction * window.innerWidth) + 'px');
    el.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'smooth' });
    if (margin) el.style.setProperty('scroll-margin', margin, priority);
    else el.style.removeProperty('scroll-margin');
  }

  vwbEnsureRing(state, vwbRingParent(vwbFocusTrapScope()));
  vwbPlaceRing(state, true);
  vwbTrackRing(state);
  return vwbRectWithViewport(el);
}

function vwbSpatialCurrent(args) {
  var state = vwbSpatialState();
  var modal = vwbFocusTrapScope();
  var el = vwbLiveCurrent(state, modal);
  // Covered (a popup opened over it) counts as gone: tapping its centre would hit the popup.
  if (!el || !vwbIsVisible(el) || !vwbIsReachable(el)) return null;
  if (args.flash && state.ring && state.ring.animate) {
    state.ring.animate(
      [{ transform: 'scale(1)' }, { transform: 'scale(1.08)' }, { transform: 'scale(1)' }],
      { duration: 220, easing: 'ease-out' }
    );
  }
  return vwbRectWithViewport(el);
}

function vwbSpatialClear() {
  var state = window[VWB_SPATIAL_KEY];
  if (!state) return true; // Never used on this page: nothing to undo, and no state to create.
  vwbRestoreOutline(state);
  state.current = null;
  state.candidates = [];
  state.placedKey = '';
  if (state.host && state.host.parentNode) state.host.parentNode.removeChild(state.host);
  return true;
}

function vwbPagePlayer() {
  return vwbPagePlayerElement() !== null;
}
