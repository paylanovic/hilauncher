package com.hilauncher.tv.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.hilauncher.tv.R
import com.hilauncher.tv.data.AppRepository
import com.hilauncher.tv.data.PosterLoader
import com.hilauncher.tv.data.WatchNextItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class WatchNextAdapter(
    private val scope: CoroutineScope,
    private val posterLoader: PosterLoader,
    private val appRepository: AppRepository,
    private val onItemClick: (WatchNextItem) -> Unit,
    private val onItemLongClick: (WatchNextItem) -> Unit
) : RecyclerView.Adapter<WatchNextAdapter.WatchViewHolder>() {

    private var items: List<WatchNextItem> = emptyList()

    fun submitItems(newItems: List<WatchNextItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): WatchViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_watch_next, parent, false)
        return WatchViewHolder(view)
    }

    override fun onBindViewHolder(holder: WatchViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun onViewRecycled(holder: WatchViewHolder) {
        holder.cancelLoad()
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int = items.size

    inner class WatchViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivPoster: ImageView = itemView.findViewById(R.id.ivPoster)
        private val fallbackTextOverlay: LinearLayout = itemView.findViewById(R.id.fallbackTextOverlay)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvTitle)
        private val tvSubtitle: TextView = itemView.findViewById(R.id.tvSubtitle)
        private val progressTrack: FrameLayout = itemView.findViewById(R.id.progressTrack)
        private val progressFill: View = itemView.findViewById(R.id.progressFill)
        private var loadJob: Job? = null

        init {
            GlassFocusAnimator.attach(itemView, focusedScale = 1.06f, focusedElevationDp = 12f)
            GlassFocusAnimator.applyRoundedClip(ivPoster, radiusDp = 18f)
        }

        fun cancelLoad() {
            loadJob?.cancel()
            loadJob = null
        }

        fun bind(item: WatchNextItem) {
            cancelLoad()
            tvTitle.text = item.title
            tvSubtitle.text = item.subtitle

            val ratio = item.progressRatio
            if (ratio > 0f) {
                progressTrack.visibility = View.VISIBLE
                progressTrack.post {
                    val width = (progressTrack.width * ratio).toInt().coerceAtLeast(4)
                    val lp = progressFill.layoutParams
                    if (lp.width != width) {
                        lp.width = width
                        progressFill.layoutParams = lp
                    }
                }
            } else {
                progressTrack.visibility = View.GONE
            }

            val uri = item.posterUri
            if (!uri.isNullOrBlank()) {
                val cached = posterLoader.getCached(uri)
                if (cached != null) {
                    showCleanPoster(cached)
                } else {
                    fallbackTextOverlay.visibility = View.GONE
                    ivPoster.setImageDrawable(null)
                    loadJob = scope.launch {
                        val bmp = posterLoader.load(uri)
                        if (bmp != null) {
                            showCleanPoster(bmp)
                        } else {
                            showFallbackBanner(item.packageName)
                        }
                    }
                }
            } else {
                showFallbackBanner(item.packageName)
            }

            itemView.setOnClickListener { onItemClick(item) }
            itemView.setOnLongClickListener {
                onItemLongClick(item)
                true
            }
        }

        private fun showCleanPoster(bitmap: android.graphics.Bitmap) {
            fallbackTextOverlay.visibility = View.GONE
            ivPoster.scaleType = ImageView.ScaleType.CENTER_CROP
            ivPoster.setImageBitmap(bitmap)
        }

        private fun showFallbackBanner(packageName: String) {
            fallbackTextOverlay.visibility = View.VISIBLE
            val banner = appRepository.getBanner(packageName)
            if (banner != null) {
                ivPoster.scaleType = ImageView.ScaleType.CENTER_CROP
                ivPoster.setImageDrawable(banner)
            } else {
                ivPoster.scaleType = ImageView.ScaleType.CENTER_INSIDE
                ivPoster.setImageDrawable(appRepository.getIcon(packageName))
            }
        }
    }
}
