package com.boppi.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.boppi.app.ui.BoppiApp
import androidx.lifecycle.ViewModelProvider
import com.boppi.app.data.LibraryViewModel
import com.boppi.app.data.SocialViewModel
import com.boppi.app.data.PlaylistViewModel
import com.boppi.app.playback.PlaybackViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val library = ViewModelProvider(this)[LibraryViewModel::class.java]
        val playback = ViewModelProvider(this)[PlaybackViewModel::class.java]
        val social = ViewModelProvider(this)[SocialViewModel::class.java]
        val playlists = ViewModelProvider(this)[PlaylistViewModel::class.java]
        setContent { BoppiApp(library, playback, social, playlists) }
    }
}
