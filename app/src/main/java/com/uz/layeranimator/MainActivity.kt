package com.uz.layeranimator

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.uz.layeranimator.data.ProjectRepository
import com.uz.layeranimator.engine.VideoExporter
import com.uz.layeranimator.model.VideoProject
import com.uz.layeranimator.ui.EditorScreen
import com.uz.layeranimator.ui.ProjectsScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LayerAnimatorApp()
            }
        }
    }
}

@Composable
fun LayerAnimatorApp() {
    val context = LocalContext.current
    val repository = remember { ProjectRepository(context) }
    val scope = rememberCoroutineScope()

    var projects by remember { mutableStateOf(repository.getAllProjects()) }
    var activeProject by remember { mutableStateOf<VideoProject?>(null) }

    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }

    fun refreshProjects() {
        projects = repository.getAllProjects()
    }

    fun startExport(project: VideoProject) {
        if (isExporting) return
        repository.saveProject(project)
        refreshProjects()
        isExporting = true
        exportProgress = 0f

        scope.launch {
            val success = VideoExporter.exportProjectToGallery(context, project) { progress ->
                exportProgress = progress
            }
            isExporting = false
            Toast.makeText(
                context,
                if (success) "Video galereyaga muvaffaqiyatli saqlandi!" else "Saqlashda xatolik yuz berdi",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val currentProject = activeProject
        if (currentProject == null) {
            ProjectsScreen(
                projects = projects,
                onCreateNewProject = {
                    val newProj = VideoProject(name = "Loyiha ${projects.size + 1}")
                    repository.saveProject(newProj)
                    refreshProjects()
                    activeProject = newProj
                },
                onOpenProject = { proj ->
                    activeProject = proj
                },
                onDeleteProjects = { ids ->
                    repository.deleteProjects(ids)
                    refreshProjects()
                },
                onExportSingleProject = { proj ->
                    startExport(proj)
                }
            )
        } else {
            EditorScreen(
                project = currentProject,
                onProjectChanged = { updated ->
                    repository.saveProject(updated)
                },
                onBackToProjects = {
                    repository.saveProject(currentProject)
                    refreshProjects()
                    activeProject = null
                },
                onSaveAndExportToGallery = { proj ->
                    startExport(proj)
                }
            )
        }

        if (isExporting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularProgressIndicator(
                        progress = { exportProgress },
                        color = Color(0xFF4FC3F7),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Galereyaga saqlanmoqda: ${(exportProgress * 100).toInt()}%",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
