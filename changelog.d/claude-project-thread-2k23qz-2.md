### Fixed

- Skipping a little back or forward keeps every subtitle on screen when lines overlap, for SRT, WebVTT and the Static ASS
  renderer; before, only the latest one came back. Subtitles with a delay set are kept the same way.
