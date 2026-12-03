package local.smarttv.launcher.iptv

object ChannelBrowse {
    const val ALL = "All channels"
    const val FAVORITES = "Favorites"
    const val RECENT = "Recently watched"
    val featuredLanguages = listOf("Tamil", "Telugu", "Malayalam", "Kannada", "Hindi", "English")
    val featuredCategories = listOf("News", "Business", "Sports", "Movies", "Entertainment", "Music", "Kids", "Devotional", "Documentary")

    private val aliases = mapOf(
        "ta" to "Tamil", "tam" to "Tamil", "தமிழ்" to "Tamil",
        "te" to "Telugu", "tel" to "Telugu", "తెలుగు" to "Telugu",
        "ml" to "Malayalam", "mal" to "Malayalam", "മലയാളം" to "Malayalam",
        "kn" to "Kannada", "kan" to "Kannada", "ಕನ್ನಡ" to "Kannada",
        "hi" to "Hindi", "hin" to "Hindi", "हिन्दी" to "Hindi", "हिंदी" to "Hindi",
        "en" to "English", "eng" to "English", "ar" to "Arabic", "ara" to "Arabic"
    )
    private val separator = Regex("[;,|]")
    private val categoryAliases = mapOf("religious" to "Devotional", "religion" to "Devotional", "movie" to "Movies",
        "sport" to "Sports", "children" to "Kids", "documentaries" to "Documentary")

    fun languages(channel: Channel): Set<String> = buildSet {
        channel.language.split(separator).map { it.trim() }.filter { it.isNotEmpty() }.forEach {
            add(aliases[it.lowercase()] ?: it.lowercase().replaceFirstChar(Char::uppercaseChar))
        }
        if (channel.tamil) add("Tamil")
    }

    fun categories(channel: Channel): Set<String> = channel.group.split(separator)
        .map(String::trim).filter(String::isNotEmpty).map {
            val key = it.lowercase()
            categoryAliases[key] ?: key.replaceFirstChar(Char::uppercaseChar)
        }.toSet().ifEmpty { setOf("General") }

    fun ordered(values: Collection<String>, featured: List<String>): List<String> {
        val available = values.toSet()
        return (featured + available.sorted()).distinct().filter { it in available }
    }

    fun filter(
        entries: List<ChannelStore.Entry>, group: String?, language: String?, query: String
    ): List<ChannelStore.Entry> {
        val items = entries.filter { entry ->
            val channel = entry.channel
            val categoryMatch = when (group) {
                null, ALL -> true
                FAVORITES -> entry.favorite
                RECENT -> entry.watched > 0
                "Tamil" -> "Tamil" in languages(channel)
                else -> categories(channel).any { it.equals(group, true) } || channel.group.equals(group, true)
            }
            categoryMatch && (language == null || language in languages(channel)) &&
                (query.isBlank() || channel.name.contains(query, true) ||
                    categories(channel).any { it.contains(query, true) } ||
                    languages(channel).any { it.contains(query, true) })
        }
        return if (group == RECENT) items.sortedByDescending { it.watched } else items
    }
}
