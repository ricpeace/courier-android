package com.ricmakepeace.courier

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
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
