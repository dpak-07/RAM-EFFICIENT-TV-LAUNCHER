package local.smarttv.launcher.iptv

import local.smarttv.launcher.R

object ChannelSources {
    data class PlaylistSource(val label: String, val url: String, val language: String? = null)

    const val tamilPlaylist = "https://iptv-org.github.io/iptv/languages/tam.m3u"
    val expandedCatalogs = listOf(
        PlaylistSource("India · IPTV-org", "https://iptv-org.github.io/iptv/countries/in.m3u"),
        PlaylistSource("Telugu · IPTV-org", "https://iptv-org.github.io/iptv/languages/tel.m3u", "Telugu"),
        PlaylistSource("Malayalam · IPTV-org", "https://iptv-org.github.io/iptv/languages/mal.m3u", "Malayalam"),
        PlaylistSource("Kannada · IPTV-org", "https://iptv-org.github.io/iptv/languages/kan.m3u", "Kannada"),
        PlaylistSource("Hindi · IPTV-org", "https://iptv-org.github.io/iptv/languages/hin.m3u", "Hindi")
    )
    val automaticCatalogs = listOf(PlaylistSource("Tamil · IPTV-org", tamilPlaylist, "Tamil")) + expandedCatalogs
    val community = automaticCatalogs +
        PlaylistSource("Worldwide · IPTV-org", "https://iptv-org.github.io/iptv/index.m3u")

    // Source pages and artwork attribution are listed in docs/CHANNEL_SOURCES.md.
    val broadcaster = listOf(
        Channel("https://gemtv.circle7stream.com/gem/fcce47a8559e30755582c396ce7fce9e.sdp/playlist.m3u8",
            "Gem TV", "News", "Tamil", "GemTV.in@SD", hls = true),
        Channel("https://ktismaservers.in:3161/live/mahimaitvlive.m3u8",
            "Mahimai TV", "Devotional", "Tamil", "MahimaiTV.in@SD", hls = true),
        Channel("https://account33.livebox.co.in/jesushelpshls/live.m3u8",
            "Arputhar Yesu TV", "Devotional", "Tamil", "ArputharYesuTV.in@SD", hls = true)
    )

    val expansion = listOf(
        Channel("https://aasthaott.akamaized.net/110923/smil:aasthatamil.smil/playlist.m3u8",
            "Aastha Tamil", "Devotional", "Tamil", "AasthaTamil.in@SD", hls = true,
            logoUrl = "https://i.imgur.com/YQK9ewf.png"),
        Channel("https://tv-trtworld.medya.trt.com.tr/master.m3u8",
            "TRT World", "News", "English", "TRTWorld.tr", hls = true),
        Channel("https://tv-trtarabi.medya.trt.com.tr/master.m3u8",
            "TRT Arabi", "News", "Arabic", "TRTArabi.tr", hls = true),
        Channel("https://dq1c55erlhlb2.cloudfront.net/out/v1/prod-mtai-live-shared/prod_mta1_world_main/prod_mta1_world_main-origin-v1/index-hls.m3u8",
            "MTA1 World", "Devotional", "", "MTA1World.uk", hls = true)
    )

    fun logo(guideId: String): Int? = when (guideId.substringBefore('@')) {
        "GemTV.in" -> R.drawable.logo_gem
        "MahimaiTV.in" -> R.drawable.logo_mahimai
        "ArputharYesuTV.in" -> R.drawable.logo_arputhar
        "MTA1World.uk" -> R.drawable.logo_mta
        "TRTWorld.tr" -> R.drawable.logo_trt_world
        "TRTArabi.tr" -> R.drawable.logo_trt_arabi
        else -> null
    }
}
