# Progress

- [x] 1. Skeleton: TV manifest, Gradle config, banner, GitHub repo, CI building the debug APK
- [x] 2. Full-screen WebView + first-run URL screen + DataStore settings
- [x] 3. Pointer mode
- [x] 4. Video playback: fullscreen video, player remote controls, media keys, screen-on, DRM permission
- [x] 5. Navigation policy: popup/redirect/intent:// blocking, domain allowlist, ad-domain blocking
- [x] 6. Scroll mode + Back handling (close site popups, go back, hold Back detection)
- [x] 7. Settings screen and menu, zoom, desktop UA, D-pad mode, icon and banner — hold-Back menu, Settings screen, CSS zoom 50–200 %, desktop UA, D-pad mode, vector icon and banner, first UI tests
- [x] 8. Onboarding, sites & home screen — 3-step onboarding (mode, theme, first site), Room sites table, Home grid with add/edit/move/delete and favicon or letter tiles, per-site resume and Back to Home, policy trusts the current site, home_url migration, Navigation 3, Dark/Light/System theme
- [x] 9. D-pad spatial navigation — JS highlight ring with W3C-style directional scoring, auto-scroll, scroll fallback, modal focus trap, OK = native tap, hold OK switches to Pointer, navigation mode remembered per site (Room v2 migration)
- [x] 10. Address bar, history, bookmarks — URL/search bar with history and bookmark suggestions, typed-URL routing (in place / saved site / unsaved visit), History screen (grouped, clearable), Bookmarks screen, expanded menu (Back, Forward, Refresh, Home, Address bar, Bookmark page, Bookmarks, History, Switch mode), Home header buttons, Room v3
- [x] 11. Settings additions & polish — theme, default navigation mode, search engine (DuckDuckGo default), force-dark websites, ad blocking toggle, clear history/cookies/cache, run setup again, shared side panel and overlay colours, backup rules, six M8/M9 reviewer fixes, dead-code and test cleanup
- [x] 12. Release build & GitHub Releases — tag-triggered release workflow (signed APK, GitHub Release with generated notes, manual dry run), optional signing from env vars or keystore.properties, version from tag, `.debug` app id for debug builds, R8 release-APK check script, PR CI also builds the unsigned release, RELEASING.md, README and TESTING.md updates
