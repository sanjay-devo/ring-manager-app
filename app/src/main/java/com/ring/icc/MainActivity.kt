package com.ring.icc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ring.icc.ui.RingManagerScreen
import com.ring.icc.ui.RingManagerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            RingManagerTheme {
                RingManagerScreen()
            }
        }
    }
}
