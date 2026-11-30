# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent engine (crashes, speed, start-up), debug mode, then a UI after Ultraviolet's (CyberOwl7/Ultraviolet).

## Decisions
- Fast engine crash: libtorrent4j builds OpenSSL `no-threads`; our build (`scripts/build-libtorrent4j.sh` →
  `jniLibs`, LT4J_TAG checked) fixes it. Now the default; a native exit whose tombstone names libtorrent4j (or has
  none) after `fast_disk_checked_at` sets `fast_disk_fallback_at` → POSIX until turned on again (NagareApp).
- Zeros on 0.1.11: preloads put blocks in libtorrent's part file (EOF on export); they now skip pieces, not files.
- Loading: `PieceHold` puts the swarm on what the player waits for (start-up, jumps, 1 s stalls) ≈ Stremio's
  critical pieces + hot-swap; start-up deadlines only on first piece + end; deadline window ~2 s of rate; resume
  guess −2/+6 MB. Player buffer: a quarter of the heap (256 MB → OOM).
- UI (owner asked, ported from UV's HomeScreen/NavMotion): one HomeRoute; tabs in a floating icon pill (bottom or
  top), each tab's pages in the header pill (Activity: Now/History; Library: lists; >3 pages icons-only, scrolls),
  swipe halves (`SwipeZones`, swap option), bars hide on scroll. Card slides, no fades; show pages from the bottom,
  `PullToDismiss`, no back arrow. Default tab setting.
- History: `watch_events` (Room v2, AutoMigration 1→2) recorded by LibraryRepository (counted at threshold, marked,
  season finished, list changes) and PlayerViewModel (started once per 30 min, ended); AniList's ListActivity via
  `listActivities`; `HistoryCompare` tags (On/Not on AniList, Kept local, Not in Nagare, Rewatch), 24 h window.
- Selection: long press on posters/rows (`LocalAnimeSelection`), `ShowActionCard` (also a show page's ⋮) with an
  "Also update AniList" switch: `sync=false` skips the pending-sync queue (a later pull may undo it). Hide/ignore/
  remind are DataStore id sets (`ShowFlags`); remind feeds release alerts, ignore mutes and leaves Activity.
- Episode marks are staged until Save (tap/swipe; hold = up to here). Blurred bars: 96×54 PixelCopy/s, blur on 12+.

## Untested and open
- None of the UI on a phone: gestures (pull-down vs list scroll, swipe halves vs rails), card slides with
  predictive back, the blurred fill (PlayerView transparent; shutter too), History against real AniList data.
- Not done: hidden shows still appear in Discover's "See all" grids (BrowseScreen); no setting for instant marks.
- `core:torrent` tests flaky on desktop (one SIGSEGV, one failure in 3 runs): likely upstream's desktop lib
  (same OpenSSL) under the threaded-engine test. `preloadInActive` still uses the part file; stats hide file errors.
