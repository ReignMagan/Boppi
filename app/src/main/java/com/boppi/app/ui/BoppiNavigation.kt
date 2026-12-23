package com.boppi.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.boppi.app.R

@Composable
fun BoppiNavigation(selectedIndex: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("Home", "Search", "Library", "Jam")
    val icons = listOf(R.drawable.ic_nav_home, R.drawable.ic_nav_search,
        R.drawable.ic_nav_library, R.drawable.ic_nav_jam)
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography.labelMedium
    val labelHeight = with(LocalDensity.current) { type.lineHeight.toDp() }
    val height = (26.dp + 4.dp + labelHeight + 16.dp).coerceAtLeast(64.dp)
    Box(Modifier.fillMaxWidth().background(colors.background)
        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .padding(horizontal = 12.dp, vertical = 8.dp)) {
        Surface(shape = RoundedCornerShape(28.dp), color = colors.surface,
            border = BorderStroke(1.dp, colors.outline.copy(alpha = .12f))) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(6.dp).height(height)) {
                val width = maxWidth / labels.size
                val offset by animateDpAsState(width * selectedIndex.coerceIn(0, labels.lastIndex),
                    tween(240, easing = FastOutSlowInEasing), label = "active tab position")
                Box(Modifier.offset(x = offset).width(width).fillMaxHeight().padding(horizontal = 2.dp)
                    .background(colors.primary.copy(alpha = .14f), RoundedCornerShape(22.dp)))
                Row(Modifier.fillMaxSize().selectableGroup()) {
                    labels.forEachIndexed { index, label ->
                        val selected = selectedIndex == index
                        val tint = if (selected) colors.primary else colors.onSurfaceVariant
                        Column(Modifier.weight(1f).fillMaxHeight()
                            .clip(RoundedCornerShape(22.dp))
                            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) }),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                            Icon(painterResource(icons[index]), contentDescription = null, tint = tint,
                                modifier = Modifier.size(26.dp))
                            Text(label, style = type, color = tint,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
