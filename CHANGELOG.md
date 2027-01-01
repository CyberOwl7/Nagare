# Changelog

All notable changes to Nagare. Entries are collected from `changelog.d/` fragments at release time
(`Publish release`, i.e. `scripts/run.ps1 publish`); don't edit this file on a branch.

## 0.7.33 - 2027-01-01

### Changed
- Settings → Playback → "Prefer faithful translations" says that it looks up the episodes you play on an outside service, which sees your IP address.

### Fixed
- A download you asked for that was cut off half-way (Wi-Fi lost, Nagare closed) could be deleted by the episode cache limit before it went on, so a file bigger than the limit started over each time.
- With more than three downloads queued, ones that nobody shares kept trying forever instead of giving up after a few tries.
- Starting Nagare no longer clears away a finished download whose list of pieces got lost.

## 0.7.32 - 2026-12-31

### Added
- "Skip opening" for episodes whose opening isn't marked in the video or on AniSkip: tap it as the opening starts and it jumps 1:25 ahead, with Undo. It only shows together with the player's controls, in the first six minutes, and not with skipping set to Off.
- Downloaded episodes play straight from disk without looking for streams first, so they start at once and also play offline, or on mobile data with torrents set to Wi-Fi only.
- Deleting one downloaded episode of a season torrent leaves the season's other episodes alone.

### Changed
- The player's controls appear and disappear much faster. A tap hides them at once instead of waiting to see whether a second one comes, showing them waits less, the fades are shorter, and untouched they go after 3 seconds instead of 4.
- Schedule: today loads and shows first. With "All shows" on, the coming days fill in after it instead of everything
  waiting for the whole week, and if they fail to load, today stays and they can be tried again.
- Episodes you download yourself stay until you delete them. They no longer count towards the episode cache limit, which still covers automatic downloads and what streaming keeps; what isn't a download goes first.
- Three episodes download at a time instead of a whole season at once, so the first ones are ready sooner.
- Downloads moved out of the folder Android empties when storage runs low. What's already on the phone moves along.
- Refreshing the stream sources asks them all at once, so one that doesn't answer no longer holds up the others.

### Fixed
- On phones with a camera cut-out, the play and seek buttons, messages and loading screen were off the middle of the picture
- The buffering spinner and the unlock button are now exactly in the middle, and a torrent's buffering numbers no longer cover the seek buttons
- Schedule: it no longer says "Nothing airs today" while it is still checking what aired earlier today.
- Schedule: with "All shows" on, shows airing at exactly midnight today were left out.
- Downloading a long season deleted its earlier episodes once it was past the cache limit.
- Several downloads together could fill the storage, as each checked the free space without counting the others.
- A download interrupted by Nagare being closed fetched again what it already had.
- Opening a kept episode of a season torrent could re-check the whole torrent first.
- Half-fetched episodes counted at their full size towards the cache limit and in "Episodes on disk".
- Streams left behind by a crash stayed on disk; they're deleted after a day.
- A long direct (debrid) stream could fill the storage; its oldest part now makes room.
- Rewatching: an episode left shortly before its ending keeps its place and stays in Continue watching, instead of starting over.
- An episode opened again in its last seconds goes on a little earlier, so that it's marked as watched at its end.
- A video too short to be the episode goes on where it was after a lost connection, instead of from its start.
- "Prefer faithful translations" no longer replaces subtitles in other languages when no subtitle language is set, nor picks another language's track with honorifics.
- A faithful translation timed for the TV broadcast is no longer taken as fitting a Blu-ray whose file name doesn't say it is one.
- Searching for a faithful translation again after part of the search failed looks everywhere again, instead of repeating the incomplete answer.
- Torrents: other devices on your home network that have the same torrent are now found on phones that ignore their
  announcements to save battery.
- Torrents: after moving to another network (from mobile data to Wi-Fi, for example), finding peers works on the new one
  without restarting the app.

## 0.7.31 - 2026-12-27

### Added
- When you start an episode 12 hours or more after watching the one before, the player offers a refresher: about two minutes of scenes from all through that episode, without its opening and ending, and how it ended. Then your episode starts. It doesn't change what counts as watched. Settings → Playback → "Offer a refresher of the previous episode" sets the time, or turns it off.

## 0.7.30 - 2026-12-27

### Changed
- An episode with a known ending or credits (from its chapters or AniSkip) no longer counts as watched before they start,
  even past the "Count as watched after" percentage. Without one, the percentage alone decides, as before.
- An episode left past that percentage but before its ending goes on where it was, instead of from the start.

## 0.7.29 - 2026-12-26

### Changed
- "Find a more faithful translation" also looks through whole-season releases, where most fansub Blu-rays are, and says why when it finds nothing better

### Fixed
- "Find a more faithful translation" saw no subtitles in recent episodes' releases, and passed over fan subtitles whose file doesn't name their language

## 0.7.28 - 2026-12-26

### Added
- The player says "Episode 6 completed" for a moment when an episode passes the point where it counts as watched, and the
  seek bar changes colour from then on (green, or gold with a green theme).
- Audio & subtitles → "Find a more faithful translation" replaces an episode's English subtitles with ones that keep closer
  to the Japanese. It reads the subtitles of the episode's other releases, fansubs included (from AnimeTosho), and those of
  your addons, takes one that keeps honorifics where the current one drops them, and fits its timing to your file. Other fan
  translations are listed to try.
- Settings → Playback → "Prefer faithful translations" does this by itself for every episode. It's off until you turn it on.

### Changed
- An episode counts as started only after it has played for 5 seconds. Until then its place, the History and the list stay
  as they were.
- Subtitle tracks that releases tag as the version with honorifics are named so, not "Middle English".

### Fixed
- A broken or wrong file, or a debrid service's short "being downloaded" clip, no longer counts as a watched episode when it
  ends (nor on AniList), and no longer starts the next one. The player says the file is too short and offers the other
  streams. Short means under a quarter of the show's episode length, so shows with episodes of a few minutes still count.
- Shows that a sync kept because many went missing from AniList at once are no longer removed by the sync after importing someone's list
- A show page's season list no longer loses a season that's still airing, and those after it, when AniList can't be reached
- Show pages and episode lists loaded while the phone's clock was ahead are loaded again instead of staying as they were until that date

## 0.7.27 - 2026-12-25

### Added
- Settings → Backup and history → Automatic copies: go back to one of the copies Nagare keeps of the library, history and addons. There's now also one that's up to a week old or more, and one from before a list replaced the library.
- Settings → About → Licences shows the licences of Nagare and of the software in it.
- About names Nagare's copyright holder and its licence: the GNU GPL, version 3 or later.
- A first launch without a stream source opens "Set up streams": it says that nothing plays until you find and add a compatible Stremio addon, checks the link you paste, and can be skipped. The "Add source" buttons on Activity and show pages open it too.
- Settings → Streams → Stremio addons can save your sources to a file and import them on another phone or after a reinstall.

### Changed
- "Replace my library" with someone's AniList list asks first, and says when it also removes shows from your AniList account.
- "Backup saved" is only said once the file was read back and is whole. A backup that fails to be made no longer overwrites the file it was to replace.
- Google's backup of Nagare leaves out torrent data it can fetch again: past 25 MB, Google would stop backing up anything.
- Nyaa's tracker is no longer among the public trackers added to every torrent. A torrent that names it itself still uses it.
- Adding an addon says whether episodes can come from it, or that it only has subtitles or isn't compatible with anime in Nagare. Until one can, Activity and show pages keep saying that episodes can't play yet.
- Pasting an addon's setup page instead of its link says so.
- Discover opens with the rows it showed last time, also offline, and swaps in the new ones when AniList answers.
- Show pages open with the related shows, recommendations and seasons they had last time, also offline. Going back to a show with several seasons takes one AniList request instead of one per season.
- Episode titles and pictures already on the device show at once while newer ones load.
- Playing an episode no longer waits for a show's episode list to be renewed when the one on the device already knows the episode, nor for slow addons once the stream it would pick (the one played last, or the same release as the episode before) is listed.
- Debrid and other direct links start and seek sooner: the player goes straight to the file instead of through the addon's link each time.
- From half-way through an episode, the start of the next one is fetched ahead for cached debrid links too (unmetered networks, Preload setting on).
- The bundled audio decoder is now FFmpeg 8.1.4 (was 6.0) and the torrent engine's encryption library OpenSSL 3.5.10 (was 3.5.5), with their security fixes.

### Fixed
- Restoring a backup could be undone by the next AniList sync: shows that weren't on AniList any more were removed again. A restored library is now merged with AniList.
- An AniList answer with parts missing, or shows in it that Nagare can't read, no longer removes those shows from the library.
- When a large part of your AniList list is gone at once, Nagare keeps the shows and tells you, instead of removing them all.
- Logging in on a new phone, with a library that Android brought over from the old one, no longer removes shows from it.
- A backup that Nagare couldn't start with is refused. Restored, it would have closed Nagare at every start.
- Watching while the phone's clock was set ahead no longer keeps later progress of that episode from being saved.
- Opening the next episode of a batch right after closing one no longer fails or plays nothing now and then, when some of it had been fetched already.
- Security: the subtitle library is now built with FreeType 2.15.0. The one before could be made to write past its memory by a crafted font inside a video.
- Security: another app on the phone could fill Nagare's memory through its local streaming server.
- A debrid service's "being downloaded" clip is no longer kept and played again in place of the episode once that is ready.
- When the episode info service is down, show pages and stream searches no longer wait for it each time.
- Audio that switches between surround and stereo partway through, or that is damaged, no longer closes the app when the FFmpeg decoder plays it.

## 0.7.25 - 2026-12-23

### Added
- Automatic copies of everything Nagare keeps: library, progress, history, addons, settings, network profiles, the AniList login, player choices per show and the list of downloads. If something gets damaged, Nagare goes back to the newest good copy by itself and says so.
- The show page has a Retry button when it couldn't be loaded.
- Settings search finds "Fill black bars", "Count as watched after", "Fewest seeders" and "Media notification".
- Shows with more than 60 episodes have buttons for each fifty, opened at the one you're up to.
- "Read more" on a show's long description, and its genres open what else there is of them.
- The stream list can be narrowed to one quality when it's long.
- Downloads are one tap away, at the top of the Library.

### Changed
- Saving many episode marks at once is instant, and sends AniList one change instead of one per episode.
- Searching the shows on your phone is faster, most of all with a typo in the search.
- The blurred fill behind the video rests while the picture covers the whole screen, which saves battery.
- Downloads and the player's title bar show a movie's name on one line and "Movie" on the next, like episodes.
- The card for saving staged episode marks explains what its AniList switch does.
- With sound playing in the background, the next episode starts there too, instead of waiting for the app to be opened.
- Playing an episode pauses other apps' music, and calls or unplugged headphones pause the episode.
- When the next episode can't be started, a message says so over the one still playing, instead of an error in its place.
- Setting a completed show to Rewatching starts its progress over.
- Nagare's own code is compiled when the app is installed, for smoother first starts and scrolling.
- Lists redraw only the shows that changed, and scroll with less work.
- The player does less work while the controls are up, and nothing on its picture while only the sound plays in the background.
- Library: each list has a heading with its name and how many shows it holds, with sorting and AniList sync beside it.
  All six lists fit the header on small phones. "New" badges only show on lists you're watching.
- History: one list instead of two that scrolled apart. With "Both", each day has Nagare's side next to AniList's, and
  the sync button sits next to the view it updates. The numbers on top line up.
- Show page: the buttons form two even rows, the play button says how much is left on a second line, and the episode
  counter moved next to the "Episodes" heading, which says how many are out. Movies show their title and length instead
  of an episode number, and a started episode shows what's left instead of its whole length.
- Show page and long-press menus: "More actions" opens the same sheet as everywhere else.
- Schedule and Downloads use the same rows as History, with covers. The schedule's times line up at any text size.
- Discover: rows that don't scroll sideways show two full lines of posters, and loading pages show a full grid of
  placeholders. The banner no longer fills a tablet's screen.
- Settings: options with many values open a list instead of a wall of chips, sliders show their value while you drag,
  and the colour swatches form an even grid.
- Stream sources: adding a source and your sources are separate cards, and removing one asks first.
- Dates close to today leave the year out ("Dec 29"), and dates more than a week away say the weekday ("Tue, Dec 29").
- Upcoming episodes show the episode and the full airing time under each other, so the time is no longer cut off.
- Settings opens on a short list of pages, each with its own icon and a line on what it's set to, instead of one long page. The search goes straight to a setting on its page.
- The Library's lists are named, with how many shows each holds, under a header with the title, sync, downloads and search.
- Activity shows the episode to continue on a large card, and uses two columns on a tablet.
- Discover's trending row skips the shows already on the banners above it.
- In the player, sources show their quality, release group and seeders before the file's name, and "More" is a grid that fits without scrolling.
- The player's buttons are larger on a tablet, and a long title takes two lines when the phone is upright.
- Empty lists and failed loads say what happened and offer the next step.
- Sliders are a plain line with a knob, with the value next to their name.
- Scores look the same everywhere: ★ 8.6.
- The AniList login page inside Nagare shows AniList's own site only; links to other sites open in your browser.
- Logging out of AniList also clears everything the login page stored.
- The debug log and crash reports are shared without keys and logins: addresses in them are cut to the site's name.
- Settings says to keep a backup file to yourself, as addon addresses in it can have your debrid key in them.

### Fixed
- Security: a link on AniList's site, tapped while logging in inside Nagare, can no longer log you into someone else's account.
- Leaving a show's page right after saving many episode marks no longer loses some of them.
- Settings shows the space used as it is now after a cache is cleared or shrinks.
- Turning the phone during an AniList login from the browser no longer makes it fail.
- With side swipes off, Discover's banners keep turning after a dot is tapped.
- A show listed twice under "More like this" no longer crashes its page.
- Nagare lets go of old stream lists and show details instead of keeping them until it closes.
- A long show you're caught up with opens at its newest episodes, with the next one to air under them, instead of at episode 1.
- Pages of shows with hundreds of watched episodes no longer stutter when something on them changes.
- A show removed, brought back by importing a list and removed again before a sync no longer returns from AniList.
- The debug log and crash reports are also shared without UDP tracker keys and without any cookie, not only the first.
- Playing an episode from a torrent that also has movies or OVAs no longer picks "Movie 2" or "OVA 2" for episode 2.
- A score or status set before the first sync, or waiting in a restored backup, is kept when AniList has the same progress but an older change.
- Chinese dates close to today no longer start with a stray 年, and more languages leave the year out.
- Episode titles and pictures still load when Kitsu can't be reached but AniZip can.
- A passing Android Keystore failure no longer throws away the stored login's key.
- Skipping to another episode of the same torrent and leaving before it starts stops the download made ahead.
- Streams looked up while an addon or a stream setting changes are no longer kept from before the change.
- "1 change waiting" instead of "1 changes waiting", and Settings search finds "Stremio addons".
- A damaged settings file no longer keeps Nagare from opening, and a damaged database is no longer deleted.
- Restoring an old backup no longer sends the AniList changes that were waiting in it over newer ones.
- Changes saved without AniList ("only here") are no longer undone by the next sync.
- An incomplete answer from AniList no longer empties the library.
- Playing an episode right after its batch torrent was dropped (e.g. a cancelled preload) no longer fails with "Torrent metadata missing".
- Going to the next episode of the same batch no longer throws away what was already preloaded of the torrent.
- Opening another show at the same episode number no longer resumes at the previous show's position.
- Auto-play no longer picks a torrent nobody seeds only because the episode before came from the same release.
- Changing stream settings or addons takes effect at once, not after up to 10 minutes.
- Episodes are recognised in more file names of batch torrents ("Show 05.mkv", "05 - Title.mkv").
- A restore interrupted half way (phone off, app killed) carries on at the next start, without losing data.
- Muting a show's alerts also stops its "before it airs" reminders.
- A download that finds no torrent says so instead of ending silently.
- Discover: a genre with no shows, or one that couldn't be loaded, no longer shimmers forever.
- A show whose ids couldn't be looked up because Kitsu was down is asked for again soon.
- Refreshing addons no longer brings back one that was removed meanwhile.
- Debug mode: a full disk ends the log instead of crashing the app.
- Large text and small phones: titles, buttons, times, statistics and the rating stars no longer wrap mid-word, get cut
  off or squeeze each other. Thumbnails shrink to leave room for the text.
- The header's page names no longer vanish while swiping between pages.
- Player: on a narrow screen the episode number has moved to the second line, so a long title no longer pushes it out.
- Settings: a slider's value updates while dragging, not only after letting go.
- Reminder notifications say "airs tomorrow 18:00" instead of "airs Tomorrow 18:00".
- Security: another app on the phone could see what's playing and control the player.
- Security: a crafted subtitle file could write past the subtitle renderer's memory (libass updated to 0.17.5, for CVE-2026-61627).
- Security: a login link from outside Nagare is only accepted after a login was started with "Use the browser" or "Get a token".
- Security: Android's own backup no longer includes the AniList website's login cookies, the debug log or crash reports.
- Security: Nagare no longer connects to browser peers (WebTorrent), whose encryption library has a known hole (CVE-2026-84782).
- Security: the keyboard no longer learns an AniList token typed or pasted into the login field.
- The "Next episode" prompt shows again after "Skip ending" when the ending runs to the end of the video.
- Light mode: smooth streams have their own teal badge instead of a pink one that looked like "Last used".
- A list change still waiting to be sent to AniList is now sent even when you change the same show again with AniList switched off.
- A show removed, added back and removed again while offline no longer comes back from AniList.

## 0.7.24 - 2026-12-22

### Added
- Player: swipe the "Skip opening/ending" prompt sideways to put it away for that part of the episode. The "Next episode"
  prompt near the end can be swiped away too, and doesn't pop up over an ending you chose to watch.

### Changed
- Schedule: scrolling back to earlier days no longer moves the page when they load. What's on screen stays where it
  is, and the earlier days are there to scroll on to.
- Player: double tapping the left or right side seeks 5 s instead of 10. Settings → Player gestures still offers 10 s.
- Player: a cleaner look. The top bar keeps subtitles, save frame and lock, with everything else under ⋮; the seek bar
  is slimmer and split where chapters start; prompts and pop-ups share one dark style.
- A cleaner look throughout: tighter text, one accent colour instead of pink next to purple, quieter headings, and
  flatter floating bars. What scrolls under the bars fades out, and the header's buttons no longer sit in a box.
- Settings, AniList and Networks group their options on cards, one per section.
- Show page: score, airing status and studio on one plain line, the episode counter in its own pill, and one tick per
  watched episode instead of two.
- The floating "Continue watching" bar shows just the show and where you left off.
- Stream list: seeders are written out, and streams that should play smoothly are marked in their own colour.

### Fixed
- Skipping a little back or forward keeps every subtitle on screen when lines overlap, for SRT, WebVTT and the Static ASS
  renderer; before, only the latest one came back. Subtitles with a delay set are kept the same way.
- A subtitle already on screen where you resume, seek to or recover from an error now shows at once (MKV files);
  before, it only showed after skipping back past its start.
- Subtitles are drawn again after seeking while paused, and after turning the screen back on while paused.
- Seeking in an MKV lands on a video keyframe even when the file also indexes its subtitles, so the picture doesn't have
  to wait for the next one.
- Player: the time bubble shown while dragging the seek bar no longer runs off the right edge.
- Resuming or seeking in an MKV no longer hangs for minutes, or fails, when the data of an earlier subtitle doesn't
  arrive: playback goes on without that line after about 5 seconds.
- Seeking with subtitles off, or with a subtitle file of your own, no longer loads the video's earlier subtitles first.
- Loading another subtitle file or episode can't show a line left over from the one before.
- Schedule, All shows: no crash when AniList lists the same episode twice, and "Earlier · last N days" says how many
  days it really has.
- Discover loads row by row when AniList can't finish everything in one request, instead of showing an error.
- Pulling to refresh, searching and opening a show no longer wait behind the same or other background refreshes.
- Addons whose answers start with a byte order mark work again.
- A torrent whose removal fails no longer counts as in use until the app restarts, so its files can be cleared.

## 0.7.23 - 2026-12-20

### Added
- Schedule: an "All shows" chip in the top bar lists every airing show for the coming week, not only the ones on your lists (shows on your lists are marked and keep their alert bells). The choice is remembered.
- Schedule: a "Go to today" button in the top bar.

### Fixed
- The page bars (tabs at the bottom or top, and the pages in the header) highlight the page that's actually shown again; the highlight stuck on the first entry.
- Schedule: stays on today while what aired earlier today loads, instead of pushing today's first airings out of view.

## 0.7.22 - 2026-12-19

### Fixed
- An addon or address that answers with something huge (a video instead of JSON) is refused instead of running the app out of memory.
- Addon stream links that aren't web addresses (file://, content://) are skipped, so an addon can't point the player at Nagare's own files.
- A failure while the torrent engine tidies up in the background (removing or preloading a torrent) no longer closes the app.
- Chapters aren't fetched from servers that ignore partial requests, which downloaded most of the episode first.

## 0.7.21 - 2026-12-18

## 0.7.20 - 2026-12-17

### Added
- Update check: Nagare looks for a new version on GitHub twice a day at most and offers it (Download, or Skip this
  version); Settings → About has Check for updates.
- Find subtitles online in the player's Audio & subtitles panel: the subtitles your addons offer for the episode,
  including a subtitles addon such as OpenSubtitles, which can now be added in Stream sources.
- A notification when a background download gives up (no room on the phone, or it kept failing).
- Rate shows: a "Rate it?" card on a finished show's page (one tap on a star, or Not now), and Your score in the list
  menu to change or clear it. Scores sync to AniList; clearing one clears it there too. The list button shows it.
- Volume boost (Off, Low, Medium, High) and night mode, which evens out loud scenes and quiet dialogue (Android 9+), in
  the player's Playback panel. Night mode is remembered; the boost lasts while the player is open.
- "Airing today" home-screen widget: today's episodes of your shows by time, the ones already out marked, a tap
  opens the show.
- "Pick something for me" at the top of the Planning list: a show at random, likelier the better rated and the more
  of your most watched genres it has; Another for a new pick.

### Changed
- Stream addons on your home network (plain `http://` addresses) work.
- Background downloads stop when the torrent stops with an error or gets nothing for 10 minutes, and check for free
  space first, instead of waiting until Android stops them.

### Fixed
- A tap on the Airing today or Continue watching widget could open another show when both widgets were placed.
- A show's "Rate it?" card could come back after being closed, once many had been closed.
- Other apps can no longer start an episode through Nagare (opening a show page still works).

## 0.7.19 - 2026-12-15

### Changed
- History's numbers no longer redo the whole AniList comparison on every progress save, and read the shows' genres only when the shows change.
- The Downloads list reads its record off the main thread.
- The Continue watching widget's refresh waits while the battery is low.

### Fixed
- Deleting a download at the moment it starts again no longer leaves that download without its files.
- Per-show track and subtitle-delay choices, and the Downloads list, are saved reliably after the first change (saving replaced the old file in one step only on some systems).

## 0.7.18 - 2026-12-14

### Fixed
- With sound playing in the background, the episode's progress is saved again (and the next episode preloads from half-way), not only when you come back to the player.
- The schedule left open past midnight no longer lists yesterday's releases under today.
- Deleting a download no longer writes to storage on the main thread.
- A downloaded episode waiting for its batch keeps the release it first picked instead of choosing again every minute.

## 0.7.17 - 2026-12-14

### Fixed
- A stream that hiccups (a dropped connection, a read that timed out, a torrent piece slow to land, a few bad bytes)
  no longer stops with an error that Retry then plays past. The player retries a failed load quietly for longer,
  prepares the media again where it was, and if that keeps failing opens the stream again ("Reconnecting…"), as
  Retry does; the error shows only when all of that fails.
- A torrent piece that's in but not in the file yet no longer cuts the stream's response short.
- Downloading several episodes of a season batch no longer leaves the later ones waiting hours: each waits for the
  torrent to be free and then goes on.
- The Downloads screen no longer counts a batch torrent's size once per episode; deleting an episode of a batch says
  that the other episodes from it go too.

## 0.7.15 - 2026-12-14

### Added
- The player remembers, per show, the audio and subtitle tracks you pick and whether subtitles are off. Tracks are
  found again by language, kind (full subtitles, signs and songs, commentary) and name, never by position, so another
  release with its tracks in a different order still gets the right one; when no track clearly matches, the automatic
  pick stays.
- The subtitle delay is remembered per show and release (release group, else the torrent); another release starts at 0.
- Sleep timer in the player (top bar or More): end of the episode (the next one doesn't start), or 15 to 90 minutes,
  fading the sound out before pausing.
- Load subtitles from a file on the phone (.ass, .ssa, .srt, .vtt) for the episode playing: Audio & subtitles → Load
  from a file.
- Drag with two fingers to move a zoomed picture.
- History shows time watched, episodes, shows, episodes a week lately and the most watched genres.
- The Continue watching widget and launcher shortcuts refresh every few hours in the background, and when a widget
  is placed.

### Changed
- The schedule starts with today: what already aired today, a "Now" line, then the rest of today and later days.
  When nothing airs today, it says so under Today.
- The streaming service's start and stop bookkeeping moved into its own class, with tests.

## 0.7.14 - 2026-12-13

### Added
- A Downloads screen (Settings → Storage → Downloads): what's downloading, with progress and a cancel button, and the episodes on the device, to play or delete.
- A download button next to Play on show pages: download the next episode, or every episode left, to watch later without waiting. These downloads run over any connection unless torrents are set to Wi-Fi only.
- Subtitle delay in the player's Audio & subtitles panel: shift subtitles later or earlier in steps of 0.1 s or 1 s, for releases that are out of sync. It applies to every subtitle renderer and stays until you leave the player.
- Long-press Nagare's app icon for shortcuts that play the next episode of the shows you're watching, and a Continue watching home-screen widget with up to three of them.

### Changed
- A torrent playing in the app now shows one notification (the media controls) instead of two.
- Every request Nagare sends names the app in its User-Agent, AniList's included.

## 0.7.13 - 2026-12-12

### Changed
- Show pages load faster: episode details are fetched alongside the show's details, and earlier and later seasons are looked up at the same time.
- Less work during playback and on the Activity tab: the Continue bar, Activity and Schedule share one watch-history query, episode thumbnails load in one query, and the slow-stream check no longer re-reads settings every second.

### Fixed
- Show artwork and id mappings could be overwritten with older values when a refresh ran at the same time.

## 0.7.12 - 2026-12-12

### Fixed
- Typing in the Library tab's search no longer stutters with a large library: matches are worked out once, off the main thread, a moment after typing pauses.
- Back closes the Library tab's search from any list, instead of first jumping to Watching.
- A Library search of only punctuation no longer says "No match" while showing every show.
- Discover's search shows AniList's current score and airing time for shows also cached on the device, and a progress bar while AniList's answer is still coming after the device's matches show.
- Search matches native titles with rare kanji outside the Basic Multilingual Plane.

## 0.7.11 - 2026-12-11

## 0.7.10 - 2026-12-11

### Added
- Search in the Library tab: the search button there looks through your lists (Watching, Planning and the rest) on the device, without asking AniList. Each list shows its matches, closest first; a list without any points to the lists that have some, or on to AniList.

### Changed
- Search matches romaji, English and native titles at once, any part of a title, words in any order, small typos, missing spaces, acronyms ("aot") and long-vowel spellings ("shounen" finds "Shōnen"), and puts the closest titles first.
- Discover's search shows matching shows already on the device (your library and shows you've opened) at once, before AniList answers, and keeps them when offline. Recent searches are remembered for a few minutes instead of being asked again, and a search with a typo in one word retries with its longest word. Results in your library are badged with their list.

## 0.7.9 - 2026-12-10

### Changed
- From half-way through an episode, the next episode is now downloaded whole in the background (unmetered networks, Preload setting on), instead of only its first few MB near the end, so it starts at once and plays without waiting on peers. It downloads in order, so even a partly fetched one starts at once; it holds back while the episode you're watching is still downloading or the network turns metered, and only starts when the disk keeps 1 GB free. A fully fetched next episode is kept in the cache; an unfinished one is dropped when you play something else or leave the player (unless "Keep downloaded episodes" is on).

## 0.7.8 - 2026-12-09

## 0.7.7 - 2026-12-09

### Changed
- History's "Sync with AniList" reports the same messages as the AniList settings screen: what an imported list
  changed, and a readable reason when the sync fails (no connection, rejected login, rate limit) instead of a raw
  error.
- "Keep downloaded episodes" can be turned off while automatic downloads are on, and then means what it says:
  streamed episodes are deleted after playing. Episodes downloaded in the background, or kept from before, stay
  whatever the switch says, and a preload no longer deletes them.
- Holding the open-in-another-player button of a stream, or the alerts button of an airing, no longer shows its
  name (long lists scroll more smoothly).

### Fixed
- A stream with an unknown seeder count is no longer rated Smooth or Good just because the network has a download
  limit; only a line or limit too slow for it is certain.
- Automatic downloads no longer fail with "Torrent vanished from the session" when they take over a preload that's
  still being added, and are retried later instead of dropped when the torrent is streaming or another of its
  episodes is downloading.
- Clearing the cache no longer deletes the files of a torrent that is just leaving the session.
- Release notifications of shows with large AniList ids, or of episode 1001 and up, no longer replace other ones.
- "Remind me" shows still notify when every list status is unticked in the release alerts.
- Chapters of an MKV file with an unusual header no longer fail to load with an error; they're skipped.
- Sizes written with a decimal comma ("1,45 GB") are read as 1.45 GB, not 145 GB.
- Continue watching and the show page's play button use the "Count as watched" threshold from Settings on a rewatch.
- The notification's, headset's and picture-in-picture seek buttons follow a seek step changed during playback.
- Restoring a damaged or oversized backup stops at 512 MB instead of filling the storage.
- A background download that gives up just as an episode is opened no longer stops that episode's playback.
- A torrent whose adding finished after Nagare gave up on it leaves the session instead of downloading on its own.
- Automatic downloads wait as long as the torrent is busy instead of giving up after four tries, and no longer flash
  a download notification each time they find it busy.
- After the update, an episode's "ready to watch" notification still replaces its "is out" one from before.
- Watches, cars and other media controllers show a changed seek step at once.
- A backup is refused when making it if it would be too large to restore, not only when restoring it.

## 0.7.5 - 2026-12-09

### Added
- Player: a Lock button in the top bar ignores every touch and key (say, while wiping the screen) until the unlock
  button, shown on a touch, is tapped.
- Player: a button to keep the screen on while the player is open, paused included; off, the screen stays on only
  while playing.
- History: a Sync with AniList button in the header.
- Touching and holding a button that shows only an icon (header and tab bar icons, player buttons, the Library's
  list icons such as Watching) pops up its name.

### Fixed
- Leaving the app and coming back by its launcher icon closed the player, so the episode started over from the
  stream search; the player now stays open until closed.
- What's downloaded of a direct-link episode stays in the cache until it ends or the player closes, however long it
  is, so seeking back or resuming after a while doesn't download it again.
- Backing out of an episode while it opened, or a failed open, could delete an episode that was downloaded or kept
  on disk; it now stays.
- Episodes downloaded in the background are kept after playing even if "Keep downloaded episodes" was turned off
  afterwards (it stays on while automatic downloads are on).
- A stream from an addon with a malformed torrent hash could crash the app when a show page opened; such streams
  are skipped.
- An episode could be counted twice in History, or its resume position go back, when two saves ran at once.
- A list entry whose change AniList refused for good stopped following AniList; it now takes AniList's entry
  again, including changes and removals made on the website.
- AniList or connection outages no longer count toward giving up on a change AniList refuses.

## 0.7.4 - 2026-12-04

### Changed
- Releases publish only the arm64-v8a APK (64-bit ARM phones); 32-bit, x86 and universal APKs are no longer built.
- "Artwork downloads at once" applies at once, without restarting the app, and artwork already downloaded no longer waits behind new downloads.
- Windows: the `scripts` folder has four double-click files: `Build Nagare.cmd` (asks Release or Debug, Enter = Release), `Rebuild Nagare (all).cmd`, `Send APK to phone.cmd` (offers to build an APK first if there is none) and `Publish release.cmd`, which now builds the release on this PC, suggests the next version, checks the GitHub CLI, `main` and the release key first, and finishes an unfinished release when run again. A missing release key is created by the release build after a warning. Removed: the separate debug/release build files, `Pick branch and build`, `Make new release key`, `Run tests`, `Run all checks (like CI)`, `Set up Android SDK` and the GitHub-builds-it `Publish release` (now `scripts/run.ps1 publish X.Y.Z -Ci`). The first double-click of an old build file after updating gets the new files and then closes; use the new ones. To undo, revert this branch's merge commit.
- The ambient backdrop blurs frames off the main thread, so it no longer loads the UI thread during playback.
- Settings search and a few library reads do less work.
- Scripts: `run.ps1 publish` suggests gradle.properties' version as is when it is newer than every tag (PRs bump it ahead of a release), instead of skipping past it; otherwise a patch bump of the newest tag. CI parses `scripts/run.ps1` on ubuntu before anything else runs. (Revert: `git revert` the commit "Scripts: publish suggests the unreleased gradle.properties version"; `run.ps1`, `ci.yml` and README only.)
- Scripts: one runner, `scripts/run.ps1` (`build`, `rebuild`, `test`, `publish`, `send-apk`, `setup-sdk`, `new-key`), works on Windows, Linux and macOS; `scripts/` has five entry points as `.cmd` (double-click) and `.sh`: `Build Nagare`, `Rebuild Nagare (all)` (now also runs the unit tests), `Test Nagare` (new), `Publish release` and `Send APK to phone` (now rebuilds an APK older than the latest changes). Linux/macOS need PowerShell 7 (`pwsh`). Removed: `build-debug.sh`, `build-release.sh`, `rebuild.sh`, `run.sh`, `install-release.sh`, `send-apk.sh`, `test.sh`, `check.sh`, `setup-sdk.sh`, `make-keystore.sh` (now `run.ps1 new-key`), `release.sh` (now `run.ps1 publish [X.Y.Z] [-Ci]`) and the separate `.ps1` files.

### Fixed
- The schedule no longer fetches past releases as soon as it opens, and no longer jumps away from the closest airing when they arrive.
- Coming back to the schedule from a show keeps your place instead of jumping to the latest past release.
- With many shows or a long "Past releases" window, the schedule now leaves out the oldest past releases instead of the most recent ones.
- Searches typed over and artwork scrolled away no longer hold up the next requests, and cached responses are no longer slowed by request limits.
- Artwork no longer fills the app's network cache, so other cached data is kept longer.
- A background download whose torrent finds no peers now fails and retries later instead of looking cancelled.
- A torrent error now stays on the player's overlay instead of vanishing after a second.
- A finished download bigger than the cache limit is no longer deleted as soon as it completes.
- Seeking in a torrent no longer stalls when the old connection reads on for a moment.
- A torrent stream that fails while opening no longer leaves its reader and local URL behind.
- Streaming: preloading the next episode of the batch that's playing no longer fetches it into libtorrent's part file, which could make that episode play zeros; opening it reuses the torrent instead.
- Streaming: reading a torrent episode's chapters no longer makes every player read look like a seek (deadlines cleared, the player's window dropped), so playback doesn't stall while chapters load.
- Streaming: the buffered-ahead figure counts from where playback is, not from the start of the current piece, so it no longer shows a full piece as buffered at its end.
- AniList: "Download from AniList" (Merge) while logged out or needing a new login says so without first importing a followed public list.
- AniList: a change AniList keeps refusing is given up on for good (until it's edited again), instead of being queued again by every later sync.
- Scripts: `run.ps1 publish -Ci` says how to drop the local release commit and tag when the push fails, and `publish` puts gradle.properties, CHANGELOG.md and changelog.d back when rolling the changelog or the release commit fails.
- Leaving a show page or the player no longer leaves some background lookups running.
- Retrying a torrent episode could have its files removed by a late close of the previous attempt.
- Clearing the cache while a torrent was opening could delete its files.
- Scripts: `run.ps1 publish -Ci` now pulls and checks that main matches GitHub's before tagging, and pushes main and the tag atomically, so a rejected push of main can no longer start a release build of a tag that isn't on main. `run.ps1 help` shows its full usage again (the last line was cut off). `build-libtorrent4j.sh` checks for `strings` up front instead of failing after the build. (Revert: `git revert` this branch's commit; scripts and `release.yml` only.)

## 0.7.1 - 2026-12-01

## 0.7.0 - 2026-12-01

## 0.2.0 - 2026-12-01

## 0.1.0 - 2026-12-01

### Added
- Android app: browse and search anime from AniList, with episode titles and thumbnails from ani.zip.
- Stream sources via the Stremio addon protocol (add by manifest URL or `stremio://` link), queried in parallel
  and ranked by cached/direct links, preferred quality, release groups and seeders.
- Torrent streaming with libtorrent: downloads only the chosen episode (also from batch torrents), prioritizes
  pieces around the play position, and serves it over a loopback HTTP server so seeking and external players work.
- Player: ExoPlayer with libass rendering for ASS/SSA subtitles and an FFmpeg audio decoder, preferred
  audio/subtitle languages, resume, next episode (same release when possible), picture-in-picture.
- Local progress tracking: resume positions, watched marks, Continue Watching, and list status/progress.
- AniList sync: login (OAuth), offline-safe outbox pushed by WorkManager, periodic pull and per-entry merge.
- One-click scripts for SDK setup, debug/release builds, tests, device install/run, signing key and releases
  (`.sh` and `.ps1`), plus CI and tag-triggered GitHub Releases.
- Settings > About and the build scripts show a build ID next to the version, e.g. `0.1.1 (build 3fa9c1e)`, so an
  installed APK can be matched to its commit.
- Player: new controls with −30/−10/−5 s and +5/+10/+30 s buttons, a seek bar that shows what's buffered,
  chapter marks and skippable parts, and a bubble with the time and chapter while scrubbing.
- Player: pick audio and subtitle tracks (or turn subtitles off), and style subtitles: size, colour, background,
  edges, bold and distance from the bottom.
- Player: chapters from MKV files appear on the seek bar, in a chapter list, and as a short pop-up when a new
  chapter starts.
- Player: "Skip opening/ending/recap" prompts from the file's chapters or from AniSkip, or skipping automatically
  (with Undo).
- Player: double tap the sides to seek 10 s (taps add up), swipe sideways to seek, up and down for brightness
  and volume, pinch to zoom.
- Player: Fit, Fill screen and Stretch, zoom up to 400%, and playback speed from 0.25× to 3×.
- Player: a button that saves the current frame as a PNG (Pictures/Nagare) with a Share action.
- Player: keyboard, remote and media-key controls.
- Background downloads of new episodes (Settings → Notifications): on Wi-Fi, optionally only while charging,
  with a progress notification; downloaded episodes play at once, without peers.
- Tapping an episode starts the best stream right away (the one used last for it, if still listed). Hold the
  episode, the sources button next to Play, or a Continue watching thumbnail to pick the source yourself.
- The player has a sources button to switch streams mid-episode, resuming where you were. When a stream finds no
  peers or downloads slower than the video needs, it offers the next best one.
- New-episode notifications: when an episode airs, optionally a reminder before it airs, and when a stream meets
  your thresholds (quality, seeders, preferred groups). Mute a show with the bell on its page.
- A Schedule screen: what airs over the next two weeks for shows in your library.
- A customizable Discover feed: show, hide and reorder rows, pin genre rows, and show or hide shows already in
  your library.
- Size options (Compact, Standard, Comfy), a floating tab bar, and a floating Continue watching bar on Discover and
  Library.
- Region settings: 12- or 24-hour clock and the date format, independent of the language.
- Cache limits with presets or a custom value, for kept episodes (including no limit) and for artwork.
- Swipe sideways between Library statuses, and swipe an episode to mark it watched.
- Episodes start almost at once: a show page fetches the first megabytes of the episode its play button would
  start, and near the end of an episode the next one is fetched too. Unmetered networks only, a few MB each, and
  dropped after 10 minutes if unused. Turn it off in Settings → Torrents → Preload the next episode.
- A new AniList screen (Settings → AniList) with three ways to log in: AniList's login page inside the app, which
  works whatever redirect URL the client has; the browser; or a pasted token from AniList's token page.
- Import any public AniList list by user name without logging in, with each show's progress (merge, or replace the
  library), and optionally keep importing it every few hours.
- Download your list from AniList while logged in: merge (a normal sync), or replace the local library with an
  exact copy.
- The AniList screen shows when the last sync finished, what's waiting and why the last attempt failed, plus
  step-by-step client setup with copy buttons. A full guide is in `docs/guides/anilist.md`.
- A new start screen: Discover, Activity and Library as icons in a floating tab bar (at the bottom, or on top in
  Settings), each tab's pages in a bar at the top (Activity: Now and History; Library: its lists). Swiping on the
  tab bar's half of the screen changes tabs, on the other half a tab's pages; the bars slide away while scrolling
  down. Settings → Appearance: the tab Nagare opens on, and swapping the swipe halves.
- Activity › History: what Nagare recorded (episodes started, watched to the end, counted as watched, seasons
  finished, list changes) and what AniList knows, each alone or side by side, tagged where they differ.
- Long-press shows in Discover, Activity and Library to select several: add them to a list, watch later, mark
  watched, remove, hide, ignore or get reminded of new episodes, with or without updating AniList. A show page's
  ⋮ button offers the same.
- The player fills black bars with a blurred copy of the picture (Settings → Playback).
- Settings → Data: back up everything Nagare keeps (library, progress, history, addons, settings, network profiles,
  show marks) to a file, restore it on this or another phone, and undo the last restore. Later versions of Nagare
  restore earlier backups. The AniList login isn't included.
- A media notification for the player, also on the lock screen: seek buttons, next episode and close, each optional,
  with the show's artwork (Settings → Player notification).
- Settings → Leaving the player: keep playing in picture-in-picture, keep only the sound playing, or pause when
  Nagare leaves the screen; Back to picture-in-picture while playing; seek buttons in the picture-in-picture window;
  how far seek buttons jump.
- While an episode loads, the player shows the show's art and its title logo instead of a black screen.
- Discover can show its rows without sideways scrolling: each shows what fits and "See all" opens the rest (the
  tune button on Discover, or Settings → Appearance).
- Settings: a button in the top bar to go straight to a section.
- Settings → Player gestures: choose what each gesture on the video does, or turn it off on its own. Swiping
  sideways seeks or changes episode (right: next, left: previous); swiping up or down on each half sets brightness
  or volume, or swiping down closes the player; double taps on the sides seek or change episode; the middle double
  tap and pinch to zoom can be turned off; touch and hold can play at 1.5×, 2× or 3× while held. Closing, changing
  episodes and holding are off until chosen. The same choices are in the player: Playback → Gestures.
- Settings → Torrents → Networks & speed: Nagare remembers each network (Wi-Fi by its router, mobile data by carrier,
  no location permission), records the speed streams reach on it, and can test its speed against Cloudflare's
  speed-test servers. It shows how many seeders each quality needs there and suggests download and upload limits,
  which apply whenever that network is in use.
- The stream list estimates how each torrent will play on the network in use (Smooth, Should play, May buffer, Too
  slow) from its seeders, size and the network's speed.
- The player's torrent status shows the swarm's seeders and leechers, and the upload rate.
- After a crash, Nagare shows a report at the next start that can be shared or copied.
- Settings → Debug: a debug mode that records what the player, the torrent engine and the local stream server do
  (and checks each played piece against its hash), and shares it with Android's record of recent crashes.
- `Publish release (build here).cmd` and `scripts/release.sh --local`: build the signed APKs on your own PC and
  publish the GitHub Release from there with the GitHub CLI (`gh`); the release workflow skips those tags.
- Redesigned, dark-first UI with three tabs: Activity, Discover and Library. Settings moved behind a gear icon.
- Activity:
  - Shows with episodes waiting always come first, each with how many episodes behind you are and the time
    left in a started episode.
  - Then upcoming episodes of shows in your library.
  - Then a day-by-day history of watched episodes and finished shows.
- Discover:
  - Search, a trending hero, and "For you" suggestions from your library.
  - Rows for trending, this season, next season, top rated and popular, leaving out shows already in your library.
  - Genres, and "See all" grids.
- Library: status filters with counts, sorting, "N new" badges and progress lines.
- Show page:
  - Full-bleed backdrop and a play/resume button with time left.
  - Seasons grouped into one show (from AniList's prequel and sequel links), with movies, OVAs and specials as
    extras.
  - Episode cards with ani.zip titles, synopses and thumbnails, progress and "new" marks.
  - The next episode's air time.
  - Related shows and "more like this".
- Optional TMDB backdrops with your own TMDB key (Settings → Artwork).
- Settings → Appearance: theme (dark by default, light, or follow system), wallpaper colours on Android 12+, and
  the tab bar at the bottom or top.
- Activity's "Continue watching" lists 7 episodes at a time by default, with "Show all" for the rest; the number is in Settings → Home screen.
- An optional fast-scroll handle on Activity's right edge for jumping through long lists (Settings → Home screen → Fast-scroll bar).
- Unwatched episodes' thumbnails and descriptions are blurred so they don't spoil anything (Settings → Theme → Blur unwatched episodes).
- Request limits (Settings → Request limits): Nagare paces its AniList and other requests to stay under rate limits, waits out a "too many requests" answer, and loads a list's artwork a few at a time, top first.
- The schedule can show "In 3 hours" next to each airing, and scrolls back to past releases (the last 7 days by default, adjustable), loaded only when you scroll to them.
- Themes: Slimstream's colour themes (Forest, Ocean, Lavender, Berry, Midnight, the seasons with a Seasonal option that follows them, and more, plus E-ink), Material You, a black background for dark mode, the font and the text size (Settings → Theme).
- Search in Settings: the search button finds any setting and jumps to it.
- `Rebuild Nagare (all).cmd` and `scripts/rebuild.sh`: full rebuild from scratch (deletes all build outputs, then builds debug and release APKs).

### Changed
- Windows scripts work like Slimstream's: double-click files with plain names in `scripts\`.
  - `Build Nagare (debug)` and `Build Nagare (release)` set up a missing JDK and Android SDK, build, and install
    the app on a USB-connected phone, or offer to send it over Wi-Fi.
  - The other files: `Send APK to phone`, `Pick branch and build`, `Make new release key`, `Run tests`,
    `Run all checks (like CI)`, `Publish release`, `Set up Android SDK`.
  - The release build uses `%USERPROFILE%\.android\nagare-release.jks` and a saved password by default, and checks
    the key and password before it builds.
- Linux/macOS: `scripts/send-apk.sh` and `scripts/pick-branch.sh` do the same as the Windows send and branch-picker
  files.
- CI also runs the Windows scripts (SDK setup, tests, lint, debug build) on a Windows runner.
- The build scripts (`Build Nagare (debug|release).cmd`, `build-debug`, `build-release`, `run.sh`) now get the latest
  commits of the checked-out branch from GitHub before building, and restart themselves if that updated them.
  Offline, or with local commits or changes in the way, they warn and build the local copy.
- Player: the seek buttons sit on a ring around the play button (forward clockwise from the top, back
  counter-clockwise), and the bars, menus and panels keep more space from the screen's edges and corners.
- The player's controls adapt to the window: actions that don't fit go into a menu, buttons shrink on narrow
  screens and panels open from the side in landscape or from the bottom in portrait, so nothing is clipped.
- Faster torrents: peers that upload are unchoked by upload rate, uTP peers aren't throttled next to TCP ones,
  bigger receive buffers and faster DHT lookups.
- Kept torrents remember which pieces they have, so reopening one doesn't re-check the whole file.
- Direct (debrid) streams are cached on disk (512 MB), so seeking back and rewatching don't download again.
- Background downloads step aside the moment you start playing something else (before its stream is even
  found), resume as soon as you stop, and the notification shows "paused while you watch" right away.
- Play from Continue watching or a notification starts at once, without waiting for the show page to load.
- Pinned genre rows on Discover load once instead of twice, without flickering.
- Lighter torrent bookkeeping: the once-a-second stats use whole pieces, and the stream parser's patterns are
  compiled once instead of for every stream.
- Faster torrent starts and higher speeds on fast lines: up to 400 connections by default (1000 in Settings),
  quicker connection bursts, every tracker asked at once, deeper request queues, extra public trackers (can be
  turned off), the DHT routing table saved between runs, and the session started when a show page opens.
- The read-ahead window grows with the download rate (24 to 192 MB), and the first 4 MB plus the file's last
  pieces are fetched first. The player buffers up to 150 s and starts after 1.5 s of data.
- "Like the phone" times now follow Android's 24-hour switch; before, English always showed a 12-hour clock.
- A torrent's metadata is kept after the first open, so opening it again (another episode of the same batch, a
  rewatch) starts without waiting for peers to send it.
- The pieces a player reads before the first frame are fetched in the order it reads them (the file's start, its
  end, then the rest of the start), sized in bytes so torrents with large pieces don't wait for 64 MB first.
- Auto-play starts with the streams the fastest addons found, 2.5 s after the first answer, instead of waiting up
  to 20 s for the slowest addon. Requests for the same episode are shared between the show page and the player.
- Peers that sit on a request are given up after 8 s (was 20 s), and missing blocks of a piece are also asked from
  other peers, so one slow peer no longer stalls playback.
- Playback errors are logged with their real cause (logcat tag `NagarePlayer`), since the on-screen message is only
  a guess from the error code.
- A closed torrent stays in the session for 3 seconds, so reopening it reuses it, and the swarm's seeds stay
  connected after the episode finishes downloading.
- Torrent streams download much faster on fast connections: disk writes and hash checks no longer run on the thread
  that talks to peers, and libtorrent no longer reports every downloaded block.
- Streams start and seek sooner: only the next few seconds are requested with deadlines, sequential download fetches
  the rest in order, and the pieces a player reads before the first frame stay first in line while it jumps between
  the file's start and end.
- Screens slide in as cards and back out the same way, without half-faded frames; show pages come up from the
  bottom and close by pulling them down (no back arrow).
- Activity is now the middle tab (Discover, Activity, Library). Tapping the current tab goes back to its first page.
- While the floating bars show, swiping across them always changes tabs or pages, even over Discover's rows.
- The floating bars slide fully off screen and back, instead of fading.
- The player slides up when it opens and back down when it closes (also with the back gesture), instead of
  shrinking and fading into the middle of the screen.
- Marking episodes watched in the episode list now waits for Save; holding an episode's mark marks every episode up
  to it.
- The fast disk engine is on by default. Should Nagare crash in it, the plain engine takes over until you turn it on
  again (Settings → Torrents).
- The Home and Search screens are replaced by Activity and Discover.
- Settings are grouped: Look & feel, Your list, Watching, Network & storage, App.
- Discover's rows no longer scroll sideways by default: each shows what fits and "See all" opens the rest (Settings → Home screen to turn it back on).
- Tabs are back in the order Activity, Discover, Library: Activity on the left, Discover in the middle.
- The schedule opens on the closest airing with later ones above it; Settings → Schedule switches back to top-down.
- Selected shows are covered in zebra stripes, so a selection stands out at a glance.

### Fixed
- Windows scripts:
  - SDK licenses weren't accepted.
  - `local.properties` got a malformed `sdk.dir`.
  - Windows PowerShell 5.1 stopped as soon as Java, Gradle or git printed to stderr.
  - Failed `node`, `git` and `adb` steps didn't stop the script.
  - `release` wrote `gradle.properties` with Windows line endings.
- `gradlew.bat` showed as modified in every fresh clone (stored with CRLF), which made the branch picker and the
  release script refuse to run.
- The torrent engine test now runs on Windows (x64) and macOS (Apple silicon) with libtorrent's native library for
  that OS. On other platforms it is skipped instead of failing.
- Windows: the torrent engine could pick the wrong file name from a batch torrent, because libtorrent gives
  Windows paths with backslashes.
- The app crashed on the Home screen without a connection (or when AniList was down) instead of showing its
  "couldn't reach AniList" message.
- Logging in to AniList as a different account no longer deletes the library: the old account is logged out
  first and the library merges into the new one.
- An edit made while a sync is pulling the list is no longer overwritten.
- Torrents: smoother playback on fast lines, because moving forward no longer re-requests the whole read-ahead
  window for every piece. The end of the file (the seek index) is also fetched at start-up as intended, and the
  local stream server recovers from a failed connection instead of stopping.
- A stream addon that errors on one id (e.g. Kitsu) is still asked with the others (IMDb), and answers that
  already arrived are no longer reported as "Still loading".
- After the app is killed in the background, the player comes back to the episode it was on, not the one it was
  opened with. A slow "Next episode" lookup no longer replaces a source picked in the meantime.
- The screen can turn off again while the player is paused or shows an error (it stays on while a stream is
  being found).
- Less work while playing: the library no longer reloads every 5 s and the Activity tab at most once a minute,
  and the player screen no longer redraws everything four times a second. New-episode checks run several addons' lookups at once.
- A possible crash when a stream was stopped right after it started (switching sources quickly, backing out at
  once) is fixed.
- After a seek, the torrent stops spending bandwidth on the part of the video it jumped away from, and a stream
  abandoned by a seek frees its connection within a second instead of up to two minutes.
- An AniList edit made during a sync no longer restarts it from scratch; one more sync follows instead.
- "Downloaded" notifications no longer replace each other for different shows or long-running episodes, and
  tapping one opens the right episode.
- Start-up no longer waits up to a second on the image cache setting.
- Torrent streams no longer fail a few seconds after starting with "The torrent may have too few peers". On
  Android the local stream server bound to the IPv6 loopback `::1`, and the player couldn't use the URL it was given.
  It now always uses `127.0.0.1`.
- Retry, and the next episode of the same batch torrent, no longer break the stream. Reopening a torrent right after
  closing it used to race its removal: the old torrent's files could be deleted under the new stream.
- Logging in to AniList with a mistyped client ID, a declined approval or a bad token now says what went wrong,
  instead of failing silently or with "AniList didn't return a token". A token is checked before it's saved, so
  a bad one no longer shows as logged in.
- Opening a torrent no longer reports every failure as "no reachable peers". Only a metadata timeout says that.
  Torrent errors show their own message, and a cancelled open is no longer shown as an error.
- Torrents in the hybrid v1/v2 format (made by qBittorrent and others) now open. Addons send their v1 hash, and
  these failed after 90 seconds with "Couldn't find peers", even with plenty of seeders. Their metadata is also kept
  for reopening now.
- After "Next episode", the episode that was still playing no longer has its position saved as the next one's, which
  marked the next episode watched and moved the list on.
- AniList scores are saved in the right format: a 100-point user's 85 was saved as 8.5 on every progress update.
- Logging in no longer overwrites AniList with older local progress (a rewatch of episode 1 offline turned a completed
  show back to episode 1). The entry with more progress wins.
- One change AniList refuses no longer blocks every later sync; it's skipped, then dropped after five tries.
- An expired AniList login asks to log in again instead of quietly not syncing.
- Lists of more than 1000 shows sync on Android 8 to 11.
- Opening a show offline no longer leaves it without streams for up to a week.
- Network replies are no longer read on the main thread, which could fail with self-hosted addons and froze the UI on
  slow replies. Timeouts now also cut off a reply that stalls halfway.
- Opening the app from a `stremio://` link or a release notification while it wasn't running no longer crashes.
- An episode no longer starts again by itself after Android closed the app in the background, or when reopening it
  from Recents.
- A `nagare://` login link is only accepted after a login was started in the app, so a crafted link can't log the app
  into someone else's account.
- The player plays the episode it's asked for when it's already open (e.g. in picture-in-picture), resumes where it
  was after a configuration change, and no longer shows the replaced stream's error on the new one.
- Closing the picture-in-picture window pauses playback on Android 8 to 13.
- Closing the player no longer stops an episode opened in an external player, and opening a second episode
  externally works.
- The notification's Stop stops a torrent that's still finding peers at once.
- Season finales are announced, reminders go out on time instead of about half the time, and reminders for shows
  before their premiere no longer repeat.
- Rewatches (Repeating) show in Continue watching and move the list on as episodes are finished.
- An episode counted as watched by the list's progress can be marked unwatched.
- The play button no longer resumes an episode abandoned behind the list's progress.
- Quality is no longer guessed from episode numbers or seeder counts ("One Piece - 1080" isn't 1080p), qualities
  above the maximum rank after all those within it, and fewer single episodes are tagged as batches.
- Batch torrents named after their specials pick the episode by its number, and ".5" recaps aren't taken for the
  episode before them.
- Addons that list their id prefixes with a colon (`kitsu:`) are asked for Kitsu ids.
- TMDB backdrops found through the IMDb id don't disappear the second time a show is opened.
- Browsing AniList still works when a stored login is revoked.
- Double-tapping Back or a poster during a page transition no longer empties the screen or opens the page twice.
- See all shows an error with Retry when a page fails to load, instead of just ending.
- The Discover search field no longer drops characters or breaks Japanese and other IME input.
- The in-app AniList login survives rotating the phone, and Back goes back a page inside it.
- Times follow a new time zone or the phone's 24-hour switch when returning to the app.
- "Use the browser" no longer crashes without a browser installed.
- The start of an episode wasn't always fetched first, and a preloaded next episode could fetch nothing: piece
  priorities set right after choosing the file were overwritten when libtorrent applied the file priorities.
- Playing a torrent crashed Nagare and Android's "Media picker" a few seconds after it started loading: torrent
  files are now kept in Nagare's internal storage instead of shared storage, and the old folder is cleared.
- Torrent episodes played a few seconds and then turned corrupt: the disk engine reported pieces finished before
  they were written, and Nagare played them early. It now waits until each piece is in the file, and torrents use
  the plain disk engine again: Nagare crashed with the fast one.
- A stream started slowly while Nagare was fetching the start of another episode in the background: that episode
  now waits while another one plays and still needs data.
- Streams with many peers start sooner: peers finish the pieces they've started before starting new ones, so the
  player gets whole pieces earlier.
- Torrent streams start sooner: until the pieces needed for the first frame are in, Nagare downloads nothing else
  of the episode.
- Settings → Debug → Fast disk engine crashed Nagare: the torrent library's OpenSSL wasn't built for use from
  several threads, and the engine checks pieces on several at once. Nagare now ships its own build of the library
  with thread-safe OpenSSL. The engine also no longer memory-maps files, so any crash shows where it happened.
- A preloaded episode could play as garbage when started while its preload was still downloading: the preload
  now writes straight into the episode's file instead of libtorrent's side file, which failed to move it.
- Torrent episodes start, resume and seek much sooner: while the player waits for part of an episode, every peer
  is put on that part alone, as Stremio's engine does, so it no longer hangs on a few slow peers or competes with
  the rest of the episode. A resumed episode fetches where it resumes along with the file's start.
- The screen could turn off while an episode played.
- Nagare ran out of memory a few minutes into a fast torrent stream: the player's buffer could fill all of Nagare's
  memory. It now takes a quarter of it, about a minute of 1080p video; the rest of a torrent waits on disk.
- Torrent streams start sooner: the episode's first piece and its end, which the player reads first, come before
  the rest of its start, and the place a resumed episode continues from is found more reliably.
- Cards that slide up (a show's ⋮ actions, the stream list, Customize Discover, the player's Settings and other
  panels, the multi-select actions, unsaved episode marks) always slide back down: on Back, where a back gesture now
  moves them with the finger instead of shrinking them, on a swipe down, and when closed by a button. A show page
  pulled down during its opening slide no longer stays half pulled down.
- Every page (Settings, a show page, See all, the schedule, sources, AniList, networks) comes up from the bottom as
  a card and goes back down on Back, following a back gesture with the finger instead of shrinking and fading into
  the centre, or when pulled down from its top. Settings slides in without stuttering, and a sliding card no longer
  lets the page underneath (its thumbnails) show through. Dialogs slide up and back down instead of zooming, and
  menus (Library's sort, a show's list status, Settings' sections, the player's extra actions) come up from the
  bottom instead of zooming out of their button.
- Hidden shows no longer appear in "See all" grids.
- The player's blurred fill in the black bars follows the video frame by frame instead of pulsing in brightness
  once a second.
- Running `build-debug.ps1` or `build-release.ps1` again in the same PowerShell window now gets the latest commits again (it skipped the pull).
