# Completing an episode only once its ending has started

- `ProgressRules.completionShare` is the share of an episode that counts as watched: the threshold, or where the first ending
  in the second half starts when that's later. `PlayerViewModel` uses it for the notice and passes it to `savePlayback`.
- Until the chapters and AniSkip have answered (90 s at most), only the whole episode counts: otherwise one resumed past the
  threshold would complete before its ending is found.
- With skipping set to Off, AniSkip still isn't asked, so only the file's chapters tell.
- The share isn't stored. A rewatch left between the threshold and the ending therefore starts over when it's opened again
  (the first time through goes by the row's `watched` instead).
