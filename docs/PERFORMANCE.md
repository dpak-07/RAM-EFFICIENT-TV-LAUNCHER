# First Mi TV measurements

Wireless ADB smoke test on December 3, 2026. These are initial samples on a TV already in use.

| Metric | Result |
| --- | --- |
| Debug APK | Approximately 7.8 MiB |
| Shrunk unsigned release APK | Approximately 0.90 MiB |
| Cold activity start | 3.08 s TotalTime, 3.70 s WaitTime |
| Warm returns to Home | 0.51 s and 0.72 s TotalTime |
| Debug idle PSS after returning from Play Store | About 21.7 MiB (22,190 kB) |
| Debug PSS after accessibility hierarchy capture in an earlier run | About 38.4 MiB (39,369 kB) |

Use `scripts\benchmark-tv.bat` for another cold-start and PSS sample. Repeated benchmarking, CPU usage, playback, and long-duration stability are pending.

## Live wallpaper build

The 4K source was converted to a silent 720p 24 fps loop of approximately 1.86 MiB. The updated debug APK is about 10 MiB and the unsigned release is about 2.9 MiB. One live-wallpaper debug sample was about 46 MiB PSS (47,357 kB). This is a point measurement. Reduce motion or select a static background to avoid running the wallpaper decoder.
