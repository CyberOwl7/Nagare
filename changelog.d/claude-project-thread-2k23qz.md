### Fixed

- A subtitle already on screen where you resume, seek to or recover from an error now shows at once (MKV files);
  before, it only showed after skipping back past its start.
- Subtitles are drawn again after seeking while paused, and after turning the screen back on while paused.
- Seeking in an MKV lands on a video keyframe even when the file also indexes its subtitles, so the picture doesn't have
  to wait for the next one.
