package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AutoScrollSpeed
import com.example.model.FpsOption
import com.example.model.RecorderSettings
import com.example.model.VideoResolution
import com.example.ui.theme.JetBrainsMono

@Composable
fun RecordScreenFab(
  isRecording: Boolean,
  elapsedSeconds: Long,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val containerColor =
    if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
  val contentColor =
    if (isRecording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary

  ExtendedFloatingActionButton(
    onClick = onClick,
    containerColor = containerColor,
    contentColor = contentColor,
    shape = RoundedCornerShape(16.dp),
    modifier = modifier.minimumInteractiveComponentSize().testTag("record_toggle_button"),
    icon = {
      Icon(
        imageVector = if (isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
        contentDescription =
          if (isRecording) {
            stringResource(R.string.stop_recording)
          } else {
            stringResource(R.string.record_screen)
          },
      )
    },
    text = {
      if (isRecording) {
        Text(
          text = "${stringResource(R.string.stop_recording)} • ${formatDuration(elapsedSeconds)}",
          fontWeight = FontWeight.Bold,
          style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
        )
      } else {
        Text(
          text = stringResource(R.string.record_screen),
          fontWeight = FontWeight.SemiBold,
        )
      }
    },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecorderSettingsDialog(
  settings: RecorderSettings,
  isRecording: Boolean,
  onSelectResolution: (VideoResolution) -> Unit,
  onSelectFps: (FpsOption) -> Unit,
  onToggleMicrophone: (Boolean) -> Unit,
  onSelectAutoScrollSpeed: (AutoScrollSpeed) -> Unit,
  onToggleLoopAutoScroll: (Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = stringResource(R.string.settings_title),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
      ) {
        Text(
          text = stringResource(R.string.settings_resolution),
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          VideoResolution.entries.forEachIndexed { index, resolution ->
            SegmentedButton(
              enabled = !isRecording,
              selected = settings.resolution == resolution,
              onClick = { onSelectResolution(resolution) },
              shape =
                SegmentedButtonDefaults.itemShape(
                  index = index,
                  count = VideoResolution.entries.size,
                ),
              modifier = Modifier.testTag("resolution_option_${resolution.label}"),
              label = {
                Text(
                  text = resolution.label,
                  style = MaterialTheme.typography.labelMedium,
                )
              },
            )
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text =
            when (settings.resolution) {
              VideoResolution.P360 -> stringResource(R.string.settings_size_hint)
              VideoResolution.P480 -> "Bitrate video 1.0 Mbps (H.264 MP4)"
              VideoResolution.P720 -> "Bitrate video 2.0 Mbps (H.264 MP4)"
            },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
          text = stringResource(R.string.settings_fps),
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          FpsOption.entries.forEachIndexed { index, fpsOption ->
            SegmentedButton(
              enabled = !isRecording,
              selected = settings.fps == fpsOption,
              onClick = { onSelectFps(fpsOption) },
              shape =
                SegmentedButtonDefaults.itemShape(
                  index = index,
                  count = FpsOption.entries.size,
                ),
              modifier = Modifier.testTag("fps_option_${fpsOption.fps}"),
              label = {
                Text(
                  text = "${fpsOption.fps} FPS",
                  style = MaterialTheme.typography.labelMedium,
                )
              },
            )
          }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
          modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
              text = stringResource(R.string.settings_audio_mic),
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = stringResource(R.string.settings_audio_subtitle),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = settings.recordMicrophone,
            enabled = !isRecording,
            onCheckedChange = onToggleMicrophone,
            modifier = Modifier.testTag("mic_audio_switch"),
          )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(14.dp))

        Text(
          text = stringResource(R.string.settings_auto_scroll_speed),
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          AutoScrollSpeed.entries.forEachIndexed { index, speed ->
            SegmentedButton(
              selected = settings.autoScrollSpeed == speed,
              onClick = { onSelectAutoScrollSpeed(speed) },
              shape =
                SegmentedButtonDefaults.itemShape(
                  index = index,
                  count = AutoScrollSpeed.entries.size,
                ),
              modifier = Modifier.testTag("autoscroll_speed_${speed.name.lowercase()}"),
              label = {
                Text(
                  text = speed.label,
                  style = MaterialTheme.typography.labelMedium,
                )
              },
            )
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text =
            stringResource(
              R.string.settings_auto_scroll_speed_hint,
              settings.autoScrollSpeed.dpPerSecond,
            ),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(14.dp))

        Row(
          modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
              text = stringResource(R.string.settings_loop_from_top),
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = stringResource(R.string.settings_loop_from_top_subtitle),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = settings.loopAutoScroll,
            onCheckedChange = onToggleLoopAutoScroll,
            modifier = Modifier.testTag("loop_autoscroll_switch"),
          )
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("settings_close_button"),
      ) {
        Text(text = stringResource(R.string.settings_done))
      }
    },
  )
}
