package demo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.AppEntry
import app.lessphone.core.Browser
import app.lessphone.core.Feed
import app.lessphone.core.Site
import app.lessphone.ui.Label
import app.lessphone.ui.quietClick
import app.lessphone.ui.textStyle
import shim.Bars
import shim.BasicTextField
import shim.Keyboard
import shim.System
import shim.Words

/** Everything here is the phone around LessPhone. It looks a little different on purpose. */
private val Ground = Color(0xFF17181C)
private val Raised = Color(0xFF24262C)
private val Words2 = Color(0xFFB4B7C0)
private val Blue = Color(0xFFA8C7FA)

private val tints = mapOf(
    INSTAGRAM to 0xFFB8478B, YOUTUBE to 0xFFC8392F, WHATSAPP to 0xFF2E8B57, "com.zhiliaoapp.musically" to 0xFF2FA8A8, "com.reddit.frontpage" to 0xFFD3572A,
    "com.facebook.katana" to 0xFF3C69C4, "com.twitter.android" to 0xFF5B6470, "com.spotify.music" to 0xFF2F9E57, "com.google.android.gm" to 0xFFC2473B,
    "org.telegram.messenger" to 0xFF3A8FC2, "com.Slack" to 0xFF6B3A73, CHROME to 0xFF3F76C9, GOOGLE to 0xFF3F76C9,
).mapValues { Color(it.value) }
private fun tint(pkg: String) = tints[pkg] ?: Color(0xFF4A6A8F)
private val feeds = setOf(INSTAGRAM, YOUTUBE, "com.zhiliaoapp.musically", "com.reddit.frontpage", "com.facebook.katana", "com.twitter.android")

@Composable
private fun Screen(color: Color = Ground, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().background(color).pointerInput(Unit) { }.padding(top = Bars.statusHeight, bottom = Bars.navHeight), content = content)

@Composable
private fun Letter(name: String, pkg: String, size: Dp) = Box(Modifier.size(size).background(tint(pkg), RoundedCornerShape(size * .28f)), Alignment.Center) {
    Label(name.take(1), size = (size.value * .42f).sp, weight = FontWeight.Medium)
}

// ---- Apps ----

@Composable
fun AppScreen(app: AppEntry) {
    if (phone.call == Phone.Call.Talking) return CallScreen()
    val browser = Browser.of(app.pkg) != null
    when {
        browser || app.pkg == GOOGLE -> BrowserScreen(app)
        phone.inside == "short" -> ShortsScreen(app)
        app.pkg == CAMERA -> Screen(Color.Black) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF20242B)), Alignment.Center) { Label("Camera", color = Words2) }
            Box(Modifier.fillMaxWidth().height(130.dp), Alignment.Center) { Box(Modifier.size(66.dp).border(4.dp, Color.White, CircleShape)) }
        }
        else -> Screen {
            Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Letter(app.label, app.pkg, 30.dp)
                Label(app.label, size = 20.sp, weight = FontWeight.Medium)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Label("Stand-in for the real app. Its time counts all the same.", Modifier.padding(vertical = 6.dp), size = 13.sp, color = Words2, maxLines = 2)
                repeat(if (app.pkg in feeds) 14 else 12) { i -> if (app.pkg in feeds) Post(app.pkg, i) else Line(app.pkg, i) }
            }
            if (Feed.inApp(app.pkg) != null) Row(Modifier.fillMaxWidth().height(56.dp).background(Raised)) {
                Tab("Home", true) { }
                Tab(if (app.pkg == YOUTUBE) "Shorts" else "Reels", false) { phone.go("short") }
            }
        }
    }
}

@Composable
private fun RowScope.Tab(text: String, on: Boolean, onClick: () -> Unit) =
    Box(Modifier.weight(1f).fillMaxHeight().quietClick(onClick = onClick), Alignment.Center) { Label(text, size = 15.sp, color = if (on) Color.White else Blue) }

@Composable
private fun Bar(width: Float, height: Dp = 10.dp, color: Color = Color(0xFF3A3D45)) = Box(Modifier.fillMaxWidth(width).height(height).background(color, CircleShape))

@Composable
private fun Post(pkg: String, i: Int) = Column(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(9.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(28.dp).background(Color(0xFF3A3D45), CircleShape)); Bar(.3f + i % 3 * .1f)
    }
    Box(Modifier.fillMaxWidth().height((150 + i * 37 % 70).dp).background(tint(pkg).copy(alpha = .22f + i % 4 * .09f), RoundedCornerShape(12.dp)))
    Bar(.8f); Bar(.45f)
}

@Composable
private fun Line(pkg: String, i: Int) = Row(Modifier.padding(vertical = 13.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Box(Modifier.size(42.dp).background(tint(pkg).copy(alpha = .3f + i % 3 * .15f), CircleShape))
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) { Bar(.35f + i * 7 % 4 * .1f, color = Color(0xFF555963)); Bar(.6f + i * 5 % 4 * .1f) }
}

@Composable
private fun ShortsScreen(app: AppEntry) = Box(Modifier.fillMaxSize().background(tint(app.pkg).copy(alpha = .35f)).background(Color(0x88000000)).pointerInput(Unit) { }) {
    Label(Feed.inApp(app.pkg)?.title ?: "Short videos", Modifier.align(Alignment.Center), size = 22.sp, weight = FontWeight.Medium)
    Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 50.dp).width(220.dp), Arrangement.spacedBy(10.dp)) { Bar(.5f, color = Color.White); Bar(.95f, color = Color(0x99FFFFFF)) }
    Label("‹  ${app.label}", Modifier.padding(top = 34.dp, start = 8.dp).quietClick { phone.go(null) }.padding(10.dp), size = 16.sp)
}

@Composable
private fun BrowserScreen(app: AppEntry) = Screen {
    val at = phone.inside
    val field = rememberTextFieldState(at.orEmpty())
    LaunchedEffect(at) { field.setTextAndPlaceCursorAtEnd(at?.removePrefix("search: ").orEmpty()) }
    fun visit() {
        val typed = field.text.toString().trim()
        Keyboard.hide()
        phone.go(if (typed.isEmpty()) null else Site.host(typed) ?: "search: $typed")
    }
    Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth().height(46.dp).background(Raised, CircleShape).padding(horizontal = 18.dp), Alignment.CenterStart) {
        BasicTextField(
            state = field, modifier = Modifier.fillMaxWidth(), lineLimits = TextFieldLineLimits.SingleLine, textStyle = textStyle(16.sp), cursorBrush = SolidColor(Blue),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), onKeyboardAction = { visit() },
            decorator = { inner -> if (field.text.isEmpty()) Label("Search or type an address", size = 16.sp, color = Words2); inner() },
        )
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        when {
            at == null -> {
                Label(app.label, Modifier.padding(top = 60.dp, bottom = 26.dp).fillMaxWidth(), size = 34.sp, align = TextAlign.Center)
                listOf("reddit.com", "x.com", "youtube.com", "wikipedia.org").forEach { host ->
                    Row(Modifier.fillMaxWidth().height(54.dp).quietClick { phone.go(host) }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Letter(host.uppercase(), host, 28.dp); Label(host)
                    }
                }
            }
            at.startsWith("search: ") -> { Label("Results for “${at.removePrefix("search: ")}”", Modifier.padding(vertical = 14.dp), color = Words2, maxLines = 2); repeat(7) { Line(CHROME, it) } }
            else -> { Label(at, Modifier.padding(vertical = 16.dp), size = 26.sp, weight = FontWeight.Medium); repeat(8) { Post(CHROME, it) } }
        }
    }
}

@Composable
private fun CallScreen() = Column(
    Modifier.fillMaxSize().background(Color(0xFF123524)).pointerInput(Unit) { }.padding(vertical = 90.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) { Label("Ana", size = 34.sp); Label("WhatsApp call", Modifier.padding(top = 8.dp), color = Words2) }
    Chip("End call", Color(0xFFC8392F)) { phone.hangUp() }
}

@Composable
private fun Chip(text: String, color: Color, dark: Boolean = false, onClick: () -> Unit) =
    Box(Modifier.quietClick(onClick = onClick).background(color, CircleShape).padding(horizontal = 24.dp, vertical = 12.dp)) {
        Label(text, size = 16.sp, color = if (dark) Color.Black else Color.White, weight = FontWeight.Medium)
    }

// ---- Android's settings ----

@Composable
fun SysScreen(page: String) = Screen {
    val app = page.removePrefix("app:").takeIf { page.startsWith("app:") }
    val name = app?.let { pkg -> if (pkg == LESS) "LessPhone" else phone.catalog.value.nameFor(pkg) }
    Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("‹", Modifier.quietClick { phone.back() }.padding(horizontal = 20.dp, vertical = 8.dp), size = 28.sp, color = Blue)
        Label("Android settings", size = 15.sp, color = Words2)
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Label(
            when (page) { "all" -> "Settings"; "access" -> "Accessibility"; "home" -> "Default home app"; "quiet" -> "Notification access"; "Disturb" -> "Do Not Disturb"; else -> name ?: page },
            Modifier.padding(bottom = 18.dp), size = 30.sp, maxLines = 2,
        )
        when {
            page == "all" -> {
                Go("Accessibility", "Which app is open, short videos, websites") { phone.system("access") }
                Go("Default home app", if (phone.default) "LessPhone" else "Your other home screen") { phone.system("home") }
                Go("Notification access", if (phone.quietAccess) "LessPhone is allowed" else "Nobody is allowed") { phone.system("quiet") }
            }
            page == "access" -> {
                Switch("LessPhone", Words.string(R.string.service_description), phone.access) { phone.allow("access", it) }
                Switch(Words.string(R.string.shorts_service), "Whether the short video player is open in YouTube or Instagram", phone.shorts) { phone.allow("shorts", it) }
                Switch(Words.string(R.string.sites_service), "Whether a website you limit is in the address bar", phone.sites) { phone.allow("sites", it) }
                Hint("On a real phone Android also asks “Allow full control?” here.")
            }
            page == "quiet" -> Switch("LessPhone", "Read and control notifications", phone.quietAccess) { phone.allow("quiet", it) }
            page == "home" -> {
                Switch("LessPhone", null, phone.default) { phone.allow("home", true) }
                Switch("Your other home screen", null, !phone.default) { phone.allow("home", false) }
            }
            app != null -> {
                Label("App info", color = Words2)
                Hint("On a real phone this page has storage, permissions and Force stop.")
            }
            else -> Hint("This opens Android’s own page. There is nothing to change here.")
        }
        Box(Modifier.padding(top = 26.dp, bottom = 20.dp)) { Chip("Back to LessPhone", Blue, dark = true) { phone.openLess() } }
    }
}

@Composable private fun Hint(text: String) = Label(text, Modifier.padding(vertical = 14.dp), size = 14.sp, color = Words2, maxLines = 4, lineHeight = 20.sp)

@Composable
private fun Go(title: String, note: String, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().quietClick(onClick = onClick).padding(vertical = 14.dp)) {
    Label(title, size = 18.sp); Label(note, Modifier.padding(top = 3.dp), size = 14.sp, color = Words2)
}

@Composable
private fun Switch(title: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().quietClick { onChange(!on) }.padding(vertical = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Label(title, size = 18.sp, maxLines = 2)
        if (note != null) Label(note, Modifier.padding(top = 3.dp), size = 14.sp, color = Words2, maxLines = 6, lineHeight = 19.sp)
    }
    Box(Modifier.size(50.dp, 30.dp).background(if (on) Blue else Color(0xFF44474F), CircleShape).padding(4.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.size(22.dp).background(if (on) Color(0xFF0B2A5B) else Words2, CircleShape))
    }
}

// ---- The other home screen ----

@Composable
fun OtherHome() {
    val catalog by phone.catalog.collectAsState()
    Screen(Color(0xFF26344A)) {
        Label(phone.info.time, Modifier.padding(top = 34.dp, start = 26.dp), size = 52.sp, weight = FontWeight.Light)
        Label("Your other home screen", Modifier.padding(start = 28.dp, bottom = 26.dp), size = 14.sp, color = Color(0xFFC6D0E0))
        val icons = listOf("LessPhone") + listOf("WhatsApp", "Instagram", "YouTube", "Chrome", "TikTok", "Reddit", "Spotify", "Gmail", "Camera", "Phone", "Settings")
        icons.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)) {
                row.forEach { name ->
                    val app = catalog.all.firstOrNull { it.entry.label == name }?.entry
                    if (app != null || name == "LessPhone") Column(
                        Modifier.weight(1f).quietClick { if (app == null) phone.openLess() else phone.launch(app) }, Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally,
                    ) {
                        if (app == null) Box(Modifier.size(52.dp).background(Color(0xFF101114), RoundedCornerShape(15.dp))) { Mark(Modifier.fillMaxSize()) } else Letter(name, app.pkg, 52.dp)
                        Label(name, size = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Mark(modifier: Modifier) = Canvas(modifier) {
    fun at(x: Float, y: Float) = Offset(x / 32 * size.width, y / 32 * size.height)
    val w = 5.04f / 32 * size.width
    drawLine(Color(0xFFE6E7EA), at(21.98f, 8.49f), at(9.22f, 16f), w, StrokeCap.Round)
    drawLine(Color(0xFFE6E7EA), at(9.22f, 16f), at(21.98f, 23.51f), w, StrokeCap.Round)
}

// ---- Over everything ----

@Composable
fun BoxScope.StatusBar() = Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(Bars.statusHeight).padding(horizontal = 22.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Label(phone.info.time, size = 13.sp, weight = FontWeight.Medium)
    Label("${phone.info.battery}%", size = 13.sp, weight = FontWeight.Medium)
}

/** The same numbers as the app's TimeLine, which Android draws outside of Compose. */
@Composable
fun BoxScope.TimeLeft(run: Running) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(run) { while (true) withInfiniteAnimationFrameMillis { now = System.currentTimeMillis() } }
    Canvas(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(6.dp)) {
        val left = run.until - now
        if (left <= 0) return@Canvas
        val half = size.width * .28f * (left.toFloat() / run.whole).coerceAtMost(1f)
        val y = 2.5.dp.toPx()
        drawLine(Color(0x6E000000), Offset(center.x - half, y), Offset(center.x + half, y), 4.dp.toPx(), StrokeCap.Round)
        drawLine(Color(0xE1FFFFFF), Offset(center.x - half, y), Offset(center.x + half, y), 2.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun BoxScope.NoticeCard() {
    var last by remember { mutableStateOf("") }
    phone.notice?.let { last = it }
    AnimatedVisibility(phone.notice != null, Modifier.align(Alignment.Center), fadeIn(tween(180)), fadeOut(tween(220))) {
        Box(Modifier.widthIn(max = 300.dp).background(Color(0xFF1C1C1E), RoundedCornerShape(28.dp)).border(1.dp, Color(0xFF2E2E31), RoundedCornerShape(28.dp)).padding(horizontal = 26.dp, vertical = 18.dp)) {
            Label(last, size = 18.sp, align = TextAlign.Center, maxLines = 4)
        }
    }
}

@Composable
private fun NoticeRow(n: Shown, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().quietClick { phone.openShown(n) }.background(Raised, RoundedCornerShape(22.dp)).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val name = phone.catalog.value.nameFor(n.pkg)
    Letter(name, n.pkg, 34.dp)
    Column(Modifier.weight(1f)) {
        Label("$name · ${n.title}", size = 14.sp, weight = FontWeight.Medium); Label(n.text, Modifier.padding(top = 2.dp), size = 14.sp, color = Words2, maxLines = 2)
    }
}

@Composable
fun BoxScope.Banner() {
    var last by remember { mutableStateOf<Shown?>(null) }
    phone.banner?.let { last = it }
    AnimatedVisibility(
        phone.banner != null && phone.shade == Shade.Closed && !phone.locked, Modifier.align(Alignment.TopCenter), slideInVertically { -it } + fadeIn(), slideOutVertically { -it } + fadeOut(),
    ) { last?.let { NoticeRow(it, Modifier.padding(horizontal = 10.dp, vertical = 12.dp)) } }
    AnimatedVisibility(phone.call == Phone.Call.Ringing, Modifier.align(Alignment.TopCenter), slideInVertically { -it } + fadeIn(), slideOutVertically { -it } + fadeOut()) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp).fillMaxWidth().background(Raised, RoundedCornerShape(26.dp)).padding(18.dp)) {
            Label("Ana", size = 20.sp, weight = FontWeight.Medium); Label("Incoming WhatsApp call", Modifier.padding(top = 2.dp, bottom = 14.dp), size = 14.sp, color = Words2)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip("Decline", Color(0xFFC8392F)) { phone.call = Phone.Call.None }
                Chip("Answer", Color(0xFF2E8B57)) { phone.answer() }
            }
        }
    }
}

@Composable
fun ShadePanel() {
    var last by remember { mutableStateOf(Shade.Notifications) }
    if (phone.shade != Shade.Closed) last = phone.shade
    AnimatedVisibility(phone.shade != Shade.Closed, enter = fadeIn(tween(120)), exit = fadeOut(tween(160))) {
        Box(Modifier.fillMaxSize().background(Color(0xB0000000)).pointerInput(Unit) { detectTapGestures { phone.shade = Shade.Closed } })
    }
    AnimatedVisibility(phone.shade != Shade.Closed, enter = slideInVertically(tween(260)) { -it }, exit = slideOutVertically(tween(200)) { -it }) {
        Column(
            Modifier.fillMaxWidth().background(Ground, RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                .pointerInput(Unit) { detectVerticalDragGestures { _, by -> if (by < -6f) phone.shade = Shade.Closed } }
                .padding(start = 14.dp, end = 14.dp, top = 38.dp, bottom = 20.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            val tiles = listOf("Internet", "Bluetooth", "Flashlight", "Do Not Disturb", "Airplane mode", "Battery saver").take(if (last == Shade.Quick) 6 else 2)
            tiles.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { name ->
                        val on = name == "Internet" || name == "Flashlight" && phone.torch
                        Box(Modifier.weight(1f).height(58.dp).quietClick { if (name == "Flashlight") phone.toggleTorch() }.background(if (on) Blue else Raised, RoundedCornerShape(20.dp)).padding(horizontal = 18.dp), Alignment.CenterStart) {
                            Label(name, size = 15.sp, color = if (on) Color(0xFF0B2A5B) else Color.White)
                        }
                    }
                }
            }
            if (last == Shade.Notifications) {
                if (phone.shown.isEmpty()) Label("No notifications", Modifier.fillMaxWidth().padding(26.dp), size = 15.sp, color = Words2, align = TextAlign.Center)
                phone.shown.take(6).forEach { NoticeRow(it) }
                if (phone.shown.isNotEmpty()) Label("Clear all", Modifier.align(Alignment.End).quietClick { phone.clearShown() }.padding(10.dp), size = 14.sp, color = Blue)
            }
        }
    }
}

@Composable
fun Recents() = Screen {
    Label("Recent apps", Modifier.padding(20.dp), size = 24.sp)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        if (phone.used.isEmpty()) Label("Nothing opened yet", color = Words2)
        phone.used.take(8).forEach { app ->
            Row(Modifier.fillMaxWidth().quietClick { phone.launch(app) }.background(Raised, RoundedCornerShape(20.dp)).padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Letter(app.label, app.pkg, 36.dp); Label(app.label)
            }
        }
    }
}

@Composable
fun LockScreen() = Column(
    Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { phone.power() } }, Arrangement.Center, Alignment.CenterHorizontally,
) {
    Label(phone.info.time, size = 64.sp, color = Color(0xFF55565C), weight = FontWeight.Light)
    Label("Screen locked. Click to unlock.", Modifier.padding(top = 10.dp), size = 14.sp, color = Color(0xFF55565C))
}

@Composable
fun BoxScope.QuestionCard(q: Question) {
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).pointerInput(Unit) { detectTapGestures { phone.question = null } })
    Column(Modifier.align(Alignment.Center).padding(24.dp).fillMaxWidth().background(Raised, RoundedCornerShape(28.dp)).pointerInput(Unit) { }.padding(24.dp)) {
        Label(q.title, size = 21.sp, maxLines = 3, lineHeight = 27.sp)
        Label(q.text, Modifier.padding(vertical = 12.dp), size = 14.sp, color = Words2, maxLines = 3)
        Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Cancel", Modifier.quietClick { phone.question = null }.padding(14.dp), size = 16.sp, color = Blue)
            Chip(q.yes, Blue, dark = true) { phone.question = null; q.act() }
        }
    }
}

/** Android's line at the bottom. A click or a swipe up on it leads home. */
@Composable
fun BoxScope.NavPill() = Box(
    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(Bars.navHeight)
        .pointerInput(Unit) { detectTapGestures { phone.home() } }
        .pointerInput(Unit) { var gone = 0f; detectVerticalDragGestures(onDragStart = { gone = 0f }, onDragEnd = { if (gone < -30f) phone.home() }) { _, by -> gone += by } },
    Alignment.Center,
) { Box(Modifier.size(108.dp, 4.dp).background(Color(0x99FFFFFF), CircleShape)) }

@Composable
fun BoxScope.KeyboardPanel() {
    AnimatedVisibility(Keyboard.shown, Modifier.align(Alignment.BottomCenter), slideInVertically(tween(180)) { it }, slideOutVertically(tween(160)) { it }) {
        var shift by remember { mutableStateOf(false) }
        var numbers by remember { mutableStateOf(false) }
        fun type(text: String) {
            Keyboard.target?.field?.edit { val from = selection.min; replace(from, selection.max, text); selection = androidx.compose.ui.text.TextRange(from + text.length) }
            shift = false
        }
        fun erase() {
            Keyboard.target?.field?.edit { if (selection.min != selection.max) replace(selection.min, selection.max, "") else if (selection.min > 0) replace(selection.min - 1, selection.min, "") }
        }
        val rows = if (numbers) listOf("1234567890", "@#€_&-+()/", "*\"':;!?") else listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        Column(Modifier.fillMaxWidth().height(Bars.keyboardHeight).background(Color(0xFF1D1E22)).pointerInput(Unit) { }.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = Bars.navHeight + 4.dp), Arrangement.spacedBy(7.dp)) {
            rows.forEachIndexed { i, row ->
                Row(Modifier.weight(1f).padding(horizontal = if (row.length == 9) 16.dp else 0.dp), Arrangement.spacedBy(5.dp)) {
                    if (i == 2) Key("⇧".takeIf { false } ?: "Aa", 1.4f, dim = !shift) { shift = !shift }
                    row.forEach { c -> val s = if (shift) c.uppercase() else c.toString(); Key(s, 1f) { type(s) } }
                    if (i == 2) Key("Del", 1.4f, dim = true) { erase() }
                }
            }
            Row(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
                Key(if (numbers) "abc" else "123", 1.5f, dim = true) { numbers = !numbers }
                Key(",", 1f) { type(",") }; Key("", 5f) { type(" ") }; Key(".", 1f) { type(".") }
                Key("Go", 1.6f, dim = true) { Keyboard.target?.done?.invoke() }
            }
        }
    }
}

/** Not a button: that would take the cursor away from the field. */
@Composable
private fun RowScope.Key(text: String, weight: Float, dim: Boolean = false, onClick: () -> Unit) {
    val act by rememberUpdatedState(onClick)
    Box(
        Modifier.weight(weight).fillMaxHeight().clip(RoundedCornerShape(7.dp)).background(if (dim) Color(0xFF33363D) else Color(0xFF4A4D55)).pointerInput(Unit) { detectTapGestures { act() } },
        Alignment.Center,
    ) { Label(text, size = if (text.length > 1) 14.sp else 20.sp) }
}
