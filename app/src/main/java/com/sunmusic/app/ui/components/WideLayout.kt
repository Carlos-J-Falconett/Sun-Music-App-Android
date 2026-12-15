package com.sunmusic.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sunmusic.app.ui.constellation.softTextBacking
import com.sunmusic.app.ui.theme.LocalAppSettings
import com.sunmusic.app.ui.theme.LocalSunColors

/**
 * True on the unfolded inner screen (and tablets): screens spread into two columns, the tabs sit in
 * a pill in each page header and Now Playing opens full screen in its landscape arrangement.
 */
val LocalWideLayout = compositionLocalOf { false }

/** Tab pill drawn beside the title in a root screen's header row on wide layouts; null elsewhere. */
val LocalHeaderTabPill = compositionLocalOf<(@Composable (Modifier) -> Unit)?> { null }

@Composable
fun HeaderTabPillSlot(modifier: Modifier = Modifier) {
    LocalHeaderTabPill.current?.invoke(modifier)
}

/**
 * Shared top inset, fixed row height and horizontal padding for every root tab header so page titles,
 * the centred wide tab pill, and action buttons stay locked in the exact same position when switching tabs.
 */
val SunRootHeaderTopPadding = 12.dp
val SunRootHeaderHeight = 56.dp
val SunRootHeaderHorizontalPadding = 20.dp
val SunRootHeaderGap = 12.dp

@Composable
fun SunRootHeader(
    title: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val colors = LocalSunColors.current
    val isWide = LocalWideLayout.current
    val spaceBacking = LocalAppSettings.current.constellationLibrary
    val rowHeight = if (compact) 48.dp else SunRootHeaderHeight
    val topPad = if (compact) 2.dp else SunRootHeaderTopPadding

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = SunRootHeaderHorizontalPadding,
                end = SunRootHeaderHorizontalPadding,
                top = topPad
            )
            .height(rowHeight),
        contentAlignment = Alignment.CenterStart
    ) {
        if (isWide) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SunRootHeaderGap)
            ) {
                // Title and actions get equal room either side, so the tab bar sits in the exact centre
                // of the screen on every tab.
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = title,
                        style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.softTextBacking(spaceBacking)
                    )
                }
                HeaderTabPillSlot()
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    content = actions
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(end = 8.dp)
                        .softTextBacking(spaceBacking)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    content = actions
                )
            }
        }
    }
}

enum class SectionColumn { SPAN, LEFT, RIGHT }

class AdaptiveSectionScope internal constructor() {
    internal class Section(
        val column: SectionColumn,
        val priority: Int,
        val key: Any?,
        val content: @Composable () -> Unit
    )

    internal val sections = mutableListOf<Section>()

    /**
     * Adds a section. Narrow layouts stack every section in declaration order; wide layouts put
     * runs of LEFT / RIGHT sections side by side (lower [priority] first within a column) and give
     * SPAN sections the full width.
     */
    fun item(
        column: SectionColumn = SectionColumn.SPAN,
        priority: Int = 0,
        key: Any? = null,
        content: @Composable () -> Unit
    ) {
        sections += Section(column, priority, key, content)
    }
}

/**
 * A page of independent sections backed by a single [LazyColumn] so scroll position and lazy
 * composition survive folding/unfolding cleanly. Narrow screens stack sections in order; wide
 * screens place consecutive LEFT / RIGHT runs side by side between SPAN sections.
 */
@Composable
fun AdaptiveSections(
    contentPadding: PaddingValues,
    spacing: Dp,
    modifier: Modifier = Modifier,
    columnGap: Dp = 20.dp,
    content: AdaptiveSectionScope.() -> Unit
) {
    val sections = AdaptiveSectionScope().apply(content).sections
    val isWide = LocalWideLayout.current
    val listState = rememberLazyListState()

    val blocks = if (isWide) {
        buildList<List<AdaptiveSectionScope.Section>> {
            val acc = mutableListOf<List<AdaptiveSectionScope.Section>>()
            sections.forEach { section ->
                val last = acc.lastOrNull()
                val sectionSpans = section.column == SectionColumn.SPAN
                val lastSpans = last?.first()?.column == SectionColumn.SPAN
                if (last == null || sectionSpans || lastSpans) acc += listOf(section)
                else acc[acc.lastIndex] = last + section
            }
            addAll(acc)
        }
    } else {
        emptyList()
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        if (!isWide) {
            sections.forEach { section ->
                item(key = section.key) {
                    section.content()
                }
            }
        } else {
            blocks.forEachIndexed { blockIdx, block ->
                if (block.first().column == SectionColumn.SPAN) {
                    val spanSection = block.first()
                    item(key = spanSection.key ?: "span_$blockIdx") {
                        SectionBody(spanSection)
                    }
                } else {
                    val leftSections = block.filter { it.column == SectionColumn.LEFT }.sortedBy { it.priority }
                    val rightSections = block.filter { it.column == SectionColumn.RIGHT }.sortedBy { it.priority }
                    item(key = "block_$blockIdx") {
                        when {
                            leftSections.isEmpty() -> {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(spacing)
                                ) {
                                    rightSections.forEach { SectionBody(it) }
                                }
                            }
                            rightSections.isEmpty() -> {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(spacing)
                                ) {
                                    leftSections.forEach { SectionBody(it) }
                                }
                            }
                            else -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(columnGap),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(spacing)
                                    ) {
                                        leftSections.forEach { SectionBody(it) }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(spacing)
                                    ) {
                                        rightSections.forEach { SectionBody(it) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// A section may emit several siblings (label, spacer, card); keep them together like a lazy item does
@Composable
private fun SectionBody(section: AdaptiveSectionScope.Section) {
    Column(modifier = Modifier.fillMaxWidth()) { section.content() }
}
