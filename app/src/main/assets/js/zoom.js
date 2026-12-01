// Page zoom: sets CSS `zoom` on the top document's <html> element. Run with evaluateJavascript
// for the current page and as a document-start script for every later page.
//
// CSS zoom vs. browser zoom: WebView has no Ctrl+/- zoom. CSS zoom on <html> scales and re-flows
// the layout the same way (zooming out gives a desktop layout more room, zooming in makes text
// and buttons bigger without sideways panning). It is inline and !important so a site's own
// stylesheet can't undo it. Subframes are scaled together with their parent, so only the top
// frame is touched.
//
// Input:  { factor } - 1 = normal, 1.25 = 125 %.
// Output: true once applied (or queued until the document element exists), false in subframes.
function vwbApplyZoom(args) {
  if (window.top !== window) return false;

  function apply() {
    var style = document.documentElement.style;
    if (args.factor === 1) {
      style.removeProperty('zoom');
    } else {
      style.setProperty('zoom', String(args.factor), 'important');
    }
  }

  if (document.documentElement) {
    apply();
    return true;
  }
  // Document-start: <html> isn't parsed yet. Apply as soon as it appears, then stop watching.
  var observer = new MutationObserver(function () {
    if (!document.documentElement) return;
    observer.disconnect();
    apply();
  });
  observer.observe(document, { childList: true });
  return true;
}
