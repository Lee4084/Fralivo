package com.example.myanzhuo

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.myanzhuo.ui.theme.LocalDeskDark

@Composable
internal fun Modifier.pearlBackground(): Modifier {
    val dark = LocalDeskDark.current
    return drawWithCache {
        val base = Brush.linearGradient(if (dark) listOf(Color(0xFF1C1A21), Color(0xFF25212B), Color(0xFF211C24))
            else listOf(Color(0xFFFFFAF5), Color(0xFFF7E9EF), Color(0xFFFFF0E3)))
        fun glow(color: Color, x: Float, y: Float, radius: Float) = Brush.radialGradient(
            listOf(color, color.copy(alpha = 0f)), Offset(size.width * x, size.height * y), size.width * radius)
        val rose = glow(Color(0xFFF7A4B1).copy(alpha = if (dark) .14f else .54f), 1f, .14f, 1.05f)
        val peach = glow(Color(0xFFFFCC99).copy(alpha = if (dark) .06f else .34f), .05f, .92f, 1.05f)
        val lilac = glow(Color(0xFFC4AFE9).copy(alpha = if (dark) .16f else .42f), 1f, 1f, 1.1f)
        val sheen = glow(Color.White.copy(alpha = if (dark) .03f else .99f), .04f, 0f, .85f)
        onDrawBehind {
            drawRect(base)
            drawRect(rose)
            drawRect(peach)
            drawRect(lilac)
            drawRect(sheen)
        }
    }
}

@Composable
internal fun PearlNavigation(content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 640.dp).fillMaxWidth()
        .shadow(12.dp, shape, ambientColor = Color(0xFF56313D), spotColor = Color(0xFF56313D))
        .clip(shape).background(Brush.linearGradient(listOf(colors.surfaceContainerLow, colors.surface)))
        .border(1.dp, colors.outlineVariant.copy(alpha = .55f), shape)
        .selectableGroup().padding(horizontal = 10.dp, vertical = 6.dp), content = content)
}

// Observe the system animator setting so changes also take effect while this screen stays open.
@Composable
private fun reducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    fun disabled() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var reduced by remember(resolver) { mutableStateOf(disabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = disabled() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        reduced = disabled()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}

@Composable
internal fun NavAction(label: String, glyph: Glyph, active: Boolean, modifier: Modifier, click: () -> Unit) {
    val reduced = reducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed && !reduced) .88f else 1f, tween(if (reduced) 0 else 120), label = "Navigation press")
    val arrival = remember { Animatable(0f) }
    LaunchedEffect(active, reduced) {
        arrival.snapTo(0f)
        if (active && !reduced) arrival.animateTo(0f, keyframes {
            durationMillis = 480
            0f at 0
            1f at 200
            -.18f at 340
            0f at 480
        })
    }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(15.dp)
    Column(modifier.heightIn(min = 70.dp).selectable(
        selected = active, enabled = !DeskBusy.current, role = Role.Tab,
        interactionSource = interaction, indication = null, onClick = click
    ).padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.size(52.dp, 42.dp).graphicsLayer {
            val pop = if (reduced) 0f else arrival.value
            scaleX = (if (reduced) 1f else pressScale) * (1f + pop * .08f)
            scaleY = scaleX
            translationY = -3.dp.toPx() * pop
        }.shadow(if (active) 6.dp else 0.dp, shape, ambientColor = Color(0xFFBB3D66), spotColor = Color(0xFFBB3D66))
            .clip(shape).background(if (active) Brush.linearGradient(listOf(Color(0xFFE8737D), Color(0xFFD55573), Color(0xFFB43E69)))
                else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))), contentAlignment = Alignment.Center) {
            if (active) Box(Modifier.align(Alignment.TopCenter).padding(top = 1.dp, start = 6.dp, end = 6.dp)
                .fillMaxWidth().height(18.dp).clip(RoundedCornerShape(13.dp))
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .36f), Color.Transparent))))
            DeskIcon(glyph, Modifier.size(28.dp), if (active) Color.White else colors.onSurfaceVariant)
        }
        Text(label, style = if (active) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (active) colors.primary else colors.onSurfaceVariant)
    }
}
