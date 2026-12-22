# 2026-12-21 claude/project-thread-otquhk

Owner asked for a simplify and code review; it covers PRs 81-86.

- `CatchUpMatroskaExtractor` gives up going back for subtitles after `CatchUpRequests.MAX_WAIT_MS` (5 s) or on a parse
  error. A blocked read can't be timed out from the extractor, so for torrents the player marks those requests with
  `LocalStreamServer.MAX_WAIT_HEADER`, and the server cuts the response short. Direct links still have only the HTTP
  read timeout (120 s) for a read that hangs.
- `CatchUpRequests.wanted` is false with subtitles off or an external file picked. Turning the video's subtitles on
  mid-line then shows that line only if it was loaded; accepted, as every seek used to pay for it.
- `AniListClient`: a combined query that ends in a 5xx or a timeout falls back to separate ones for that call only; a
  4xx (except 401, 403, 429) still does for the rest of the run. Background reads are shared only with each other or
  with a foreground one already on its way, and at most 2 are sent at once (OkHttp allows 5 per host).
- `ScheduleScreen`: one `Airings` type and loader for past and all-shows airings.
- Left as is: "All shows" still fetches its pages one after another (aliasing them in one query needs a live check of
  AniList's complexity limit); `SubtitleLines` still passes a line's duration from the parser to the track output.
