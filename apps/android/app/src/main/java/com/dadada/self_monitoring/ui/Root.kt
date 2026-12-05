package com.dadada.self_monitoring.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.dadada.self_monitoring.App

private enum class Tab(val title: String, val icon: ImageVector) {
  Today("Сегодня", Icons.Filled.FitnessCenter),
  Calendar("Календарь", Icons.Filled.CalendarMonth),
  Media("Галерея", Icons.Filled.PhotoLibrary),
  Settings("Настройки", Icons.Filled.Settings),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Root(app: App) {
  val settings = stored(app) { app.settings.load() } ?: return
  // The screens need an account; notifications work without one.
  if (!settings.loggedIn) {
    LoginScreen(app, settings.syncUsername)
    return
  }
  var tab by rememberSaveable { mutableStateOf(Tab.Today) }
  val saved = rememberSaveableStateHolder()
  BackHandler(enabled = tab != Tab.Today) { tab = Tab.Today }
  val typing = WindowInsets.isImeVisible

  Scaffold(
    bottomBar = {
      // Hidden while typing so it does not ride on top of the keyboard.
      if (!typing) {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
          Tab.entries.forEach {
            NavigationBarItem(
              selected = tab == it,
              onClick = { tab = it },
              icon = { Icon(it.icon, contentDescription = null) },
              label = { Text(it.title) },
            )
          }
        }
      }
    },
  ) { padding ->
    Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
      saved.SaveableStateProvider(tab.name) {
        when (tab) {
          Tab.Today -> TodayScreen(app, onFinished = { tab = Tab.Calendar })
          Tab.Calendar -> CalendarScreen(app)
          Tab.Media -> GalleryGate(app) { MediaScreen(app) }
          Tab.Settings -> SettingsScreen(app)
        }
      }
    }
  }
}
