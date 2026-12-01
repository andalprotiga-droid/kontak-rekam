package com.contoh.app.automation

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationScreen(
  viewModel: AutomationViewModel,
  onNavigateBack: () -> Unit,
) {
  BackHandler(onBack = onNavigateBack)

  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  var showConsentDialog by remember { mutableStateOf(false) }
  var renamingMacro by remember { mutableStateOf<Macro?>(null) }

  LaunchedEffect(Unit) { viewModel.refreshPermissions(context) }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions(context)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(Unit) {
    viewModel.events.collect { message -> snackbarHostState.showSnackbar(message) }
  }

  val anyRunning = state.isAutoClickRunning || state.isRecordingMacro || state.isPlayingMacro

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = stringResource(R.string.automation_screen_title),
            style = MaterialTheme.typography.titleLarge,
          )
        },
        navigationIcon = {
          IconButton(
            onClick = onNavigateBack,
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("automation_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = "Kembali",
            )
          }
        },
        actions = {
          if (anyRunning) {
            TextButton(
              onClick = { FloatingPanelService.emergencyStop(context) },
              modifier = Modifier.testTag("automation_top_emergency_stop"),
            ) {
              Text(
                text = "Stop",
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        PermissionStatusCard(
          state = state,
          onRequestAccessibility = {
            if (!state.hasAcceptedConsent) {
              showConsentDialog = true
            } else {
              openAccessibilitySettings(context)
            }
          },
          onRequestOverlay = { openOverlaySettings(context) },
        )
      }

      item {
        AccessibilityGuideCard()
      }

      item {
        FloatingPanelControlCard(
          state = state,
          onToggleFloatingPanel = {
            if (state.isFloatingPanelRunning) {
              FloatingPanelService.stopPanel(context)
            } else if (!state.isOverlayEnabled) {
              openOverlaySettings(context)
            } else {
              FloatingPanelService.startPanel(context)
            }
          },
          onEmergencyStop = { FloatingPanelService.emergencyStop(context) },
          onToggleHideDuringRecording = viewModel::setHidePanelDuringScreenRecording,
        )
      }

      item {
        AutoClickSettingsCard(
          config = state.autoClickConfig,
          onUpdate = viewModel::updateAutoClickConfig,
        )
      }

      item {
        MacroPlaybackOptionsCard(
          config = state.playbackConfig,
          onUpdate = viewModel::updatePlaybackConfig,
        )
      }

      item {
        Text(
          text = "Macro Tersimpan (${state.macros.size})",
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp).padding(top = 4.dp),
        )
      }

      if (state.macros.isEmpty()) {
        item {
          ElevatedCard(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
          ) {
            Text(
              text =
                "Belum ada macro tersimpan. Buka Panel Melayang lalu ketuk \"Rekam\" untuk merekam gestur.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(18.dp),
            )
          }
        }
      } else {
        items(items = state.macros, key = { it.id }) { macro ->
          val isThisPlaying = state.isPlayingMacro && state.activeMacroId == macro.id
          MacroItemCard(
            macro = macro,
            isPlaying = isThisPlaying,
            onPlayOrStop = {
              if (isThisPlaying) {
                FloatingPanelService.emergencyStop(context)
              } else if (!state.isAccessibilityEnabled) {
                if (!state.hasAcceptedConsent) {
                  showConsentDialog = true
                } else {
                  openAccessibilitySettings(context)
                }
              } else if (!state.isOverlayEnabled) {
                openOverlaySettings(context)
              } else {
                FloatingPanelService.playMacro(context, macro.id)
              }
            },
            onRename = { renamingMacro = macro },
            onDelete = { viewModel.deleteMacro(macro.id) },
          )
        }
      }

      item { Spacer(modifier = Modifier.height(24.dp)) }
    }
  }

  if (showConsentDialog) {
    AccessibilityConsentDialog(
      onDismiss = { showConsentDialog = false },
      onAgreeAndContinue = {
        viewModel.acceptConsent()
        showConsentDialog = false
        openAccessibilitySettings(context)
      },
    )
  }

  renamingMacro?.let { macro ->
    RenameMacroDialog(
      initialName = macro.name,
      onDismiss = { renamingMacro = null },
      onConfirm = { newName ->
        viewModel.renameMacro(macro.id, newName)
        renamingMacro = null
      },
    )
  }
}

@Composable
private fun PermissionStatusCard(
  state: AutomationUiState,
  onRequestAccessibility: () -> Unit,
  onRequestOverlay: () -> Unit,
) {
  ElevatedCard(
    shape = RoundedCornerShape(18.dp),
    modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Outlined.Security,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = "Status Izin Opsional",
          style = MaterialTheme.typography.titleMedium,
        )
      }
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text =
          "Fitur utama (Daftar Kontak, Perekam Layar, Auto-scroll) tetap berjalan 100% tanpa izin di bawah ini.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(14.dp))

      PermissionRow(
        title = "Izin Aksesibilitas",
        isActive = state.isAccessibilityEnabled,
        buttonLabel = if (state.isAccessibilityEnabled) "Pengaturan" else "Aktifkan",
        onClick = onRequestAccessibility,
        testTag = "permission_accessibility_button",
      )
      HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.padding(vertical = 10.dp),
      )
      PermissionRow(
        title = "Izin Overlay (Tampil di Atas Aplikasi)",
        isActive = state.isOverlayEnabled,
        buttonLabel = if (state.isOverlayEnabled) "Pengaturan" else "Izinkan",
        onClick = onRequestOverlay,
        testTag = "permission_overlay_button",
      )
    }
  }
}

@Composable
private fun PermissionRow(
  title: String,
  isActive: Boolean,
  buttonLabel: String,
  onClick: () -> Unit,
  testTag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
      Text(text = title, style = MaterialTheme.typography.titleSmall)
      Spacer(modifier = Modifier.height(4.dp))
      Surface(
        shape = RoundedCornerShape(50),
        color =
          if (isActive) {
            MaterialTheme.colorScheme.tertiaryContainer
          } else {
            MaterialTheme.colorScheme.surfaceVariant
          },
      ) {
        Text(
          text = if (isActive) "Aktif" else "Tidak Aktif",
          style = MaterialTheme.typography.labelMedium,
          color =
            if (isActive) {
              MaterialTheme.colorScheme.onTertiaryContainer
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
      }
    }
    OutlinedButton(
      onClick = onClick,
      modifier = Modifier.minimumInteractiveComponentSize().testTag(testTag),
    ) {
      Text(text = buttonLabel)
    }
  }
}

@Composable
private fun AccessibilityGuideCard() {
  ElevatedCard(
    shape = RoundedCornerShape(18.dp),
    modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(
        text = "Panduan Mengaktifkan Aksesibilitas",
        style = MaterialTheme.typography.titleMedium,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text =
          "1. Buka Pengaturan > Aksesibilitas > Aplikasi terinstal > Kontak & Rekam.\n" +
            "2. Aktifkan layanan dan tekan Izinkan.\n\n" +
            "Catatan Android 13+: Jika aplikasi di-install manual (APK di luar Play Store), buka Info Aplikasi > ketuk menu titik tiga (⋮) di pojok kanan atas > pilih \"Izinkan pengaturan terbatas\" sebelum menyalakan Aksesibilitas.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun FloatingPanelControlCard(
  state: AutomationUiState,
  onToggleFloatingPanel: () -> Unit,
  onEmergencyStop: () -> Unit,
  onToggleHideDuringRecording: (Boolean) -> Unit,
) {
  val anyRunning = state.isAutoClickRunning || state.isRecordingMacro || state.isPlayingMacro

  ElevatedCard(
    shape = RoundedCornerShape(18.dp),
    modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Outlined.Layers,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = "Panel Melayang",
          style = MaterialTheme.typography.titleMedium,
        )
      }
      Spacer(modifier = Modifier.height(12.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = onToggleFloatingPanel,
          modifier =
            Modifier.weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("toggle_floating_panel_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.TouchApp,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text =
              if (state.isFloatingPanelRunning) {
                "Tutup Panel Melayang"
              } else {
                "Buka Panel Melayang"
              }
          )
        }

        if (anyRunning) {
          Button(
            onClick = onEmergencyStop,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
              ),
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("automation_emergency_stop_button"),
          ) {
            Icon(imageVector = Icons.Filled.Stop, contentDescription = null)
            Spacer(modifier = Modifier.width(4.dp))
            Text("Stop")
          }
        }
      }

      if (state.isPanelHiddenByRecording) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text =
            "Panel disembunyikan selama perekaman layar. Gunakan tombol \"Tampilkan Panel\" di notifikasi jika ingin menampilkannya.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }

      Spacer(modifier = Modifier.height(12.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
          Text(
            text = "Sembunyikan panel melayang saat merekam layar",
            style = MaterialTheme.typography.titleSmall,
          )
          Text(
            text = "Panel otomatis disembunyikan saat rekam layar agar tidak ikut terekam",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = state.hidePanelDuringScreenRecording,
          onCheckedChange = onToggleHideDuringRecording,
          modifier = Modifier.testTag("hide_panel_during_recording_switch"),
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoClickSettingsCard(
  config: AutoClickConfig,
  onUpdate: (AutoClickConfig) -> Unit,
) {
  var intervalText by remember(config.intervalMs) { mutableStateOf(config.intervalMs.toString()) }
  var repeatText by remember(config.repeatCount) { mutableStateOf(config.repeatCount.toString()) }
  var timeoutText by remember(config.autoStopMinutes) {
    mutableStateOf(config.autoStopMinutes.toString())
  }
  var swipeDurationText by remember(config.swipeDurationMs) {
    mutableStateOf(config.swipeDurationMs.toString())
  }
  var swipeDistText by remember(config.swipeDistancePercent) {
    mutableStateOf((config.swipeDistancePercent * 100).roundToInt().toString())
  }

  ElevatedCard(
    shape = RoundedCornerShape(18.dp),
    modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(
        text = "Pengaturan Auto Click",
        style = MaterialTheme.typography.titleMedium,
      )
      Spacer(modifier = Modifier.height(10.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = intervalText,
          onValueChange = { raw ->
            intervalText = raw.filter(Char::isDigit)
            intervalText.toLongOrNull()?.let { v ->
              if (v >= 100L) onUpdate(config.copy(intervalMs = v))
            }
          },
          label = { Text("Interval (ms, ≥100)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
          value = repeatText,
          onValueChange = { raw ->
            repeatText = raw.filter(Char::isDigit)
            val v = repeatText.toIntOrNull() ?: 0
            onUpdate(config.copy(repeatCount = v))
          },
          label = { Text("Jumlah klik (0=∞)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
      }

      Spacer(modifier = Modifier.height(10.dp))
      OutlinedTextField(
        value = timeoutText,
        onValueChange = { raw ->
          timeoutText = raw.filter(Char::isDigit)
          val v = timeoutText.toIntOrNull() ?: 0
          onUpdate(config.copy(autoStopMinutes = v))
        },
        label = { Text("Batas waktu otomatis berhenti (menit, 0 = nonaktif)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )

      Spacer(modifier = Modifier.height(12.dp))
      Text(text = "Mode Klik", style = MaterialTheme.typography.titleSmall)
      Spacer(modifier = Modifier.height(6.dp))
      SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        ClickMode.entries.forEachIndexed { index, mode ->
          SegmentedButton(
            selected = config.clickMode == mode,
            onClick = { onUpdate(config.copy(clickMode = mode)) },
            shape = SegmentedButtonDefaults.itemShape(index, ClickMode.entries.size),
            label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
          )
        }
      }

      Spacer(modifier = Modifier.height(14.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Sertakan Aksi Geser (Swipe)",
          style = MaterialTheme.typography.titleSmall,
        )
        Switch(
          checked = config.includeSwipe,
          onCheckedChange = { onUpdate(config.copy(includeSwipe = it)) },
        )
      }

      if (config.includeSwipe) {
        Spacer(modifier = Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          SwipeDirection.entries.forEachIndexed { index, dir ->
            SegmentedButton(
              selected = config.swipeDirection == dir,
              onClick = { onUpdate(config.copy(swipeDirection = dir)) },
              shape = SegmentedButtonDefaults.itemShape(index, SwipeDirection.entries.size),
              label = { Text(dir.label, style = MaterialTheme.typography.labelMedium) },
            )
          }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedTextField(
            value = swipeDurationText,
            onValueChange = { raw ->
              swipeDurationText = raw.filter(Char::isDigit)
              swipeDurationText.toLongOrNull()?.let { v ->
                if (v >= 100L) onUpdate(config.copy(swipeDurationMs = v))
              }
            },
            label = { Text("Durasi geser (ms)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = swipeDistText,
            onValueChange = { raw ->
              swipeDistText = raw.filter(Char::isDigit)
              swipeDistText.toIntOrNull()?.let { v ->
                onUpdate(config.copy(swipeDistancePercent = (v / 100f)))
              }
            },
            label = { Text("Jarak (% layar)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MacroPlaybackOptionsCard(
  config: MacroPlaybackConfig,
  onUpdate: (MacroPlaybackConfig) -> Unit,
) {
  var repeatText by remember(config.repeatCount) { mutableStateOf(config.repeatCount.toString()) }
  var delayText by remember(config.delayBetweenRepeatsMs) {
    mutableStateOf(config.delayBetweenRepeatsMs.toString())
  }

  ElevatedCard(
    shape = RoundedCornerShape(18.dp),
    modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(
        text = "Opsi Putar Ulang Macro",
        style = MaterialTheme.typography.titleMedium,
      )
      Spacer(modifier = Modifier.height(10.dp))

      Text(text = "Kecepatan Putar", style = MaterialTheme.typography.titleSmall)
      Spacer(modifier = Modifier.height(6.dp))
      SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        PlaybackSpeed.entries.forEachIndexed { index, speed ->
          SegmentedButton(
            selected = config.speed == speed,
            onClick = { onUpdate(config.copy(speed = speed)) },
            shape = SegmentedButtonDefaults.itemShape(index, PlaybackSpeed.entries.size),
            label = { Text(speed.label, style = MaterialTheme.typography.labelMedium) },
          )
        }
      }

      Spacer(modifier = Modifier.height(10.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = repeatText,
          onValueChange = { raw ->
            repeatText = raw.filter(Char::isDigit)
            val v = repeatText.toIntOrNull() ?: 0
            onUpdate(config.copy(repeatCount = v))
          },
          label = { Text("Ulangi (1=1x, 0=∞)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
          value = delayText,
          onValueChange = { raw ->
            delayText = raw.filter(Char::isDigit)
            val v = delayText.toLongOrNull() ?: 1000L
            onUpdate(config.copy(delayBetweenRepeatsMs = v))
          },
          label = { Text("Jeda ulang (ms)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

@Composable
private fun MacroItemCard(
  macro: Macro,
  isPlaying: Boolean,
  onPlayOrStop: () -> Unit,
  onRename: () -> Unit,
  onDelete: () -> Unit,
) {
  val dateStr =
    remember(macro.createdAt) {
      SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(macro.createdAt))
    }

  ElevatedCard(
    shape = RoundedCornerShape(16.dp),
    modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
        Text(
          text = macro.name,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = "$dateStr • ${macro.actions.size} gestur",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      IconButton(
        onClick = onPlayOrStop,
        modifier = Modifier.minimumInteractiveComponentSize(),
      ) {
        Icon(
          imageVector = if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
          contentDescription = if (isPlaying) "Stop" else "Putar",
          tint =
            if (isPlaying) {
              MaterialTheme.colorScheme.error
            } else {
              MaterialTheme.colorScheme.primary
            },
        )
      }
      IconButton(
        onClick = onRename,
        modifier = Modifier.minimumInteractiveComponentSize(),
      ) {
        Icon(
          imageVector = Icons.Outlined.Edit,
          contentDescription = "Ganti Nama",
        )
      }
      IconButton(
        onClick = onDelete,
        modifier = Modifier.minimumInteractiveComponentSize(),
      ) {
        Icon(
          imageVector = Icons.Outlined.Delete,
          contentDescription = "Hapus",
          tint = MaterialTheme.colorScheme.error,
        )
      }
    }
  }
}

@Composable
private fun AccessibilityConsentDialog(
  onDismiss: () -> Unit,
  onAgreeAndContinue: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Persetujuan Izin Aksesibilitas") },
    text = {
      Text(
        text =
          "Izin Aksesibilitas bersifat OPSIONAL dan hanya dipakai untuk:\n" +
            "• Mengirim ketukan dan geseran otomatis saat Anda menjalankan Auto Click atau memutar Macro.\n\n" +
            "Aplikasi TIDAK akan:\n" +
            "• Membaca isi layar, teks, atau input kata sandi dari aplikasi lain.\n" +
            "• Mencatat aktivitas penggunaan atau mengirim data ke server mana pun.\n\n" +
            "Anda dapat menghentikan otomasi kapan saja lewat tombol Stop di panel melayang atau notifikasi.",
        style = MaterialTheme.typography.bodyMedium,
      )
    },
    confirmButton = {
      Button(onClick = onAgreeAndContinue) {
        Text("Setuju & Lanjutkan")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Batal")
      }
    },
  )
}

@Composable
private fun RenameMacroDialog(
  initialName: String,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  var name by remember { mutableStateOf(initialName) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Ganti Nama Macro") },
    text = {
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        singleLine = true,
        label = { Text("Nama macro") },
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name) },
        enabled = name.isNotBlank(),
      ) {
        Text("Simpan")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Batal")
      }
    },
  )
}

private fun openAccessibilitySettings(context: Context) {
  val intent =
    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  context.startActivity(intent)
}

private fun openOverlaySettings(context: Context) {
  val intent =
    Intent(
      Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
      Uri.parse("package:${context.packageName}"),
    ).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  context.startActivity(intent)
}
