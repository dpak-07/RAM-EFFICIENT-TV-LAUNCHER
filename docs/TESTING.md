# Device smoke test

Tested over wireless ADB on the MiTV-AXSO0 on December 3, 2026.

| Check | Observation |
| --- | --- |
| APK install and explicit startup | Successful. The launcher was the resumed activity. |
| D-pad and major app shortcuts | YouTube, NetMirror and Google Play Store each opened their installed activity. Focus persisted across re-opening Home. |
| HDMI 1, HDMI 2, HDMI 3 and AV | D-pad opened the launcher’s TvView for each registered input. The firmware reported video unavailable on all four. A connected source is required to confirm picture and sound. |
| Antenna TV | Opened the native Android TV activity. Tuner scan and channel playback remain unverified. |
| HOME resolution after install and tests | Google TV Launcher continued to resolve as the default. |
| Build checks | Debug and shrunk unsigned release assembled. Lint completed with warnings. The unit-test task had no test sources. |

USB and screen mirroring with attached devices, sustained use and default-launcher recovery are pending.

## Purple theme and live wallpaper

On the Mi TV, the Home screen rendered the user's 720p Neon Waves Miami loop. Two ADB screenshots captured different wallpaper frames and logcat reported the first rendered frame. The Appearance menu opened using the D-pad and saved the reduced-motion and live preferences. Google Home remained the resolved default.

## IPTV and phone remote

The v0.2.0 debug APK installed and launched on the Mi TV. A local M3U playlist imported a relative HLS stream. Media3 rendered the video, and logcat identified the Amlogic hardware AVC decoder. The phone remote returned 200 for its page and paired command, 401 for an unpaired command, and 403 for a cross-origin command in LAN tests from the development PC.

Playlist parser unit tests, Android lint and debug/release assembly passed. Tests covered Tamil metadata, relative URLs, deduplication, HTTP opt-in and HLS manifest detection. Actual provider streams, a physical Android/iOS phone and production XMLTV feeds remain unverified.

## TV and Apps tabs

Home v0.3.0 was installed on the Mi TV. D-pad selection opened the separate Apps grid. TV Home loaded its Tamil starter row and opened Gem TV directly. Gem TV, Mahimai TV, and Arputhar Yesu TV each rendered on the device. The Tamil, India, and Worldwide IPTV-org catalog URLs returned playlists during development. Catalog entries were not tested individually.

## Channel banners and Connections

Home v0.4.0 was installed over the previous build on the Mi TV. The channel database migrated and Home showed seven starter channels, retained the existing watch history, and displayed the TV banner artwork. The network pill opened Connections and displayed Wi-Fi, the TV addresses, Bluetooth status and the phone-remote state. MTA1 World, TRT Arabi and TRT World rendered video on the set. Unit tests passed for playlist artwork metadata and the debug and unsigned release APKs built.
Aastha Tamil also rendered after a longer initial buffering interval. Google Home still resolved as the default.

## Expanded TV library

Home v0.6.0 installed on the Mi TV. The five added HTTPS catalogs imported and the library showed 850 URL-deduplicated channel entries. Combining Malayalam with News returned 15 entries. Searching for Gem within Tamil returned Gem TV, which rendered in the full-screen player. Debug and unsigned release builds, Android lint, and all six channel browsing and playlist unit tests passed. Community entries were not individually playback-tested.

## Phone remote and new layout

Home v0.7.0 installed on the Mi TV on December 4, 2026. A Chromium browser on the development PC paired over the LAN and recovered its session after a reload. Browser Home, Down and OK commands changed the TV to the Apps section. The setup dialog closed automatically. The server rejected a command without a session token and rejected a cross-origin command. The temporary pairing was revoked after testing. Physical phone hardware was not available in the test environment.

The launcher and channel library use matching left rails. The launcher keeps the Neon Waves Miami wallpaper and adds a featured channel panel, section transitions and focus effects. Debug and unsigned release assembly, Android lint and six channel browsing and playlist unit tests passed.
