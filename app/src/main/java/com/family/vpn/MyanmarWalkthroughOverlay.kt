package com.family.vpn

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    val shape: SpotlightShape,
)

private val NATURAL_MYANMAR_STEPS = listOf(
    WalkthroughStep(
        target = WalkthroughTarget.POWER_BUTTON,
        title = "VPN ချိတ်ဆက်ရန် နှိပ်ပါ",
        body = "အလယ်ခလုတ်ကို တစ်ချက်နှိပ်ရုံဖြင့် အမြန်ဆုံးဆာဗာကို အလိုအလျောက် ရှာဖွေချိတ်ဆက်ပေးပါမည်။ ပထမဆုံးအကြိမ် ခွင့်ပြုချက်တောင်းပါက OK နှိပ်ပေးပါ။",
        shape = SpotlightShape.SQUIRCLE
    ),
    WalkthroughStep(
        target = WalkthroughTarget.SERVER_CARD,
        title = "ဆာဗာနှင့် နိုင်ငံရွေးချယ်ရန်",
        body = "Smart Auto ရွေးထားပါက လိုင်းပြတ်သွားချိန်တွင် ဆာဗာအသစ်သို့ အလိုအလျောက် ပြောင်းချိတ်ပေးပါသည်။ နိုင်ငံပြောင်းလိုပါက ဤကတ်ကို နှိပ်ပြီး ရွေးနိုင်ပါသည်။",
        shape = SpotlightShape.ROUNDED_CARD
    ),
    WalkthroughStep(
        target = WalkthroughTarget.REFRESH_BUTTON,
        title = "ဆာဗာစာရင်း အသစ်ယူရန်",
        body = "ဆာဗာအသစ်များ ထပ်မံရှာဖွေလိုပါက ဤခလုတ်ကို နှိပ်ပါ။ နောက်ကွယ်တွင် မပိတ်စေရန် ဖုန်း Settings → Battery တွင် Family VPN ကို Unrestricted ထားပေးနိုင်ပါသည်။",
        shape = SpotlightShape.CIRCLE
    )
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MyanmarWalkthroughOverlay(
    targetBounds: Map<WalkthroughTarget, Rect>,
    initialDontShowAgain: Boolean,
    onFinish: (dontShowAgain: Boolean) -> Unit,
) {
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var dontShowAgain by rememberSaveable { mutableStateOf(initialDontShowAgain) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    BackHandler {
        if (stepIndex > 0) {
            stepIndex--
        } else {
            onFinish(dontShowAgain)
        }
    }

    val safeStepIndex = stepIndex.coerceIn(0, NATURAL_MYANMAR_STEPS.lastIndex)
    val step = NATURAL_MYANMAR_STEPS[safeStepIndex]
    val density = LocalDensity.current
    val highlightColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
    ) {
        val screenWidthPx = containerSize.width.toFloat().coerceAtLeast(1f)
        val screenHeightPx = containerSize.height.toFloat().coerceAtLeast(1f)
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
            right = (rawRect.right + padPx).coerceAtMost((screenWidthPx - 8f).coerceAtLeast(16f)),
            bottom = (rawRect.bottom + padPx).coerceAtMost((screenHeightPx - 8f).coerceAtLeast(16f))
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
            SpotlightShape.SQUIRCLE -> with(density) { 54.dp.toPx() }
            SpotlightShape.ROUNDED_CARD -> with(density) { 28.dp.toPx() }
        }
        val cornerRadiusPx by animateFloatAsState(targetCornerPx, spatialSpec, label = "cutCorner")

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            drawRect(color = Color.Black.copy(alpha = 0.62f))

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
                    color = highlightColor,
                    radius = radius,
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
                    color = highlightColor,
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = cr,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        val targetCenterY = (paddedRect.top + paddedRect.bottom) / 2f
        val showCardAtTop = targetCenterY > (screenHeightPx * 0.56f)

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
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 20.dp)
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
                            NATURAL_MYANMAR_STEPS.indices.forEach { idx ->
                                Box(
                                    modifier = Modifier
                                        .height(6.dp)
                                        .width(if (idx == safeStepIndex) 20.dp else 6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (idx == safeStepIndex) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            }
                                        )
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${safeStepIndex + 1} / ${NATURAL_MYANMAR_STEPS.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        TextButton(
                            onClick = { onFinish(dontShowAgain) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "ကျော်ရန်",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = step.body,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 22.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))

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
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Don't show this again",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (safeStepIndex > 0) {
                            TextButton(onClick = { stepIndex = safeStepIndex - 1 }) {
                                Text(text = "နောက်သို့")
                            }
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        val isLastStep = safeStepIndex == NATURAL_MYANMAR_STEPS.lastIndex
                        Button(
                            onClick = {
                                if (isLastStep) {
                                    onFinish(dontShowAgain)
                                } else {
                                    stepIndex = safeStepIndex + 1
                                }
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = if (isLastStep) "ပြီးပါပြီ" else "ရှေ့သို့",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
