package local.smarttv.launcher

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable.Orientation
import local.smarttv.launcher.databinding.DeviceCardBinding
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.DiffUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import local.smarttv.launcher.databinding.AppCardBinding
import local.smarttv.launcher.databinding.ChannelBannerBinding
import local.smarttv.launcher.databinding.TileBinding
import local.smarttv.launcher.iptv.ChannelArtwork

internal data class Tile(
    val key: String,
    val label: String,
    val icon: (() -> Drawable?)? = null,
    val options: (() -> Unit)? = null,
    val detail: String? = null,
    val banner: Boolean = false,
    val artworkUrl: String? = null,
    val appCard: Boolean = false,
    val appArtwork: (suspend () -> AppArtwork.Image?)? = null,
    val state: String? = null,
    val deviceCard: Boolean = false,
    val action: () -> Unit
)

internal class TileAdapter(
    private var tiles: List<Tile>,
    private val effectsEnabled: Boolean,
    private val scope: CoroutineScope,
    private val stretchBanners: Boolean = false,
    private val appCardWidth: Int = 0,
    private val deviceCardWidth: Int = 0
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private class DeviceHolder(val binding: DeviceCardBinding) : RecyclerView.ViewHolder(binding.root)
    private class AppHolder(val binding: AppCardBinding) : RecyclerView.ViewHolder(binding.root) {
        var artwork: Job? = null
    }

    init { setHasStableIds(true) }

    override fun getItemId(position: Int): Long = tiles[position].key.fold(1125899906842597L) { hash, char ->
        hash * 31 + char.code
    }

    fun submit(next: List<Tile>) {
        val previous = tiles
        val changes = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = previous.size
            override fun getNewListSize() = next.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                previous[oldItemPosition].key == next[newItemPosition].key
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val old = previous[oldItemPosition]
                val new = next[newItemPosition]
                return old.label == new.label && old.detail == new.detail && old.artworkUrl == new.artworkUrl &&
                    old.state == new.state && old.banner == new.banner && old.appCard == new.appCard && old.deviceCard == new.deviceCard
            }
        })
        tiles = next
        changes.dispatchUpdatesTo(this)
    }
    private class TileHolder(val binding: TileBinding) : RecyclerView.ViewHolder(binding.root)
    private class BannerHolder(val binding: ChannelBannerBinding) : RecyclerView.ViewHolder(binding.root) {
        var artwork: Job? = null
    }

    override fun getItemViewType(position: Int) = when {
        tiles[position].banner -> 1
        tiles[position].appCard -> 2
        tiles[position].deviceCard -> 3
        else -> 0
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == 1) {
            val banner = ChannelBannerBinding.inflate(inflater, parent, false)
            if (stretchBanners) {
                val params = banner.root.layoutParams
                params.width = ViewGroup.LayoutParams.MATCH_PARENT
                banner.root.layoutParams = params
            }
            BannerHolder(banner)
        }
        else if (viewType == 2) {
            val card = AppCardBinding.inflate(inflater, parent, false)
            if (appCardWidth > 0) card.root.layoutParams = card.root.layoutParams.apply { width = appCardWidth }
            AppHolder(card)
        } else if (viewType == 3) {
            val card = DeviceCardBinding.inflate(inflater, parent, false)
            if (deviceCardWidth > 0) card.root.layoutParams = card.root.layoutParams.apply { width = deviceCardWidth }
            DeviceHolder(card)
        } else TileHolder(TileBinding.inflate(inflater, parent, false))
    }

    override fun getItemCount() = tiles.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val tile = tiles[position]
        when (holder) {
            is BannerHolder -> bindBanner(holder, tile)
            is DeviceHolder -> with(holder.binding) {
                label.text = tile.label
                icon.setImageDrawable(tile.icon?.invoke())
                detail.text = tile.detail
                status.text = tile.state
                status.setTextColor(root.context.getColor(when (tile.state) {
                    "Connected" -> R.color.cyan
                    "Disconnected" -> R.color.device_offline
                    else -> R.color.lavender
                }))
            }
            is AppHolder -> with(holder.binding) {
                label.text = tile.label
                holder.artwork?.cancel()
                icon.setImageDrawable(null)
                initial.text = tile.label.take(1).uppercase()
                initial.visibility = View.VISIBLE
                setArtworkColor(appArtwork, 0xff282e40.toInt())
                holder.artwork = scope.launch {
                    val image = tile.appArtwork?.invoke() ?: return@launch
                    val padding = if (image.banner) 0 else (8 * icon.resources.displayMetrics.density).toInt()
                    icon.setPadding(padding, padding, padding, padding)
                    icon.setImageBitmap(image.bitmap)
                    setArtworkColor(appArtwork, image.tint)
                    appArtwork.clipToOutline = true
                    initial.visibility = View.INVISIBLE
                }
            }
            is TileHolder -> with(holder.binding) {
                label.text = tile.label
                detail.text = tile.detail
                detail.visibility = if (tile.detail.isNullOrBlank()) View.GONE else View.VISIBLE
                val image = tile.icon?.invoke()
                icon.setImageDrawable(image)
                icon.visibility = if (image == null) View.GONE else View.VISIBLE
            }
        }
        bindInteraction(holder, tile)
    }

    private fun setArtworkColor(view: View, color: Int) {
        view.background = GradientDrawable(Orientation.TOP_BOTTOM, intArrayOf(color, color)).apply {
            cornerRadius = 10 * view.resources.displayMetrics.density
        }
    }

    private fun bindBanner(holder: BannerHolder, tile: Tile) = with(holder.binding) {
        holder.artwork?.cancel()
        label.text = tile.label
        detail.text = tile.detail
        monogram.text = tile.label.split(' ').filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.take(1) }.uppercase()
        val colors = colorPairs[Math.floorMod(tile.label.hashCode(), colorPairs.size)]
        artwork.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = 14 * artwork.resources.displayMetrics.density
            setStroke((1 * artwork.resources.displayMetrics.density).toInt().coerceAtLeast(1), 0x26FFFFFF)
        }
        val local = tile.icon?.invoke()
        logo.setImageDrawable(local)
        logo.visibility = if (local == null) View.INVISIBLE else View.VISIBLE
        monogram.visibility = if (local == null) View.VISIBLE else View.INVISIBLE
        val address = tile.artworkUrl
        if (local == null && !address.isNullOrBlank()) {
            holder.artwork = scope.launch {
                val image = ChannelArtwork.load(address) ?: return@launch
                logo.setImageBitmap(image)
                logo.visibility = View.VISIBLE
                monogram.visibility = View.INVISIBLE
            }
        }
    }

    private fun bindInteraction(holder: RecyclerView.ViewHolder, tile: Tile) = with(holder.itemView) {
        tag = tile.key
        isFocusableInTouchMode = true
        setOnClickListener { tiles.getOrNull(holder.bindingAdapterPosition)?.action?.invoke() }
        setOnLongClickListener {
            val action = tiles.getOrNull(holder.bindingAdapterPosition)?.options
            action?.invoke()
            action != null
        }
        isLongClickable = tile.options != null
        bindGlassFocus(this, effectsEnabled)
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is BannerHolder) holder.artwork?.cancel()
        if (holder is AppHolder) holder.artwork?.cancel()
        holder.itemView.animate().cancel()
        super.onViewRecycled(holder)
    }

    private companion object {
        val colorPairs = arrayOf(
            intArrayOf(0x982A3B68.toInt(), 0xCC161B33.toInt()),
            intArrayOf(0x922E4D64.toInt(), 0xCC131E2E.toInt()),
            intArrayOf(0x924B305C.toInt(), 0xCC1B1432.toInt()),
            intArrayOf(0x922B4362.toInt(), 0xCC131A30.toInt())
        )
    }
}

internal fun bindGlassFocus(view: View, effectsEnabled: Boolean, focusedScale: Float = 1.045f) = with(view) {
    animate().cancel()
    val scale = if (effectsEnabled && hasFocus()) focusedScale else 1f
    scaleX = scale
    scaleY = scale
    translationZ = if (hasFocus()) 1f else 0f
    setOnFocusChangeListener { target, focused ->
        target.animate().cancel()
        val elevation = if (focused) 4f * target.resources.displayMetrics.density else 0f
        val next = if (effectsEnabled && focused) focusedScale else 1f
        if (effectsEnabled) {
            target.animate().scaleX(next).scaleY(next).translationZ(elevation).setDuration(170L)
                .setInterpolator(android.view.animation.OvershootInterpolator(0.85f)).start()
        } else {
            target.scaleX = next
            target.scaleY = next
            target.translationZ = elevation
        }
    }
}
