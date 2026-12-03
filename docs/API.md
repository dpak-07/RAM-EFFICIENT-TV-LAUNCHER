# Phone remote

Open **Phone remote** from the left navigation rail to start the LAN browser remote. The TV binds to a private IPv4 address on its active Wi-Fi or Ethernet connection, on port 8765. Pair on a trusted network with the address, QR code and six-digit PIN shown on the TV. The setup dialog closes after pairing. Use **New PIN** if the phone has lost its session. Use **Stop remote** to revoke it.

| Method | Path | Request headers | Result |
| --- | --- | --- | --- |
| GET | / | Host matching the TV link | Browser remote page |
| POST | /pair | X-Pair-Pin | Session token |
| POST | /status | X-Remote-Token | Validates a saved browser session |
| POST | /command | X-Remote-Token, X-Remote-Command | Acknowledgement or plain-text error |
| POST | /import | X-Remote-Token, X-Playlist-Url, X-Import-Type | Opens a TV confirmation |

The server requires the displayed Host and rejects an Origin or fetch-site header indicating a different site. Requests have empty bodies. Pairing expires after two minutes or five attempts. One browser can pair per session. The app process owns the four-hour session. Android can end the process when it reclaims memory. Commands are restricted to the allowlist.

Commands include `home`, `back`, `up`, `down`, `left`, `right`, `ok`, `volumeUp`, `volumeDown`, `mute`, `playPause`, `channelUp` and `channelDown`. Navigation controls the foreground launcher, its channel library, its player, and its input activity. Android controls navigation within third-party apps.
