package ir.thepoo7an.chand

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ir.thepoo7an.chand.ui.ChandApp
import ir.thepoo7an.chand.widget.WidgetDeepLink

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A widget row opens its asset's detail sheet; a recreated activity must not reopen it.
        if (savedInstanceState == null) WidgetDeepLink.offer(intent)
        setContent {
            ChandApp()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WidgetDeepLink.offer(intent)
    }
}
