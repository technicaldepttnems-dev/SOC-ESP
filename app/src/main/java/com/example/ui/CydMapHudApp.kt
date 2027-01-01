package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.runtime.HudRuntime
import com.example.R
import com.example.ui.screens.DevicesScreen
import com.example.ui.screens.FirmwareScreen
import com.example.ui.screens.HudScreen
import com.example.ui.screens.MapPreviewScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CydMapHudTheme
import com.example.viewmodel.MainViewModel

private enum class AppDest(
  val route: String,
  val labelRes: Int,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
) {
  HUD("hud", R.string.tab_hud, Icons.Rounded.Navigation, Icons.Outlined.Navigation, "nav_hud"),
  MAP("map", R.string.tab_map, Icons.Rounded.Map, Icons.Outlined.Map, "nav_map"),
  DEVICES("devices", R.string.tab_devices, Icons.Rounded.Bluetooth, Icons.Outlined.Bluetooth, "nav_devices"),
  FIRMWARE("firmware", R.string.tab_firmware, Icons.Rounded.Code, Icons.Outlined.Code, "nav_firmware"),
  SETTINGS("settings", R.string.tab_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings"),
}

@Composable
fun CydMapHudApp(viewModel: MainViewModel) {
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route ?: AppDest.HUD.route
  val snackbarHostState = remember { SnackbarHostState() }
  val context = LocalContext.current

  // Keep screen awake toggle for cockpit mounting
  DisposableEffect(settings.keepScreenAwake) {
    val window = (context as? Activity)?.window
    if (settings.keepScreenAwake) {
      window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    onDispose {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }

  val startupPermLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) { _ ->
    HudRuntime.ensureGpsStartedIfPermitted(context)
    HudRuntime.ensureEspConnected(force = true)
  }

  LaunchedEffect(Unit) {
    val needed = buildList {
      if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
      ) {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
          add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
          add(Manifest.permission.BLUETOOTH_CONNECT)
        }
      }
    }
    if (needed.isNotEmpty()) {
      startupPermLauncher.launch(needed.toTypedArray())
    } else {
      HudRuntime.ensureGpsStartedIfPermitted(context)
      HudRuntime.ensureEspConnected(force = true)
    }
  }

  LaunchedEffect(toastMessage) {
    val msg = toastMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearToast()
  }

  CydMapHudTheme(themeMode = settings.themeMode) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val useRail = maxWidth >= 600.dp

      Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
          if (!useRail) {
            NavigationBar(
              containerColor = MaterialTheme.colorScheme.surface,
              windowInsets = WindowInsets.navigationBars,
            ) {
              AppDest.entries.forEach { dest ->
                val selected = currentRoute == dest.route
                NavigationBarItem(
                  selected = selected,
                  onClick = {
                    if (!selected) {
                      navController.navigate(dest.route) {
                        popUpTo(AppDest.HUD.route) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                      }
                    }
                  },
                  icon = {
                    Icon(
                      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                      contentDescription = stringResource(dest.labelRes),
                    )
                  },
                  label = { Text(stringResource(dest.labelRes)) },
                  modifier = Modifier.testTag(dest.testTag),
                )
              }
            }
          }
        },
      ) { innerPadding ->
        Row(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        ) {
          if (useRail) {
            NavigationRail(
              containerColor = MaterialTheme.colorScheme.surface,
              modifier = Modifier
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
              AppDest.entries.forEach { dest ->
                val selected = currentRoute == dest.route
                NavigationRailItem(
                  selected = selected,
                  onClick = {
                    if (!selected) {
                      navController.navigate(dest.route) {
                        popUpTo(AppDest.HUD.route) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                      }
                    }
                  },
                  icon = {
                    Icon(
                      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                      contentDescription = stringResource(dest.labelRes),
                    )
                  },
                  label = { Text(stringResource(dest.labelRes)) },
                  modifier = Modifier.testTag(dest.testTag),
                )
              }
            }
          }

          NavHost(
            navController = navController,
            startDestination = AppDest.HUD.route,
            modifier = Modifier.weight(1f),
          ) {
            composable(AppDest.HUD.route) {
              HudScreen(
                viewModel = viewModel,
                onNavigateDevices = {
                  navController.navigate(AppDest.DEVICES.route) {
                    popUpTo(AppDest.HUD.route) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                  }
                },
              )
            }
            composable(AppDest.MAP.route) {
              MapPreviewScreen(viewModel = viewModel)
            }
            composable(AppDest.DEVICES.route) {
              DevicesScreen(viewModel = viewModel)
            }
            composable(AppDest.FIRMWARE.route) {
              FirmwareScreen(viewModel = viewModel)
            }
            composable(AppDest.SETTINGS.route) {
              SettingsScreen(
                viewModel = viewModel,
                onDestinationPicked = {
                  navController.navigate(AppDest.HUD.route) {
                    popUpTo(AppDest.HUD.route) { inclusive = true }
                    launchSingleTop = true
                  }
                },
              )
            }
          }
        }
      }
    }
  }
}
