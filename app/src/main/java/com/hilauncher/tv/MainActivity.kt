package com.hilauncher.tv

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hilauncher.tv.data.AppItem
import com.hilauncher.tv.data.AppRepository
import com.hilauncher.tv.data.PosterLoader
import com.hilauncher.tv.data.PrefsManager
import com.hilauncher.tv.data.WatchNextItem
import com.hilauncher.tv.data.WatchNextRepository
import com.hilauncher.tv.system.LocalAdbClient
import com.hilauncher.tv.system.MemoryCleaner
import com.hilauncher.tv.system.NetworkTester
import com.hilauncher.tv.system.PowerController
import com.hilauncher.tv.system.PowerResult
import com.hilauncher.tv.system.ProvisionResult
import com.hilauncher.tv.system.SelfProvisioner
import com.hilauncher.tv.ui.AllAppsDialog
import com.hilauncher.tv.ui.FavoritesAdapter
import com.hilauncher.tv.ui.GlassFocusAnimator
import com.hilauncher.tv.ui.RamGaugeView
import com.hilauncher.tv.ui.SettingsDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : Activity() {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var prefsManager: PrefsManager
    private lateinit var appRepository: AppRepository
    private lateinit var watchNextRepository: WatchNextRepository
    private lateinit var posterLoader: PosterLoader
    private lateinit var localAdbClient: LocalAdbClient
    private lateinit var memoryCleaner: MemoryCleaner
    private lateinit var powerController: PowerController
    private lateinit var selfProvisioner: SelfProvisioner

    private lateinit var rvFavorites: RecyclerView
    private lateinit var bentoGrid: LinearLayout
    private lateinit var bentoRightStack: LinearLayout
    private lateinit var watchNextEmptyCard: LinearLayout
    private lateinit var tvWatchNextEmptyTitle: TextView
    private lateinit var tvWatchNextEmptySubtitle: TextView
    private lateinit var tvAmbientMeta: TextView
    private lateinit var tvGlassToast: TextView
    private lateinit var ramGauge: RamGaugeView

    private lateinit var bentoSlots: List<BentoSlot>
    private lateinit var favoritesAdapter: FavoritesAdapter

    private var allApps: List<AppItem> = emptyList()
    private var detectedWatchNextSources: Set<String> = emptySet()
    private var toastJob: Job? = null
    private var isCleaning = false
    private var isTestingNetwork = false

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            appRepository.clearCaches()
            refreshAppsAndFavorites()
        }
    }

    private data class BentoSlot(
        val card: FrameLayout,
        val poster: ImageView,
        val fallback: LinearLayout,
        val title: TextView,
        val subtitle: TextView,
        val progressTrack: FrameLayout,
        val progressFill: View,
        var loadJob: Job? = null
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefsManager = PrefsManager(this)
        appRepository = AppRepository(this)
        watchNextRepository = WatchNextRepository(this, appRepository)
        posterLoader = PosterLoader(this)
        localAdbClient = LocalAdbClient(this)
        memoryCleaner = MemoryCleaner(this, localAdbClient)
        powerController = PowerController(this, localAdbClient)
        selfProvisioner = SelfProvisioner(this, localAdbClient)

        bindViews()
        setupDockActions()
        setupFavoritesDock()
        registerPackageWatcher()

        refreshAppsAndFavorites(requestInitialFocus = true)
        refreshWatchNext()
        updateRamBadge()
    }

    override fun onResume() {
        super.onResume()
        refreshWatchNext()
        updateRamBadge()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            posterLoader.clear()
        }
        if (level >= TRIM_MEMORY_BACKGROUND) {
            appRepository.clearCaches()
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(packageReceiver) }
        bentoSlots.forEach { it.loadJob?.cancel() }
        posterLoader.clear()
        appRepository.clearCaches()
        uiScope.cancel()
        super.onDestroy()
    }

    @Deprecated("Launcher intercepts Back to stay on Home")
    override fun onBackPressed() {
        if (favoritesAdapter.reorderingPackage != null) {
            finishReorderMode()
            return
        }
        rvFavorites.getChildAt(0)?.requestFocus()
    }

    private fun bindViews() {
        rvFavorites = findViewById(R.id.rvFavorites)
        bentoGrid = findViewById(R.id.bentoGrid)
        bentoRightStack = findViewById(R.id.bentoRightStack)
        watchNextEmptyCard = findViewById(R.id.watchNextEmptyCard)
        tvWatchNextEmptyTitle = findViewById(R.id.tvWatchNextEmptyTitle)
        tvWatchNextEmptySubtitle = findViewById(R.id.tvWatchNextEmptySubtitle)
        tvAmbientMeta = findViewById(R.id.tvAmbientMeta)
        tvGlassToast = findViewById(R.id.tvGlassToast)
        ramGauge = findViewById(R.id.ramGauge)

        bentoSlots = listOf(
            BentoSlot(
                card = findViewById(R.id.bentoCard0),
                poster = findViewById(R.id.ivBentoPoster0),
                fallback = findViewById(R.id.bentoFallback0),
                title = findViewById(R.id.tvBentoTitle0),
                subtitle = findViewById(R.id.tvBentoSub0),
                progressTrack = findViewById(R.id.bentoTrack0),
                progressFill = findViewById(R.id.bentoFill0)
            ),
            BentoSlot(
                card = findViewById(R.id.bentoCard1),
                poster = findViewById(R.id.ivBentoPoster1),
                fallback = findViewById(R.id.bentoFallback1),
                title = findViewById(R.id.tvBentoTitle1),
                subtitle = findViewById(R.id.tvBentoSub1),
                progressTrack = findViewById(R.id.bentoTrack1),
                progressFill = findViewById(R.id.bentoFill1)
            ),
            BentoSlot(
                card = findViewById(R.id.bentoCard2),
                poster = findViewById(R.id.ivBentoPoster2),
                fallback = findViewById(R.id.bentoFallback2),
                title = findViewById(R.id.tvBentoTitle2),
                subtitle = findViewById(R.id.tvBentoSub2),
                progressTrack = findViewById(R.id.bentoTrack2),
                progressFill = findViewById(R.id.bentoFill2)
            )
        )

        bentoSlots.forEach { slot ->
            GlassFocusAnimator.applyRoundedClip(slot.poster, radiusDp = 16.5f)
        }
    }

    private fun updateRamBadge(percent: Int = memoryCleaner.getUsedMemoryPercent()) {
        ramGauge.setPercent(percent)
    }

    private fun setAmbientMeta(text: String) {
        tvAmbientMeta.text = text
    }

    private fun setupDockActions() {
        val btnSpeedTest = findViewById<View>(R.id.btnSpeedTest)
        val btnClean = findViewById<View>(R.id.btnClean)
        val btnSettings = findViewById<View>(R.id.btnSettings)
        val btnPower = findViewById<View>(R.id.btnPower)
        val btnWatchNextSources = findViewById<View>(R.id.btnWatchNextSources)

        attachUtilityFocus(btnSpeedTest, "İnternet Hızı & Ping Testi")
        attachUtilityFocus(btnClean) { "RAM %${memoryCleaner.getUsedMemoryPercent()}  •  Temizlemek için OK" }
        attachUtilityFocus(btnSettings, "Ayarlar")
        attachUtilityFocus(btnPower, "TV'yi Kapat")
        attachUtilityFocus(btnWatchNextSources, "İzlemeye Devam Et Kaynakları")
        GlassFocusAnimator.attach(watchNextEmptyCard, focusedScale = 1.02f, focusedElevationDp = 8f)

        btnSpeedTest.setOnClickListener { triggerNetworkTest() }
        btnClean.setOnClickListener { triggerBackgroundClean() }

        btnSettings.setOnClickListener {
            SettingsDialog.showMainSettings(
                context = this,
                powerController = powerController,
                memoryCleaner = memoryCleaner,
                onOpenSources = { openSourcesDialog() },
                onOpenAllApps = { openAllAppsDialog() },
                onAutoSetupPermissions = { runSelfProvisioning() }
            )
        }

        btnPower.setOnClickListener {
            uiScope.launch {
                when (powerController.sleepTv()) {
                    PowerResult.Slept -> Unit
                    PowerResult.NeedsPermission -> {
                        showGlassToast("TV kapatma için izin gerekiyor")
                        powerController.openAccessibilitySettings()
                    }
                }
            }
        }

        btnPower.setOnLongClickListener {
            uiScope.launch {
                if (powerController.openPowerDialogOrSleep() is PowerResult.NeedsPermission) {
                    showGlassToast("Güç menüsü için izin gerekiyor")
                    powerController.openAccessibilitySettings()
                }
            }
            true
        }

        btnWatchNextSources.setOnClickListener { openSourcesDialog() }
        watchNextEmptyCard.setOnClickListener { openSourcesDialog() }
    }

    private fun attachUtilityFocus(view: View, labelProvider: () -> String) {
        val density = resources.displayMetrics.density
        view.setOnFocusChangeListener { v, hasFocus ->
            v.animate().cancel()
            v.animate()
                .scaleX(if (hasFocus) 1.14f else 1f)
                .scaleY(if (hasFocus) 1.14f else 1f)
                .translationY(if (hasFocus) -2f * density else 0f)
                .setDuration(150L)
                .start()
            if (hasFocus) setAmbientMeta(labelProvider())
        }
    }

    private fun attachUtilityFocus(view: View, staticLabel: String) {
        attachUtilityFocus(view) { staticLabel }
    }

    private fun setupFavoritesDock() {
        favoritesAdapter = FavoritesAdapter(
            appRepository = appRepository,
            onAppClick = { launchApp(it) },
            onAppLongClick = { showFavoriteOptions(it) },
            onAllAppsClick = { openAllAppsDialog() },
            onReorderMove = { pkg, delta ->
                if (prefsManager.moveFavorite(pkg, delta)) {
                    updateFavoritesUi()
                    val newIndex = favoritesAdapter.indexOfPackage(pkg)
                    if (newIndex >= 0) {
                        rvFavorites.scrollToPosition(newIndex)
                        rvFavorites.post {
                            rvFavorites.findViewHolderForAdapterPosition(newIndex)?.itemView?.requestFocus()
                        }
                    }
                }
            },
            onReorderFinish = { finishReorderMode() },
            onFocusLabelChanged = { label -> setAmbientMeta(label) }
        )

        rvFavorites.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvFavorites.itemAnimator = null
        rvFavorites.adapter = favoritesAdapter
    }

    private fun registerPackageWatcher() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        registerReceiver(packageReceiver, filter)
    }

    private fun refreshAppsAndFavorites(requestInitialFocus: Boolean = false) {
        uiScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                appRepository.loadAllLaunchableApps()
            }
            allApps = loaded

            if (!prefsManager.hasInitializedFavorites()) {
                val installedSet = loaded.map { it.packageName }.toSet()
                val initial = PrefsManager.DEFAULT_POPULAR_PACKAGES
                    .filter { installedSet.contains(it) }
                    .ifEmpty { loaded.filter { it.isTvApp }.take(5).map { it.packageName } }
                prefsManager.saveFavorites(initial)
            }

            updateFavoritesUi()

            if (requestInitialFocus) {
                rvFavorites.post {
                    rvFavorites.getChildAt(0)?.requestFocus()
                }
            }
        }
    }

    private fun updateFavoritesUi() {
        val byPkg = allApps.associateBy { it.packageName }
        val favApps = prefsManager.getFavorites().mapNotNull { byPkg[it] }
        favoritesAdapter.submitApps(favApps)
    }

    private fun refreshWatchNext() {
        uiScope.launch {
            val disabled = prefsManager.getDisabledWatchNextPackages()
            val result = withContext(Dispatchers.IO) {
                watchNextRepository.loadWatchNext(disabled)
            }
            detectedWatchNextSources = result.detectedSourcePackages

            if (result.items.isNotEmpty()) {
                watchNextEmptyCard.visibility = View.GONE
                bentoGrid.visibility = View.VISIBLE
                bindBentoItems(result.items.take(3))
            } else {
                bentoGrid.visibility = View.GONE
                watchNextEmptyCard.visibility = View.VISIBLE
                if (!result.hasPermission) {
                    tvWatchNextEmptyTitle.setText(R.string.watch_next_no_permission)
                    tvWatchNextEmptySubtitle.text =
                        "İzinleri otomatik açmak için buraya tıkla (PC gerekmez)"
                    watchNextEmptyCard.setOnClickListener { runSelfProvisioning() }
                } else {
                    tvWatchNextEmptyTitle.setText(R.string.watch_next_empty_title)
                    tvWatchNextEmptySubtitle.setText(R.string.watch_next_empty_subtitle)
                    watchNextEmptyCard.setOnClickListener { openSourcesDialog() }
                }
            }
        }
    }

    private fun bindBentoItems(items: List<WatchNextItem>) {
        bentoRightStack.visibility = if (items.size > 1) View.VISIBLE else View.GONE

        bentoSlots.forEachIndexed { idx, slot ->
            slot.loadJob?.cancel()
            val item = items.getOrNull(idx)
            if (item == null) {
                slot.card.visibility = View.GONE
                return@forEachIndexed
            }

            slot.card.visibility = View.VISIBLE
            slot.title.text = item.title
            slot.subtitle.text = item.subtitle

            val ratio = item.progressRatio
            if (ratio > 0f) {
                slot.progressTrack.visibility = View.VISIBLE
                slot.progressTrack.post {
                    val w = (slot.progressTrack.width * ratio).toInt().coerceAtLeast(4)
                    val lp = slot.progressFill.layoutParams
                    if (lp.width != w) {
                        lp.width = w
                        slot.progressFill.layoutParams = lp
                    }
                }
            } else {
                slot.progressTrack.visibility = View.GONE
            }

            val density = resources.displayMetrics.density
            slot.card.setOnFocusChangeListener { v, hasFocus ->
                v.animate().cancel()
                v.animate()
                    .scaleX(if (hasFocus) 1.035f else 1f)
                    .scaleY(if (hasFocus) 1.035f else 1f)
                    .translationZ(if (hasFocus) 12f * density else 0f)
                    .setDuration(165L)
                    .start()
                if (hasFocus) {
                    setAmbientMeta("${item.title}  •  ${item.subtitle}")
                }
            }

            slot.card.setOnClickListener { launchWatchNext(item) }
            slot.card.setOnLongClickListener {
                prefsManager.setWatchNextSourceEnabled(item.packageName, false)
                showGlassToast("${item.appName} İzlemeye Devam Et'ten gizlendi")
                refreshWatchNext()
                true
            }

            val uri = item.posterUri
            if (!uri.isNullOrBlank()) {
                val cached = posterLoader.getCached(uri)
                if (cached != null) {
                    slot.fallback.visibility = View.GONE
                    slot.poster.scaleType = ImageView.ScaleType.CENTER_CROP
                    slot.poster.setImageBitmap(cached)
                } else {
                    slot.fallback.visibility = View.GONE
                    slot.poster.setImageDrawable(null)
                    slot.loadJob = uiScope.launch {
                        val bmp = posterLoader.load(uri)
                        if (bmp != null) {
                            slot.fallback.visibility = View.GONE
                            slot.poster.scaleType = ImageView.ScaleType.CENTER_CROP
                            slot.poster.setImageBitmap(bmp)
                        } else {
                            showBentoFallback(slot, item.packageName)
                        }
                    }
                }
            } else {
                showBentoFallback(slot, item.packageName)
            }
        }
    }

    private fun showBentoFallback(slot: BentoSlot, packageName: String) {
        slot.fallback.visibility = View.VISIBLE
        val banner = appRepository.getBanner(packageName)
        if (banner != null) {
            slot.poster.scaleType = ImageView.ScaleType.CENTER_CROP
            slot.poster.setImageDrawable(banner)
        } else {
            slot.poster.scaleType = ImageView.ScaleType.CENTER_INSIDE
            slot.poster.setImageDrawable(appRepository.getIcon(packageName))
        }
    }

    private fun runSelfProvisioning() {
        showGlassToast("İzinler otomatik açılıyor… Ekranda onay çıkarsa 'Her zaman izin ver' de", sticky = true)
        uiScope.launch {
            when (selfProvisioner.autoGrantAllPermissions()) {
                ProvisionResult.AllGranted -> {
                    showGlassToast("Tüm izinler otomatik açıldı ✓", durationMs = 3500L)
                    refreshWatchNext()
                    updateRamBadge()
                }
                ProvisionResult.NeedsAdbEnabled -> {
                    // Fallback: at least prompt Device Admin for TV Sleep without ADB
                    if (!powerController.isReady()) {
                        powerController.requestDeviceAdminActivation()
                    }
                    showGlassToast(
                        "Otomatik kurulum için TV Ayarları → Geliştirici Seçenekleri → Ağ/USB Hata Ayıklama'yı açıp tekrar dene",
                        durationMs = 5500L
                    )
                }
            }
        }
    }

    private fun triggerNetworkTest() {
        if (isTestingNetwork) return
        isTestingNetwork = true
        showGlassToast("İnternet hızı ve ping ölçülüyor…", sticky = true)

        uiScope.launch {
            val result = NetworkTester.runTest()
            isTestingNetwork = false
            if (!result.success) {
                showGlassToast("İnternet bağlantısı ölçülemedi")
                return@launch
            }
            val parts = ArrayList<String>(2)
            result.downloadMbps?.let { parts.add(String.format("↓ %.1f Mbps", it)) }
            result.pingMs?.let { parts.add("Ping $it ms") }
            val text = parts.joinToString("  •  ")
            setAmbientMeta(text)
            showGlassToast(text, durationMs = 4500L)
        }
    }

    private fun triggerBackgroundClean() {
        if (isCleaning) return
        isCleaning = true
        showGlassToast("Arka plan temizleniyor…", sticky = true)

        uiScope.launch {
            posterLoader.clear()
            val result = memoryCleaner.cleanBackgroundApps()
            isCleaning = false
            updateRamBadge(result.usedPercent)
            val modeTag = if (result.deepCleanUsed) "Derin temizlik" else "Temizlendi"
            val msg = if (result.freedMb > 0) {
                "$modeTag  •  +${result.freedMb} MB boşaltıldı (RAM %${result.usedPercent})"
            } else {
                "$modeTag  •  ${result.availableMb} / ${result.totalMb} MB boş (RAM %${result.usedPercent})"
            }
            showGlassToast(msg)
        }
    }

    private fun launchApp(app: AppItem) {
        val intent = appRepository.getLaunchIntent(app.packageName)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(intent) }
                .onFailure { showGlassToast("${app.label} açılamadı") }
        } else {
            showGlassToast("${app.label} başlatılamadı")
        }
    }

    private fun launchWatchNext(item: WatchNextItem) {
        val launched = item.intentUri?.takeIf { it.isNotBlank() }?.let { uri ->
            runCatching {
                val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
                true
            }.getOrDefault(false)
        } ?: false

        if (!launched) {
            val fallback = appRepository.getLaunchIntent(item.packageName)
            if (fallback != null) {
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { startActivity(fallback) }
            } else {
                showGlassToast("${item.title} açılamadı")
            }
        }
    }

    private fun openAllAppsDialog() {
        AllAppsDialog.show(
            context = this,
            apps = allApps,
            appRepository = appRepository,
            prefsManager = prefsManager,
            onLaunchApp = { launchApp(it) },
            onAppLongClick = { app, isFav, dismissAllApps, refreshBadge ->
                SettingsDialog.showAllAppActionMenu(
                    context = this,
                    app = app,
                    isFavorite = isFav,
                    onToggleFavorite = {
                        val added = prefsManager.toggleFavorite(app.packageName)
                        refreshBadge(added)
                        updateFavoritesUi()
                        showGlassToast(
                            if (added) "${app.label} favorilere eklendi"
                            else "${app.label} favorilerden çıkarıldı"
                        )
                    },
                    onForceStop = { forceStopSingleApp(app) },
                    onOpenAppInfo = {
                        dismissAllApps()
                        openAppInfo(app)
                    },
                    onUninstall = {
                        dismissAllApps()
                        uninstallApp(app)
                    }
                )
            }
        )
    }

    private fun openSourcesDialog() {
        SettingsDialog.showWatchNextSources(
            context = this,
            allApps = allApps,
            detectedSources = detectedWatchNextSources,
            appRepository = appRepository,
            prefsManager = prefsManager,
            onSourcesChanged = { refreshWatchNext() }
        )
    }

    private fun showFavoriteOptions(app: AppItem) {
        SettingsDialog.showAppActionMenu(
            context = this,
            app = app,
            onStartReorder = { startReorderMode(app) },
            onRemoveFavorite = {
                prefsManager.toggleFavorite(app.packageName)
                updateFavoritesUi()
                showGlassToast("${app.label} favorilerden çıkarıldı")
            },
            onForceStop = { forceStopSingleApp(app) },
            onOpenAppInfo = { openAppInfo(app) },
            onUninstall = { uninstallApp(app) }
        )
    }

    private fun openAppInfo(app: AppItem) {
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", app.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }.onFailure {
            showGlassToast("Uygulama ayarları açılamadı")
        }
    }

    private fun uninstallApp(app: AppItem) {
        runCatching {
            val intent = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.fromParts("package", app.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }.onFailure {
            openAppInfo(app)
        }
    }

    private fun forceStopSingleApp(app: AppItem) {
        uiScope.launch {
            val ok = memoryCleaner.forceStopApp(app.packageName)
            updateRamBadge()
            showGlassToast(
                if (ok) "${app.label} durduruldu" else "${app.label} durdurulamadı"
            )
        }
    }

    private fun startReorderMode(app: AppItem) {
        favoritesAdapter.setReorderingPackage(app.packageName)
        val idx = favoritesAdapter.indexOfPackage(app.packageName)
        if (idx >= 0) {
            rvFavorites.scrollToPosition(idx)
            rvFavorites.post {
                rvFavorites.findViewHolderForAdapterPosition(idx)?.itemView?.requestFocus()
            }
        }
        showGlassToast("◄ ► ${app.label} taşı  •  OK / Geri: Bitir", sticky = true)
    }

    private fun finishReorderMode() {
        val pkg = favoritesAdapter.reorderingPackage ?: return
        favoritesAdapter.setReorderingPackage(null)
        val idx = favoritesAdapter.indexOfPackage(pkg)
        if (idx >= 0) {
            rvFavorites.post {
                rvFavorites.findViewHolderForAdapterPosition(idx)?.itemView?.requestFocus()
            }
        }
        showGlassToast("Sıralama kaydedildi")
    }

    private fun showGlassToast(message: String, sticky: Boolean = false, durationMs: Long = 2800L) {
        toastJob?.cancel()
        tvGlassToast.text = message
        tvGlassToast.visibility = View.VISIBLE
        tvGlassToast.animate().cancel()
        tvGlassToast.animate().alpha(1f).setDuration(180L).start()

        if (!sticky) {
            toastJob = uiScope.launch {
                delay(durationMs)
                tvGlassToast.animate()
                    .alpha(0f)
                    .setDuration(240L)
                    .withEndAction { tvGlassToast.visibility = View.GONE }
                    .start()
            }
        }
    }
}
