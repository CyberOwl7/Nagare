# 2027-01-02 claude/project-thread-mpihz1

Security pass over the whole app, mostly what changed since the last one (e8bfc74, PR 107) up to 8a4b2fb.

- **Updates** (`UpdateInstaller`): Android checks the signing key only against an installed app of the same package name. An APK
  with another name, put on the release page by someone else, would have been offered as "Nagare X" and installed beside it.
  The package name is checked before the installer opens; the key stays Android's to check. Without GitHub's SHA-256 nothing is
  downloaded (it has given one for every upload since mid-2025); the browser is offered instead.
- **Subtitles** (`SubtitleText`): its patterns took time with the square of a run's length: 25 s for 40 KB of "{" on a desktop, and files
  may be 4 MB. Anyone who makes a release decides what's in them. A regex can't be cancelled and the search holds the
  `unpacking` lock, so one such file ended the feature until a restart. Keep new patterns there bounded.
- **Workflows:** pinned to commits, and CI can only read. Actions is still disabled.
- **Checked, nothing to change:** the 48 libraries against OSV (none affected); FFmpeg, libass and FreeType are the newest releases.
  libass has fixes after 0.17.5 that need a failed allocation or a feature toggled by the app, neither of which a file controls:
  take the next release when it's out. Exported parts of the manifest, intents, `stremio://` links (only fill in the field), the
  stream server, backups, the AniList login, debug log redaction and the code since PR 107 are fine as they are.
- Left: an addon's request headers also go to wherever its link redirects, as in Stremio; some hosts need them there.
- Not tried on a phone: an update from the app.
