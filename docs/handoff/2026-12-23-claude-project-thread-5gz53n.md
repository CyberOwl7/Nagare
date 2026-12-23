# 2026-12-23 claude/project-thread-5gz53n

Owner asked to check that the repository is ready for a public release.

- **Licences:** the APK came without any licence text, which most of what it contains requires (BSD, MIT, Apache, LGPL,
  MPL, GPL). `THIRD-PARTY-NOTICES.txt` has them; the build puts it and `LICENSE` into the assets (`licenceAssets`) and
  `LicencesSheet` shows them. A new dependency, or a new version of a native library, needs a look at that file.
- `libtorrent4j.so` includes libdatachannel, libjuice, usrsctp, libsrtp and plog (WebTorrent is on in its build), and
  `libass.so` FreeType, HarfBuzz, FriBidi, fontconfig, Expat and libunibreak.
- TMDB's terms want its "uses the TMDB API but is not endorsed" sentence in the app: it's in About and the README.
- The README no longer names stream addons, as Nagare ships and recommends none.
- Searched for keys, tokens, email addresses, home paths and network addresses in every file, all history and every pull
  request's branch: only made-up test values.
