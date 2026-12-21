# 2026-12-21 claude/project-thread-2k23qz

Owner asked: subtitles must not be interrupted or skipped at any point, e.g. a line already on screen when resuming.

- Cause: an MKV stores a line once, at its start. Loading starts at the last keyframe, so a line that began before it was
  never read. `MkvSubtitleCatchUp.kt`: after a seek, `CatchUpMatroskaExtractor` first fetches just the subtitle blocks
  still showing, found through the index (mkvmerge and ffmpeg list each line with its duration), then goes on at the
  keyframe. At most 8 requests. Files without subtitles in the index: up to 6 s / 8 MB before the keyframe are read,
  dropping video and audio. A positive subtitle delay widens what's fetched.
- `IndexedMatroskaExtractor` gives Media3 only the video's index entries for seeking: 1.8.0 mixes in every track's.
- `AssClockRenderer` draws after each position reset and every tick while the position stands still (ass-media drew every
  third change only).
- Relies on Media3 1.8.0's `MatroskaExtractor` hooks; check again when Media3 is upgraded.
- Overlapping lines after a seek within the buffer (second PR): Media3's sample queue reads on from the last line started, so
  earlier ones still showing were lost for subtitles Media3 draws. `SubtitleLines` remembers what's loaded per track
  (parser wrapper for files of their own, `recording` output for MKV tracks) and `CatchUpStream`, put around the text
  renderer's stream by `DelayedTextRenderer`, gives those first and drops the queue's copies. libass modes don't need it.
- Not covered: Media3 1.8 can't read zlib-compressed subtitle tracks at all.
- Test file `app/src/test/resources/player/subtitles.mkv` is ffmpeg-made. **Untested on a device.**
