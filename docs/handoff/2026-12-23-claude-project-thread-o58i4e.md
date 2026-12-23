# 2026-12-23 claude/project-thread-o58i4e

Updating the bundled OpenSSL and FFmpeg (owner: "Fix the open issues").

- **OpenSSL:** the newest 3.5 is 3.5.10 (2026-12-01); 3.5.11 isn't out, HANDOFF.md had that wrong. The build script takes
  OpenSSL and Boost from their GitHub releases, checked by SHA-256. It used to reuse a cached OpenSSL build of any version.
- **FFmpeg doesn't need a newer Media3.** Only `libffmpegJNI.so` is replaced, built from Media3 1.8.0's glue code; the
  Java side stays Jellyfin's. The app's own native libraries win over a dependency's, as with `libass.so`.
- **Crash in Media3's glue code** (still in Media3 1.11.1): the resampler is set up for the first frame's channels only.
  Valid AC-3 that goes from 5.1 to stereo, or damaged audio, kills the app (SIGSEGV).
  `scripts/ffmpeg-decoder/ffmpeg_jni.patch` makes it follow the stream and mix to the channels it started with.

Tested on Linux x86_64 with the glue code called from Java (gcc builds, no Android):
- 10 samples (AAC, AC-3, E-AC-3, DTS, TrueHD, MLP, FLAC, ALAC, mu-law), 16-bit and float: first pass identical to
  FFmpeg 6.0. After a seek AC-3 and E-AC-3 differ briefly, since 8.1 clears what was left of the old position.
  MP3 and A-law weren't tried with sound.
- 5.1 → stereo → 5.1 and randomly damaged audio: the old library crashes, the new one doesn't (AddressSanitizer too, on
  the glue code only).
- libtorrent4j v2.1.0-39 with threaded OpenSSL 3.5.10 passes all 30 torrent integration tests, and the threaded disk
  engine's one 8 of 8 times.
- `build-ffmpeg-decoder.sh` ran through with a stand-in for the NDK (host gcc, x86_64). Neither script has run with
  the real NDK since these changes.
