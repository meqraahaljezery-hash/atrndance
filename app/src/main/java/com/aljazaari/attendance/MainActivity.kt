package com.aljazaari.attendance

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.aljazaari.attendance.ui.screens.AddStudentScreen
import com.aljazaari.attendance.ui.screens.AttendanceScreen
import com.aljazaari.attendance.ui.screens.CameraMode
import com.aljazaari.attendance.ui.screens.CameraScreen
import com.aljazaari.attendance.ui.screens.HomeScreen
import com.aljazaari.attendance.ui.theme.AlJazaariAttendanceTheme
import com.aljazaari.attendance.viewmodel.StudentViewModel

private object Routes {
    const val HOME = "home"
    const val ADD_STUDENT = "add_student"
    const val CAMERA_ATTENDANCE = "camera_attendance"
    const val ATTENDANCE_LOG = "attendance_log"
}

class MainActivity : ComponentActivity() {

    private val viewModel: StudentViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            // فرض اتجاه الواجهة من اليمين إلى اليسار للغة العربية
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AlJazaariAttendanceTheme {
                    val navController = rememberNavController()
                    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME
                    ) {
                        composable(Routes.HOME) {
                            HomeScreen(
                                uiState = uiState,
                                onStartAttendanceClick = {
                                    navController.navigate(Routes.CAMERA_ATTENDANCE)
                                },
                                onAddStudentClick = {
                                    navController.navigate(Routes.ADD_STUDENT)
                                },
                                onOpenLogClick = {
                                    navController.navigate(Routes.ATTENDANCE_LOG)
                                },
                                onDeleteStudent = { student ->
                                    viewModel.deleteStudent(student)
                                }
                            )
                        }

                        composable(Routes.ADD_STUDENT) {
                            AddStudentScreen(
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() },
                                onStudentSaved = { navController.popBackStack() }
                            )
                        }

                        composable(Routes.CAMERA_ATTENDANCE) {
                            CameraScreen(
                                mode = CameraMode.ATTENDANCE,
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(Routes.ATTENDANCE_LOG) {
                            AttendanceScreen(
                                records = uiState.attendanceRecords,
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
