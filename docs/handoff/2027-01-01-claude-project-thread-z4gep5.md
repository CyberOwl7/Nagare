# Updates inside the app (2027-01-01)

Owner asked whether the app updates itself; it only linked to the browser. Now it downloads the APK and opens Android's installer.

- `GitHubReleaseClient.download` writes to a `.part` file and checks size and SHA-256 (the asset's `digest`) before renaming it.
- `UpdateDialog` is the only place that downloads: Settings → About opens it too (`UpdateChecker.show`).
- The installer opens by itself once, and only when Nagare is in front (`withResumed`); after that, the Install button does.
- Tried on a Pixel 10 Pro (Android 17) up to "Update this app?": the download, the checks, the permission question ("Only this
  time" is enough) and the prompt work. **Not tried:** finishing an install, as a debug build can't be updated by a release.
- To try it: build debug with `-Pnagare.versionName=` an older version, then Settings → About → Check for updates.
