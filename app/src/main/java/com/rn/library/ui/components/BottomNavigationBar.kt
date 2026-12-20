package com.rn.library.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import com.rn.library.R
import com.rn.library.ui.screens.AppTheme
import com.rn.library.ui.theme.*
import com.rn.library.util.WindowHeightClass
import com.rn.library.util.rememberWindowSizeInfo

sealed class NavigationItem(
    val key: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val defaultIconKey: String
) {
    object Books : NavigationItem("books", R.string.tab_books, Icons.AutoMirrored.Filled.MenuBook, "menu_book")
    object Anime : NavigationItem("anime", R.string.tab_anime, Icons.Default.Movie, "movie")
    object Manga : NavigationItem("manga", R.string.tab_manga, Icons.Default.AutoStories, "auto_stories")
    object TVSeries : NavigationItem("series", R.string.tab_series, Icons.Default.Tv, "tv")
    object Profile : NavigationItem("profile", R.string.profile, Icons.Default.Person, "person")
}

enum class TabIconOption(val key: String, val icon: ImageVector) {
    MENU_BOOK("menu_book", Icons.AutoMirrored.Filled.MenuBook),
    MOVIE("movie", Icons.Default.Movie),
    AUTO_STORIES("auto_stories", Icons.Default.AutoStories),
    TV("tv", Icons.Default.Tv),
    PERSON("person", Icons.Default.Person),
    HOME("home", Icons.Default.Home),
    LIBRARY_BOOKS("library_books", Icons.Default.LibraryBooks),
    VIDEO_LIBRARY("video_library", Icons.Default.VideoLibrary),
    STAR("star", Icons.Default.Star),
    FAVORITE("favorite", Icons.Default.Favorite),
    CATEGORY("category", Icons.Default.Category),
    BOOKMARK("bookmark", Icons.Default.Bookmark);

    companion object {
        fun fromKey(key: String?): TabIconOption? = entries.firstOrNull { it.key == key }
    }
}

fun saturatedAccent(base: Color, darkTheme: Boolean, selected: Boolean): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(base.toArgb(), hsv)
    val saturationBoost = if (selected) 1f else 0.85f
    hsv[1] = (hsv[1] * saturationBoost).coerceIn(0f, 1f)
    val valueMultiplier = when {
        darkTheme && selected -> 1f
        darkTheme && !selected -> 1.1f
        !darkTheme && selected -> 0.9f
        else -> 1.15f
    }
    hsv[2] = (hsv[2] * valueMultiplier).coerceIn(0f, 1f)
    return Color.hsv(hsv[0], hsv[1], hsv[2], base.alpha)
}

@Composable
fun tabContentColor(
    currentTheme: AppTheme = AppTheme.DARK,
    dynamicColorsEnabled: Boolean = false
): Color {
    val activeScheme = MaterialTheme.colorScheme
    val primaryAccent = activeScheme.primary
    val selectedAccentTint = saturatedAccent(primaryAccent, currentTheme == AppTheme.DARK, selected = true)
    val staticTabContent = StaticTabContentColor()
    return if (dynamicColorsEnabled) selectedAccentTint else staticTabContent
}

@Composable
fun tabBackgroundColor(
    dynamicColorsEnabled: Boolean = false
): Color {
    val activeScheme = MaterialTheme.colorScheme
    val primaryAccent = activeScheme.primary
    return if (dynamicColorsEnabled) {
        activeScheme.secondaryContainer
    } else {
        primaryAccent.copy(alpha = 0.25f)
    }
}

internal val LocalClassicNavigation = compositionLocalOf { false }

internal fun bottomNavInnerHeight(compactHeight: Boolean, classic: Boolean = false) = when {
    !classic -> 48.dp
    compactHeight -> 64.dp
    else -> 84.dp
}

@Composable
fun bottomNavigationClearance(): Dp {
    val windowInfo = rememberWindowSizeInfo()
    val compact = windowInfo.isLandscape || windowInfo.heightClass == WindowHeightClass.COMPACT
    return bottomNavInnerHeight(compact, LocalClassicNavigation.current) +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
}

@Composable
fun BottomNavigationBar(
    selectedItem: NavigationItem,
    onItemSelected: (NavigationItem) -> Unit,
    currentTheme: AppTheme = AppTheme.DARK,
    dynamicColorsEnabled: Boolean = false,
    booksEnabled: Boolean = true,
    animeEnabled: Boolean = true,
    mangaEnabled: Boolean = true,
    tvSeriesEnabled: Boolean = true,
    labelOverrides: Map<String, String?> = emptyMap(),
    iconOverrides: Map<String, String?> = emptyMap(),
    iconUriOverrides: Map<String, String?> = emptyMap(),
    modifier: Modifier = Modifier
) {
    val windowInfo = rememberWindowSizeInfo()
    val isCompactHeight = windowInfo.isLandscape || windowInfo.heightClass == WindowHeightClass.COMPACT
    val classic = LocalClassicNavigation.current
    val barHeight = bottomNavInnerHeight(isCompactHeight, classic)
    val outer = if (classic) (if (isCompactHeight) 3.dp else 7.dp) else 4.dp
    val inner = if (classic) (if (isCompactHeight) 5.dp else 8.dp) else 4.dp
    val panelColor = if (currentTheme == AppTheme.DARK) Color(0xFF252525) else PanelColor()
    val items = buildList {
        if (booksEnabled) add(NavigationItem.Books)
        if (animeEnabled) add(NavigationItem.Anime)
        if (mangaEnabled) add(NavigationItem.Manga)
        if (tvSeriesEnabled) add(NavigationItem.TVSeries)
        add(NavigationItem.Profile)
    }

    val backdrop = MainBackgroundColor()
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        if (!classic) {
            val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            Spacer(Modifier.fillMaxWidth().height(bottom + barHeight + 20.dp).background(
                Brush.verticalGradient(
                    0f to backdrop.copy(alpha = 0f),
                    .55f to backdrop.copy(alpha = .7f),
                    1f to backdrop
                )
            ))
        }
        Box(
            Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = if (classic) 8.dp else 16.dp)
                .widthIn(max = if (classic) 540.dp else 400.dp)
                .fillMaxWidth().height(barHeight)
        ) {
            Spacer(Modifier.matchParentSize().padding(vertical = outer)
                .shadow(if (classic) 8.dp else 4.dp, CircleShape)
                .background(panelColor))
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = inner)) {
                // All tabs share one row, including custom labels and user-supplied icons.
                val extra = (maxWidth - 48.dp * items.size.toFloat()).coerceIn(0.dp, if (classic) 80.dp else 70.dp)
                val baseWidth = (maxWidth - extra) / items.size.toFloat()
                Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    items.forEach { item ->
                        val selected = item == selectedItem
                        val fraction by animateFloatAsState(if (selected) 1f else 0f, tween(260), label = "tabWidth")
                        val option = TabIconOption.fromKey(iconOverrides[item.key])
                            ?: TabIconOption.fromKey(item.defaultIconKey)
                        val label = labelOverrides[item.key]?.takeIf { it.isNotBlank() } ?: stringResource(item.labelRes)
                        val uri = iconUriOverrides[item.key]
                        val tint by animateColorAsState(
                            if (selected) {
                                if (dynamicColorsEnabled) MaterialTheme.colorScheme.onSecondaryContainer
                                else StaticTabContentColor()
                            } else BottomPanelIconColor().copy(alpha = .7f), tween(210), label = "tabTint"
                        )
                        val highlight = if (dynamicColorsEnabled) MaterialTheme.colorScheme.secondaryContainer
                            else StaticTabBackgroundColor()
                        Row(
                            Modifier.weight((baseWidth + extra * fraction).value.coerceAtLeast(1f))
                                .fillMaxHeight()
                                .selectable(selected, interactionSource = remember { MutableInteractionSource() },
                                    indication = null, role = Role.Tab) { onItemSelected(item) }
                                .padding(vertical = outer + inner)
                                .clip(CircleShape)
                                .background(highlight.copy(alpha = highlight.alpha * fraction))
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                        ) {
                            val size = Modifier.size(if (classic) 26.dp else 20.dp)
                            if (uri.isNullOrBlank()) {
                                val icon = if (selected) option?.icon ?: item.icon else option?.outline() ?: item.icon
                                Icon(icon, label, size, tint = tint)
                            } else {
                                Image(rememberAsyncImagePainter(uri), label, size)
                            }
                            if (extra >= 24.dp) {
                                // Measure once at full width. Only the visible slice changes during the transition.
                                Text(label, Modifier.clearAndSetSemantics { }.clipToBounds().layout { measurable, constraints ->
                                    val width = extra.roundToPx()
                                    val child = measurable.measure(constraints.copy(minWidth = 0, maxWidth = width))
                                    layout((child.width * fraction).roundToInt().coerceAtMost(constraints.maxWidth), child.height) {
                                        child.placeRelative(0, 0)
                                    }
                                }.padding(start = if (classic) 7.dp else 5.dp).alpha(fraction),
                                    color = tint, fontSize = if (classic) 15.sp else 13.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun TabIconOption.outline(): ImageVector = when (this) {
    TabIconOption.MENU_BOOK -> Icons.AutoMirrored.Outlined.MenuBook
    TabIconOption.MOVIE -> Icons.Outlined.Movie
    TabIconOption.AUTO_STORIES -> Icons.Outlined.AutoStories
    TabIconOption.TV -> Icons.Outlined.Tv
    TabIconOption.PERSON -> Icons.Outlined.Person
    TabIconOption.HOME -> Icons.Outlined.Home
    TabIconOption.LIBRARY_BOOKS -> Icons.Outlined.LibraryBooks
    TabIconOption.VIDEO_LIBRARY -> Icons.Outlined.VideoLibrary
    TabIconOption.STAR -> Icons.Outlined.StarBorder
    TabIconOption.FAVORITE -> Icons.Outlined.FavoriteBorder
    TabIconOption.CATEGORY -> Icons.Outlined.Category
    TabIconOption.BOOKMARK -> Icons.Outlined.BookmarkBorder
}
