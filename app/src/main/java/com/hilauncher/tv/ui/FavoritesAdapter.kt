package com.hilauncher.tv.ui

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.hilauncher.tv.R
import com.hilauncher.tv.data.AppItem
import com.hilauncher.tv.data.AppRepository

sealed class FavoriteTile {
    data class App(val item: AppItem) : FavoriteTile()
    data object AllApps : FavoriteTile()
}

class FavoritesAdapter(
    private val appRepository: AppRepository,
    private val onAppClick: (AppItem) -> Unit,
    private val onAppLongClick: (AppItem) -> Unit,
    private val onAllAppsClick: () -> Unit,
    private val onReorderMove: (packageName: String, delta: Int) -> Unit,
    private val onReorderFinish: () -> Unit,
    private val onFocusLabelChanged: (String) -> Unit
) : RecyclerView.Adapter<FavoritesAdapter.TileViewHolder>() {

    private var tiles: List<FavoriteTile> = listOf(FavoriteTile.AllApps)
    var reorderingPackage: String? = null
        private set

    fun submitApps(apps: List<AppItem>) {
        tiles = apps.map { FavoriteTile.App(it) } + FavoriteTile.AllApps
        notifyDataSetChanged()
    }

    fun setReorderingPackage(packageName: String?) {
        reorderingPackage = packageName
        notifyDataSetChanged()
    }

    fun indexOfPackage(packageName: String): Int {
        return tiles.indexOfFirst { it is FavoriteTile.App && it.item.packageName == packageName }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_favorite_app, parent, false)
        return TileViewHolder(view)
    }

    override fun onBindViewHolder(holder: TileViewHolder, position: Int) {
        holder.bind(tiles[position])
    }

    override fun getItemCount(): Int = tiles.size

    inner class TileViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivIcon: ImageView = itemView.findViewById(R.id.ivIcon)
        private var currentLabel: String = ""

        init {
            val density = itemView.resources.displayMetrics.density
            GlassFocusAnimator.applyRoundedClip(ivIcon, radiusDp = 11.5f)
            itemView.setOnFocusChangeListener { v, hasFocus ->
                v.animate().cancel()
                v.animate()
                    .scaleX(if (hasFocus) 1.15f else 1f)
                    .scaleY(if (hasFocus) 1.15f else 1f)
                    .translationY(if (hasFocus) -3f * density else 0f)
                    .translationZ(if (hasFocus) 10f * density else 0f)
                    .setDuration(155L)
                    .start()
                if (hasFocus && currentLabel.isNotBlank()) {
                    onFocusLabelChanged(currentLabel)
                }
            }
        }

        fun bind(tile: FavoriteTile) {
            val density = itemView.resources.displayMetrics.density
            when (tile) {
                is FavoriteTile.App -> {
                    currentLabel = tile.item.label
                    val isReorderingThis = reorderingPackage == tile.item.packageName
                    itemView.setBackgroundResource(
                        if (isReorderingThis) R.drawable.glass_card_reorder_bg
                        else R.drawable.glass_dock_item_bg
                    )

                    ivIcon.setPadding(0, 0, 0, 0)
                    ivIcon.scaleType = ImageView.ScaleType.CENTER_CROP
                    ivIcon.setImageDrawable(appRepository.getIcon(tile.item.packageName))

                    itemView.setOnClickListener {
                        if (reorderingPackage != null) onReorderFinish() else onAppClick(tile.item)
                    }

                    itemView.setOnLongClickListener {
                        if (reorderingPackage != null) onReorderFinish() else onAppLongClick(tile.item)
                        true
                    }

                    itemView.setOnKeyListener { _, keyCode, event ->
                        if (reorderingPackage != tile.item.packageName) return@setOnKeyListener false
                        if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener true

                        when (keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                onReorderMove(tile.item.packageName, -1)
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                onReorderMove(tile.item.packageName, 1)
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_BACK -> {
                                onReorderFinish()
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_DPAD_DOWN -> true
                            else -> false
                        }
                    }
                }

                FavoriteTile.AllApps -> {
                    currentLabel = itemView.context.getString(R.string.all_apps_tile)
                    itemView.setBackgroundResource(R.drawable.glass_dock_item_bg)
                    val pad = (11f * density).toInt()
                    ivIcon.setPadding(pad, pad, pad, pad)
                    ivIcon.scaleType = ImageView.ScaleType.FIT_CENTER
                    ivIcon.setImageResource(R.drawable.ic_apps)
                    itemView.setOnClickListener {
                        if (reorderingPackage != null) onReorderFinish() else onAllAppsClick()
                    }
                    itemView.setOnLongClickListener(null)
                    itemView.setOnKeyListener(null)
                }
            }
        }
    }
}
