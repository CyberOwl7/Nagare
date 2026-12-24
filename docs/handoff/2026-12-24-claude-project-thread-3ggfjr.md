# 2026-12-24 claude/project-thread-3ggfjr

Owner asked for a high-effort check of the core components' security and of anything that could wipe or corrupt data
without a way back. Covered the app, its native libraries and the scripts that run on the PC, up to `0de91f5` (0.7.27), and
the open source-setup branch (`claude/project-thread-62ni7r`, `d5874c0`: nothing to fix). The data-loss, streaming
server and torrent fixes have tests that failed before them. The lasting rules are in `docs/HANDOFF.md` under "AniList and sync" and "Gotchas".

- **Sync, restores, logins:** see the rules there. `FileBackups` has a third, weekly copy; `DatabaseBackups` keeps three more
  from before a list replaced the library, used by the automatic repair only when nothing else can be read.
- **A restore keeps the older automatic copies** (it used to delete all of them), so going back to the wrong one isn't final.
- **`libass.so`:** `scripts/build-libass.sh`. The x86_64 build was linked into a static Android program and run on Linux: it
  draws text with an embedded font, hinted and not. The libraries themselves haven't run on a phone.
- **Next episode of a batch** (older bug, 5 of 54 runs on `0de91f5`, 0 of 108 now): see `TorrentEngine.wantFiles`. It showed up as
  torrent tests that failed now and then, a different one each time.
- **`LocalStreamServer`** takes 64 connections at once and 64 headers a request; more are closed.

To try on a phone: styled subtitles (with fonts embedded in the video), Automatic copies and the restart after it, a backup
to Google Drive (it's read back now), and an AniList sync.

Left as is:
- An edit made offline wins over a newer one from another device: that's how the outbox works, and the loss is one show's
  progress or status.
- OpenSSL 3.5.11 (22 December) fixes two low-severity crashes that take a trusted certificate made for it, or WebTorrent,
  which Nagare filters out. Take it with the next rebuild of libtorrent4j.
- Downloaded episodes are in the cache folder, which Android may clear when storage runs out; they can be fetched again.
- Backups leave out each show's audio and subtitle choices.
