### Changed
- The bundled audio decoder is now FFmpeg 8.1.4 (was 6.0) and the torrent engine's encryption library OpenSSL 3.5.10 (was 3.5.5), with their security fixes.

### Fixed
- Audio that switches between surround and stereo partway through, or that is damaged, no longer closes the app when the FFmpeg decoder plays it.
