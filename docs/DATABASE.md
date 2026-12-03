# Storage

Private SharedPreferences persist launcher appearance, favorite apps, hidden apps, ordering, and bounded app history. The local phone-remote session lives in memory.

IPTV uses SQLite in channels.db. A unique URL identifies each channel. Reimporting it updates metadata and keeps the associated favorite flag and last-played time. Imports are transactional. The library is capped at 10,000 channels. Schema version 2 adds XMLTV IDs, HLS metadata, and a programme table indexed by channel ID and scheduled time. XMLTV imports replace the previous guide atomically and skip expired programmes. Guide viewing matches the playlist's `tvg-id` with the XMLTV programme channel ID.

Schema version 3 stores HTTPS playlist artwork URLs. Visible banners fetch images on demand at a bounded size and reuse a small in-memory cache.
