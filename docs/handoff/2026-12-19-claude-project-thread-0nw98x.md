# 2026-12-19 claude/project-thread-0nw98x

Security and crash check of the whole app (owner asked for "a security and crash check"). core:sources' tests ran in the
cloud with kotlinc (27 pass, 2 new). Nothing here has run on a device.

Fixed:
- `core/net/Http.kt`: `getString` reads at most `MAX_BODY_BYTES` (16 MB) via `Response.limitedString`. OOM is an
  Error, so `attempt {}` didn't catch it. AniList, TMDB, AniSkip and GitHub still use `body.string()` (trusted hosts).
- `StremioAddonClient.parseStream`: `url` streams must be http(s); Media3's DefaultDataSource opens file:// and
  content:// too.
- `TorrentEngine.scope` has a `CoroutineExceptionHandler` (DebugLog). `removeTorrent` in Teardown and the preload's
  `finally` call libtorrent unguarded; an invalid handle or a full disk there used to crash the process.
- `ChapterReader`: a 200 answer to a ranged read past offset 0 now gives no chapters instead of `skip(offset)`.

Checked and fine (no change): AniList redirect needs a login started in-app (30 min window); widget/notification
episode starts need the install token; LocalStreamServer is 127.0.0.1 with 128-bit tokens; backup restore checks names,
sizes and checksums; cleartext stays allowed on purpose (LAN addons); secure prefs excluded from backups.

Left as is (low): the exported `PlaybackService` accepts any MediaController (normal for media apps); the AniList login
WebView can follow links off anilist.co; `MkvChapters` can compute a negative seek offset from a corrupt SeekHead (the
range read then fails and is caught).
