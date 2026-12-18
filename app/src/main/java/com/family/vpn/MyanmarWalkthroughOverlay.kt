package com.family.vpn

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.vpn.ui.theme.VpnColors

enum class WalkthroughTarget {
    POWER_BUTTON,
    SERVER_CARD,
    REFRESH_BUTTON
}

private enum class SpotlightShape {
    SQUIRCLE,
    ROUNDED_CARD,
    CIRCLE
}

private data class WalkthroughStep(
    val target: WalkthroughTarget,
    val title: String,
    val body: String,
    val shape: SpotlightShape
)

private val NATURAL_MYANMAR_STEPS = listOf(
    WalkthroughStep(
        target = WalkthroughTarget.POWER_BUTTON,
        title = "ဒီခလုတ်ကို နှိပ်ပြီး ချိတ်ပါ",
        body = "အလယ်က ခလုတ်ကြီးကို တစ်ချက်နှိပ်လိုက်ရုံပါပဲ။ အမြန်ဆုံး ဆာဗာကို သူ့ဘာသာ ရှာချိတ်ပေးမှာပါ။ ပထမဆုံးအကြိမ် OK တောင်းရင် OK နှိပ်ပေးပါနော်။",
        shape = SpotlightShape.SQUIRCLE
    ),
    WalkthroughStep(
        target = WalkthroughTarget.SERVER_CARD,
        title = "နိုင်ငံရွေးဖို့နဲ့ အလိုအလျောက် ပြန်ချိတ်စနစ်",
        body = "Smart Auto ထားထားရင် လိုင်းပြတ်သွားတဲ့အခါ သူ့ဘာသာ ဆာဗာအသစ် ပြန်ချိတ်ပေးပါတယ်။ Japan၊ Thailand စတဲ့ နိုင်ငံတွေ ပြောင်းချင်ရင်လည်း ဒီကတ်ကို နှိပ်ပြီး ရွေးနိုင်ပါတယ်။",
        shape = SpotlightShape.ROUNDED_CARD
    ),
    WalkthroughStep(
        target = WalkthroughTarget.REFRESH_BUTTON,
        title = "ဆာဗာအသစ် ရှာဖို့နဲ့ Battery အကြံပြုချက်",
        body = "ဆာဗာအသစ်တွေ ပြန်ရှာချင်ရင် ဒီခလုတ်ကို နှိပ်ပါ။ ဖုန်း Settings → Battery ထဲမှာ Family VPN ကို Unrestricted ထားပေးရင် နောက်ကွယ်မှာ မပိတ်ဘဲ ပိုတည်ငြိမ်ပါတယ်။",
        shape = SpotlightShape.CIRCLE
    )
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MyanmarWalkthroughOverlay(
    targetBounds: Map<WalkthroughTarget, Rect>,
    initialDontShowAgain: Boolean,
    onFinish: (dontShowAgain: Boolean) -> Unit
) {
    var stepIndex by remember { mutableIntStateOf(0) }
    var dontShowAgain by remember { mutableStateOf(initialDontShowAgain) }

    val step = NATURAL_MYANMAR_STEPS[stepIndex]
    val density = LocalDensity.current

    val infiniteTransition = rememberInfiniteTransition(label = "spotlightPulse")
    val ringPulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ringPulse"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val padPx = with(density) { 8.dp.toPx() }

        val rawRect = targetBounds[step.target] ?: Rect(
            left = screenWidthPx * 0.25f,
            top = screenHeightPx * 0.35f,
            right = screenWidthPx * 0.75f,
            bottom = screenHeightPx * 0.55f
        )

        val paddedRect = Rect(
            left = (rawRect.left - padPx).coerceAtLeast(8f),
            top = (rawRect.top - padPx).coerceAtLeast(8f),
            right = (rawRect.right + padPx).coerceAtMost(screenWidthPx - 8f),
            bottom = (rawRect.bottom + padPx).coerceAtMost(screenHeightPx - 8f)
        )

        val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val left by animateFloatAsState(paddedRect.left, spatialSpec, label = "cutLeft")
        val top by animateFloatAsState(paddedRect.top, spatialSpec, label = "cutTop")
        val right by animateFloatAsState(paddedRect.right, spatialSpec, label = "cutRight")
        val bottom by animateFloatAsState(paddedRect.bottom, spatialSpec, label = "cutBottom")

        val cutWidth = (right - left).coerceAtLeast(1f)
        val cutHeight = (bottom - top).coerceAtLeast(1f)
        val targetCornerPx = when (step.shape) {
            SpotlightShape.CIRCLE -> maxOf(cutWidth, cutHeight) / 2f
            SpotlightShape.SQUIRCLE -> with(density) { 64.dp.toPx() }
            SpotlightShape.ROUNDED_CARD -> with(density) { 30.dp.toPx() }
        }
        val cornerRadiusPx by animateFloatAsState(targetCornerPx, spatialSpec, label = "cutCorner")

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            drawRect(color = Color(0xCC040814))

            if (step.shape == SpotlightShape.CIRCLE) {
                val cx = (left + right) / 2f
                val cy = (top + bottom) / 2f
                val radius = maxOf(cutWidth, cutHeight) / 2f

                drawCircle(
                    color = Color.Transparent,
                    radius = radius,
                    center = Offset(cx, cy),
                    blendMode = BlendMode.Clear
                )
                drawCircle(
                    color = VpnColors.AccentCyan.copy(alpha = 0.88f),
                    radius = radius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.5.dp.toPx())
                )
                drawCircle(
                    color = VpnColors.AccentCyan.copy(alpha = 0.35f * (1f - ringPulse)),
                    radius = radius + (10.dp.toPx() * ringPulse),
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx())
                )
            } else {
                val topLeft = Offset(left, top)
                val rectSize = Size(cutWidth, cutHeight)
                val cr = CornerRadius(cornerRadiusPx, cornerRadiusPx)

                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = cr,
                    blendMode = BlendMode.Clear
                )
                drawRoundRect(
                    color = VpnColors.AccentCyan.copy(alpha = 0.88f),
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = cr,
                    style = Stroke(width = 2.5.dp.toPx())
                )
                val expand = 7.dp.toPx() * ringPulse
                drawRoundRect(
                    color = VpnColors.AccentCyan.copy(alpha = 0.35f * (1f - ringPulse)),
                    topLeft = Offset(left - expand, top - expand),
                    size = Size(cutWidth + expand * 2f, cutHeight + expand * 2f),
                    cornerRadius = CornerRadius(cornerRadiusPx + expand, cornerRadiusPx + expand),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        val targetCenterY = (paddedRect.top + paddedRect.bottom) / 2f
        val showCardAtTop = targetCenterY > screenHeightPx * 0.56f

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            contentAlignment = if (showCardAtTop) Alignment.TopCenter else Alignment.BottomCenter
        ) {
            val topExtraPadding = if (showCardAtTop) 72.dp else 0.dp

            Surface(
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .padding(top = topExtraPadding),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, VpnColors.AccentCyan.copy(alpha = 0.45f)),
                shadowElevation = 18.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            NATURAL_MYANMAR_STEPS.forEachIndexed { index, _ ->
                                Box(
                                    modifier = Modifier
                                        .height(6.dp)
                                        .width(if (index == stepIndex) 22.dp else 6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (index == stepIndex) {
                                                VpnColors.AccentCyan
                                            } else {
                                                VpnColors.SurfaceBorder
                                            }
                                        )
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${stepIndex + 1} / ${NATURAL_MYANMAR_STEPS.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = VpnColors.TextMuted
                            )
                        }

                        TextButton(
                            onClick = { onFinish(dontShowAgain) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "ကျော်မယ်",
                                style = MaterialTheme.typography.labelMedium,
                                color = VpnColors.TextSecondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = VpnColors.TextPrimary
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = step.body,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.5.sp,
                            lineHeight = 21.sp
                        ),
                        color = VpnColors.TextSecondary
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { dontShowAgain = !dontShowAgain },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = dontShowAgain,
                            onCheckedChange = { dontShowAgain = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = VpnColors.AccentBlue,
                                uncheckedColor = VpnColors.TextMuted,
                                checkmarkColor = Color.White
                            ),
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "နောက်တစ်ခါ မပြတော့ပါနဲ့",
                            style = MaterialTheme.typography.bodySmall,
                            color = VpnColors.TextSecondary
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (stepIndex > 0) {
                            TextButton(onClick = { stepIndex-- }) {
                                Text(
                                    text = "နောက်ပြန်",
                                    color = VpnColors.TextSecondary
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        val isLastStep = stepIndex == NATURAL_MYANMAR_STEPS.lastIndex
                        Button(
                            onClick = {
                                if (isLastStep) {
                                    onFinish(dontShowAgain)
                                } else {
                                    stepIndex++
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = VpnColors.AccentBlue,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = if (isLastStep) "စသုံးမယ်" else "ရှေ့ဆက်",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
