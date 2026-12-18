package com.nexus.prm.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProfileAvatar(
  name: String,
  photoFileName: String?,
  loadPhotoBytes: suspend (String) -> ByteArray?,
  modifier: Modifier = Modifier,
  size: Dp = 48.dp,
  overridePhotoBytes: ByteArray? = null,
  enableFullPhotoOnLongPress: Boolean = false,
) {
  val bitmap by produceState<ImageBitmap?>(
    initialValue = null,
    key1 = photoFileName,
    key2 = overridePhotoBytes,
  ) {
    val bytes = overridePhotoBytes ?: photoFileName?.let { loadPhotoBytes(it) }
    value = bytes?.let { data ->
      BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap()
    }
  }

  var showFullPhoto by remember { mutableStateOf(false) }

  val currentBitmap = bitmap
  if (currentBitmap != null) {
    val avatarModifier = if (enableFullPhotoOnLongPress) {
      modifier
        .size(size)
        .clip(CircleShape)
        .combinedClickable(
          onClick = {},
          onLongClickLabel = "View full profile photo",
          onLongClick = { showFullPhoto = true },
        )
    } else {
      modifier
        .size(size)
        .clip(CircleShape)
    }
    Image(
      bitmap = currentBitmap,
      contentDescription = name,
      contentScale = ContentScale.Crop,
      modifier = avatarModifier,
    )
    if (showFullPhoto) {
      FullScreenProfilePhotoDialog(
        name = name,
        bitmap = currentBitmap,
        onDismiss = { showFullPhoto = false },
      )
    }
  } else {
    val initials = computeInitials(name)
    val fontSize = (size.value * 0.36f).sp
    Box(
      modifier = modifier
        .size(size)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.primaryContainer),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = initials,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        fontWeight = FontWeight.SemiBold,
        fontSize = fontSize,
      )
    }
  }
}

@Composable
private fun FullScreenProfilePhotoDialog(
  name: String,
  bitmap: ImageBitmap,
  onDismiss: () -> Unit,
) {
  var scale by remember { mutableFloatStateOf(1f) }
  var offset by remember { mutableStateOf(Offset.Zero) }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = false,
    ),
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(Color.Black)
        .clickable(onClick = onDismiss),
    ) {
      Image(
        bitmap = bitmap,
        contentDescription = name,
        contentScale = ContentScale.Fit,
        modifier = Modifier
          .fillMaxSize()
          .pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
              val nextScale = (scale * zoom).coerceIn(1f, 4f)
              scale = nextScale
              offset = if (nextScale > 1f) {
                Offset(offset.x + pan.x, offset.y + pan.y)
              } else {
                Offset.Zero
              }
            }
          }
          .graphicsLayer(
            scaleX = scale,
            scaleY = scale,
            translationX = offset.x,
            translationY = offset.y,
          ),
      )

      // Top overlay bar with back button and contact name (WhatsApp-style)
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(Color.Black.copy(alpha = 0.55f))
          .statusBarsPadding()
          .padding(horizontal = 8.dp, vertical = 8.dp)
          .align(Alignment.TopCenter),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(onClick = onDismiss) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Close photo",
            tint = Color.White,
          )
        }
        Spacer(Modifier.width(8.dp))
        Text(
          text = name,
          color = Color.White,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

private fun computeInitials(name: String): String {
  val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
  return when {
    parts.isEmpty() -> "?"
    parts.size == 1 -> parts[0].take(2).uppercase()
    else -> "${parts.first().first()}${parts.last().first()}".uppercase()
  }
}
