package com.music.spotui.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.providerUri

private val TileShape = RoundedCornerShape(12.dp)
private val TileScrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))
private val PinBg = Color.Black.copy(alpha = 0.3f)

/** YTM's ordered, paged grid. The server owns both card order and pin state. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalGlideComposeApi::class)
@Composable
fun HomeSpeedDial(section: HomeSection, textColor: Color, onClick: (HomeItem) -> Unit) {
    if (section.items.isEmpty()) return
    val pages = remember(section.items) { section.items.chunked(9) }
    val pager = rememberPagerState(pageCount = { pages.size })
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (section.title.isNotBlank()) Text(section.title, color = textColor, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 6.dp
            val tileSize = (maxWidth - gap * 2) / 3
            HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().height(tileSize * 3 + gap * 2),
                verticalAlignment = Alignment.Top) { page ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(3) { row ->
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                            repeat(3) { col ->
                                val item = pages[page].getOrNull(row * 3 + col)
                                if (item == null) Spacer(Modifier.weight(1f).aspectRatio(1f))
                                else Box(Modifier.weight(1f).aspectRatio(1f).clip(TileShape)
                                    .background(Color.DarkGray).clickable { onClick(item) }) {
                                    GlideImage(model = item.imageUrl, contentDescription = null,
                                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    Box(Modifier.fillMaxWidth().height(52.dp).align(Alignment.BottomCenter)
                                        .background(TileScrim))
                                    Text(item.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.align(Alignment.BottomStart).padding(7.dp))
                                    if (item.providerUri() in section.pinnedUris) Icon(Icons.Outlined.PushPin,
                                        contentDescription = androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.ytm_pinned),
                                        tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                            .background(PinBg, CircleShape).padding(3.dp).size(16.dp).rotate(30f))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (pages.size > 1) SpeedDialPageDots(pager, pages.size, textColor)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpeedDialPageDots(pager: PagerState, pageCount: Int, textColor: Color) {
    val active = textColor.copy(alpha = 0.9f)
    val inactive = textColor.copy(alpha = 0.3f)
    val current = pager.currentPage
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        repeat(pageCount) { page ->
            Box(Modifier.size(6.dp).background(if (current == page) active else inactive, CircleShape))
        }
    }
}
