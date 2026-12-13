package ru.sirius.biotech

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

internal enum class MainTab(val label: String, val icon: ImageVector) {
    Feed("Лента", Icons.Default.DynamicFeed),
    People("Люди", Icons.Default.Groups),
    Meetings("Встречи", Icons.Default.Handshake),
    Program("Программа", Icons.Default.CalendarMonth),
    Chats("Чаты", Icons.Default.Forum),
}

@Composable
internal fun MainNavigation(selected: MainTab, onSelect: (MainTab) -> Unit) {
    // Animate the destination independently of the pager's jumps over distant pages.
    val position by animateFloatAsState(
        selected.ordinal.toFloat(), spring(dampingRatio = 0.85f, stiffness = 420f), label = "Tab position"
    )
    val trailingPosition by animateFloatAsState(
        selected.ordinal.toFloat(), spring(stiffness = 260f), label = "Tab trail"
    )
    NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
        Row(Modifier.fillMaxWidth().drawBehind {
            val slot = size.width / MainTab.entries.size
            val x = (position + 0.5f) * slot
            val center = if (layoutDirection == LayoutDirection.Rtl) size.width - x else x
            val stretch = (abs(position - trailingPosition) * slot).coerceAtMost(18.dp.toPx())
            val width = minOf(64.dp.toPx(), slot) + stretch
            val height = 32.dp.toPx()
            drawRoundRect(
                color = Mint,
                topLeft = Offset(center - width / 2, 12.dp.toPx() - stretch * 0.25f),
                size = Size(width, height),
                cornerRadius = CornerRadius(height / 2),
            )
        }) {
            MainTab.entries.forEach { tab ->
                val active = tab == selected
                val tint by animateColorAsState(if (active) Teal else Color(0xFF49454F), label = "Tab tint")
                Column(
                    Modifier.weight(1f).heightIn(min = 80.dp)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) })
                        .padding(top = 16.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(tab.icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = tint)
                    Spacer(Modifier.height(8.dp))
                    Text(tab.label, fontSize = 10.sp, lineHeight = 16.sp, color = tint)
                }
            }
        }
    }
}
