package com.glyphix.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val GroupLargeCorner = 28.dp // outer corners of the group
private val GroupSmallCorner = 6.dp // inner corners (near the next row)

/**
 * Shape for one row of a segmented group: big corners on the group's outer
 * edges, nearly square where rows meet.
 */
fun segmentedShape(
    index: Int,
    count: Int,
    large: Dp = GroupLargeCorner,
    small: Dp = GroupSmallCorner
): RoundedCornerShape = when {
    count <= 1 -> RoundedCornerShape(large)
    index == 0 -> RoundedCornerShape(
        topStart = large,
        topEnd = large,
        bottomEnd = small,
        bottomStart = small
    )
    index == count - 1 -> RoundedCornerShape(
        topStart = small,
        topEnd = small,
        bottomEnd = large,
        bottomStart = large
    )
    else -> RoundedCornerShape(small)
}

/**
 * A list whose rows read as one panel split into segments: uniform fill,
 * 2dp seams, and per-position corner radii.
 */
@Composable
fun <T> SegmentedConnectList(
    items: List<T>,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable (item: T, index: Int) -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        items.forEachIndexed { index, item ->
            Card(
                shape = segmentedShape(index = index, count = items.size),
                colors = CardDefaults.cardColors(containerColor = containerColor),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                content(item, index)
            }
        }
    }
}
