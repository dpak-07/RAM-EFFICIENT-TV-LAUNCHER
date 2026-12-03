# Architecture

One Android APK. MainActivity renders XML using ViewBinding and horizontal RecyclerView rows, backed by a PackageManager catalog. Discovery runs off the main thread. App order, visibility, favorites and bounded history use private preferences. InputSourceManager resolves runtime TV inputs. InputActivity owns a single TvView and releases it when stopped. Android settings and vendor utilities launch through normal activities.

Home uses a silent 720p H.264 wallpaper loop from the user's Neon Waves Miami asset. The wallpaper owns a MediaPlayer only while Home is resumed in live mode. A still frame covers video startup and decoder failure. UI effects animate view properties and honor Android's animation setting and the launcher's reduced-motion preference.

Live TV imports bounded M3U lists into SQLite and opens one Media3 player per playback activity. Opened URLs and media segments use HTTP(S), with cleartext streaming opt-in. The Home wallpaper player releases on pause before IPTV starts. An on-demand LAN server serves the purple phone remote page and dispatches a fixed set of commands to the launcher's foreground activity.
