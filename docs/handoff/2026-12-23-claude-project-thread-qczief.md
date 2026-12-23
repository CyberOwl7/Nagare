# 2026-12-23 claude/project-thread-qczief

Built and committed the native libraries that `claude/project-thread-o58i4e` prepared (owner: "Fix the open issues").

- `libtorrent4j.so` (OpenSSL 3.5.10) and `libffmpegJNI.so` (FFmpeg 8.1.4) for all four ABIs, with NDK r29. Both scripts ran
  unchanged; about 20 minutes in all on 4 cores.
- Both export the same JNI functions and need the same system libraries as the ones they replace. The arm64 debug APK holds
  exactly the new files.
- Not run on Android: no device or emulator here. The Linux torrent tests use upstream's desktop library, not these files.
- Building in the cloud: Maven Central answers 429 to Gradle's bursts. A Gradle init script (outside the repository) that
  points it to https://maven-central.storage-download.googleapis.com/maven2/ gets around it.
