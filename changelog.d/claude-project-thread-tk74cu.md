### Changed
- The AniList login page inside Nagare shows AniList's own site only; links to other sites open in your browser.
- Logging out of AniList also clears everything the login page stored.
- The debug log and crash reports are shared without keys and logins: addresses in them are cut to the site's name.
- Settings says to keep a backup file to yourself, as addon addresses in it can have your debrid key in them.

### Fixed
- Security: another app on the phone could make Nagare open any of its screens and start an episode.
- Security: another app on the phone could see what's playing and control the player.
- Security: a crafted subtitle file could write past the subtitle renderer's memory (libass updated to 0.17.5, for CVE-2026-61627).
- Security: a login link from outside Nagare is only accepted after a login was started with "Use the browser" or "Get a token".
- Security: Android's own backup no longer includes the AniList website's login cookies, the debug log or crash reports.
- Security: Nagare no longer connects to browser peers (WebTorrent), whose encryption library has a known hole (CVE-2026-84782).
- Security: the keyboard no longer learns an AniList token typed or pasted into the login field.
