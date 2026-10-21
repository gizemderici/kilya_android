package app.kilya

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import app.kilya.ui.components.ComponentGallery
import app.kilya.ui.theme.KilyaTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KilyaTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    // Geçici: İş 1.4'te gezinme iskeleti gelince kaldırılacak
                    ComponentGallery(Modifier.padding(innerPadding))
                }
            }
        }
    }
}
