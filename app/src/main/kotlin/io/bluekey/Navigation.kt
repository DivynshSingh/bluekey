package io.bluekey

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import io.bluekey.feature.controller.ControllerScreen
import io.bluekey.feature.controller.ControllerViewModel
import io.bluekey.feature.devices.DevicesViewModel
import io.bluekey.feature.settings.SettingsScreen

@Composable
fun MainNavigation() {
  val backStack = rememberNavBackStack(Controller)
  val app = LocalContext.current.applicationContext as BluekeyApplication
  val coordinator = app.sessionCoordinator

  val controllerViewModel: ControllerViewModel = viewModel(
    factory = ControllerViewModel.factory(coordinator),
  )
  val devicesViewModel: DevicesViewModel = viewModel(
    factory = DevicesViewModel.factory(coordinator),
  )

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    entryProvider =
      entryProvider {
        entry<Controller> {
          ControllerScreen(
            viewModel = controllerViewModel,
            devicesViewModel = devicesViewModel,
            onOpenSettings = {
              if (backStack.lastOrNull() != Settings) {
                backStack.add(Settings)
              }
            },
          )
        }
        entry<Settings> {
          SettingsScreen(
            settingsStore = app.settingsRepository,
            onBack = { backStack.removeLastOrNull() },
          )
        }
      },
  )
}
