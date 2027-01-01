package com.v2ray.ang.ui.main

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.compose.EclipseColors
import com.v2ray.ang.ui.compose.LocalDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * ECLIPSE dashboard for the legacy fork. Composition mirrors the Windows 0.9.34 home:
 * header -> power disc -> status -> server -> routing -> stats, with the floating dock
 * rendered by MainScreen. All data here comes from the existing MainUiState / MMKV store.
 */
@Composable
fun HomeDashboard(
    uiState: MainUiState,
    isDarkTheme: Boolean,
    onAction: (MainAction) -> Unit,
    onOpenServers: () -> Unit,
    onOpenRouting: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var powerCenter by remember { mutableStateOf<Offset?>(null) }
    val isRunning = uiState.isRunning
    val isConnecting = uiState.status is MainStatus.Connecting

    val selectedGuid = uiState.selectedGuid
    val selectedProfile = remember(selectedGuid, uiState.groups) {
        selectedGuid?.let { MmkvManager.decodeServerConfig(it) }
    }
    val autoSelectEnabled = remember(uiState.groups) {
        MmkvManager.decodeSettingsBool("eclipse_auto_select_enabled", false)
    }
    val subscription = remember(uiState.selectedGroupId, uiState.groups) {
        uiState.selectedGroupId.takeIf { it.isNotBlank() }
            ?.let { MmkvManager.decodeSubscription(it) }
    }

    val status = uiState.status
    val statusTitle: String
    val statusHint: String
    val statusAccent: Color
    when {
        isConnecting -> {
            statusTitle = stringResource(R.string.eclipse_vpn_connecting)
            statusHint = stringResource(R.string.eclipse_status_connecting_hint)
            statusAccent = EclipseColors.Gold
        }

        isRunning && status is MainStatus.ConnectionTest -> {
            statusTitle = stringResource(R.string.eclipse_vpn_checking)
            statusHint = stringResource(R.string.eclipse_status_checking_hint)
            statusAccent = if (status.result.delayMillis >= 0) EclipseColors.Success else EclipseColors.Danger
        }

        isRunning && (status is MainStatus.Testing || status is MainStatus.TestProgress) -> {
            statusTitle = stringResource(R.string.eclipse_vpn_checking)
            statusHint = stringResource(R.string.eclipse_status_checking_hint)
            statusAccent = EclipseColors.Gold
        }

        isRunning -> {
            statusTitle = stringResource(R.string.eclipse_vpn_on)
            statusHint = stringResource(R.string.eclipse_status_on_hint)
            statusAccent = EclipseColors.Success
        }

        else -> {
            statusTitle = stringResource(R.string.eclipse_vpn_off)
            statusHint = stringResource(R.string.eclipse_status_off_hint)
            statusAccent = EclipseColors.TextMuted
        }
    }
    val statusIcon = if (isRunning) R.drawable.ic_shield_check_24dp else R.drawable.ic_shield_check_24dp

    val serverTitle = selectedProfile?.remarks?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.eclipse_tile_server_auto)
    val serverHint = when {
        selectedGuid == null -> stringResource(R.string.eclipse_tile_server_auto_hint)
        autoSelectEnabled -> stringResource(R.string.eclipse_tile_server_fast_hint)
        else -> stringResource(R.string.eclipse_tile_server_manual_hint)
    }

    val storedPing = remember(selectedGuid, uiState.groups) {
        selectedGuid?.let {
            MmkvManager.decodeServerAffiliationInfo(it)?.testDelayMillis?.takeIf { delay -> delay > 0L }
        }
    }
    val pingValue: Long? = if (!isRunning) {
        null
    } else if (status is MainStatus.ConnectionTest) {
        status.result.delayMillis.takeIf { it >= 0L }
    } else {
        storedPing
    }

    val errorMessage = (status as? MainStatus.ConnectionTest)
        ?.takeIf { it.result.delayMillis < 0L }
        ?.result?.errorMessage?.takeIf { it.isNotBlank() }

    Box(modifier = Modifier.fillMaxSize()) {
        EclipseCosmicBackdrop(
            isDarkTheme = isDarkTheme,
            powerCenter = powerCenter,
            modifier = Modifier.fillMaxSize(),
        )
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val diskSize = (maxWidth * 0.58f).coerceIn(190.dp, 262.dp)
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .statusBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(top = 8.dp, bottom = 128.dp),
            ) {
                DashboardHeader(
                    isDarkTheme = isDarkTheme,
                    onOpenProfile = onOpenProfile,
                    onOpenSettings = onOpenSettings,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    PowerDisc(
                        visualSize = diskSize,
                        isRunning = isRunning,
                        isConnecting = isConnecting,
                        isDarkTheme = isDarkTheme,
                        connectionStartTimeMs = uiState.connectionStartTimeMs,
                        onClick = { onAction(MainAction.ToggleService) },
                        modifier = Modifier.onGloballyPositioned { coordinates ->
                            powerCenter = coordinates.positionInRoot() + Offset(
                                coordinates.size.width / 2f,
                                coordinates.size.height / 2f,
                            )
                        },
                    )
                }
                Spacer(Modifier.height(2.dp))

                DashboardTile(
                    iconRes = statusIcon,
                    badgeColor = statusAccent,
                    title = statusTitle,
                    subtitle = statusHint,
                    isDarkTheme = isDarkTheme,
                    onClick = {
                        if (isRunning) onAction(MainAction.TestCurrentServer)
                        else onAction(MainAction.ToggleService)
                    },
                )
                Spacer(Modifier.height(10.dp))
                DashboardTile(
                    iconRes = if (selectedGuid == null) R.drawable.ic_bolt_24dp else R.drawable.ic_dns_24dp,
                    badgeColor = EclipseColors.Gold,
                    title = serverTitle,
                    subtitle = serverHint,
                    isDarkTheme = isDarkTheme,
                    onClick = onOpenServers,
                )
                Spacer(Modifier.height(10.dp))
                DashboardTile(
                    iconRes = R.drawable.ic_routing_24dp,
                    badgeColor = EclipseColors.Gold,
                    title = stringResource(R.string.eclipse_tile_routing),
                    subtitle = stringResource(R.string.eclipse_tile_routing_hint),
                    isDarkTheme = isDarkTheme,
                    onClick = onOpenRouting,
                    trailingDot = if (isRunning) EclipseColors.Success else null,
                )
                Spacer(Modifier.height(12.dp))

                val download = splitTraffic(if (isRunning) subscription?.trafficDownload else null)
                val upload = splitTraffic(if (isRunning) subscription?.trafficUpload else null)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatTile(
                        modifier = Modifier.weight(1f),
                        iconRes = R.drawable.ic_cloud_download_24dp,
                        label = stringResource(R.string.eclipse_stat_download),
                        value = download.first,
                        unit = download.second,
                        accent = EclipseColors.Success,
                        isDarkTheme = isDarkTheme,
                    )
                    StatTile(
                        modifier = Modifier.weight(1f),
                        iconRes = R.drawable.ic_cloud_upload_24dp,
                        label = stringResource(R.string.eclipse_stat_upload),
                        value = upload.first,
                        unit = upload.second,
                        accent = EclipseColors.DangerSoft,
                        isDarkTheme = isDarkTheme,
                    )
                    StatTile(
                        modifier = Modifier.weight(1f),
                        iconRes = R.drawable.ic_speed_24dp,
                        label = stringResource(R.string.eclipse_stat_ping),
                        value = pingValue?.toString() ?: "--",
                        unit = stringResource(R.string.eclipse_ping_unit),
                        accent = EclipseColors.Gold,
                        isDarkTheme = isDarkTheme,
                    )
                }

                if (errorMessage != null) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(EclipseColors.Danger.copy(alpha = 0.10f))
                            .border(1.dp, EclipseColors.Danger.copy(alpha = 0.30f), RoundedCornerShape(18.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_error_outline_24dp),
                            contentDescription = null,
                            tint = EclipseColors.Danger,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = errorMessage,
                            color = EclipseColors.Danger,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardHeader(
    isDarkTheme: Boolean,
    onOpenProfile: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val textPrimary = if (isDarkTheme) EclipseColors.TextPrimary else EclipseColors.TextPrimaryLight
    val gold = if (isDarkTheme) EclipseColors.Gold else EclipseColors.GoldLightTheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(EclipseColors.Bg)
                .border(1.5.dp, EclipseColors.Gold.copy(alpha = 0.85f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(38.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
            Text(
                text = "ECLIPSE",
                color = textPrimary,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.W800,
                letterSpacing = 0.4.sp,
                maxLines = 1,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Unlimited",
                color = gold,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.W400,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val profileDescription = stringResource(R.string.eclipse_profile_cd)
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(onClick = onOpenProfile)
                .semantics { contentDescription = profileDescription },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                        if (isDarkTheme) EclipseColors.SurfaceElevated.copy(alpha = 0.85f)
                        else Color.White
                    )
                    .border(1.2.dp, gold.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_person_24dp),
                    contentDescription = null,
                    tint = gold,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        val settingsDescription = stringResource(R.string.title_settings)
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenSettings)
                .semantics { contentDescription = settingsDescription },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isDarkTheme) EclipseColors.SurfaceElevated.copy(alpha = 0.85f)
                        else Color.White
                    )
                    .border(
                        1.dp,
                        if (isDarkTheme) EclipseColors.Border else EclipseColors.BorderLight,
                        RoundedCornerShape(12.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings_24dp),
                    contentDescription = null,
                    tint = if (isDarkTheme) EclipseColors.TextSecondary else EclipseColors.TextSecondaryLight,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}

@Composable
private fun PowerDisc(
    visualSize: Dp,
    isRunning: Boolean,
    isConnecting: Boolean,
    isDarkTheme: Boolean,
    connectionStartTimeMs: Long?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalSize = visualSize + 32.dp
    val interaction = remember { MutableInteractionSource() }
    val label = when {
        isConnecting -> stringResource(R.string.eclipse_connecting)
        isRunning -> stringResource(R.string.eclipse_connected)
        else -> stringResource(R.string.eclipse_connect)
    }
    val stateText = when {
        isConnecting -> stringResource(R.string.eclipse_vpn_connecting)
        isRunning -> stringResource(R.string.eclipse_vpn_on)
        else -> stringResource(R.string.eclipse_vpn_off)
    }

    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isRunning, connectionStartTimeMs) {
        if (isRunning && connectionStartTimeMs != null) {
            while (isActive) {
                now = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }
    val elapsed = if (isRunning && connectionStartTimeMs != null) {
        formatElapsed(connectionStartTimeMs, now)
    } else {
        null
    }

    val transition = rememberInfiniteTransition(label = "eclipse-power-orbit")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 2200, easing = LinearEasing)),
        label = "eclipse-power-rotation",
    )

    Box(modifier = modifier.size(totalSize), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = visualSize.toPx() / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val glowStrength = if (isRunning) 0.26f else if (isConnecting) 0.20f else 0.13f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        EclipseColors.Gold.copy(alpha = glowStrength),
                        EclipseColors.Gold.copy(alpha = glowStrength * 0.35f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = radius * 1.95f,
                ),
                radius = radius * 1.95f,
                center = center,
            )
            // outer thin orbit + dotted orbit
            drawCircle(
                color = EclipseColors.Gold.copy(alpha = 0.20f),
                radius = radius + 6.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = EclipseColors.Gold.copy(alpha = 0.58f),
                radius = radius + 15.dp.toPx(),
                center = center,
                style = Stroke(
                    width = 1.3.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(2.2.dp.toPx(), 7.dp.toPx()),
                        0f,
                    ),
                ),
            )
            // dark sphere
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to Color(0xFF1C2740),
                        0.55f to Color(0xFF0C1422),
                        1f to Color(0xFF05070D),
                    ),
                    center = center - Offset(radius * 0.28f, radius * 0.34f),
                    radius = radius * 1.9f,
                ),
                radius = radius,
                center = center,
            )
            // golden rim
            drawCircle(
                color = EclipseColors.Gold,
                radius = radius,
                center = center,
                style = Stroke(width = 2.4.dp.toPx()),
            )
            drawArc(
                color = EclipseColors.GoldLight.copy(alpha = 0.85f),
                startAngle = 205f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
            )
            if (isConnecting) {
                drawArc(
                    color = EclipseColors.GoldLight,
                    startAngle = rotation - 90f,
                    sweepAngle = 105f,
                    useCenter = false,
                    topLeft = Offset(center.x - radius - 5.dp.toPx(), center.y - radius - 5.dp.toPx()),
                    size = Size((radius + 5.dp.toPx()) * 2f, (radius + 5.dp.toPx()) * 2f),
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }

        Box(
            modifier = Modifier
                .size(visualSize)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics {
                    contentDescription = label
                    stateDescription = stateText
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    painter = painterResource(
                        if (isRunning) R.drawable.ic_shield_check_24dp else R.drawable.ic_power_24dp
                    ),
                    contentDescription = null,
                    tint = if (isRunning) EclipseColors.GoldLight else EclipseColors.Gold,
                    modifier = Modifier.size(if (isRunning) 54.dp else 58.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = label,
                    color = EclipseColors.TextPrimary,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.W800,
                    letterSpacing = 1.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (elapsed != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = elapsed,
                        color = EclipseColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.W500,
                        letterSpacing = 0.5.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun DashboardTile(
    iconRes: Int,
    badgeColor: Color,
    title: String,
    subtitle: String,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingDot: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(20.dp)
    val surfaceTop = if (isDarkTheme) Color(0xE6161E2D) else Color(0xF7FFFFFF)
    val surfaceBottom = if (isDarkTheme) Color(0xE60B111C) else Color(0xF2F7F9FC)
    val borderColor = when {
        pressed -> EclipseColors.Gold.copy(alpha = 0.55f)
        isDarkTheme -> EclipseColors.Border
        else -> EclipseColors.BorderLight
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 82.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(surfaceTop, surfaceBottom)))
            .border(1.dp, borderColor, shape)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(badgeColor.copy(alpha = if (isDarkTheme) 0.15f else 0.13f))
                .border(1.dp, badgeColor.copy(alpha = 0.38f), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (isDarkTheme) EclipseColors.TextPrimary else EclipseColors.TextPrimaryLight,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.W700,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                color = if (isDarkTheme) EclipseColors.TextSecondary else EclipseColors.TextSecondaryLight,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.W500,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailingDot != null) {
            Box(
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(trailingDot),
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right_24dp),
            contentDescription = null,
            tint = if (isDarkTheme) EclipseColors.TextMuted else EclipseColors.TextMutedLight,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun StatTile(
    iconRes: Int,
    label: String,
    value: String,
    unit: String,
    accent: Color,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    val surfaceTop = if (isDarkTheme) Color(0xE6161E2D) else Color(0xF7FFFFFF)
    val surfaceBottom = if (isDarkTheme) Color(0xE60B111C) else Color(0xF2F7F9FC)
    Column(
        modifier = modifier
            .height(112.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(surfaceTop, surfaceBottom)))
            .border(
                1.dp,
                if (isDarkTheme) EclipseColors.Border else EclipseColors.BorderLight,
                shape,
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = if (isDarkTheme) 0.16f else 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(7.dp))
            Text(
                text = label.uppercase(),
                color = if (isDarkTheme) EclipseColors.TextSecondary else EclipseColors.TextSecondaryLight,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.W600,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = if (isDarkTheme) EclipseColors.TextPrimary else EclipseColors.TextPrimaryLight,
                fontSize = if (value.length > 5) 20.sp else 24.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.W800,
                maxLines = 1,
            )
            if (unit.isNotBlank()) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = unit,
                    color = if (isDarkTheme) EclipseColors.TextSecondary else EclipseColors.TextSecondaryLight,
                    fontSize = 10.5.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.W500,
                    modifier = Modifier.padding(bottom = 4.dp),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(accent.copy(alpha = 0.80f), accent.copy(alpha = 0.06f))
                    )
                ),
        )
    }
}

@Composable
private fun EclipseCosmicBackdrop(
    isDarkTheme: Boolean,
    powerCenter: Offset?,
    modifier: Modifier = Modifier,
) {
    val stars = remember {
        val random = kotlin.random.Random(113)
        List(84) {
            Triple(random.nextFloat(), random.nextFloat(), random.nextFloat())
        }
    }
    Canvas(modifier = modifier) {
        val canvasWidth = size.width
        val canvasHeight = size.height
        val center = powerCenter ?: Offset(canvasWidth / 2f, canvasHeight * 0.24f)

        // deep graphite base (light theme: calm pale background)
        drawRect(
            brush = Brush.verticalGradient(
                colors = if (isDarkTheme) {
                    listOf(EclipseColors.BgTop, EclipseColors.Bg, EclipseColors.Bg)
                } else {
                    listOf(Color(0xFFF7F8FC), EclipseColors.BgLight, EclipseColors.BgLight)
                }
            )
        )

        // stars (kept very faint in light theme)
        stars.forEach { (fx, fy, fs) ->
            val x = fx * canvasWidth
            val y = fy * canvasHeight * 0.74f
            val radius = (0.5f + fs * 1.2f) * density
            drawCircle(
                color = if (isDarkTheme) {
                    if (fs > 0.82f) EclipseColors.GoldLight.copy(alpha = 0.55f)
                    else Color(0xFFDCE5F5).copy(alpha = 0.16f + fs * 0.38f)
                } else {
                    EclipseColors.TextMutedLight.copy(alpha = 0.10f + fs * 0.14f)
                },
                radius = radius,
                center = Offset(x, y),
            )
        }

        // thin golden orbits around the power disc
        val orbitAlpha = if (isDarkTheme) 0.16f else 0.28f
        drawCircle(
            color = EclipseColors.Gold.copy(alpha = orbitAlpha),
            radius = canvasWidth * 0.35f,
            center = center,
            style = Stroke(width = 1.dp.toPx()),
        )
        drawCircle(
            color = EclipseColors.Gold.copy(alpha = orbitAlpha * 0.75f),
            radius = canvasWidth * 0.46f,
            center = center,
            style = Stroke(width = 0.8.dp.toPx()),
        )
        drawCircle(
            color = EclipseColors.Gold.copy(alpha = if (isDarkTheme) 0.28f else 0.32f),
            radius = canvasWidth * 0.30f,
            center = center,
            style = Stroke(
                width = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(1.5.dp.toPx(), 8.dp.toPx()),
                    0f,
                ),
            ),
        )

        // soft golden glow behind the disc
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    EclipseColors.Gold.copy(alpha = if (isDarkTheme) 0.17f else 0.12f),
                    EclipseColors.Gold.copy(alpha = 0.05f),
                    Color.Transparent,
                ),
                center = center,
                radius = max(canvasWidth * 0.62f, canvasHeight * 0.30f),
            ),
            radius = max(canvasWidth * 0.62f, canvasHeight * 0.30f),
            center = center,
        )

        // dark planet horizon with golden rim
        val planetRadius = canvasWidth * 1.15f
        val horizonTop = canvasHeight * 0.42f
        val planetCenter = Offset(canvasWidth / 2f, horizonTop + planetRadius)
        drawCircle(
            brush = Brush.verticalGradient(
                colors = if (isDarkTheme) {
                    listOf(Color(0xFF1A2942), Color(0xFF0E1829), EclipseColors.Bg)
                } else {
                    listOf(Color(0xFFE7ECF5), Color(0xFFEEF1F7), EclipseColors.BgLight)
                },
                startY = horizonTop,
                endY = canvasHeight,
            ),
            radius = planetRadius,
            center = planetCenter,
        )
        drawCircle(
            color = EclipseColors.Gold.copy(alpha = if (isDarkTheme) 0.46f else 0.42f),
            radius = planetRadius,
            center = planetCenter,
            style = Stroke(width = 1.2.dp.toPx()),
        )
        drawCircle(
            color = EclipseColors.Gold.copy(alpha = if (isDarkTheme) 0.10f else 0.16f),
            radius = planetRadius + 6.dp.toPx(),
            center = planetCenter,
            style = Stroke(width = 1.dp.toPx()),
        )
        // subtle orbit line crossing the planet, mirroring the Windows horizon
        drawCircle(
            color = EclipseColors.Gold.copy(alpha = if (isDarkTheme) 0.10f else 0.12f),
            radius = planetRadius - 26.dp.toPx(),
            center = planetCenter,
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}

private fun formatElapsed(startMs: Long, nowMs: Long): String {
    val totalSeconds = ((nowMs - startMs) / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d:%02d".format(hours, minutes, seconds)
}

private fun splitTraffic(bytes: Long?): Pair<String, String> {
    if (bytes == null) return "--" to ""
    val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
    var size = bytes.toDouble()
    var unitIndex = 0
    while (size >= 1024.0 && unitIndex < units.size - 1) {
        size /= 1024.0
        unitIndex++
    }
    return String.format(Locale.US, "%.1f", size) to units[unitIndex]
}
