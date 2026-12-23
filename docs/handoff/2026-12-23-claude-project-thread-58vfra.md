# 2026-12-23 claude/project-thread-58vfra

Owner asked for a code, function, stability and performance check at extra effort. It read the whole app again, with
PR 95 (qlraxy) as the part nobody had reviewed. Built on qlraxy.

- `LibraryRepository.mark(anime, marks, sync)` replaces `markWatched`/`markUnwatched`: all the marks of one Save in one
  go, finished even when the page closes. The list rules are `ProgressRules.afterMarks` and `withProgress`.
- `SettingsViewModel.refreshCacheSize()` runs on every start of a Settings page: each page has its own view model.
- `TitleQuery.editDistance(a, b, max)` stops counting past `max`. Scores are the same (400,000 random pairs compared).
- `AmbientBackdrop` copies nothing while the picture leaves no bar (`fillsAxis`).
- The browser login and the update check on start run in the app's scope, so a rotation doesn't stop them.
- The torrent tests' SIGSEGV on Linux came from libtorrent putting its own handler in place of the JVM's, which needs
  that signal for its null checks. `core/torrent/build.gradle.kts` now preloads the JDK's libjsig, which keeps both.
  Android chains handlers by itself, so the app isn't affected. That is likely also why libtorrent and Robolectric
  can't share a test JVM. The threaded disk engine's zeros (HANDOFF, "Possibly flaky") didn't come back in 12 runs.
- Measured on a desktop JVM, so only good for comparing: database queries on 1,500 shows and 17,000 episodes under 3 ms
  each, the activity feed 1 ms, 600 streams parsed in 19 ms, a search of 1,500 shows 8 to 23 ms (was 14 to 36).
- Left as is: the torrent session stays up while idle; there's no baseline profile; `pending_sync` has one row a show
  (see 7tbi72).
- Not tried on a phone.
