### Added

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

### Changed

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

### Fixed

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
