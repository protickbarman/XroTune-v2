package com.xrotune.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.Stable
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.xrotune.app.ui.theme.Encore
import com.xrotune.app.ui.components.XroIcons

/**
 * Global zero-ripple indication provider so Material components never emit ink ripples.
 */
object NoRippleIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode {
        return object : Modifier.Node(), DrawModifierNode {
            override fun ContentDrawScope.draw() {
                drawContent()
            }
        }
    }

    override fun hashCode(): Int = 42
    override fun equals(other: Any?): Boolean = other === this
}

object IosMotionTokens {
    val PressSpring = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = 560f
    )
    val SheetSpring = spring<Float>(
        dampingRatio = 0.80f,
        stiffness = 380f
    )
    val RevealSpring = spring<Float>(
        dampingRatio = 0.82f,
        stiffness = 340f
    )
    val LaunchSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = 260f
    )
}

/**
 * Reusable iOS-style tactile clickable modifier with zero ripple, spring scale (0.965f),
 * subtle opacity compression (0.84f) on press, and rememberUpdatedState so recycled
 * LazyColumn/LazyRow items never fire a stale click lambda.
 */
fun Modifier.iosClickable(
    enabled: Boolean = true,
    scaleDown: Float = 0.965f,
    pressedAlpha: Float = 0.84f,
    role: Role? = null,
    onClick: () -> Unit
): Modifier = composed {
    val currentOnClick by rememberUpdatedState(onClick)
    val currentEnabled by rememberUpdatedState(enabled)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed && currentEnabled) scaleDown else 1f,
        animationSpec = IosMotionTokens.PressSpring,
        label = "iosPressScale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (!currentEnabled) 0.45f else if (isPressed) pressedAlpha else 1f,
        animationSpec = IosMotionTokens.PressSpring,
        label = "iosPressAlpha"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.alpha = alpha
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = currentEnabled,
            role = role,
            onClick = { currentOnClick() }
        )
}

@Composable
fun IosIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = Color.Transparent,
    size: Dp = 44.dp,
    shape: Shape = CircleShape,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .clip(shape)
            .background(containerColor)
            .iosClickable(enabled = enabled, scaleDown = 0.93f, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
fun IosPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = Encore.colors.contrasting,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    shadowElevation: Dp = 4.dp,
    shape: Shape = RoundedCornerShape(8.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .iosClickable(enabled = enabled, scaleDown = 0.965f, role = Role.Button, onClick = onClick),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = shadowElevation,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(contentPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
fun IosSurfaceChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        Encore.colors.contrasting
    }
    val textColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier
            .height(36.dp)
            .iosClickable(scaleDown = 0.96f, role = Role.Tab, onClick = onClick),
        shape = CircleShape,
        color = bgColor,
        contentColor = textColor,
        shadowElevation = if (selected) 8.dp else 2.dp,
        tonalElevation = 0.dp
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
fun IosTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    shape: Shape = RoundedCornerShape(8.dp),
    containerColor: Color = Encore.colors.contrasting
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        placeholder = if (placeholder.isNotEmpty()) {
            { Text(text = placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else null,
        label = if (label != null) {
            { Text(text = label) }
        } else null,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        shape = shape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = containerColor,
            unfocusedContainerColor = containerColor,
            disabledContainerColor = containerColor.copy(alpha = 0.6f),
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
            cursorColor = MaterialTheme.colorScheme.primary
        )
    )
}

/**
 * Single source of truth for the Now Playing sheet position.
 *
 * The sheet, the scrim and the mini player all read [offset]/[progress], and every
 * animation runs inside [mutex]. That way a drag settle can never fight the open/close
 * spring, and [visible] only flips once the sheet is fully off-screen — composing the
 * sheet at translationY == 0 mid-dismiss is what used to make the player flash back.
 */
/**
 * Remembers [PlayerSheetState] on the composition's coroutine scope.
 *
 * That scope carries a MonotonicFrameClock, which `animate()` requires. A bare
 * `CoroutineScope(Dispatchers.Main)` has no frame clock and throws
 * "A MonotonicFrameClock is not available in this CoroutineContext" on the first tap.
 * The scope is also cancelled with the composition, so springs cannot outlive the screen.
 */
@Composable
fun rememberPlayerSheetState(collapseDistancePx: Float): PlayerSheetState {
    val scope = rememberCoroutineScope()
    return remember(collapseDistancePx, scope) {
        PlayerSheetState(collapseDistancePx, scope)
    }
}

/**
 * Single source of truth for the Now Playing sheet position.
 *
 * [scope] must come from [rememberPlayerSheetState]; it is a required parameter on purpose
 * so a frame-clock-less scope cannot be passed by accident.
 */
@Stable
class PlayerSheetState(
    val collapseDistancePx: Float,
    private val scope: CoroutineScope,
    initiallyOpen: Boolean = false
) {
    val offset = mutableFloatStateOf(if (initiallyOpen) 0f else collapseDistancePx)
    var visible by mutableStateOf(initiallyOpen)
        private set

    /** 0 = fully open, 1 = fully collapsed (also 1 while the sheet is closed). */
    val progress: Float
        get() = if (!visible || collapseDistancePx <= 0f) 1f
        else (offset.floatValue / collapseDistancePx).coerceIn(0f, 1f)

    private val mutex = MutatorMutex()
    private var animJob: Job? = null
    private val hasFrameClock = scope.coroutineContext[MonotonicFrameClock] != null

    /** A new touch always wins over a spring that is still settling. */
    fun cancelAnimation() {
        animJob?.cancel()
        animJob = null
    }

    fun dragBy(deltaPx: Float) {
        if (!visible || collapseDistancePx <= 0f) return
        offset.floatValue = (offset.floatValue + deltaPx).coerceIn(0f, collapseDistancePx)
    }

    /** Runs when the finger lifts; [onFinished] fires only after the settle completes. */
    fun settle(velocityY: Float, onCollapsed: () -> Unit) {
        if (!visible) return
        val collapse = velocityY > collapseDistancePx * FLING_DISTANCE_FACTOR ||
            offset.floatValue > collapseDistancePx * DISMISS_FRACTION
        animateTo(
            target = if (collapse) collapseDistancePx else 0f,
            startVelocity = velocityY,
            spec = if (collapse) CLOSE_SPEC else SPRING_BACK_SPEC
        ) { if (collapse) onCollapsed() }
    }

    fun open() {
        if (!visible) {
            // Compose the sheet off-screen first, so no frame paints it mid-screen.
            offset.floatValue = collapseDistancePx
            visible = true
        }
        animateTo(target = 0f, startVelocity = 0f, spec = OPEN_SPEC)
    }

    fun close() {
        if (!visible) return
        animateTo(target = collapseDistancePx, startVelocity = 0f, spec = CLOSE_SPEC) {
            // Same snapshot: the host drops the sheet from composition, so this reset can
            // never re-paint a visible frame.
            visible = false
            offset.floatValue = 0f
        }
    }

    private fun animateTo(
        target: Float,
        startVelocity: Float,
        spec: AnimationSpec<Float>,
        onFinished: (() -> Unit)? = null
    ) {
        animJob = scope.launch {
            mutex.mutate {
                if (hasFrameClock) {
                    animate(
                        initialValue = offset.floatValue,
                        targetValue = target,
                        initialVelocity = startVelocity,
                        animationSpec = spec
                    ) { value, _ -> offset.floatValue = value }
                } else {
                    // Degrade to a jump rather than throwing the UI away.
                    offset.floatValue = target
                }
            }
            onFinished?.invoke()
        }
    }

    private companion object {
        const val DISMISS_FRACTION = 0.22f
        const val FLING_DISTANCE_FACTOR = 1.2f
        val OPEN_SPEC: AnimationSpec<Float> = spring(dampingRatio = 0.9f, stiffness = 420f)
        val CLOSE_SPEC: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 520f)
        val SPRING_BACK_SPEC: AnimationSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 520f)
    }
}

/**
 * Drag-to-collapse container. The whole sheet is draggable, not just the grab handle:
 * a scrollable child keeps priority because it wins the gesture, and its leftover
 * downward scroll is routed back in through nested scroll.
 */
@Composable
fun SwipeToMinimizeContainer(
    state: PlayerSheetState,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (handleDragModifier: Modifier) -> Unit
) {
    val currentOnMinimize by rememberUpdatedState(onMinimize)
    val dragState = rememberDraggableState { delta -> state.dragBy(delta) }
    val sheetDragModifier = Modifier.draggable(
        state = dragState,
        orientation = Orientation.Vertical,
        onDragStarted = { state.cancelAnimation() },
        onDragStopped = { velocity -> state.settle(velocity) { currentOnMinimize() } }
    )

    val nestedScrollConnection = remember(state) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0f && state.offset.floatValue > 0f) {
                    state.cancelAnimation()
                    val before = state.offset.floatValue
                    state.dragBy(available.y)
                    return Offset(0f, state.offset.floatValue - before)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    state.cancelAnimation()
                    val before = state.offset.floatValue
                    state.dragBy(available.y)
                    return Offset(0f, state.offset.floatValue - before)
                }
                return Offset.Zero
            }

            // Only onPreFling: firing settle from onPostFling too started a second
            // animation on the same value and could close the sheet twice.
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.offset.floatValue > 0f) {
                    state.settle(available.y) { currentOnMinimize() }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .nestedScroll(nestedScrollConnection)
            .then(sheetDragModifier)
    ) {
        content(sheetDragModifier)
    }
}

/**
 * Left swipe = previous track, right swipe = next track (XroTune spec).
 * Swap the two callbacks to invert the mapping.
 */
fun Modifier.horizontalSwipeToSkip(
    onPrevious: () -> Unit,
    onNext: () -> Unit
): Modifier = composed {
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    val currentPrevious by rememberUpdatedState(onPrevious)
    val currentNext by rememberUpdatedState(onNext)
    var total by remember { mutableFloatStateOf(0f) }
    pointerInput(Unit) {
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onHorizontalDrag = { change, delta ->
                change.consume()
                total += delta
            },
            onDragEnd = {
                when {
                    total <= -threshold -> currentNext()
                    total >= threshold -> currentPrevious()
                }
                total = 0f
            },
            onDragCancel = { total = 0f }
        )
    }
}

@Composable
fun EdgeSwipeBackContainer(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val currentOnBack by rememberUpdatedState(onBack)
    val density = LocalDensity.current
    val edgeWidthPx = with(density) { 36.dp.toPx() }
    val triggerThresholdPx = with(density) { 84.dp.toPx() }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    val animatedShift by animateFloatAsState(
        targetValue = dragOffset,
        animationSpec = IosMotionTokens.PressSpring,
        label = "edgeSwipeShift"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .offset { IntOffset((animatedShift * 0.45f).roundToInt(), 0) }
            .pointerInput(edgeWidthPx, triggerThresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.position.x > edgeWidthPx) {
                        return@awaitEachGesture
                    }
                    var totalDx = 0f
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        if (over > 0f) {
                            change.consume()
                            totalDx = over
                            dragOffset = totalDx.coerceAtLeast(0f)
                        }
                    }
                    if (drag != null) {
                        horizontalDrag(drag.id) { change ->
                            val dx = change.positionChange().x
                            totalDx = (totalDx + dx).coerceAtLeast(0f)
                            dragOffset = totalDx
                            change.consume()
                        }
                        if (totalDx >= triggerThresholdPx) {
                            currentOnBack()
                        }
                    }
                    dragOffset = 0f
                }
            }
    ) {
        content()
    }
}

@Composable
fun CinematicLaunchContainer(
    content: @Composable () -> Unit
) {
    var launchDismissed by remember { mutableStateOf(false) }
    val contentScale = remember { Animatable(0.91f) }
    val contentAlpha = remember { Animatable(0f) }
    val emblemScale = remember { Animatable(0.76f) }
    val overlayAlpha = remember { Animatable(1f) }
    val overlayScale = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        launch {
            emblemScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.68f, stiffness = 290f)
            )
        }
        delay(280L)
        val revealJob = launch {
            contentScale.animateTo(1f, animationSpec = IosMotionTokens.LaunchSpring)
        }
        val fadeInJob = launch {
            contentAlpha.animateTo(1f, animationSpec = tween(420, easing = FastOutSlowInEasing))
        }
        val fadeOutJob = launch {
            overlayScale.animateTo(1.09f, animationSpec = tween(420, easing = FastOutSlowInEasing))
        }
        val overlayFadeJob = launch {
            overlayAlpha.animateTo(0f, animationSpec = tween(380, easing = FastOutSlowInEasing))
        }
        revealJob.join()
        fadeInJob.join()
        fadeOutJob.join()
        overlayFadeJob.join()
        launchDismissed = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Encore.colors.base)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = contentScale.value
                    scaleY = contentScale.value
                    alpha = contentAlpha.value
                }
        ) {
            content()
        }

        if (!launchDismissed) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(50f)
                    .graphicsLayer {
                        scaleX = overlayScale.value
                        scaleY = overlayScale.value
                        alpha = overlayAlpha.value
                    }
                    .background(Encore.colors.base),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    Encore.colors.green.copy(alpha = 0.34f),
                                    Encore.colors.green.copy(alpha = 0.14f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.graphicsLayer {
                        scaleX = emblemScale.value
                        scaleY = emblemScale.value
                    }
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Transparent,
                        shadowElevation = 24.dp
                    ) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Encore.colors.green),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = XroIcons.GraphicEq,
                                contentDescription = "XroTune",
                                tint = Color.White,
                                modifier = Modifier.size(42.dp)
                            )
                        }
                    }
                    Text(
                        text = "XroTune",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
fun StaggeredEnterItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(index > 5) }
    LaunchedEffect(Unit) {
        if (!visible) {
            delay((index.coerceIn(0, 5) * 18L))
            visible = true
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing),
        label = "staggerAlpha"
    )
    val translationY by animateFloatAsState(
        targetValue = if (visible) 0f else 14f,
        animationSpec = IosMotionTokens.RevealSpring,
        label = "staggerSlide"
    )

    Box(
        modifier = modifier.graphicsLayer {
            this.alpha = alpha
            this.translationY = translationY
        }
    ) {
        content()
    }
}

@Composable
fun SoftPulseLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val transition = rememberInfiniteTransition(label = "softPulse")
    val pulseScale by transition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.65f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pulseScale
                scaleY = pulseScale
                alpha = pulseAlpha
            },
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(size),
            strokeWidth = 2.6.dp,
            color = color,
            trackColor = color.copy(alpha = 0.16f)
        )
    }
}

/** Sweeping light band used on skeleton placeholders. */
fun Modifier.shimmer(
    durationMillis: Int = 1250,
    highlight: Color = Color.White.copy(alpha = 0.09f)
): Modifier = composed {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerProgress"
    )
    drawWithContent {
        drawContent()
        val band = size.width * 0.42f
        val startX = -band + (size.width + band * 2f) * progress
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, highlight, Color.Transparent),
                start = Offset(startX, 0f),
                end = Offset(startX + band, size.height)
            )
        )
    }
}

@Composable
fun SoftTrackLoadingSkeleton(
    count: Int = 5,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "skeletonPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(count) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(70.dp)
                    .alpha(alpha)
                    .shimmer(),
                shape = RoundedCornerShape(8.dp),
                color = Encore.colors.tinted,
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(76.dp)
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Encore.colors.contrasting)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .height(13.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Encore.colors.contrasting)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.42f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Encore.colors.contrasting)
                        )
                    }
                }
            }
        }
    }
}
