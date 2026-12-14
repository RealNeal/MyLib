package com.rn.library.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.remember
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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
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

internal fun bottomNavInnerHeight(compactHeight: Boolean) =
    if (compactHeight) 64.dp else 88.dp

@Composable
fun bottomNavigationClearance(): Dp {
    val windowInfo = rememberWindowSizeInfo()
    val compact = windowInfo.isLandscape || windowInfo.heightClass == WindowHeightClass.COMPACT
    return bottomNavInnerHeight(compact) +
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
    val barHeight = bottomNavInnerHeight(isCompactHeight)
    val panelColor = PanelColor()
    val items = buildList {
        if (booksEnabled) add(NavigationItem.Books)
        if (animeEnabled) add(NavigationItem.Anime)
        if (mangaEnabled) add(NavigationItem.Manga)
        if (tvSeriesEnabled) add(NavigationItem.TVSeries)
        add(NavigationItem.Profile)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(panelColor)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .height(barHeight),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { item ->
            NavigationButton(
                item = item,
                label = labelOverrides[item.key]?.takeIf { it.isNotBlank() }
                    ?: stringResource(item.labelRes),
                icon = TabIconOption.fromKey(iconOverrides[item.key])?.icon ?: item.icon,
                iconUri = iconUriOverrides[item.key],
                isSelected = item == selectedItem,
                onClick = { onItemSelected(item) },
                currentTheme = currentTheme,
                dynamicColorsEnabled = dynamicColorsEnabled
            )
        }
    }
}

@Composable
private fun NavigationButton(
    item: NavigationItem,
    label: String,
    icon: ImageVector,
    iconUri: String?,
    isSelected: Boolean,
    onClick: () -> Unit,
    currentTheme: AppTheme,
    dynamicColorsEnabled: Boolean
) {
    val iconColor = BottomPanelIconColor()
    val labelColor = BottomPanelLabelColor()
    val selectedContentColor = tabContentColor(currentTheme, dynamicColorsEnabled)
    val selectedBackgroundColor = tabBackgroundColor(dynamicColorsEnabled)

    val animatedScale by animateFloatAsState(
        targetValue = if (isSelected) 1.05f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "navScale"
    )
    val animatedIconColor by animateColorAsState(
        targetValue = if (isSelected) selectedContentColor else iconColor,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "navIconColor"
    )
    val animatedLabelColor by animateColorAsState(
        targetValue = if (isSelected) selectedContentColor else labelColor,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "navLabelColor"
    )
    val animatedBackgroundColor by animateColorAsState(
        targetValue = if (isSelected) selectedBackgroundColor else Color.Transparent,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "navBgColor"
    )

    Column(
        modifier = Modifier
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(animatedBackgroundColor),
            contentAlignment = Alignment.Center
        ) {
            if (iconUri.isNullOrBlank()) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = animatedIconColor,
                    modifier = Modifier.size(28.dp)
                )
            } else {
                Image(
                    painter = rememberAsyncImagePainter(model = iconUri),
                    contentDescription = label,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = animatedLabelColor,
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
