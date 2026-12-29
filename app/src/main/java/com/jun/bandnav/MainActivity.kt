package com.jun.bandnav

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import com.jun.bandnav.ui.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import com.jun.bandnav.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.band.BandLink
import com.jun.bandnav.band.XiaomiCrypto
import com.jun.bandnav.ui.BandNavTheme
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Card

class MainActivity : ComponentActivity() {
    internal lateinit var prefs: Prefs
    internal lateinit var engine: TurnEngine

    // Trạng thái dùng chung cho các màn hình
    /** Tăng mỗi khi nhật ký có dòng mới. */
    internal val logTick = mutableIntStateOf(0)
    /** Trang Nhật ký đã dựng gần nhất. */
    @Volatile internal var logView: LogView? = null
    /** Khoảng ngày đang xem ở trang Nhật ký, null = hôm nay. */
    internal val logRange = mutableStateOf<Pair<java.time.LocalDate, java.time.LocalDate>?>(null)
    /** Tăng khi cài đặt đổi từ một bảng trượt, để trang Cài đặt vẽ lại. */
    internal val prefsTick = mutableIntStateOf(0)
    /** Tab đang mở: 0 Trang chính, 1 Cài đặt, 2 Nhật ký. */
    internal val tab = mutableIntStateOf(0)
    /** Trang con của Cài đặt: 0 trang đầu, 1 Band, 2 Nâng cao. */
    internal val settingsPage = mutableIntStateOf(0)
    /** Chế độ giao diện app: 0 theo máy, 1 sáng, 2 tối. */
    internal val appTheme = mutableIntStateOf(0)
    /** Bản mới cần báo ở Trang chính, null = không có. */
    internal val newVersion = mutableStateOf<NewVersion?>(null)
    internal val appVersion: String by lazy { try { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() } catch (e: Exception) { "" } }

    internal fun refreshUpdate() {
        newVersion.value = Updates.toShow(prefs, appVersion)
        if (!prefs.setupDone || SelfNav.active || !prefs.updateOn) return
        Thread { if (Updates.check(prefs)) runOnUiThread { newVersion.value = Updates.toShow(prefs, appVersion) } }.start()
    }

    /** Bảng bản mới: mở sẵn nội dung (bấm "Xem"), hay thu gọn (tự hiện). */
    internal var updateFull = true
    internal fun openUpdate(full: Boolean) { updateFull = full; sheet.value = Sheet.UPDATE }

    /** Trang chính đang hiện phần chỉ hướng tràn lên thanh trạng thái (đang dẫn đường). */
    internal val tealTop = mutableStateOf(false)
    /** Trang chính đang mở màn "Gần đây" (xem tất cả). */
    internal val recentOpen = mutableStateOf(false)
    /** Bảng trượt từ dưới lên đang mở. */
    internal val sheet = mutableStateOf<Sheet?>(null)
    internal var sheetLast = Sheet.ALERT
    /** Nơi đang mở bảng Lưu địa điểm. */
    internal val saveTarget = mutableStateOf<Place?>(null)
    /** File nơi đã lưu vừa đọc, đang chờ xác nhận nhập. */
    internal val importPlan = mutableStateOf<SavedFile.Plan?>(null)
    internal val createSaved = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { it?.let(::writeSaved) }
    internal val openSaved = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { it?.let(::readSaved) }
    internal val resumeTick = mutableIntStateOf(0)
    internal val linkState = mutableStateOf<LinkState>(LinkState.Idle)
    /** Bước đang mở của trình cài đặt (0..3), null = đang ở màn chính. */
    internal val wizardStep = mutableStateOf<Int?>(null)
    /** Đang mở màn Chạy thử. */
    internal val simOpen = mutableStateOf(false)
    /** Màn tìm điểm đến được mở để chọn tuyến cho Chạy mô phỏng (không phải để đi thật). */
    internal val pickForSim = mutableStateOf(false)
    /** Đang mở màn tìm điểm đến. */
    internal val searchOpen = mutableStateOf(false)
    /** Nội dung chia sẻ từ Google Maps đang chờ xử lý ở màn tìm điểm đến. */
    internal val pendingShare = mutableStateOf<String?>(null)
    /** Điểm đến chọn từ trang chính (mục Gần đây), mở thẳng màn xem trước. */
    internal val pendingPick = mutableStateOf<Place?>(null)

    companion object {
        const val EXTRA_SHARE = "com.jun.bandnav.SHARE_TEXT"
    }

    internal fun takeShare(i: Intent?) {
        val t = i?.getStringExtra(EXTRA_SHARE)?.takeIf { it.isNotBlank() } ?: return
        i.removeExtra(EXTRA_SHARE)
        pendingShare.value = t
        simOpen.value = false
        pickForSim.value = false
        searchOpen.value = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeShare(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        engine = TurnEngine(applicationContext)
        Sim.cleanUp(this)
        if (!prefs.setupDone) wizardStep.value = 0
        takeShare(intent)
        appTheme.intValue = prefs.appTheme
        setContent {
            BandNavTheme(appTheme.intValue) {
                val dark = C.dark
                val teal = tealTop.value
                // Thanh trạng thái / điều hướng của máy theo cùng tông
                androidx.compose.runtime.SideEffect { applySystemBars(dark, teal) }
                Root()
            }
        }
    }

    @Suppress("DEPRECATION")
    internal fun applySystemBars(dark: Boolean, teal: Boolean) {
        val bg = C.Bg.toArgb()
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(bg))
        window.statusBarColor = if (teal) C.Band.toArgb() else bg
        window.navigationBarColor = bg
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark && !teal
            isAppearanceLightNavigationBars = !dark
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isListenerEnabled()) prefs.listenerOn = false
        LogStore.onChange = { if (logPending.compareAndSet(false, true)) uiHandler.postDelayed(logFlush, 250) }
        logTick.intValue++
        resumeTick.intValue++
        uiHandler.removeCallbacks(faceCheck)
        uiHandler.postDelayed(faceCheck, 3000)
        refreshUpdate()
    }

    private var testFaceUntil = 0L
    /** Mở app mà band còn kẹt mặt dẫn đường của chuyến trước (app bị tắt giữa chừng, band ngoài tầm…): trả lại mặt cũ. */
    private val faceCheck = Runnable {
        if (prefs.lastNavFaceId == null || !prefs.setupDone || SelfNav.active || TurnEngine.navigating || Sim.state != Sim.State.IDLE) return@Runnable
        if (faceBusy.value || android.os.SystemClock.elapsedRealtime() < testFaceUntil) return@Runnable
        restoreFace(quiet = true)
    }

    // Mỗi lần gửi band ghi vài chục dòng nhật ký: gom lại, tối đa 4 lần cập nhật giao diện mỗi giây
    internal val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    internal val logPending = java.util.concurrent.atomic.AtomicBoolean(false)
    internal val logFlush = Runnable { logPending.set(false); logTick.intValue++ }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && !SelfNav.active) MapTiles.trim()
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(faceCheck)
        LogStore.onChange = null
    }

    @Composable
    internal fun Root() {
        val step = wizardStep.value
        val tabs = step == null && !simOpen.value && !searchOpen.value
        Box(Modifier.fillMaxSize().background(C.Bg)) {
            if (tabs) App()
            // Các màn không có thanh tab: tự chừa thanh trạng thái, thanh điều hướng và bàn phím
            else Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                when {
                    step != null -> SetupWizard(step)
                    simOpen.value -> SimScreen()
                    else -> DestinationScreen()
                }
            }
            // Thông báo nổi dưới đáy (gửi thử, trả mặt đồng hồ…); trên thanh tab
            NoticeBar(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = if (tabs) 92.dp else 24.dp))

            // Bảng trượt từ dưới lên, phủ cả thanh tab
            val sh = sheet.value
            if (sh != null) sheetLast = sh
            BackHandler(enabled = sh != null) { sheet.value = null }
            androidx.compose.animation.AnimatedVisibility(
                visible = sh != null, modifier = Modifier.fillMaxSize(),
                enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(),
            ) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable(remember { MutableInteractionSource() }, null) { sheet.value = null })
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = sh != null, modifier = Modifier.align(Alignment.BottomCenter),
                enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(280)) { it },
                exit = androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(220)) { it },
            ) {
                // Kéo vạch ở đầu bảng xuống để đóng
                val pull = remember(sh) { androidx.compose.runtime.mutableFloatStateOf(0f) }
                val far = with(androidx.compose.ui.platform.LocalDensity.current) { 90.dp.toPx() }
                Column(
                    Modifier.offset { androidx.compose.ui.unit.IntOffset(0, pull.floatValue.toInt()) }.fillMaxWidth().statusBarsPadding()
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.Card)
                        .clickable(remember { MutableInteractionSource() }, null) {}
                        .navigationBarsPadding().imePadding()
                        .verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(28.dp).draggable(
                            androidx.compose.foundation.gestures.rememberDraggableState { d -> pull.floatValue = (pull.floatValue + d).coerceAtLeast(0f) },
                            androidx.compose.foundation.gestures.Orientation.Vertical,
                            onDragStopped = { v -> if (pull.floatValue > far || v > 1500f) sheet.value = null else pull.floatValue = 0f },
                        ),
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(C.Handle)) }
                    when (sheetLast) {
                        Sheet.ALERT -> AlertSheet()
                        Sheet.BUZZ -> BuzzSheet()
                        Sheet.VIETMAP -> VietmapSheet()
                        Sheet.GOONG -> GoongSheet()
                        Sheet.MOTO -> MotoSheet()
                        Sheet.THEME -> ThemeSheet()
                        Sheet.FAR -> FarSheet()
                        Sheet.LOG_DAYS -> LogDaysSheet()
                        Sheet.PREVIEW -> PreviewSheet()
                        Sheet.SYNC -> SyncHelpSheet()
                        Sheet.LANG -> LanguageSheet()
                        Sheet.SIGNS -> SignsSheet()
                        Sheet.HUD -> HudSheet()
                        Sheet.ABOUT -> AboutSheet()
                        Sheet.UPDATE -> UpdateSheet()
                        Sheet.SAVE -> SaveSheet()
                        Sheet.EXPORT -> ExportSheet()
                        Sheet.IMPORT -> ImportSheet()
                    }
                }
            }
        }
    }

    /** Việc cần làm khi bấm "Thử lại" trên thông báo lỗi. */
    internal val faceRetry = mutableStateOf<(() -> Unit)?>(null)

    /**
     * Thanh thông báo nổi: ✓ thành công (xanh lá), ✗ lỗi (đỏ, có Thử lại), đang làm (thanh tiến độ).
     * Thông báo xong việc tự ẩn sau 4 giây (lỗi: 8 giây); bấm vào để ẩn ngay.
     */
    @Composable
    internal fun NoticeBar(modifier: Modifier) {
        val msg = faceMsg.value
        LaunchedEffect(msg) {
            if (msg != null && (msg.startsWith("✓") || msg.startsWith("✗"))) {
                kotlinx.coroutines.delay(if (msg.startsWith("✗")) 8000 else 4000)
                if (faceMsg.value == msg) faceMsg.value = null
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = msg != null, modifier = modifier,
            enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
        ) {
            val m = msg ?: faceMsgLast
            if (msg != null) faceMsgLast = msg
            val ok = m.startsWith("✓"); val err = m.startsWith("✗")
            val pct = Regex("""(\d+)%""").find(m)?.groupValues?.get(1)?.toIntOrNull()
            val text = m.removePrefix("✓").removePrefix("✗").trim()
            Column(
                Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(C.Notice).border(1.dp, C.Line, RoundedCornerShape(18.dp))
                    .clickable { if (ok || err) faceMsg.value = null },
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        ok -> Box(Modifier.size(24.dp).clip(CircleShape).background(C.Green), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, null, tint = C.OnGreen, modifier = Modifier.size(16.dp)) }
                        err -> Box(Modifier.size(24.dp).clip(CircleShape).background(C.FillRed), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                        else -> androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = C.Accent, strokeWidth = 2.5.dp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(text, color = C.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    val back = undo.value?.takeIf { it.first == m }
                    if (back != null) Text(
                        "Hoàn tác", color = C.AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { faceMsg.value = null; undo.value = null; back.second() }.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    val retry = faceRetry.value
                    if (err && retry != null) Text(
                        "Thử lại", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { faceMsg.value = null; retry() }.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
                if (pct != null) {
                    Box(Modifier.fillMaxWidth().height(3.dp).background(C.Line)) {
                        Box(Modifier.fillMaxWidth(pct / 100f).fillMaxHeight().background(C.Accent))
                    }
                }
            }
        }
    }
    internal var faceMsgLast = ""

    /** Việc "Hoàn tác" đi kèm một thông báo; thông báo đổi hoặc ẩn thì hết hiệu lực. */
    internal val undo = mutableStateOf<Pair<String, () -> Unit>?>(null)
    internal fun noticeUndo(msg: String, back: () -> Unit) { faceRetry.value = null; undo.value = msg to back; faceMsg.value = msg }

    /** Trang thông tin app của Android, nơi bật lại các quyền đã từ chối. */
    internal fun openAppSettings() {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
        } catch (e: Exception) { Toast.makeText(this, "Máy không mở được màn hình này".tr(), Toast.LENGTH_SHORT).show() }
    }

    // ================================================================== Trình cài đặt lần đầu

    internal fun keyValid() = XiaomiCrypto.parseKey(prefs.authKey) != null

    internal fun runtimePerms(): List<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    internal fun hasBackgroundLocation() = Build.VERSION.SDK_INT < 29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    internal fun hasBluetooth() = Build.VERSION.SDK_INT < 31 || has(Manifest.permission.BLUETOOTH_CONNECT)
    internal fun hasPostNotif() = Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS)

    /** Các quyền bắt buộc để dẫn đường chạy được. */
    internal fun requiredPermsOk() = has(Manifest.permission.ACCESS_FINE_LOCATION) && hasBluetooth()

    // ---------------------------------------------------------------- Dẫn đường Goong (bước 4 và Cài đặt)

    /** Key đang có trong ô: kết quả kiểm tra của key cũ thì bỏ qua. */
    internal val keyNow = HashMap<String, String>()

    // ---------------------------------------------------------------- Vietmap và chọn dịch vụ cho xe máy

    internal val APP_THEMES = listOf("Theo máy", "Sáng", "Tối")
    internal val BAND_THEMES = listOf("Tự động", "Sáng", "Tối")

    // ================================================================== Khung app sau khi cài

    @Composable
    internal fun App() {
        // Dựng sẵn trang Nhật ký lúc rảnh, sau khi Trang chính đã hiện xong
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(1200); if (logView == null) logRangeNow().let { (f, t) -> loadLog(f, t) } }
        Scaffold(
            containerColor = if (tealTop.value) C.Band else C.Bg,
            bottomBar = {
                NavigationBar(containerColor = C.Card, tonalElevation = 0.dp) {
                    val items = listOf(
                        Triple("Trang chính", Icons.Outlined.Home, 0),
                        Triple("Cài đặt", Icons.Outlined.Settings, 1),
                        Triple("Nhật ký", Icons.AutoMirrored.Outlined.Article, 2),
                    )
                    for ((label, icon, i) in items) {
                        NavigationBarItem(
                            selected = tab.intValue == i,
                            onClick = { settingsPage.intValue = 0; recentOpen.value = false; tab.intValue = i },
                            icon = { Icon(icon, null, Modifier.size(24.dp)) },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = C.Accent,
                                selectedTextColor = C.Accent,
                                indicatorColor = Color.Transparent,
                                unselectedIconColor = C.Dim,
                                unselectedTextColor = C.Dim,
                            ),
                        )
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize().background(C.Bg)) {
                when (tab.intValue) {
                    0 -> if (recentOpen.value) RecentScreen() else HomeScreen()
                    1 -> SettingsScreen()
                    else -> LogScreen()
                }
            }
        }
    }

    // ---------------------------------------------------------------- Trang chính

    internal var sampleFace: Bitmap? = null

    // ---------------------------------------------------------------- Dẫn đường

    internal fun startSelfNav() {
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            Toast.makeText(this, "Cần quyền vị trí để dẫn đường".tr(), Toast.LENGTH_LONG).show(); wizardStep.value = 0; return
        }
        tab.intValue = 0; recentOpen.value = false
        SelfNav.start(this)
    }

    // ---------------------------------------------------------------- Kết nối, gửi thử, trả mặt cũ

    internal val BT_OFF = "Bluetooth đang tắt"

    internal fun runTest() {
        if (linkState.value == LinkState.Running) return
        linkState.value = LinkState.Running
        prefs.log("── Kiểm tra kết nối ──")
        BandLink.testConnection(this, prefs.deviceMac, prefs.authKey, log = { prefs.log(it) }) { result ->
            runOnUiThread {
                linkState.value = when (result) {
                    is BandLink.Result.Ok -> {
                        val i = result.value
                        prefs.lastBandInfo = listOf(
                            i.model ?: "", i.firmware ?: "", i.battery?.toString() ?: "", i.protocol.toString(),
                            System.currentTimeMillis().toString(),
                        ).joinToString("|")
                        LinkState.Ok(i)
                    }
                    is BandLink.Result.Error -> {
                        prefs.log("✗ ${result.message}")
                        LinkState.Error(result.message)
                    }
                }
            }
        }
    }

    internal val faceMsg = mutableStateOf<String?>(null)
    internal val faceBusy = mutableStateOf(false)
    internal val facePreview = mutableStateOf<Bitmap?>(null)

    internal fun sendTestFace() {
        if (faceBusy.value) return
        faceBusy.value = true
        faceMsg.value = "Đang dựng màn hình…"
        prefs.log("── Gửi thử mặt đồng hồ ──")
        faceRetry.value = { sendTestFace() }
        engine.testFace { face, screen, info ->
            prefs.log(info)
            runOnUiThread { facePreview.value = screen }
            if (face == null) {
                runOnUiThread { faceBusy.value = false; faceMsg.value = "✗ $info" }
                return@testFace
            }
            BandLink.sendNavFace(
                this, prefs.deviceMac, prefs.authKey, face, NavFace.ID_PREFIX,
                log = { prefs.log(it) },
                progress = { p -> runOnUiThread { faceMsg.value = "Đang gửi… $p%" } },
            ) { r ->
                runOnUiThread {
                    faceBusy.value = false
                    faceMsg.value = when (r) {
                        is BandLink.Result.Ok -> {
                            prefs.lastNavFaceId = r.value.installedId
                            val prev = r.value.previousActive
                            if (prev != null && !prev.startsWith(NavFace.ID_PREFIX)) prefs.userFaceId = prev
                            // Gửi thử xong: tự trả lại mặt đồng hồ cũ sau 15 giây (nếu không đang dẫn đường)
                            val testId = r.value.installedId
                            testFaceUntil = android.os.SystemClock.elapsedRealtime() + 20_000
                            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                if (!SelfNav.active && prefs.lastNavFaceId == testId) { prefs.log("Hết 15 giây gửi thử, trả lại mặt đồng hồ cũ"); restoreFace() }
                            }, 15_000)
                            "✓ Đã gửi trong ${"%.1f".format(r.value.ms / 1000.0).replace('.', ',')} giây · tự trả mặt cũ sau 15 giây"
                        }
                        is BandLink.Result.Error -> { prefs.log("✗ ${r.message}"); "✗ ${r.message}" }
                    }
                }
            }
        }
    }

    internal fun restoreFace(quiet: Boolean = false) {
        if (!quiet) { faceBusy.value = true; faceMsg.value = "Đang trả lại mặt đồng hồ…"; faceRetry.value = { restoreFace() } }
        prefs.log("── Trả lại mặt đồng hồ cũ ──")
        BandLink.restoreFace(this, prefs.deviceMac, prefs.authKey, prefs.userFaceId, NavFace.ID_PREFIX, log = { prefs.log(it) }) { r ->
            runOnUiThread {
                if (r is BandLink.Result.Ok) prefs.lastNavFaceId = null
                else if (r is BandLink.Result.Error) prefs.log("✗ ${r.message}")
                if (!quiet) {
                    faceBusy.value = false
                    faceMsg.value = when (r) {
                        is BandLink.Result.Ok -> "✓ Đã trả lại mặt đồng hồ cũ"
                        is BandLink.Result.Error -> "✗ ${r.message}"
                    }
                } else faceMsg.value = null
            }
        }
    }

    internal val PREVIEW_MANEUVERS = listOf(
        Maneuver.RIGHT, Maneuver.LEFT, Maneuver.STRAIGHT, Maneuver.SLIGHT_RIGHT, Maneuver.SLIGHT_LEFT,
        Maneuver.SHARP_RIGHT, Maneuver.SHARP_LEFT, Maneuver.KEEP_RIGHT, Maneuver.KEEP_LEFT,
        Maneuver.RAMP_RIGHT, Maneuver.RAMP_LEFT, Maneuver.MERGE, Maneuver.ROUNDABOUT, Maneuver.UTURN,
        Maneuver.FERRY, Maneuver.ARRIVE,
    )

    // ------------------------------------------------------------------ tiện ích

    internal fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    internal fun isInstalled(pkg: String): Boolean = try {
        packageManager.getPackageInfo(pkg, 0); true
    } catch (e: Exception) { false }

    internal fun isListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(this, MapsListener::class.java).flattenToString()
        return flat.split(":").any { it == me }
    }
}
