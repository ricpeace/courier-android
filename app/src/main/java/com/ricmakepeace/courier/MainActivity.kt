package com.ricmakepeace.courier

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.ricmakepeace.courier.data.AppShortcut
import com.ricmakepeace.courier.ui.CourierApp
import com.ricmakepeace.courier.ui.CourierTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            CourierTheme {
                CourierApp(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        intent.getStringExtra(EXTRA_DELIVERY_ID)?.let {
            viewModel.openDelivery(it)
            intent.removeExtra(EXTRA_DELIVERY_ID)
        }
        // The widget's add button.
        if (intent.getBooleanExtra(EXTRA_ADD_DELIVERY, false)) {
            intent.removeExtra(EXTRA_ADD_DELIVERY)
            viewModel.openAdd()
        }
        // The launcher icon's long-press shortcuts (Shortcuts.kt). The action is cleared so a
        // recreated activity doesn't open the scanner again; a relaunch from Recents carries the
        // original intent, so that's skipped too. Without an API key the app just opens.
        AppShortcut.forAction(intent.action)?.let { shortcut ->
            intent.action = null
            val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            if (!fromRecents && viewModel.state.value.hasKey) {
                if (shortcut == AppShortcut.ADD) Shortcuts.reportUsed(this, shortcut) // scanning reports itself
                viewModel.openAdd(scan = shortcut == AppShortcut.SCAN)
            }
        }
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            // Clear it so recreating the activity doesn't handle the same share twice.
            intent.action = null
            intent.removeExtra(Intent.EXTRA_TEXT)
            if (!text.isNullOrBlank()) viewModel.onSharedText(text)
        }
    }

    companion object {
        const val EXTRA_DELIVERY_ID = "delivery_id"

        /** Opens the Add delivery screen (the widget's add button). */
        const val EXTRA_ADD_DELIVERY = "add_delivery"
    }
}
