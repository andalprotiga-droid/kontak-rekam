package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ContactRepository
import com.example.data.RecorderPreferencesRepository
import com.example.model.RecordingResultEvent
import com.example.recorder.ScreenRecorderService
import com.example.ui.ContactViewModel
import com.example.ui.ContactsUiState
import com.example.ui.RecorderViewModel
import com.example.ui.components.ContactsErrorView
import com.example.ui.components.ContactsListContent
import com.example.ui.components.ContactsLoadingView
import com.example.ui.components.ContactsPermissionRequiredView
import com.example.ui.components.ContactsTopBar
import com.example.ui.components.RecordScreenFab
import com.example.ui.components.RecorderSettingsDialog
import com.example.ui.theme.KontakRekamTheme
import com.contoh.app.automation.AutomationScreen
import com.contoh.app.automation.AutomationViewModel
import com.contoh.app.automation.MacroRepository
import java.util.Locale
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

  private val contactViewModel: ContactViewModel by viewModels {
    ContactViewModel.Factory(ContactRepository(applicationContext.contentResolver))
  }

  private val recorderViewModel: RecorderViewModel by viewModels {
    RecorderViewModel.Factory(RecorderPreferencesRepository(applicationContext))
  }

  private val automationViewModel: AutomationViewModel by viewModels {
    AutomationViewModel.Factory(MacroRepository.getInstance(applicationContext))
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      KontakRekamTheme {
        var showAutomationScreen by rememberSaveable { mutableStateOf(false) }
        if (showAutomationScreen) {
          AutomationScreen(
            viewModel = automationViewModel,
            onNavigateBack = { showAutomationScreen = false },
          )
        } else {
          KontakRekamScreen(
            contactViewModel = contactViewModel,
            recorderViewModel = recorderViewModel,
            onOpenAutomation = { showAutomationScreen = true },
          )
        }
      }
    }
  }
}

@Composable
private fun KontakRekamScreen(
  contactViewModel: ContactViewModel,
  recorderViewModel: RecorderViewModel,
  onOpenAutomation: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  val contactsState by contactViewModel.uiState.collectAsStateWithLifecycle()
  val settings by recorderViewModel.settings.collectAsStateWithLifecycle()
  val isRecording by recorderViewModel.isRecording.collectAsStateWithLifecycle()
  val isAutoScrollActive by recorderViewModel.isAutoScrollActive.collectAsStateWithLifecycle()
  val elapsedSeconds by recorderViewModel.elapsedSeconds.collectAsStateWithLifecycle()

  var showSettingsDialog by remember { mutableStateOf(false) }
  var hasRequestedContactsOnce by remember { mutableStateOf(false) }
  var showOpenSettingsHint by remember { mutableStateOf(false) }

  // Keep screen awake during active recording
  val window = (context as? Activity)?.window
  DisposableEffect(isRecording, window) {
    if (isRecording) {
      window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    onDispose {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }

  val contactsPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      hasRequestedContactsOnce = true
      if (!granted) {
        val activity = context as? Activity
        val canShowRationale =
          activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(
              activity,
              Manifest.permission.READ_CONTACTS,
            )
        showOpenSettingsHint = !canShowRationale
      } else {
        showOpenSettingsHint = false
      }
      contactViewModel.onPermissionStatusChanged(isGranted = granted)
    }

  val recordAudioPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        recorderViewModel.setRecordMicrophone(true)
      } else {
        recorderViewModel.setRecordMicrophone(false)
        scope.launch {
          snackbarHostState.showSnackbar(
            message = context.getString(R.string.mic_permission_denied),
            duration = SnackbarDuration.Short,
          )
        }
      }
    }

  val screenCaptureLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
      val data = result.data
      if (result.resultCode == Activity.RESULT_OK && data != null) {
        ScreenRecorderService.startService(
          context = context,
          resultCode = result.resultCode,
          resultData = data,
          settings = settings,
        )
      } else {
        scope.launch {
          snackbarHostState.showSnackbar(
            message = context.getString(R.string.recording_cancelled),
            duration = SnackbarDuration.Short,
          )
        }
      }
    }

  val launchFreshScreenCapture: () -> Unit = {
    val projectionManager =
      context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    val captureIntent = projectionManager.createScreenCaptureIntent()
    screenCaptureLauncher.launch(captureIntent)
  }

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
      launchFreshScreenCapture()
    }

  // Initial contacts permission check & prompt
  LaunchedEffect(Unit) {
    val granted = hasPermission(context, Manifest.permission.READ_CONTACTS)
    if (granted) {
      contactViewModel.onPermissionStatusChanged(isGranted = true)
    } else if (!hasRequestedContactsOnce) {
      hasRequestedContactsOnce = true
      contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
    }
  }

  // Refresh contacts if permission was granted while user visited system settings
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        val granted = hasPermission(context, Manifest.permission.READ_CONTACTS)
        contactViewModel.onPermissionStatusChanged(isGranted = granted)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  // Observe recording result events for Snackbar feedback
  LaunchedEffect(Unit) {
    recorderViewModel.events.collect { event ->
      val message =
        when (event) {
          is RecordingResultEvent.Saved -> {
            String.format(
              Locale.getDefault(),
              context.getString(R.string.recording_saved_format),
              event.locationLabel,
              event.sizeMb,
            )
          }
          is RecordingResultEvent.Error -> event.message
        }
      snackbarHostState.showSnackbar(
        message = message,
        duration = SnackbarDuration.Long,
      )
    }
  }

  val totalContacts = (contactsState as? ContactsUiState.Success)?.contacts?.size

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      ContactsTopBar(
        totalContacts = totalContacts,
        isRecording = isRecording,
        isAutoScrollActive = isAutoScrollActive,
        elapsedSeconds = elapsedSeconds,
        onOpenSettings = { showSettingsDialog = true },
        onOpenAutomation = onOpenAutomation,
      )
    },
    floatingActionButton = {
      RecordScreenFab(
        isRecording = isRecording,
        elapsedSeconds = elapsedSeconds,
        onClick = {
          if (isRecording) {
            ScreenRecorderService.stopService(context)
          } else {
            if (
              Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            ) {
              notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
              launchFreshScreenCapture()
            }
          }
        },
      )
    },
  ) { innerPadding ->
    val contentModifier = Modifier.fillMaxSize().padding(innerPadding)

    when (val state = contactsState) {
      ContactsUiState.PermissionRequired -> {
        ContactsPermissionRequiredView(
          showOpenSettings = showOpenSettingsHint,
          onGrantPermission = {
            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
          },
          onOpenSettings = { openAppSettings(context) },
          modifier = contentModifier,
        )
      }

      ContactsUiState.Loading -> {
        ContactsLoadingView(modifier = contentModifier)
      }

      is ContactsUiState.Success -> {
        ContactsListContent(
          contacts = state.contacts,
          isRecording = isRecording,
          autoScrollSpeed = settings.autoScrollSpeed,
          loopAutoScroll = settings.loopAutoScroll,
          onAutoScrollActiveChanged = recorderViewModel::setAutoScrollActive,
          modifier = contentModifier,
        )
      }

      is ContactsUiState.Error -> {
        ContactsErrorView(
          message = state.message,
          onRetry = { contactViewModel.loadContacts() },
          modifier = contentModifier,
        )
      }
    }
  }

  if (showSettingsDialog) {
    RecorderSettingsDialog(
      settings = settings,
      isRecording = isRecording,
      onSelectResolution = recorderViewModel::setResolution,
      onSelectFps = recorderViewModel::setFps,
      onToggleMicrophone = { enabled ->
        if (!enabled) {
          recorderViewModel.setRecordMicrophone(false)
        } else if (hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
          recorderViewModel.setRecordMicrophone(true)
        } else {
          recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
      },
      onSelectAutoScrollSpeed = recorderViewModel::setAutoScrollSpeed,
      onToggleLoopAutoScroll = recorderViewModel::setLoopAutoScroll,
      onDismiss = { showSettingsDialog = false },
    )
  }
}

private fun hasPermission(context: Context, permission: String): Boolean {
  return ContextCompat.checkSelfPermission(context, permission) ==
    PackageManager.PERMISSION_GRANTED
}

private fun openAppSettings(context: Context) {
  val intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
      data = Uri.fromParts("package", context.packageName, null)
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  context.startActivity(intent)
}
