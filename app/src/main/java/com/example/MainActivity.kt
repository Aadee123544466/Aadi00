package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.camera.CameraScreen
import com.example.ui.camera.CameraViewModel
import com.example.ui.studio.GalleryStudioScreen
import com.example.ui.studio.StudioViewModel
import com.example.ui.theme.ApertureProTheme

const val ROUTE_CAMERA = "camera_viewfinder"
const val ROUTE_STUDIO = "gallery_studio"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            ApertureProTheme {
                val navController = rememberNavController()
                val cameraViewModel: CameraViewModel = viewModel()
                val studioViewModel: StudioViewModel = viewModel()

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_CAMERA
                ) {
                    composable(ROUTE_CAMERA) {
                        CameraScreen(
                            viewModel = cameraViewModel,
                            onOpenGallery = {
                                navController.navigate(ROUTE_STUDIO)
                            }
                        )
                    }
                    composable(ROUTE_STUDIO) {
                        GalleryStudioScreen(
                            viewModel = studioViewModel,
                            onNavigateBackToCamera = {
                                navController.popBackStack()
                            }
                        )
                    }
                }
            }
        }
    }
}
