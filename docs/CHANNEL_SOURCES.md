# Channel sources

## Verified catalog

Current builds only display entries from the verified snapshot. The Tamil, India and News IPTV-org playlists are discovery sources. The Windows validator requires a matching free broadcaster player before it checks live HLS media, 15 seconds of video and audio decoding, image changes and live playlist advance. An intermittent feed can appear under Limited schedule. Saved favorites and last-watched timestamps are carried forward by channel identity.

The **SmartTV Verified Channels** Windows scheduled task checks hourly while the configured user is signed in. It downloads the sources and revalidates when the last snapshot is at least 24 hours old. The PC needs internet access, FFmpeg and authorized ADB connectivity to deliver the snapshot. The launcher keeps its last applied snapshot in its database. A failed source refresh leaves the previous snapshot in place. Raw playlist imports are disabled. XMLTV guide imports remain available.

Run an immediate refresh and deliver the catalog with `python scripts/validate-channels.py --deploy`. Use `--daily` to skip the network validation when the snapshot is still fresh. The JSON, M3U and text report are written under `references`.

The earlier channel sources below document previous releases.


Home includes seven starters. Gem TV, Mahimai TV, Arputhar Yesu TV, TRT World, TRT Arabi and MTA1 World use the stream addresses in the broadcasters’ public players. Aastha Tamil uses the public HLS address listed by IPTV-org. The added URLs all returned HLS manifests during development.

| Channel | Source |
| --- | --- |
| Gem TV | [Gem Television Live TV](https://gemlive.tv/live-television/) |
| Mahimai TV | [Mahimai TV](https://www.mahimaitv.com/) |
| Arputhar Yesu TV | [Arputhar Yesu TV](https://arputharyesutv.net/) |
| Aastha Tamil | [IPTV-org Tamil playlist](https://iptv-org.github.io/iptv/languages/tam.m3u) |
| TRT World and TRT Arabi | [TRT World public live player](https://www.trtworld.com/video/tv) |
| MTA1 World | [MTA public live player](https://www.mta.tv/live) |

The Gem, Mahimai and Arputhar logos and MTA live artwork come from the corresponding broadcaster pages. The TRT logos come from Wikimedia Commons. Imported playlist banners can use their HTTPS `tvg-logo` artwork. A channel without reachable artwork uses its initials. [TRT World logo](https://commons.wikimedia.org/wiki/File:TRT_World_logosu.png) · [TRT Arabi logo](https://commons.wikimedia.org/wiki/File:TRT_Arabi_logo.svg)

**TV → Add channels** offers Tamil, India, and Worldwide community playlists. Catalog entries can go offline, be regional, or have access requirements. The importer skips unsupported URLs, honors the HTTP setting, and limits the library to 10,000 entries. Tamil catalog imports mark the language as Tamil. Use **All channels**, search or categories for the complete imported list. [IPTV-org playlist index](https://github.com/iptv-org/iptv/blob/master/PLAYLISTS.md)

Version 0.5 imports the same Tamil playlist used by the local index.html on first launch. A successful import is recorded so deleting a channel later does not automatically re-add it. The automatic import skips HTTP-only URLs and preserves existing entries. The playlist remains available for manual refresh.

Version 0.6 expands the automatic HTTPS import with India, Telugu, Malayalam, Kannada and Hindi. Each successful catalog is imported once. Existing entries and favorites are kept, and language feeds can fill in missing language metadata. A stream listed in a community catalog may be offline or region-restricted. [IPTV-org playlist index](https://github.com/iptv-org/iptv/blob/master/PLAYLISTS.md)

## IPTV metadata, Free Dish, and Tvheadend

- The [IPTV-org API](https://github.com/iptv-org/api) publishes channel, feed, logo, guide, and stream datasets. The launcher currently uses IPTV-org M3U playlists. Those playlists already include DD Tamil SD and DD Tamil HD. Feed IDs in the playlists distinguish variants, such as `DDTamil.in@HD`.
- DD Free Dish is a satellite service. Use the TV's HDMI input for a connected Free Dish receiver. Prasar Bharati lists DD Tamil HD on channel 142 and DD Tamil SD on channel 21 in its November 1, 2026 lineup. [Free Dish service](https://prasarbharati.gov.in/free-dish/) · [Official channel list](https://prasarbharati.gov.in/wp-content/uploads/2026/11/List-of-channel-on-DD_Free_Dish_channels-as-on-01-11-2026.pdf#page=1)
- A configured Tvheadend server with mapped channels exposes an M3U playlist at `http://<server-ip>:9981/playlist`. On a trusted home LAN, a playlist with stream URLs accessible to the TV can be imported using the launcher's **Allow HTTP streams** setting. The importer does not support embedded credentials or automatic ticket renewal. Satellite reception through Tvheadend requires a compatible tuner or SAT>IP source. [Tvheadend requirements](https://docs.tvheadend.org/documentation/installation/requirements) · [Tvheadend playlist FAQ](https://docs.tvheadend.org/documentation/appendices/faq)
