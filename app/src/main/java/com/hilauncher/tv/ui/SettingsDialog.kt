package com.hilauncher.tv.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hilauncher.tv.R
import com.hilauncher.tv.data.AppItem
import com.hilauncher.tv.data.AppRepository
import com.hilauncher.tv.data.PrefsManager
import com.hilauncher.tv.system.MemoryCleaner
import com.hilauncher.tv.system.PowerController

object SettingsDialog {

    data class RowModel(
        val title: String,
        val subtitle: String? = null,
        val statusText: String? = null,
        val icon: Drawable? = null,
        val onClick: () -> Unit
    )

    private fun createSideDrawerDialog(context: Context): Dialog {
        val dialog = Dialog(context, R.style.Theme_HiLauncher_GlassDialog)
        dialog.setContentView(R.layout.dialog_settings)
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
        return dialog
    }

    private fun createCompactMenuDialog(context: Context): Dialog {
        val dialog = Dialog(context, R.style.Theme_HiLauncher_GlassDialog)
        dialog.setContentView(R.layout.dialog_compact_menu)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            decorView.setPadding(0, 0, 0, 0)
            setGravity(Gravity.CENTER)
            attributes = attributes.apply {
                width = WindowManager.LayoutParams.WRAP_CONTENT
                height = WindowManager.LayoutParams.WRAP_CONTENT
            }
        }
        return dialog
    }

    fun showMainSettings(
        context: Context,
        powerController: PowerController,
        memoryCleaner: MemoryCleaner,
        onOpenSources: () -> Unit,
        onOpenAllApps: () -> Unit,
        onAutoSetupPermissions: () -> Unit
    ) {
        val dialog = createSideDrawerDialog(context)

        dialog.findViewById<TextView>(R.id.tvModalTitle).text = "Ayarlar"
        dialog.findViewById<TextView>(R.id.tvModalSubtitle).text = "HiLauncher"

        val mem = memoryCleaner.getMemorySnapshot()
        val statusPill = dialog.findViewById<LinearLayout>(R.id.drawerStatusPill)
        statusPill.visibility = View.VISIBLE
        dialog.findViewById<RamGaugeView>(R.id.drawerRamGauge).setPercent(mem.usedPercent)
        dialog.findViewById<TextView>(R.id.tvDrawerStatusText).text =
            "Sistem %${mem.usedPercent}  •  ${mem.systemAvailMb} MB boş"

        val powerReady = powerController.isReady()
        val rows = listOf(
            RowModel(
                title = "İzlemeye Devam Et",
                subtitle = "Kaynak uygulamaları aç / kapat",
                statusText = "›",
                onClick = {
                    dialog.dismiss()
                    onOpenSources()
                }
            ),
            RowModel(
                title = "Uygulamalar & Favoriler",
                subtitle = "Favori ekle, çıkar veya kaldır",
                statusText = "›",
                onClick = {
                    dialog.dismiss()
                    onOpenAllApps()
                }
            ),
            RowModel(
                title = "Tüm İzinleri Otomatik Aç",
                subtitle = "PC olmadan Watch Next, Home & Kapatma",
                statusText = if (powerReady) "Hazır" else "Kur",
                onClick = {
                    dialog.dismiss()
                    onAutoSetupPermissions()
                }
            ),
            RowModel(
                title = "Android TV Ayarları",
                subtitle = "Ağ, görüntü, ses ve cihaz",
                statusText = "›",
                onClick = {
                    dialog.dismiss()
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
        )

        val rv = dialog.findViewById<RecyclerView>(R.id.rvSettingsList)
        rv.layoutManager = LinearLayoutManager(context)
        rv.adapter = SimpleRowAdapter(rows)

        dialog.findViewById<TextView>(R.id.tvMemoryFooter).text =
            "HiLauncher ~${mem.appPssMb} MB  •  v1.0"

        dialog.show()
        rv.post { rv.getChildAt(0)?.requestFocus() }
    }

    fun showWatchNextSources(
        context: Context,
        allApps: List<AppItem>,
        detectedSources: Set<String>,
        appRepository: AppRepository,
        prefsManager: PrefsManager,
        onSourcesChanged: () -> Unit
    ) {
        val dialog = createSideDrawerDialog(context)

        dialog.findViewById<TextView>(R.id.tvModalTitle).text = "Kaynaklar"
        dialog.findViewById<TextView>(R.id.tvModalSubtitle).text =
            "İzlemeye Devam Et satırındaki uygulamalar"
        dialog.findViewById<TextView>(R.id.tvMemoryFooter).text =
            "OK ile aç veya kapat — değişiklikler anında uygulanır"

        val sortedApps = allApps.sortedWith(
            compareByDescending<AppItem> { detectedSources.contains(it.packageName) }
                .thenByDescending { it.isTvApp }
                .thenBy { it.label.lowercase() }
        )

        val rv = dialog.findViewById<RecyclerView>(R.id.rvSettingsList)
        rv.layoutManager = LinearLayoutManager(context)
        rv.adapter = SourceToggleAdapter(
            apps = sortedApps,
            detectedSources = detectedSources,
            appRepository = appRepository,
            prefsManager = prefsManager,
            onToggled = onSourcesChanged
        )

        dialog.show()
        rv.post { rv.getChildAt(0)?.requestFocus() }
    }

    fun showAppActionMenu(
        context: Context,
        app: AppItem,
        onStartReorder: () -> Unit,
        onRemoveFavorite: () -> Unit,
        onForceStop: () -> Unit,
        onOpenAppInfo: () -> Unit,
        onUninstall: () -> Unit
    ) {
        val dialog = createCompactMenuDialog(context)

        dialog.findViewById<TextView>(R.id.tvModalTitle).text = app.label
        dialog.findViewById<TextView>(R.id.tvModalSubtitle).text = app.packageName

        val rows = listOf(
            RowModel(
                title = "Sırasını Taşı",
                statusText = "◄ ►",
                onClick = { dialog.dismiss(); onStartReorder() }
            ),
            RowModel(
                title = "Zorla Durdur",
                onClick = { dialog.dismiss(); onForceStop() }
            ),
            RowModel(
                title = "Uygulama Ayarları",
                statusText = "›",
                onClick = { dialog.dismiss(); onOpenAppInfo() }
            ),
            RowModel(
                title = "Favorilerden Çıkar",
                onClick = { dialog.dismiss(); onRemoveFavorite() }
            ),
            RowModel(
                title = "Uygulamayı Sil",
                onClick = { dialog.dismiss(); onUninstall() }
            )
        )

        val rv = dialog.findViewById<RecyclerView>(R.id.rvSettingsList)
        rv.layoutManager = LinearLayoutManager(context)
        rv.adapter = SimpleRowAdapter(rows)

        dialog.show()
        rv.post { rv.getChildAt(0)?.requestFocus() }
    }

    fun showAllAppActionMenu(
        context: Context,
        app: AppItem,
        isFavorite: Boolean,
        onToggleFavorite: () -> Unit,
        onForceStop: () -> Unit,
        onOpenAppInfo: () -> Unit,
        onUninstall: () -> Unit
    ) {
        val dialog = createCompactMenuDialog(context)

        dialog.findViewById<TextView>(R.id.tvModalTitle).text = app.label
        dialog.findViewById<TextView>(R.id.tvModalSubtitle).text = app.packageName

        val rows = listOf(
            RowModel(
                title = if (isFavorite) "Favorilerden Çıkar" else "Favorilere Ekle",
                statusText = if (isFavorite) "★" else "+",
                onClick = { dialog.dismiss(); onToggleFavorite() }
            ),
            RowModel(
                title = "Zorla Durdur",
                onClick = { dialog.dismiss(); onForceStop() }
            ),
            RowModel(
                title = "Uygulama Ayarları",
                statusText = "›",
                onClick = { dialog.dismiss(); onOpenAppInfo() }
            ),
            RowModel(
                title = "Uygulamayı Sil",
                onClick = { dialog.dismiss(); onUninstall() }
            )
        )

        val rv = dialog.findViewById<RecyclerView>(R.id.rvSettingsList)
        rv.layoutManager = LinearLayoutManager(context)
        rv.adapter = SimpleRowAdapter(rows)

        dialog.show()
        rv.post { rv.getChildAt(0)?.requestFocus() }
    }

    private class SimpleRowAdapter(
        private val rows: List<RowModel>
    ) : RecyclerView.Adapter<SimpleRowAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_settings_row, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(rows[position])
        override fun getItemCount(): Int = rows.size

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivIcon: ImageView = itemView.findViewById(R.id.ivRowIcon)
            private val tvTitle: TextView = itemView.findViewById(R.id.tvRowTitle)
            private val tvSubtitle: TextView = itemView.findViewById(R.id.tvRowSubtitle)
            private val tvStatus: TextView = itemView.findViewById(R.id.tvRowStatus)
            private val ivToggle: ImageView = itemView.findViewById(R.id.ivRowToggle)

            fun bind(row: RowModel) {
                ivToggle.visibility = View.GONE
                if (row.icon != null) {
                    ivIcon.setImageDrawable(row.icon)
                    ivIcon.visibility = View.VISIBLE
                } else {
                    ivIcon.visibility = View.GONE
                }

                tvTitle.text = row.title
                if (!row.subtitle.isNullOrBlank()) {
                    tvSubtitle.text = row.subtitle
                    tvSubtitle.visibility = View.VISIBLE
                } else {
                    tvSubtitle.visibility = View.GONE
                }

                if (!row.statusText.isNullOrBlank()) {
                    tvStatus.text = row.statusText
                    tvStatus.visibility = View.VISIBLE
                } else {
                    tvStatus.visibility = View.GONE
                }

                itemView.setOnClickListener { row.onClick() }
            }
        }
    }

    private class SourceToggleAdapter(
        private val apps: List<AppItem>,
        private val detectedSources: Set<String>,
        private val appRepository: AppRepository,
        private val prefsManager: PrefsManager,
        private val onToggled: () -> Unit
    ) : RecyclerView.Adapter<SourceToggleAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_settings_row, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(apps[position])
        override fun getItemCount(): Int = apps.size

        inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivIcon: ImageView = itemView.findViewById(R.id.ivRowIcon)
            private val tvTitle: TextView = itemView.findViewById(R.id.tvRowTitle)
            private val tvSubtitle: TextView = itemView.findViewById(R.id.tvRowSubtitle)
            private val tvStatus: TextView = itemView.findViewById(R.id.tvRowStatus)
            private val ivToggle: ImageView = itemView.findViewById(R.id.ivRowToggle)

            init {
                GlassFocusAnimator.applyRoundedClip(ivIcon, radiusDp = 6f)
            }

            fun bind(app: AppItem) {
                tvStatus.visibility = View.GONE
                ivToggle.visibility = View.VISIBLE
                ivIcon.visibility = View.VISIBLE
                ivIcon.setImageDrawable(appRepository.getIcon(app.packageName))
                tvTitle.text = app.label

                val hasActiveContent = detectedSources.contains(app.packageName)
                if (hasActiveContent) {
                    tvSubtitle.text = "Aktif içerik var"
                    tvSubtitle.visibility = View.VISIBLE
                } else {
                    tvSubtitle.visibility = View.GONE
                }

                applyToggle(prefsManager.isWatchNextSourceEnabled(app.packageName))

                itemView.setOnClickListener {
                    val next = !prefsManager.isWatchNextSourceEnabled(app.packageName)
                    prefsManager.setWatchNextSourceEnabled(app.packageName, next)
                    applyToggle(next)
                    onToggled()
                }
            }

            private fun applyToggle(enabled: Boolean) {
                ivToggle.setImageResource(
                    if (enabled) R.drawable.ic_toggle_on else R.drawable.ic_toggle_off
                )
            }
        }
    }
}
