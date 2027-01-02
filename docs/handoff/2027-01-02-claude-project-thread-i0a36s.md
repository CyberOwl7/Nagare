# Simplification and optimization pass (2027-01-02)

Owner asked for a full pass; this is its simplify and speed part (GUI, security and bugs have threads of their own).

- **APK:** 35.4 to 27.1 MB (arm64). `libtorrent4j.so` and `libass.so` carried full symbol tables, for crash reports; they're now
  compressed the way Android's own libraries do it (`scripts/strip-native.sh`). The committed libraries weren't rebuilt: all
  they load into memory is byte for byte the same, on all four ABIs. **Not tried:** a native crash on a phone, to see that its
  report still names the functions.
- **Player:** the prompts at the bottom (skip, next, refresher) composed again four times a second through a whole video, also
  with nothing to show. Now only when they change (`PromptCues`; the test counts).
- **Cache trimming** read each torrent's mark file again at every comparison while sorting; once per folder now.
- **Removed** what nothing used, found with R8's `-printusage`: `HistoryRepository.clear`, `ProgressDao.deleteForAnime`,
  `SeasonChain.seasonNumber`, `PlayerActions.skip`.
- **Looked at and left:** the black bars' blur (packing its colours into one pass is only 10 to 15 % faster, of about 0.25 ms a
  frame on a desktop); queries, feeds, lists, streams and sync, which earlier passes tuned. `TorrentEngine` and
  `PlayerActivity` (about 1,800 lines each) could be split, but not while other branches change them.
