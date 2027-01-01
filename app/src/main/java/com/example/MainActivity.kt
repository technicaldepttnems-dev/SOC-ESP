package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.CydMapHudApp
import com.example.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
  private val viewModel: MainViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    viewModel.handleIncomingIntent(intent)
    setContent {
      CydMapHudApp(viewModel = viewModel)
    }
  }

  override fun onStart() {
    super.onStart()
    com.example.service.RepinavBubble.appVisible = true
    com.example.service.RepinavBubble.refresh(this)
    com.example.runtime.HudRuntime.init(applicationContext)
    com.example.runtime.HudRuntime.ensureGpsStartedIfPermitted(applicationContext)
    com.example.runtime.HudRuntime.ensureEspConnected(force = true)
  }

  override fun onStop() {
    super.onStop()
    com.example.service.RepinavBubble.appVisible = false
    if (!isChangingConfigurations) com.example.service.RepinavBubble.refresh(this)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    viewModel.handleIncomingIntent(intent)
  }
}
