package com.v2ray.ang.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.compose.EclipseColors

enum class MainTab { Home, Servers }

@Composable
private fun DockItem(
    iconRes: Int,
    label: String,
    active: Boolean,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val gold = if (isDarkTheme) EclipseColors.Gold else EclipseColors.GoldLightTheme
    val inactive = if (isDarkTheme) EclipseColors.TextMuted else EclipseColors.TextMutedLight
    Column(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (active) gold.copy(alpha = if (isDarkTheme) 0.16f else 0.14f) else Color.Transparent)
            .selectable(selected = active, onClick = onClick, role = Role.Tab),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (active) gold else inactive,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = if (active) gold else inactive,
            fontSize = 10.5.sp,
            lineHeight = 13.sp,
            fontWeight = if (active) FontWeight.W700 else FontWeight.W500,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .width(16.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(if (active) gold else Color.Transparent),
        )
    }
}

/**
 * Floating glass dock. On the dashboard it switches between Home and the full legacy
 * server/subscription list; Logs opens the existing logcat screen and More opens the
 * navigation drawer with every v2rayNG destination.
 */
@Composable
fun EclipseDock(
    activeTab: MainTab,
    isDarkTheme: Boolean,
    onSelectHome: () -> Unit,
    onSelectServers: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(26.dp)
    val containerBrush = if (isDarkTheme) {
        Brush.verticalGradient(listOf(Color(0xF2161E2D), Color(0xF20D1420)))
    } else {
        Brush.verticalGradient(listOf(Color(0xF7FFFFFF), Color(0xF2EEF1F7)))
    }
    Box(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .padding(bottom = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .shadow(elevation = 22.dp, shape = shape, clip = false)
                .clip(shape)
                .background(containerBrush)
                .border(
                    width = 1.dp,
                    color = EclipseColors.Gold.copy(alpha = if (isDarkTheme) 0.20f else 0.30f),
                    shape = shape,
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            DockItem(
                modifier = Modifier.weight(1f),
                iconRes = R.drawable.ic_home_24dp,
                label = stringResource(R.string.eclipse_tab_home),
                active = activeTab == MainTab.Home,
                isDarkTheme = isDarkTheme,
                onClick = onSelectHome,
            )
            DockItem(
                modifier = Modifier.weight(1f),
                iconRes = R.drawable.ic_dns_24dp,
                label = stringResource(R.string.eclipse_tab_servers),
                active = activeTab == MainTab.Servers,
                isDarkTheme = isDarkTheme,
                onClick = onSelectServers,
            )
            DockItem(
                modifier = Modifier.weight(1f),
                iconRes = R.drawable.ic_logcat_24dp,
                label = stringResource(R.string.eclipse_tab_logs),
                active = false,
                isDarkTheme = isDarkTheme,
                onClick = onOpenLogs,
            )
            DockItem(
                modifier = Modifier.weight(1f),
                iconRes = R.drawable.ic_menu_24dp,
                label = stringResource(R.string.eclipse_tab_more),
                active = false,
                isDarkTheme = isDarkTheme,
                onClick = onOpenMore,
            )
        }
    }
}
