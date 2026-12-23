# 2026-12-23 claude/project-thread-62ni7r

Neutral source setup step (the owner first asked for Torrentio as a default, then settled on this): no addon is named or
linked in the app. Keep it that way in anything added here.

- `SourceSetupScreen` (`SourceSetupRoute`) opens over Home on a launch with no installed stream source, until it was
  closed once (`SettingsRepository.sourceSetupSeen`, written when the page's ViewModel is cleared, so Back and pulling
  down count). `AppViewModel.offerSourceSetup` decides; MainActivity skips it when a link or notification opened
  something, and the next launch shows it. People who already have a source never see it.
- `Addon.providesAnime`: streams, for a type and id prefix `StreamQueryPlanner` asks with. `hasStreamSource` and
  Activity's card use it, so a subtitles-only or incompatible addon no longer counts as a source. Change it together with
  the planner.
- `SourceList` is the exported file (JSON: links, order, switches, what each manifest said). Import checks every link
  and still adds one that doesn't answer. It holds debrid keys, as backups do; both places say so.
- "Checks that it works" means the manifest loads and is compatible. It doesn't ask for a stream.

Not tried on a phone: the file pickers (save, import), and the notification permission dialog over the page on a first launch.
