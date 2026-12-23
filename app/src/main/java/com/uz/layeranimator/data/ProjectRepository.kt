package com.uz.layeranimator.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.uz.layeranimator.model.VideoProject
import java.io.File

class ProjectRepository(private val context: Context) {
    private val gson = Gson()
    private val storageFile: File
        get() = File(context.filesDir, "layer_animator_projects.json")

    fun getAllProjects(): MutableList<VideoProject> {
        if (!storageFile.exists()) return mutableListOf()
        return try {
            val json = storageFile.readText()
            val type = object : TypeToken<MutableList<VideoProject>>() {}.type
            gson.fromJson(json, type) ?: mutableListOf()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun saveProject(project: VideoProject) {
        val projects = getAllProjects()
        val index = projects.indexOfFirst { it.id == project.id }
        if (index != -1) {
            projects[index] = project
        } else {
            projects.add(0, project)
        }
        writeAll(projects)
    }

    fun deleteProjects(ids: Set<String>) {
        val projects = getAllProjects()
        projects.removeAll { it.id in ids }
        writeAll(projects)
    }

    private fun writeAll(projects: List<VideoProject>) {
        storageFile.writeText(gson.toJson(projects))
    }
}
