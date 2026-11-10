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
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_DELIVERY_ID)?.let {
            viewModel.openDelivery(it)
            intent.removeExtra(EXTRA_DELIVERY_ID)
        }
    }

    companion object {
        const val EXTRA_DELIVERY_ID = "delivery_id"
    }
}
