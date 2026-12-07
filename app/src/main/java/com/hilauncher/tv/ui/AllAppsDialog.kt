package com.hilauncher.tv.ui

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hilauncher.tv.R
import com.hilauncher.tv.data.AppItem
import com.hilauncher.tv.data.AppRepository
import com.hilauncher.tv.data.PrefsManager

object AllAppsDialog {

    fun show(
        context: Context,
        apps: List<AppItem>,
        appRepository: AppRepository,
        prefsManager: PrefsManager,
        onLaunchApp: (AppItem) -> Unit,
        onAppLongClick: (app: AppItem, isFavorite: Boolean, dismissAllApps: () -> Unit, refreshFavBadge: (Boolean) -> Unit) -> Unit
    ) {
        val dialog = Dialog(context, R.style.Theme_HiLauncher_GlassDialog)
        dialog.setContentView(R.layout.dialog_all_apps)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            decorView.setPadding(0, 0, 0, 0)
            setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
            attributes = attributes.apply {
                x = (24 * context.resources.displayMetrics.density).toInt()
                width = WindowManager.LayoutParams.WRAP_CONTENT
                height = WindowManager.LayoutParams.WRAP_CONTENT
            }
        }

        val rv = dialog.findViewById<RecyclerView>(R.id.rvAllApps)
        rv.layoutManager = GridLayoutManager(context, 3)
        rv.adapter = AllAppsAdapter(
            apps = apps,
            appRepository = appRepository,
            favorites = prefsManager.getFavorites().toMutableSet(),
            onClick = { app ->
                dialog.dismiss()
                onLaunchApp(app)
            },
            onLongClick = { app, isFav, refreshBadge ->
                onAppLongClick(app, isFav, { dialog.dismiss() }, refreshBadge)
            }
        )

        dialog.show()
        rv.post { rv.getChildAt(0)?.requestFocus() }
    }

    private class AllAppsAdapter(
        private val apps: List<AppItem>,
        private val appRepository: AppRepository,
        private val favorites: MutableSet<String>,
        private val onClick: (AppItem) -> Unit,
        private val onLongClick: (AppItem, Boolean, (Boolean) -> Unit) -> Unit
    ) : RecyclerView.Adapter<AllAppsAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_all_app, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.bind(apps[position])
        }

        override fun getItemCount(): Int = apps.size

        inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivIcon: ImageView = itemView.findViewById(R.id.ivAppIcon)
            private val tvLabel: TextView = itemView.findViewById(R.id.tvAppLabel)
            private val tvFavBadge: TextView = itemView.findViewById(R.id.tvFavBadge)

            init {
                GlassFocusAnimator.attach(itemView, focusedScale = 1.05f, focusedElevationDp = 8f)
            }

            fun bind(app: AppItem) {
                ivIcon.setImageDrawable(appRepository.getIcon(app.packageName))
                tvLabel.text = app.label
                tvFavBadge.visibility = if (favorites.contains(app.packageName)) View.VISIBLE else View.GONE

                itemView.setOnClickListener { onClick(app) }
                itemView.setOnLongClickListener {
                    val isFav = favorites.contains(app.packageName)
                    onLongClick(app, isFav) { nowFav ->
                        if (nowFav) favorites.add(app.packageName) else favorites.remove(app.packageName)
                        tvFavBadge.visibility = if (nowFav) View.VISIBLE else View.GONE
                    }
                    true
                }
            }
        }
    }
}
