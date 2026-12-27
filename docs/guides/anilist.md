# AniList in Nagare

Nagare keeps your list and watch progress on the device and works fully without AniList. Connecting AniList adds
two-way sync: what you watch in Nagare moves your AniList entries forward, and changes from the website or other
apps come back to Nagare.

Everything below is on **Settings → AniList** (or the cloud icon on the Library tab).

- [Pick a way in](#pick-a-way-in)
- [Log in (two-way sync)](#log-in-two-way-sync)
- [Set up your own AniList client](#set-up-your-own-anilist-client)
- [Log in with a token](#log-in-with-a-token)
- [Import a list without logging in](#import-a-list-without-logging-in)
- [Download your list from AniList](#download-your-list-from-anilist)
- [How syncing works](#how-syncing-works)
- [Troubleshooting](#troubleshooting)
- [For maintainers: ship a built-in client ID](#for-maintainers-ship-a-built-in-client-id)

## Pick a way in

| You want… | Use | Needs |
|---|---|---|
| Your AniList list and progress in Nagare, and Nagare's progress on AniList | **Log in with AniList** | A client ID: built into release builds when the maintainer set one, otherwise [your own](#set-up-your-own-anilist-client) (2 minutes) |
| Just your progress in Nagare, no login | **Import without logging in** | Your AniList user name, and a public list (the default) |
| To log in where the login page doesn't work | **Log in with a token** | A client ID |

## Log in (two-way sync)

1. Open **Settings → AniList**.
2. Tap **Log in with AniList**. AniList's login page opens inside Nagare.
3. Log in to AniList if asked, then tap **Approve**.
4. Nagare checks the login, shows "Logged in as …", and syncs your list right away.

If the button isn't there, the build has no client ID: [set one up](#set-up-your-own-anilist-client) first.

**Use the browser** does the same in your browser, which helps when you're already logged in to AniList there or use
a password manager. It needs the client's redirect URL to be `nagare://anilist-auth`; the in-app page works with any
redirect URL.

## Set up your own AniList client

AniList only lets registered apps log in. Registering Nagare under your own account is free:

1. Open <https://anilist.co/settings/developer> (Nagare has a button for it) and log in.
2. Choose **Create New Client**.
3. **Name:** anything, e.g. `Nagare`.
4. **Redirect URL:** `nagare://anilist-auth`
   (or `https://anilist.co/api/v2/oauth/pin` if you'd rather [log in with a token](#log-in-with-a-token)).
5. Save. AniList shows the client's **ID**, a number such as `12345`.
6. In Nagare, paste it into **Settings → AniList → Your AniList client → Client ID** and tap **Save**.
7. [Log in](#log-in-two-way-sync).

The ID isn't a secret (Nagare uses AniList's implicit grant, which has no client secret), so it's fine to reuse it
on all your devices.

## Log in with a token

For when the login page or the browser redirect doesn't work on a device.

1. Use a client whose redirect URL is `https://anilist.co/api/v2/oauth/pin`
   ([set one up](#set-up-your-own-anilist-client); you can change an existing client's redirect URL).
2. In **Settings → AniList**, tap **Log in with a token instead**, then **Get a token**.
3. Approve Nagare on AniList. AniList shows a long token: copy all of it.
4. Paste it into the **Token** field in Nagare and tap **Log in**.

The whole address of the page you land on works too (`…#access_token=…`). Tokens last a year; Nagare tells you when
it needs a new one.

## Import a list without logging in

Brings any public AniList list into your library, with each show's status and progress, without a login or a
client ID.

1. In **Settings → AniList → Import without logging in**, enter the AniList user name (the part after
   `anilist.co/user/`).
2. Choose:
   - **Merge** (default): adds the shows you don't have and moves entries forward. A show you've watched further in
     Nagare keeps your progress. Nothing is removed.
   - **Replace my library**: makes the library a copy of that list. Shows not on it are removed (Nagare asks first).
     Watch positions and history stay.
3. Leave **Keep importing every few hours** on to follow the list: Nagare re-imports it (as a merge) with each
   background sync, so progress you make on the website or another app shows up here.
4. Tap **Import**.

Nothing is sent to AniList. If you log in later, Nagare merges by keeping whichever side has watched more, so
nothing is lost.

A **private** list can't be read this way; log in as its owner instead. Lists are public unless "Private" is set in
AniList's list settings.

## Download your list from AniList

Logged in, **Download list** on the account card offers:
- **Merge:** a normal sync. Your unsent changes go up, AniList's changes come down.
- **Replace:** the library becomes an exact copy of your AniList list. Unsent changes are dropped and shows that
  aren't on AniList are removed. Use it when the two have drifted apart and AniList is right.

Before a list replaces the library, Nagare keeps a copy of it as it was: **Settings → Backup and history → Automatic
copies…** goes back to it.

## How syncing works

- Every change (an episode finished, a status or score set) is saved on the device first and queued.
- A show you remove on AniList is removed in Nagare with the next sync. When a third of the library (or all of a list)
  is gone at once, Nagare keeps the shows and says so on the AniList page, as that can be a mistake: to remove them here
  too, use **Download list → Replace**; to put them back on AniList, log out and in again.
- The queue goes to AniList a few seconds after a change, when online, and every few hours in the background.
- Each sync also pulls your AniList list and merges it entry by entry:
  - changes made on the website or other devices win;
  - unless the same entry has an unsent change here, which then goes up.
- An episode counts as watched at 85% (Settings → Playback), which moves the entry's progress forward: Watching,
  then Completed on the last episode. Where the ending or credits are known (from the file's chapters or AniSkip), it
  doesn't count before they start. A file under a quarter of the show's episode length (broken, the wrong one, or a
  debrid service's "being downloaded" clip) doesn't count.
- The account card shows when the last sync finished, what's waiting, and the reason if the last one failed.
- Logging out keeps the library on the device. Logging in again (with any account) merges instead of overwriting.
- The token is stored encrypted with a key held in the Android Keystore.

## Troubleshooting

| What happens | Why, and what to do |
|---|---|
| No **Log in with AniList** button, "This build has no AniList client ID" | The build wasn't made with a client ID. [Set up your own](#set-up-your-own-anilist-client), or [import without logging in](#import-a-list-without-logging-in). |
| AniList says *invalid client* / "AniList doesn't know this client ID" | The ID is mistyped, or the client was deleted. Copy it again from <https://anilist.co/settings/developer>. |
| The browser shows an error about the redirect, or nothing happens after Approve | The client's redirect URL isn't `nagare://anilist-auth`. Use **Log in with AniList** (in-app page) instead, which works with any redirect URL, or fix the redirect URL. |
| After Approve, Android asks which app to open | Both the debug and the release app are installed and both accept the redirect. Pick the one you're logging in from, or use the in-app page. |
| "AniList didn't accept this token" | The pasted token is cut off, expired, or was revoked. Get a new one and copy all of it. |
| "Log in to AniList again" on the account card | The token expired (after a year) or was revoked on AniList (Settings → Apps). Log in again; queued changes are sent afterwards. |
| "…'s list is private" | Log in as that user, or make the list public on AniList. |
| "AniList is rate-limiting requests" | AniList allows about 90 requests a minute. Nagare retries by itself. |
| Progress doesn't appear on AniList | Check the account card: changes waiting, the last error, and that **Sync automatically** is on. **Sync now** retries at once. |

## For maintainers: ship a built-in client ID

With a client ID in the build, users log in with one tap and no setup.

1. Create a client as [above](#set-up-your-own-anilist-client), with the redirect URL `nagare://anilist-auth`.
2. Make the ID available to the build:
   - **GitHub releases:** add a repository secret `ANILIST_CLIENT_ID` (Settings → Secrets and variables → Actions).
     `.github/workflows/release.yml` passes it to the build.
   - **Local builds:** set `ANILIST_CLIENT_ID` in the environment, or `nagare.anilistClientId` in
     `~/.gradle/gradle.properties`, before running a build script.
3. Users can still override it with their own ID in Settings.
