package com.music.spotui.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.pass.PassReceiveDialog
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.look.DemoShelf
import com.music.spotui.ui.look.DemoTile
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.tv.Tv
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val PillShape = RoundedCornerShape(percent = 50)
private val TileShape = RoundedCornerShape(8.dp)

/**
 * Cover art of well-known albums for the welcome wall, from Apple's public artwork CDN (the iTunes
 * Search API's artworkUrl) and Spotify's image CDN. Loaded at 300 px through Glide; a drawn DemoTile
 * shows while it loads or when there is no network.
 */
private val WelcomeCovers = listOf(
    "Music122/v4/67/b5/01/67b501d5-362e-797e-7dbd-942b9e273084/22UM1IM24801.rgb.jpg", // Taylor Swift, Midnights
    "Music125/v4/2b/b9/fe/2bb9fef5-d7f3-8345-25a9-db0e79fde4e4/20UMGIM11048.rgb.jpg", // The Weeknd, After Hours
    "Music211/v4/92/9f/69/929f69f1-9977-3a44-d674-11f70c852d1b/24UMGIM36186.rgb.jpg", // Billie Eilish, Hit Me Hard and Soft
    "Music221/v4/54/28/14/54281424-eece-0935-299d-fdd2ab403f92/24UM1IM28978.rgb.jpg", // Kendrick Lamar, GNX
    "Music122/v4/62/93/13/6293132e-20ff-67ab-3d1f-96bb6797a6ba/196589564955.jpg", // SZA, SOS
    "Music126/v4/2a/19/fb/2a19fb85-2f70-9e44-f2a9-82abe679b88e/886449990061.jpg", // Harry Styles, Harry's House
    "Music116/v4/9e/0d/17/9e0d17e0-c068-fbd9-fd85-610cc87c86aa/23UMGIM71511.rgb.jpg", // Olivia Rodrigo, GUTS
    "Music126/v4/7d/4f/94/7d4f9468-56e1-3a2d-7186-c8088170ef58/196871341899.jpg", // Travis Scott, UTOPIA
    "Music221/v4/a1/1c/ca/a11ccab6-7d4c-e041-d028-998bcebeb709/24UMGIM61704.rgb.jpg", // Sabrina Carpenter, Short n' Sweet
    "Music112/v4/2e/88/88/2e8888ad-a0cf-eece-70a7-1ff81377a3ab/24UMGIM00198.rgb.jpg", // Ariana Grande, eternal sunshine
    "Music221/v4/b6/ef/ee/b6efeefa-fc99-37d1-ad21-0d769b2a4958/196872796971.jpg", // Tyler, The Creator, CHROMAKOPIA
    "Music211/v4/69/9c/b5/699cb5d6-115c-ff73-9d26-e57ea4350d72/887828031795.png", // Arctic Monkeys, AM
    "Music115/v4/e8/43/5f/e8435ffa-b6b9-b171-40ab-4ff3959ab661/886443919266.jpg", // Daft Punk, Random Access Memories
    "Music126/v4/9c/da/90/9cda90c9-df1a-078b-319c-bdf2801e8d1f/16UMGIM03373.rgb.jpg", // Rihanna, ANTI
    "Music128/v4/39/25/2d/39252d65-2d50-b991-0962-f7a98a761271/00602517483507.rgb.jpg", // Kanye West, Graduation
    "Music112/v4/fe/ba/43/feba43be-99e8-ad8c-9fad-1bfdea7a4e98/196589344267.jpg", // Beyonce, RENAISSANCE
    "Music126/v4/42/a0/c5/42a0c5e6-6b98-f1f9-7d6b-6d6c61aba562/23UMGIM84225.rgb.jpg", // Chappell Roan, Midwest Princess
    "Music211/v4/59/10/66/591066ea-3c85-3dfe-ef82-ffdbbcdfc8b9/12UMGIM00033.rgb.jpg", // Lana Del Rey, Born To Die
    "Music116/v4/4f/4b/ee/4f4bee71-d197-67ab-2a42-913dc416df0d/886449138869.jpg", // Doja Cat, Planet Her
    "Music115/v4/95/f5/87/95f587f7-21c3-d5f9-d81a-4350f9caa020/16UMGIM27643.rgb.jpg", // Drake, Views
    "Music115/v4/6c/13/27/6c13279a-399b-2631-3cb2-6233a91d7a53/19UMGIM78325.rgb.jpg", // Post Malone, Hollywood's Bleeding
    "Music125/v4/e3/47/a0/e347a0cc-87ce-5d05-d560-176c7d48f66e/075679904119.jpg", // Bruno Mars, 24K Magic
    "Music128/v4/ea/ac/03/eaac03e5-8e9d-847e-d5b9-af7dee6a970b/00606949063221.rgb.jpg", // Eminem, The Marshall Mathers LP
    "Music115/v4/5d/4d/f9/5d4df96a-e95e-2fe9-404a-5d570513762d/20UMGIM15390.rgb.jpg", // Lady Gaga, Chromatica
    "Music113/v4/7b/73/1f/7b731f7c-6d49-7368-50f4-3e907bdf89ea/0.jpg", // Akim Apachev, Gulyaipole
).map { "https://is1-ssl.mzstatic.com/image/thumb/$it/300x300bb.jpg" } +
    // Separatist (Spotify track 2AbA0a53nHOdeLsYveGrap), 300 px from Spotify's image CDN.
    "https://image-cdn-ak.spotifycdn.com/image/ab67616d00001e027eb2f4f27d2ccb4f950d7a19"

/** Covers per column: one drift cycle. Three cycles are laid out so the wrap is never seen. */
private const val COVERS_PER_COLUMN = 8

@Composable
fun WelcomeScreen(onLogin: () -> Unit) {
    val reduce = rememberReduceMotion()
    val parts = remember(reduce) { List(3) { Animatable(if (reduce) 1f else 0f) } }
    LaunchedEffect(reduce) {
        if (reduce) {
            parts.forEach { it.snapTo(1f) }
        } else {
            parts.forEachIndexed { index, anim ->
                launch {
                    delay(120L + index * 120L)
                    anim.animateTo(1f, tween(ImmersiveMotion.LONG_MS, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    val context = LocalContext.current
    val tv = remember(context) { Tv.isTv(context) }
    val choosesAccount = Onboarding.welcomeChoosesAccount(tv)
    var passing by remember { mutableStateOf(false) }
    val page = Immersive.Page

    BoxWithConstraints(Modifier.fillMaxSize().background(page)) {
        val wide = maxWidth >= 600.dp && maxWidth > maxHeight
        val compact = maxHeight < 600.dp
        val screenHeight = maxHeight

        if (wide) {
            Row(Modifier.fillMaxSize()) {
                CoverWall(
                    reduce = reduce,
                    page = page,
                    fadeToEnd = true,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .systemBarsPadding()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 40.dp, vertical = 24.dp),
                ) {
                    WelcomeContent(
                        parts = parts.map { it.value },
                        reduce = reduce,
                        compact = compact,
                        tv = tv,
                        choosesAccount = choosesAccount,
                        onLogin = onLogin,
                        onSignInWithDevice = { passing = true },
                    )
                }
            }
        } else {
            CoverWall(
                reduce = reduce,
                page = page,
                fadeToEnd = false,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(if (compact) 0.5f else 0.62f),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = screenHeight)
                    .systemBarsPadding()
                    .imePadding()
                    .padding(start = 24.dp, end = 24.dp, bottom = if (compact) 12.dp else 20.dp),
            ) {
                WelcomeContent(
                    parts = parts.map { it.value },
                    reduce = reduce,
                    compact = compact,
                    tv = tv,
                    choosesAccount = choosesAccount,
                    onLogin = onLogin,
                    onSignInWithDevice = { passing = true },
                )
            }
        }

        if (passing) PassReceiveDialog(onDismiss = { passing = false })
    }
}

/**
 * A slanted wall of album covers drifting in alternating columns, fading into the page.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun CoverWall(
    reduce: Boolean,
    page: Color,
    fadeToEnd: Boolean,
    modifier: Modifier = Modifier,
) {
    var seconds by remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(reduce, lifecycle) {
        if (reduce) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = 0L
            while (isActive) {
                withFrameNanos { now ->
                    if (last != 0L) seconds += (now - last) / 1_000_000_000f
                    last = now
                }
            }
        }
    }

    BoxWithConstraints(modifier.clipToBounds()) {
        val density = LocalDensity.current
        val columns = 5
        val gap = 8.dp
        val span: Dp = if (maxWidth > maxHeight * 0.6f) maxWidth else maxHeight * 0.6f
        val tile = span * 1.5f / columns - gap
        val stepPx = with(density) { (tile + gap).toPx() }
        val cyclePx = stepPx * COVERS_PER_COLUMN

        Row(
            horizontalArrangement = Arrangement.spacedBy(gap),
            modifier = Modifier
                .align(Alignment.Center)
                .requiredWidth(tile * columns + gap * (columns - 1))
                .graphicsLayer { rotationZ = -12f },
        ) {
            repeat(columns) { col ->
                val speedPx = with(density) { (12 + col * 5).dp.toPx() }
                val up = col % 2 == 0
                Column(
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier
                        .wrapContentHeight(unbounded = true)
                        .graphicsLayer {
                            // Read here so the drift only redraws the layer, never recomposes.
                            val shift = (seconds * speedPx) % cyclePx
                            translationY = if (up) -shift else shift - cyclePx
                        },
                ) {
                    repeat(COVERS_PER_COLUMN * 3) { i ->
                        val slot = (i + col * 3) % COVERS_PER_COLUMN
                        Box(Modifier.size(tile).clip(TileShape)) {
                            DemoTile(seed = slot % DemoShelf.size, modifier = Modifier.matchParentSize())
                            GlideImage(
                                model = WelcomeCovers[(col * COVERS_PER_COLUMN + slot) % WelcomeCovers.size],
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    }
                }
            }
        }

        val fade = if (fadeToEnd) {
            Brush.horizontalGradient(
                0.0f to page.copy(alpha = 0.30f),
                0.55f to page.copy(alpha = 0.55f),
                1.0f to page,
            )
        } else {
            Brush.verticalGradient(
                0.0f to page.copy(alpha = 0.60f),
                0.22f to page.copy(alpha = 0.25f),
                0.62f to page.copy(alpha = 0.55f),
                1.0f to page,
            )
        }
        Box(Modifier.matchParentSize().background(fade))
    }
}

@Composable
private fun WelcomeContent(
    parts: List<Float>,
    reduce: Boolean,
    compact: Boolean,
    tv: Boolean,
    choosesAccount: Boolean,
    onLogin: () -> Unit,
    onSignInWithDevice: () -> Unit,
) {
    fun Modifier.entrance(index: Int): Modifier = graphicsLayer {
        val progress = parts[index]
        alpha = progress
        translationY = if (reduce) 0f else (1f - progress) * 20.dp.toPx()
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().widthIn(max = 440.dp),
    ) {
        // The launcher foreground carries the adaptive-icon safe zone: lay out only the mark itself.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(if (compact) 44.dp else 54.dp).entrance(0),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = stringResource(R.string.brand_name),
                modifier = Modifier.requiredSize(if (compact) 76.dp else 94.dp),
            )
        }
        Spacer(Modifier.height(if (compact) 14.dp else 20.dp))
        Headline(compact = compact, reduce = reduce, modifier = Modifier.entrance(1))
        Spacer(Modifier.height(if (compact) 20.dp else 32.dp))
        WelcomeActions(
            tv = tv,
            choosesAccount = choosesAccount,
            onLogin = onLogin,
            onSignInWithDevice = onSignInWithDevice,
            modifier = Modifier.entrance(2),
        )
    }
}

@Composable
private fun Headline(compact: Boolean, reduce: Boolean, modifier: Modifier = Modifier) {
    val features = listOf(
        stringResource(R.string.welcome_rotate_lyrics),
        stringResource(R.string.welcome_rotate_sources),
        stringResource(R.string.welcome_rotate_mix),
        stringResource(R.string.welcome_rotate_offline),
    )
    var index by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(reduce, lifecycle) {
        if (reduce) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay(1_600)
            while (isActive) {
                delay(2_800)
                index = (index + 1) % features.size
            }
        }
    }

    val style = Immersive.LargeTitle.copy(
        color = Color.White,
        fontSize = if (compact) 26.sp else 31.sp,
        lineHeight = if (compact) 31.sp else 37.sp,
        letterSpacing = (-0.6).sp,
        fontWeight = FontWeight.Bold,
    )

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(stringResource(R.string.welcome_lead), style = style, textAlign = TextAlign.Center)
        AnimatedContent(
            targetState = index,
            transitionSpec = {
                if (reduce) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    (slideInVertically(tween(ImmersiveMotion.MEDIUM_MS, easing = FastOutSlowInEasing)) { it / 3 } +
                        fadeIn(tween(ImmersiveMotion.MEDIUM_MS))) togetherWith
                        (slideOutVertically(tween(ImmersiveMotion.MEDIUM_MS, easing = FastOutSlowInEasing)) { -it / 3 } +
                            fadeOut(tween(ImmersiveMotion.FADE_MS)))
                }
            },
            label = "welcomeFeature",
        ) { current ->
            // Two lines reserved so a longer feature never pushes the buttons around.
            Text(
                text = features[current],
                style = style,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun WelcomeActions(
    tv: Boolean,
    choosesAccount: Boolean,
    onLogin: () -> Unit,
    onSignInWithDevice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primaryFocus = remember { FocusRequester() }
    var primaryFocused by remember { mutableStateOf(false) }
    var secondaryFocused by remember { mutableStateOf(false) }

    // TV remotes need an initial focus target so pressing OK starts immediately.
    if (tv) {
        LaunchedEffect(Unit) {
            delay(250)
            runCatching { primaryFocus.requestFocus() }
        }
    }

    val accent = AppAccent
    // Luminance 0.179 is the WCAG crossover: the ink keeps >= 4.5:1 on any accent the user picks.
    val ink = if (accent.luminance() >= 0.179f) Color.Black else Color.White

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .focusRequester(primaryFocus)
                .onFocusChanged { primaryFocused = it.isFocused }
                .immersiveClickable(onClick = onLogin)
                .clip(PillShape)
                .background(accent)
                .then(if (primaryFocused) Modifier.border(2.5.dp, Color.White, PillShape) else Modifier)
                .padding(horizontal = 24.dp, vertical = 15.dp),
        ) {
            Text(
                text = stringResource(if (choosesAccount) R.string.welcome_start else R.string.welcome_login),
                style = Immersive.BodyStrong.copy(color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp),
                textAlign = TextAlign.Center,
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .onFocusChanged { secondaryFocused = it.isFocused }
                .immersiveClickable(onClick = onSignInWithDevice)
                .clip(PillShape)
                .border(
                    width = if (secondaryFocused) 2.5.dp else 1.dp,
                    color = if (secondaryFocused) Color.White else Color.White.copy(alpha = 0.45f),
                    shape = PillShape,
                )
                .padding(horizontal = 24.dp, vertical = 14.dp),
        ) {
            Text(
                text = stringResource(R.string.pass_sign_in_with_device),
                style = Immersive.BodyStrong.copy(color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp),
                textAlign = TextAlign.Center,
            )
        }

        if (!choosesAccount) {
            Text(
                text = stringResource(R.string.welcome_privacy),
                style = Immersive.Caption.copy(color = Color.White.copy(alpha = 0.62f), fontSize = 12.sp, lineHeight = 17.sp),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, start = 8.dp, end = 8.dp),
            )
        }
    }
}

// Retained for SetupScreen's Classic look backdrop.
@Composable
internal fun Glow(modifier: Modifier = Modifier, alpha: Float = 0.30f) {
    val reduce = rememberReduceMotion()
    val phase = if (reduce) 0f else {
        val transition = rememberInfiniteTransition(label = "glow")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(16_000, easing = LinearEasing)),
            label = "phase",
        )
        value
    }
    Canvas(modifier) {
        val center = Offset(size.width * (0.5f + 0.12f * sin(phase)), size.height * (0.30f + 0.05f * cos(phase)))
        val radius = size.width * 1.05f
        drawCircle(Brush.radialGradient(listOf(AppAccent.copy(alpha = alpha), Color.Transparent), center, radius), radius, center)
    }
}
