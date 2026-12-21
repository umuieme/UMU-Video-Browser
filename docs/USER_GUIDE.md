# User guide

How to use Umu Video Browser day to day. The remote keys are summarised in the
[README](../README.md#remote-controls); the manual test checklist is in [TESTING.md](TESTING.md).

## Sites and home screen

On first run the app asks how the remote should work (pointer or D-pad), which theme to use
(dark, light or system) and your first site. After that it opens on a grid of your sites, each with
its favicon or a coloured letter tile. Hold OK on a tile to edit, move or delete it. Opening a site
resumes the page you were last on there; Back on the site's first page returns to the grid.
Existing installs keep their saved site as the first tile.

## Address bar, history and bookmarks

The address bar (menu, or the **Search or type address** button on the home grid) takes a web
address or a search. Text that isn't an address is searched with the engine chosen in Settings
(DuckDuckGo, Google, Bing or Brave Search; DuckDuckGo until you choose). While you type it suggests
matching bookmarks and history pages, and the keyboard opens at once. Only http and https addresses
are accepted.

An address you open stays in the page you are on when it belongs to the same site. If it belongs to
another saved site, that site opens on it. Anything else opens as a visit that isn't one of your
sites: it trusts only its own domain, saves no resume page, icon or mode, and Back at its start
returns to the grid. None of these are asked about or blocked, because you chose them.

Every http(s) page you see is kept in **History** (one entry per page, the newest 2000), grouped by
day and clearable. **Bookmark page** in the menu saves the current page to **Bookmarks**. Hold OK on a
history entry or bookmark for its options. Menu **Back** and **Forward** use the page's own history.

## D-pad navigation

In D-pad mode the arrows jump a visible ring between the page's links, buttons and other clickable
things, picking the nearest one in that direction (the W3C CSS Spatial Navigation rules). The page
scrolls to keep the ring in view, and while a site popup is open the ring stays inside it. Where
there is nothing to jump to, the page (or the popup) scrolls instead. OK taps the highlighted item
like a finger would, and holding OK switches to the pointer. Each site remembers whether you last
used the pointer or the D-pad; sites you haven't switched follow the "Default navigation mode" in
Settings.

## Menu and settings

The app menu (hold Back) has the browser controls (**Back**, **Forward**, **Refresh**, **Home**),
the screens above (**Address bar**, **Bookmark page**, **Bookmarks**, **History**), **Switch mode**
(pointer or D-pad for the current site), **Site start page**, page **zoom** (50 % to 200 %),
**Desktop site** (sends a desktop Chrome user agent) and **Settings**.

**Settings** has, in sections:

- **Appearance**: theme (Dark, Light or System) and **Force dark websites**, which darkens pages
  that have no dark theme of their own (needs a current Android System WebView; the row is disabled
  otherwise). Pages are always told that dark is preferred, so sites with their own dark theme use it.
- **Playback and browsing**: the default navigation mode for sites you haven't switched, the search
  engine, **Block ads** (only the ad-domain list; pop-up, redirect and `intent:` blocking always
  stay on), Desktop site and page zoom.
- **Always-allowed sites**, with confirmed removal.
- **Clear browsing data**: history, cookies and site data, and the cache, each with a confirmation.
  Bookmarks, sites, settings and the allowlist are never touched.
- **About**: **Check for updates** and **Check automatically** (see below), **Run setup again** (the first-run steps over your existing sites, with the last step
  optional) and the version.

**Updates.** When the app starts it looks for a new version on GitHub, at most once a day. If there
is one, a screen on the home grid shows what's new with **Update now** and **Later**; Later asks
again another day. Update now downloads it and opens Android's installer, where you confirm. The
first time, Android asks you to allow Umu Video Browser to install apps. Your sites and settings are
kept. Versions installed from Google Play are updated by Google Play and don't have these rows.

Everything is stored on the device. Android's backup keeps the sites, history, bookmarks, icons and
settings, and leaves out WebView data such as logins.

If the site won't load, the error screen offers **Retry** and **All sites**.
