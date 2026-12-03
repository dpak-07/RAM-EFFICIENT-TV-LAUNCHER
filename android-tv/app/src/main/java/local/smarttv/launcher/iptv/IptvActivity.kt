package local.smarttv.launcher.iptv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import local.smarttv.launcher.Tile
import local.smarttv.launcher.TileAdapter
import local.smarttv.launcher.databinding.IptvLibraryBinding
import kotlinx.coroutines.*

class IptvActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val store by lazy { ChannelStore(applicationContext) }
    private val settings by lazy { getSharedPreferences("iptv", MODE_PRIVATE) }
    private lateinit var binding: IptvLibraryBinding
    private lateinit var columns: GridLayoutManager
    private var entries = emptyList<ChannelStore.Entry>()
    private var visible = emptyList<ChannelStore.Entry>()
    private var filter = ChannelBrowse.ALL
    private var language: String? = null
    private var selectedChannel: Long? = null
    private var query = ""
    private var importing: Job? = null
    private var catalogObserver: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        filter = savedInstanceState?.getString("filter")
            ?: intent.getStringExtra("initial_category") ?: ChannelBrowse.ALL
        language = if (savedInstanceState == null) intent.getStringExtra("initial_language")
            else savedInstanceState.getString("language")
        query = savedInstanceState?.getString("query").orEmpty()
        selectedChannel = savedInstanceState?.getLong("selected", -1L)?.takeIf { it >= 0 }
        binding = IptvLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val screenWidth = resources.configuration.screenWidthDp
        columns = GridLayoutManager(this, ((screenWidth - 201) / 194).coerceIn(2, 5))
        binding.channels.layoutManager = columns
        binding.channels.itemAnimator = null
        binding.add.setOnClickListener { showSources() }
        binding.search.setOnClickListener { input("Search channels", query) { query = it; render() } }
        binding.all.setOnClickListener { filter = ChannelBrowse.ALL; language = null; query = ""; render() }
        binding.tamil.setOnClickListener { filter = ChannelBrowse.ALL; language = "Tamil"; query = ""; render() }
        binding.favorites.setOnClickListener { chooseGroup(ChannelBrowse.FAVORITES) }
        binding.recent.setOnClickListener { chooseGroup(ChannelBrowse.RECENT) }
        binding.language.setOnClickListener { languages() }
        binding.category.setOnClickListener { categories() }
        binding.guide.setOnClickListener { guideChannels() }
        binding.summary.text = "Loading channels…"
        binding.all.requestFocus()
        if (savedInstanceState == null) {
            offeredImport(intent)
            if (intent.getBooleanExtra("show_sources", false)) showSources()
            if (intent.getBooleanExtra("show_search", false)) binding.search.performClick()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        offeredImport(intent)
    }

    private fun offeredImport(intent: Intent) {
        if (intent.hasExtra("offered_url")) tell("Only the verified catalog can add channels")
    }

    override fun onResume() {
        super.onResume()
        catalogObserver = scope.launch {
            launch {
                while (isActive) {
                    withContext(Dispatchers.IO) { VerifiedCatalog.sync(this@IptvActivity, store) }
                    delay(60_000L)
                }
            }
            var first = true
            ChannelStore.catalogChanges.collect {
                val restore = (first && selectedChannel != null) || binding.channels.hasFocus()
                refresh(restore)
                first = false
            }
        }
    }

    override fun onPause() {
        catalogObserver?.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("filter", filter)
        outState.putString("language", language)
        outState.putString("query", query)
        outState.putLong("selected", selectedChannel ?: -1)
        super.onSaveInstanceState(outState)
    }

    private suspend fun refresh(restore: Boolean = selectedChannel != null) {
        entries = withContext(Dispatchers.IO) { store.list() }
        if (binding.channels.hasFocus()) {
            (currentFocus?.tag as? String)?.removePrefix("library:")?.toLongOrNull()?.let { selectedChannel = it }
        }
        render(restoreFocus = restore)
    }

    private fun render(restoreFocus: Boolean = false) {
        visible = ChannelBrowse.filter(entries, filter, language, query)
        val sections = listOfNotNull(
            filter.takeUnless { it == ChannelBrowse.ALL },
            language,
            query.takeIf { it.isNotBlank() }?.let { "“$it”" },
            if (visible.size == entries.size) "${entries.size} channels" else "${visible.size} of ${entries.size} channels"
        )
        binding.summary.text = sections.joinToString("  ·  ")
        binding.all.isSelected = filter == ChannelBrowse.ALL && language == null && query.isBlank()
        binding.tamil.isSelected = language == "Tamil" || filter == "Tamil"
        binding.favorites.isSelected = filter == ChannelBrowse.FAVORITES
        binding.recent.isSelected = filter == ChannelBrowse.RECENT
        binding.language.text = language ?: "Languages"
        binding.language.isSelected = language != null
        val category = filter.takeUnless { it in setOf(ChannelBrowse.ALL, ChannelBrowse.FAVORITES, ChannelBrowse.RECENT, "Tamil") }
        binding.category.text = category ?: "Categories"
        binding.category.isSelected = category != null
        binding.search.isSelected = query.isNotBlank()

        binding.empty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        binding.empty.text = if (entries.isEmpty()) "Use Add channels to import a playlist"
            else "No channels match these filters"
        val motion = getSharedPreferences("home", MODE_PRIVATE).getBoolean("motion", true) &&
            android.animation.ValueAnimator.areAnimatorsEnabled()
        val adapter = TileAdapter(visible.map(::channelTile), motion, scope, stretchBanners = true)
        binding.channels.adapter = adapter
        val index = visible.indexOfFirst { it.id == selectedChannel }
        if (restoreFocus && index >= 0) {
            columns.scrollToPositionWithOffset(index, 0)
            binding.channels.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(view: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    binding.channels.removeOnLayoutChangeListener(this)
                    if (binding.channels.adapter === adapter) {
                        binding.channels.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus()
                    }
                }
            })
        } else {
            columns.scrollToPositionWithOffset(0, 0)
        }
    }

    private fun channelTile(item: ChannelStore.Entry): Tile {
        val channel = item.channel
        val category = ChannelBrowse.categories(channel).first()
        val detail = listOfNotNull(category, ChannelBrowse.languages(channel).firstOrNull(),
            if (item.favorite) "★" else null).joinToString(" · ")
        return Tile("library:${item.id}", channel.name, icon = { ChannelSources.logo(channel.guideId)?.let(::getDrawable) },
            options = { channelOptions(item) }, detail = detail, banner = true, artworkUrl = channel.logoUrl) {
            selectedChannel = item.id
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("id", item.id)
                .putExtra("group", filter).putExtra("language", language).putExtra("query", query))
        }
    }

    private fun channelOptions(item: ChannelStore.Entry) {
        selectedChannel = item.id
        val next = !item.favorite
        AlertDialog.Builder(this).setTitle(item.channel.name)
            .setItems(arrayOf(if (next) "Add to favorites" else "Remove favorite", "TV guide", "Remove channel")) { _, option ->
                when (option) {
                    0 -> scope.launch {
                        withContext(Dispatchers.IO) { store.setFavorite(item.id, next) }
                        refresh()
                    }
                    1 -> showGuide(item)
                    2 -> confirmRemove(item)
                }
            }.show()
    }

    private fun chooseGroup(value: String) {
        filter = value
        selectedChannel = null
        render()
    }

    private fun languages() {
        val items = ChannelBrowse.ordered(entries.flatMap { ChannelBrowse.languages(it.channel) }, ChannelBrowse.featuredLanguages)
        val options = listOf("All languages") + items
        AlertDialog.Builder(this).setTitle("Languages").setItems(options.toTypedArray()) { _, index ->
            language = items.getOrNull(index - 1)
            selectedChannel = null
            render()
        }.show()
    }

    private fun categories() {
        val counts = entries.flatMap { ChannelBrowse.categories(it.channel) }.groupingBy { it }.eachCount()
        val options = listOf(ChannelBrowse.ALL) + ChannelBrowse.ordered(counts.keys, ChannelBrowse.featuredCategories)
        val grid = android.widget.GridLayout(this).apply {
            columnCount = if (resources.configuration.screenWidthDp >= 800) 3 else 2
            setPadding(20, 10, 20, 16)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(grid) }
        val dialog = AlertDialog.Builder(this).setTitle("Explore categories").setView(scroll)
            .setNegativeButton("Close", null).create()
        options.forEach { group ->
            val count = if (group == ChannelBrowse.ALL) entries.size else counts.getValue(group)
            val card = android.widget.Button(this).apply {
                text = "$group\n$count live ${if (count == 1) "channel" else "channels"}"
                isAllCaps = false
                isSelected = filter == group
                isFocusableInTouchMode = true
                gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                setPadding(17, 8, 10, 8)
                setBackgroundResource(local.smarttv.launcher.R.drawable.category_tile)
                setOnClickListener { chooseGroup(group); dialog.dismiss() }
            }
            grid.addView(card, android.widget.GridLayout.LayoutParams().apply {
                width = 0
                height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)
                setMargins(6, 6, 6, 6)
            })
        }
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * .76f).toInt(), -2)
        grid.getChildAt(options.indexOf(filter).coerceAtLeast(0))?.requestFocus()
    }

    private fun showSources() {
        AlertDialog.Builder(this).setTitle("Verified channels")
            .setMessage("This library only shows broadcaster streams that passed playback validation. Raw playlist and stream imports are disabled.")
            .setPositiveButton("Close", null)
            .setNeutralButton("Import TV guide") { _, _ -> input("XMLTV guide URL", "") { importGuide(it) } }
            .show()
    }

    private fun input(title: String, initial: String, submit: (String) -> Unit) {
        val field = EditText(this).apply { setSingleLine(); setText(initial); requestFocus() }
        AlertDialog.Builder(this).setTitle(title).setView(field)
            .setPositiveButton("OK") { _, _ -> submit(field.text.toString().trim()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun guideChannels() {
        val items = visible.filter { it.channel.guideId.isNotBlank() }
        if (items.isEmpty()) {
            tell("The playlist needs tvg-id entries to match an XMLTV guide")
            return
        }
        AlertDialog.Builder(this).setTitle("TV guide")
            .setItems(items.map { it.channel.name }.toTypedArray()) { _, index -> showGuide(items[index]) }.show()
    }

    private fun showGuide(item: ChannelStore.Entry) {
        scope.launch {
            val programmes = withContext(Dispatchers.IO) { store.programmes(item.channel.guideId) }
            val formatter = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
            val now = System.currentTimeMillis()
            val lines = programmes.map {
                val start = if (it.start <= now) "Now" else formatter.format(java.util.Date(it.start))
                "$start   ·   ${it.title}"
            }
            AlertDialog.Builder(this@IptvActivity).setTitle(item.channel.name)
                .setMessage(lines.ifEmpty { listOf("No upcoming guide entries") }.joinToString("\n"))
                .setPositiveButton("Close", null).show()
        }
    }

    private fun confirmRemove(item: ChannelStore.Entry) {
        AlertDialog.Builder(this).setTitle("Remove ${item.channel.name}?")
            .setPositiveButton("Remove") { _, _ ->
                scope.launch {
                    withContext(Dispatchers.IO) { store.delete(item.id) }
                    refresh()
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun importGuide(raw: String) {
        val allowHttp = settings.getBoolean("http", false)
        val uri = Playlist.streamUri(raw, null, allowHttp) ?: run { tell("Enter a valid HTTPS URL"); return }
        loadTask("Importing XMLTV guide") {
            withContext(Dispatchers.IO) { Playlist.fetch(uri, allowHttp) { input, _ -> store.importGuide(input) } }
            tell("TV guide updated")
        }
    }



    private fun loadTask(title: String, task: suspend () -> Unit) {
        if (importing?.isActive == true) return
        val progress = AlertDialog.Builder(this).setTitle(title)
            .setNegativeButton("Cancel") { _, _ -> importing?.cancel() }.create()
        progress.setOnCancelListener { importing?.cancel() }
        progress.show()
        importing = scope.launch {
            try {
                task()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                tell(error.message?.takeIf { error is IllegalStateException || error is IllegalArgumentException }
                    ?: "Unable to complete import")
            } finally {
                progress.dismiss()
            }
        }
    }
    private fun tell(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
