package com.nexus.prm.ui.settings

import android.content.res.Configuration
import android.provider.Settings as AndroidSettings
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.nexus.prm.R
import com.nexus.prm.callerid.CallerIdHorizontalAlignment
import com.nexus.prm.callerid.CallerIdOverlayManager
import com.nexus.prm.callerid.CallerIdPlacement
import com.nexus.prm.callerid.CallerIdPlacementConfig
import com.nexus.prm.callerid.CallerIdPlacementMath
import com.nexus.prm.callerid.CallerIdPlacementPreset
import com.nexus.prm.callerid.CallerIdPlacementPreferences
import com.nexus.prm.callerid.computeCallerCardWidthPx
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private const val SAMPLE_NAME = "Rahul Kumar"
private const val SAMPLE_SUBTITLE = "IAS \u00B7 2026 batch \u00B7 Bihar cadre"
private val SAMPLE_TAGS = listOf("LBSNAA", "Fellow Officer")

@Composable
internal fun CallerIdPlacementEditorScreen(
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val density = LocalDensity.current
  val haptic = LocalHapticFeedback.current
  val config = LocalConfiguration.current
  val layoutDir = LocalLayoutDirection.current
  val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

  val initialSaved = remember { CallerIdPlacementPreferences.loadConfig(context) }
  var draftConfig by remember { mutableStateOf(initialSaved) }
  var hasUnsavedChanges by remember { mutableStateOf(false) }
  var showDiscardDialog by remember { mutableStateOf(false) }
  var isDragging by remember { mutableStateOf(false) }
  var controlsCollapsed by remember { mutableStateOf(false) }
  var cleanPreview by remember { mutableStateOf(false) }
  var lastSnappedPreset by remember { mutableStateOf<CallerIdPlacementPreset?>(null) }

  val activePlacement = remember(draftConfig, isLandscape) {
    CallerIdPlacementMath.resolveForOrientation(draftConfig, isLandscape) ?: CallerIdPlacement.DEFAULT
  }

  fun updateOrientationPlacement(next: CallerIdPlacement?) {
    draftConfig = if (isLandscape) {
      draftConfig.copy(landscape = next)
    } else {
      draftConfig.copy(portrait = next)
    }
    hasUnsavedChanges = draftConfig != initialSaved
  }

  fun commitSave() {
    CallerIdPlacementPreferences.saveConfig(context, draftConfig)
    hasUnsavedChanges = false
    Toast.makeText(context, "Caller ID position saved", Toast.LENGTH_SHORT).show()
    onBack()
  }

  BackHandler {
    if (hasUnsavedChanges) {
      showDiscardDialog = true
    } else {
      onBack()
    }
  }

  val safeInsets = WindowInsets.safeDrawing
  val insetLeft = safeInsets.getLeft(density, layoutDir)
  val insetTop = safeInsets.getTop(density)
  val insetRight = safeInsets.getRight(density, layoutDir)
  val insetBottom = safeInsets.getBottom(density)
  val horizontalMarginPx = with(density) { 20.dp.roundToPx() }
  val verticalMarginPx = with(density) { 8.dp.roundToPx() }

  var containerWidthPx by remember { mutableIntStateOf(0) }
  var containerHeightPx by remember { mutableIntStateOf(0) }
  var cardHeightPx by remember { mutableIntStateOf(with(density) { 128.dp.roundToPx() }) }

  val usableLeft = insetLeft + horizontalMarginPx
  val usableTop = insetTop + verticalMarginPx
  val usableRight = (containerWidthPx - insetRight - horizontalMarginPx).coerceAtLeast(usableLeft)
  val usableBottom = (containerHeightPx - insetBottom - verticalMarginPx).coerceAtLeast(usableTop)
  val usableWidthForCard = (containerWidthPx - insetLeft - insetRight).coerceAtLeast(0)
  val cardWidthPx = remember(usableWidthForCard, density.density) {
    computeCallerCardWidthPx(usableWidthForCard, density.density)
  }
  val availableWidth = (usableRight - usableLeft - cardWidthPx).coerceAtLeast(0)
  val availableHeight = (usableBottom - usableTop - cardHeightPx).coerceAtLeast(0)

  val (cardX, cardY) = remember(activePlacement, usableLeft, usableTop, usableRight, usableBottom, cardWidthPx, cardHeightPx) {
    CallerIdPlacementMath.toPixelCoordinates(
      placement = activePlacement,
      safeLeft = usableLeft,
      safeTop = usableTop,
      safeRight = usableRight,
      safeBottom = usableBottom,
      cardWidth = cardWidthPx,
      cardHeight = cardHeightPx,
    )
  }

  // Track smooth drag offset in float pixels
  var dragAccumX by remember { mutableFloatStateOf(0f) }
  var dragAccumY by remember { mutableFloatStateOf(0f) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.surfaceContainerLowest)
      .onSizeChanged { sz ->
        containerWidthPx = sz.width
        containerHeightPx = sz.height
      },
  ) {
    // Subtle alignment guides while dragging
    if (isDragging) {
      val guideColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
      Canvas(modifier = Modifier.fillMaxSize()) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 12f), 0f)
        val centerX = (usableLeft + usableRight) / 2f
        val centerY = (usableTop + usableBottom) / 2f
        drawLine(guideColor, Offset(centerX, usableTop.toFloat()), Offset(centerX, usableBottom.toFloat()), strokeWidth = 2f, pathEffect = dash)
        drawLine(guideColor, Offset(usableLeft.toFloat(), centerY), Offset(usableRight.toFloat(), centerY), strokeWidth = 2f, pathEffect = dash)
      }
    }

    // Actual production Caller ID card inflated and styled identically to incoming calls
    if (cardWidthPx > 0) {
      Box(
        modifier = Modifier
          .offset { IntOffset(cardX, cardY) }
          .width(with(density) { cardWidthPx.toDp() })
          .onSizeChanged { if (it.height > 0) cardHeightPx = it.height }
          .pointerInput(usableLeft, usableTop, usableRight, usableBottom, cardWidthPx, cardHeightPx, isLandscape) {
            detectDragGestures(
              onDragStart = {
                isDragging = true
                val (startX, startY) = CallerIdPlacementMath.toPixelCoordinates(
                  placement = CallerIdPlacementMath.resolveForOrientation(draftConfig, isLandscape) ?: CallerIdPlacement.DEFAULT,
                  safeLeft = usableLeft,
                  safeTop = usableTop,
                  safeRight = usableRight,
                  safeBottom = usableBottom,
                  cardWidth = cardWidthPx,
                  cardHeight = cardHeightPx,
                )
                dragAccumX = startX.toFloat()
                dragAccumY = startY.toFloat()
              },
              onDragEnd = { isDragging = false },
              onDragCancel = { isDragging = false },
              onDrag = { change, dragAmount ->
                change.consume()
                dragAccumX += dragAmount.x
                dragAccumY += dragAmount.y
                val next = CallerIdPlacementMath.toNormalized(
                  cardLeft = dragAccumX.roundToInt(),
                  cardTop = dragAccumY.roundToInt(),
                  safeLeft = usableLeft,
                  safeTop = usableTop,
                  safeRight = usableRight,
                  safeBottom = usableBottom,
                  cardWidth = cardWidthPx,
                  cardHeight = cardHeightPx,
                )
                val snappedPreset = CallerIdPlacementMath.inferPreset(next)
                if (snappedPreset != CallerIdPlacementPreset.CUSTOM && snappedPreset != lastSnappedPreset) {
                  lastSnappedPreset = snappedPreset
                  haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                } else if (snappedPreset == CallerIdPlacementPreset.CUSTOM) {
                  lastSnappedPreset = null
                }
                updateOrientationPlacement(next)
              },
            )
          },
      ) {
        AndroidView(
          factory = { ctx ->
            LayoutInflater.from(ctx).inflate(R.layout.view_caller_id_card, null).apply {
              CallerIdOverlayManager.bindCallerIdCardView(
                context = ctx,
                root = this,
                name = SAMPLE_NAME,
                subtitle = SAMPLE_SUBTITLE,
                tags = SAMPLE_TAGS,
                cardWidthPx = cardWidthPx,
                onDismissClick = null, // Prevent accidental dismiss while dragging in editor
              )
            }
          },
          update = { view ->
            CallerIdOverlayManager.bindCallerIdCardView(
              context = view.context,
              root = view,
              name = SAMPLE_NAME,
              subtitle = SAMPLE_SUBTITLE,
              tags = SAMPLE_TAGS,
              cardWidthPx = cardWidthPx,
              onDismissClick = null,
            )
          },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }

    // Floating control panel — automatically placed opposite the card so the user can reach every edge, and hidden while dragging
    if (!isDragging) {
      val placeControlsAtTop = activePlacement.normalizedY > 0.55f
      val panelAlignment = if (placeControlsAtTop) Alignment.TopCenter else Alignment.BottomCenter

      if (cleanPreview) {
        Surface(
          modifier = Modifier
            .align(panelAlignment)
            .padding(
              top = with(density) { insetTop.toDp() } + 12.dp,
              bottom = with(density) { insetBottom.toDp() } + 12.dp,
            ),
          shape = RoundedCornerShape(24.dp),
          tonalElevation = 4.dp,
        ) {
          TextButton(onClick = { cleanPreview = false }) {
            Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Show controls")
          }
        }
      } else {
        Card(
          modifier = Modifier
            .align(panelAlignment)
            .fillMaxWidth()
            .padding(
              start = 12.dp,
              end = 12.dp,
              top = with(density) { insetTop.toDp() } + 10.dp,
              bottom = with(density) { insetBottom.toDp() } + 10.dp,
            ),
          shape = RoundedCornerShape(20.dp),
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
          ),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Caller ID Placement (${if (isLandscape) "Landscape" else "Portrait"})",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = "Drag the card anywhere · ${CallerIdPlacementMath.formatReadableSummary(activePlacement)}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              IconButton(onClick = { cleanPreview = true }) {
                Icon(Icons.Outlined.VisibilityOff, contentDescription = "Clean preview")
              }
              IconButton(onClick = { controlsCollapsed = !controlsCollapsed }) {
                Icon(
                  if (controlsCollapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                  contentDescription = "Toggle controls",
                )
              }
            }

            if (!controlsCollapsed) {
              // Vertical presets
              val currentPreset = CallerIdPlacementMath.inferPreset(activePlacement)
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                CallerIdPlacementPreset.entries.filter { it.normalizedY != null }.forEach { preset ->
                  FilterChip(
                    selected = currentPreset == preset,
                    onClick = {
                      updateOrientationPlacement(activePlacement.copy(normalizedY = preset.normalizedY!!))
                    },
                    label = { Text(preset.label) },
                  )
                }
              }

              // Horizontal alignment (only when horizontal movement produces a visual difference)
              if (availableWidth > 8) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  CallerIdHorizontalAlignment.entries.forEach { align ->
                    FilterChip(
                      selected = abs(activePlacement.normalizedX - align.normalizedX) <= 0.05f,
                      onClick = {
                        updateOrientationPlacement(activePlacement.copy(normalizedX = align.normalizedX))
                      },
                      label = { Text(align.label) },
                    )
                  }
                }
              }

              // Accessible fine directional nudge controls
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  IconButton(onClick = {
                    updateOrientationPlacement(activePlacement.copy(normalizedY = (activePlacement.normalizedY - 0.04f).coerceIn(0f, 1f)))
                  }) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Move up")
                  }
                  IconButton(onClick = {
                    updateOrientationPlacement(activePlacement.copy(normalizedY = (activePlacement.normalizedY + 0.04f).coerceIn(0f, 1f)))
                  }) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Move down")
                  }
                  if (availableWidth > 8) {
                    IconButton(onClick = {
                      updateOrientationPlacement(activePlacement.copy(normalizedX = (activePlacement.normalizedX - 0.05f).coerceIn(0f, 1f)))
                    }) {
                      Icon(Icons.Outlined.KeyboardArrowLeft, contentDescription = "Move left")
                    }
                    IconButton(onClick = {
                      updateOrientationPlacement(activePlacement.copy(normalizedX = (activePlacement.normalizedX + 0.05f).coerceIn(0f, 1f)))
                    }) {
                      Icon(Icons.Outlined.KeyboardArrowRight, contentDescription = "Move right")
                    }
                  }
                }
                TextButton(
                  onClick = {
                    // Reset only updates preview; committed on Save
                    updateOrientationPlacement(null)
                  },
                ) {
                  Text("Reset")
                }
              }
            }

            // Save / Cancel row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              OutlinedButton(
                onClick = {
                  if (hasUnsavedChanges) showDiscardDialog = true else onBack()
                },
                modifier = Modifier.weight(1f),
              ) {
                Text("Cancel")
              }
              Button(
                onClick = { commitSave() },
                modifier = Modifier.weight(1f),
              ) {
                Text("Save")
              }
            }
          }
        }
      }
    }
  }

  if (showDiscardDialog) {
    AlertDialog(
      onDismissRequest = { showDiscardDialog = false },
      title = { Text("Save changes to Caller ID position?") },
      text = { Text("You have unsaved placement adjustments.") },
      confirmButton = {
        Button(onClick = {
          showDiscardDialog = false
          commitSave()
        }) { Text("Save") }
      },
      dismissButton = {
        Row {
          TextButton(onClick = {
            showDiscardDialog = false
            onBack()
          }) { Text("Discard") }
          TextButton(onClick = { showDiscardDialog = false }) { Text("Cancel") }
        }
      },
    )
  }
}

@Composable
internal fun CallerIdTestSimulationScreen(
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val density = LocalDensity.current
  val config = LocalConfiguration.current
  val layoutDir = LocalLayoutDirection.current
  val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

  val savedConfig = remember { CallerIdPlacementPreferences.loadConfig(context) }
  val activePlacement = remember(savedConfig, isLandscape) {
    CallerIdPlacementMath.resolveForOrientation(savedConfig, isLandscape) ?: CallerIdPlacement.DEFAULT
  }

  var remainingSeconds by remember { mutableIntStateOf(10) }

  // Auto-close after 10 seconds
  LaunchedEffect(Unit) {
    CallerIdPlacementPreferences.recordLastPresentationResult(context, "In-app test simulation")
    while (remainingSeconds > 0) {
      delay(1000L)
      remainingSeconds--
    }
    onBack()
  }

  val safeInsets = WindowInsets.safeDrawing
  val insetLeft = safeInsets.getLeft(density, layoutDir)
  val insetTop = safeInsets.getTop(density)
  val insetRight = safeInsets.getRight(density, layoutDir)
  val insetBottom = safeInsets.getBottom(density)
  val horizontalMarginPx = with(density) { 20.dp.roundToPx() }
  val verticalMarginPx = with(density) { 8.dp.roundToPx() }

  var containerWidthPx by remember { mutableIntStateOf(0) }
  var containerHeightPx by remember { mutableIntStateOf(0) }
  var cardHeightPx by remember { mutableIntStateOf(with(density) { 128.dp.roundToPx() }) }

  val usableLeft = insetLeft + horizontalMarginPx
  val usableTop = insetTop + verticalMarginPx
  val usableRight = (containerWidthPx - insetRight - horizontalMarginPx).coerceAtLeast(usableLeft)
  val usableBottom = (containerHeightPx - insetBottom - verticalMarginPx).coerceAtLeast(usableTop)
  val cardWidthPx = computeCallerCardWidthPx((containerWidthPx - insetLeft - insetRight).coerceAtLeast(0), density.density)

  val (cardX, cardY) = CallerIdPlacementMath.toPixelCoordinates(
    placement = activePlacement,
    safeLeft = usableLeft,
    safeTop = usableTop,
    safeRight = usableRight,
    safeBottom = usableBottom,
    cardWidth = cardWidthPx,
    cardHeight = cardHeightPx,
  )

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black.copy(alpha = 0.78f))
      .onSizeChanged {
        containerWidthPx = it.width
        containerHeightPx = it.height
      },
  ) {
    if (cardWidthPx > 0) {
      Box(
        modifier = Modifier
          .offset { IntOffset(cardX, cardY) }
          .width(with(density) { cardWidthPx.toDp() })
          .onSizeChanged { if (it.height > 0) cardHeightPx = it.height },
      ) {
        AndroidView(
          factory = { ctx ->
            LayoutInflater.from(ctx).inflate(R.layout.view_caller_id_card, null).apply {
              CallerIdOverlayManager.bindCallerIdCardView(
                context = ctx,
                root = this,
                name = SAMPLE_NAME,
                subtitle = SAMPLE_SUBTITLE,
                tags = SAMPLE_TAGS,
                cardWidthPx = cardWidthPx,
                onDismissClick = { onBack() },
              )
            }
          },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }

    val controlsAtTop = activePlacement.normalizedY > 0.55f
    Surface(
      modifier = Modifier
        .align(if (controlsAtTop) Alignment.TopCenter else Alignment.BottomCenter)
        .padding(
          top = with(density) { insetTop.toDp() } + 16.dp,
          bottom = with(density) { insetBottom.toDp() } + 16.dp,
          start = 16.dp,
          end = 16.dp,
        ),
      shape = RoundedCornerShape(16.dp),
      tonalElevation = 4.dp,
    ) {
      Column(
        modifier = Modifier.padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "Simulated Caller ID Preview (closes in ${remainingSeconds}s)",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold,
        )
        Text(
          text = "Fictional sample contact at your saved position. No real call is placed.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (AndroidSettings.canDrawOverlays(context)) {
            OutlinedButton(
              onClick = {
                CallerIdOverlayManager.showTestPreviewOverlay(context, SAMPLE_NAME, SAMPLE_SUBTITLE, SAMPLE_TAGS)
                onBack()
              },
            ) {
              Text("Show 10s live overlay")
            }
          }
          Button(onClick = onBack) { Text("Close") }
        }
      }
    }
  }
}
