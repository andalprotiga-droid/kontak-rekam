package com.example.ui.components

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.AutoScrollSpeed
import com.example.model.Contact
import com.example.ui.theme.JetBrainsMono
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsTopBar(
  totalContacts: Int?,
  isRecording: Boolean,
  isAutoScrollActive: Boolean,
  elapsedSeconds: Long,
  onOpenSettings: () -> Unit,
  onOpenAutomation: () -> Unit,
) {
  var showOverflowMenu by remember { mutableStateOf(false) }

  Surface(
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 2.dp,
    shadowElevation = 0.dp,
  ) {
    Column {
      TopAppBar(
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
          ),
        title = {
          Column {
            Text(
              text = stringResource(R.string.contacts_title),
              style = MaterialTheme.typography.titleLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (totalContacts != null) {
                Text(
                  text = stringResource(R.string.contacts_count_format, totalContacts),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.testTag("contacts_total_count"),
                )
              }
              AnimatedVisibility(visible = isRecording && isAutoScrollActive) {
                Surface(
                  color = MaterialTheme.colorScheme.tertiaryContainer,
                  shape = RoundedCornerShape(50),
                  modifier = Modifier.testTag("auto_scroll_active_badge"),
                ) {
                  Text(
                    text = stringResource(R.string.auto_scroll_active_badge),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    maxLines = 1,
                  )
                }
              }
            }
          }
        },
        actions = {
          AnimatedVisibility(visible = isRecording) {
            RecordingTimerPill(
              elapsedSeconds = elapsedSeconds,
              modifier = Modifier.padding(end = 4.dp),
            )
          }
          IconButton(
            onClick = onOpenSettings,
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("recorder_settings_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Settings,
              contentDescription = stringResource(R.string.settings_content_description),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Box {
            IconButton(
              onClick = { showOverflowMenu = true },
              modifier =
                Modifier.minimumInteractiveComponentSize().testTag("top_bar_more_menu_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = stringResource(R.string.automation_menu_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            DropdownMenu(
              expanded = showOverflowMenu,
              onDismissRequest = { showOverflowMenu = false },
            ) {
              DropdownMenuItem(
                text = { Text(text = stringResource(R.string.automation_menu_title)) },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Outlined.TouchApp,
                    contentDescription = null,
                  )
                },
                onClick = {
                  showOverflowMenu = false
                  onOpenAutomation()
                },
                modifier = Modifier.testTag("open_automation_menu_item"),
              )
            }
          }
        },
      )
      HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
      )
    }
  }
}

@Composable
fun RecordingTimerPill(
  elapsedSeconds: Long,
  modifier: Modifier = Modifier,
) {
  val infiniteTransition = rememberInfiniteTransition(label = "recording_pulse")
  val dotAlpha by
    infiniteTransition.animateFloat(
      initialValue = 1f,
      targetValue = 0.25f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 650),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "dot_alpha",
    )

  Surface(
    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
    shape = RoundedCornerShape(50),
    modifier = modifier.testTag("recording_timer_pill"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
      Box(
        modifier =
          Modifier.size(8.dp)
            .alpha(dotAlpha)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.error)
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = formatDuration(elapsedSeconds),
        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
        color = MaterialTheme.colorScheme.error,
        fontWeight = FontWeight.Bold,
      )
    }
  }
}

@Composable
fun ContactsListContent(
  contacts: List<Contact>,
  isRecording: Boolean,
  autoScrollSpeed: AutoScrollSpeed,
  loopAutoScroll: Boolean,
  onAutoScrollActiveChanged: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (contacts.isEmpty()) {
    LaunchedEffect(Unit) { onAutoScrollActiveChanged(false) }
    EmptyContactsView(modifier = modifier)
    return
  }

  val listState = rememberLazyListState()
  val density = LocalDensity.current
  val currentSpeed by rememberUpdatedState(autoScrollSpeed)
  val currentLoopEnabled by rememberUpdatedState(loopAutoScroll)
  val currentOnAutoScrollActiveChanged by rememberUpdatedState(onAutoScrollActiveChanged)

  var isUserTouching by remember { mutableStateOf(false) }
  var lastManualInteractionMs by remember { mutableLongStateOf(0L) }
  var isProgrammaticScroll by remember { mutableStateOf(false) }

  LaunchedEffect(isRecording) {
    if (!isRecording) {
      isUserTouching = false
      lastManualInteractionMs = 0L
      isProgrammaticScroll = false
      currentOnAutoScrollActiveChanged(false)
      return@LaunchedEffect
    }

    isUserTouching = false
    lastManualInteractionMs = 0L
    currentOnAutoScrollActiveChanged(true)

    try {
      // Ensure recording starts cleanly at the top and pauses 1.5s before scrolling
      if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
        listState.scrollToItem(0)
      }
      delay(1_500L)

      var lastFrameTimeNanos = 0L
      while (isActive) {
        val nowMs = SystemClock.uptimeMillis()
        val isManualFlingActive = !isProgrammaticScroll && listState.isScrollInProgress

        if (isUserTouching || isManualFlingActive) {
          lastManualInteractionMs = nowMs
          lastFrameTimeNanos = 0L
          delay(50L)
          continue
        }

        if (lastManualInteractionMs > 0L && nowMs - lastManualInteractionMs < 2_000L) {
          lastFrameTimeNanos = 0L
          delay(50L)
          continue
        }

        if (!listState.canScrollForward) {
          if (!listState.canScrollBackward) {
            // List fits completely on screen; no scrolling needed
            currentOnAutoScrollActiveChanged(false)
            lastFrameTimeNanos = 0L
            delay(200L)
            continue
          }

          if (currentLoopEnabled) {
            listState.scrollToItem(0)
            lastFrameTimeNanos = 0L
            delay(1_000L)
            continue
          } else {
            // Loop is OFF: stop auto-scroll at bottom while screen recording continues
            currentOnAutoScrollActiveChanged(false)
            break
          }
        }

        currentOnAutoScrollActiveChanged(true)

        val deltaPx =
          withFrameNanos { frameTimeNanos ->
            val dtSeconds =
              if (lastFrameTimeNanos == 0L) {
                0f
              } else {
                ((frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
              }
            lastFrameTimeNanos = frameTimeNanos
            val speedPxPerSec = with(density) { currentSpeed.dpPerSecond.dp.toPx() }
            speedPxPerSec * dtSeconds
          }

        if (deltaPx > 0f && !isUserTouching) {
          isProgrammaticScroll = true
          try {
            listState.scrollBy(deltaPx)
          } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            lastManualInteractionMs = SystemClock.uptimeMillis()
            lastFrameTimeNanos = 0L
          } finally {
            isProgrammaticScroll = false
          }
        }
      }
    } finally {
      isProgrammaticScroll = false
      currentOnAutoScrollActiveChanged(false)
    }
  }

  val touchObserverModifier =
    if (isRecording) {
      Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
          while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val anyPressed = event.changes.any { it.pressed }
            if (anyPressed) {
              isUserTouching = true
              lastManualInteractionMs = SystemClock.uptimeMillis()
            } else if (isUserTouching) {
              isUserTouching = false
              lastManualInteractionMs = SystemClock.uptimeMillis()
            }
          }
        }
      }
    } else {
      Modifier
    }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      state = listState,
      modifier =
        Modifier.fillMaxSize()
          .widthIn(max = 640.dp)
          .then(touchObserverModifier)
          .testTag("contacts_lazy_column"),
      contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
    ) {
      itemsIndexed(
        items = contacts,
        key = { _, contact -> contact.id },
      ) { index, contact ->
        ContactRow(contact = contact)
        if (index < contacts.lastIndex) {
          HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun ContactRow(contact: Contact) {
  Column(
    modifier =
      Modifier.fillMaxWidth()
        .padding(horizontal = 20.dp, vertical = 14.dp)
        .testTag("contact_item_${contact.id}"),
  ) {
    Text(
      text = contact.name,
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(3.dp))
    contact.phoneNumbers.forEach { number ->
      Text(
        text = number,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun ContactsLoadingView(modifier: Modifier = Modifier) {
  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      CircularProgressIndicator(strokeWidth = 3.dp)
      Spacer(modifier = Modifier.height(14.dp))
      Text(
        text = stringResource(R.string.contacts_loading),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun EmptyContactsView(modifier: Modifier = Modifier) {
  Box(
    modifier = modifier.fillMaxSize().padding(32.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.widthIn(max = 360.dp),
    ) {
      Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.size(64.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Outlined.PersonOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(30.dp),
          )
        }
      }
      Spacer(modifier = Modifier.height(16.dp))
      Text(
        text = stringResource(R.string.contacts_empty),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag("contacts_empty_text"),
      )
    }
  }
}

@Composable
fun ContactsPermissionRequiredView(
  showOpenSettings: Boolean,
  onGrantPermission: () -> Unit,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier.fillMaxSize().padding(24.dp),
    contentAlignment = Alignment.Center,
  ) {
    ElevatedCard(
      shape = RoundedCornerShape(20.dp),
      modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier.size(60.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Outlined.Contacts,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(28.dp),
            )
          }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
          text = stringResource(R.string.contacts_permission_title),
          style = MaterialTheme.typography.titleMedium,
          textAlign = TextAlign.Center,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = stringResource(R.string.contacts_permission_rationale),
          style = MaterialTheme.typography.bodyMedium,
          textAlign = TextAlign.Center,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Button(
            onClick = onGrantPermission,
            modifier =
              Modifier.minimumInteractiveComponentSize()
                .testTag("grant_contacts_permission_button"),
          ) {
            Text(text = stringResource(R.string.grant_permission))
          }
          if (showOpenSettings) {
            OutlinedButton(
              onClick = onOpenSettings,
              modifier =
                Modifier.minimumInteractiveComponentSize().testTag("open_app_settings_button"),
            ) {
              Text(text = stringResource(R.string.open_settings))
            }
          }
        }
      }
    }
  }
}

@Composable
fun ContactsErrorView(
  message: String,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier.fillMaxSize().padding(24.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.widthIn(max = 360.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.ErrorOutline,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier.size(40.dp),
      )
      Spacer(modifier = Modifier.height(12.dp))
      Text(
        text = message,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(16.dp))
      Button(
        onClick = onRetry,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("retry_contacts_button"),
      ) {
        Text(text = stringResource(R.string.grant_permission))
      }
    }
  }
}

fun formatDuration(totalSeconds: Long): String {
  val hours = totalSeconds / 3600
  val minutes = (totalSeconds % 3600) / 60
  val seconds = totalSeconds % 60
  return if (hours > 0) {
    String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
  } else {
    String.format(Locale.US, "%02d:%02d", minutes, seconds)
  }
}
