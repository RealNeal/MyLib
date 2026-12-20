package com.rn.library.ui.components

import androidx.compose.runtime.Composable
import com.rn.library.data.WorkRepository
import com.rn.library.parser.MediaSource
import com.rn.library.parser.ParsedWorkMetadata
import com.rn.library.parser.ShikimoriFilterType
import com.rn.library.parser.SourceCategory

@Composable
fun ShikimoriSearchDialog(
    initialQuery: String = "",
    initialFilter: ShikimoriFilterType = ShikimoriFilterType.ALL,
    workId: String,
    repository: WorkRepository,
    onDismiss: () -> Unit,
    onWorkSelected: (ParsedWorkMetadata, localCoverPath: String?) -> Unit
) {
    NetworkSearchDialog(
        initialQuery = initialQuery,
        initialSource = MediaSource.SHIKIMORI,
        initialCategory = when (initialFilter) {
            ShikimoriFilterType.RANOBE -> SourceCategory.RANOBE
            ShikimoriFilterType.MANGA -> SourceCategory.MANGA
            else -> SourceCategory.ANIME
        },
        workId = workId,
        repository = repository,
        onDismiss = onDismiss,
        onWorkSelected = onWorkSelected
    )
}
