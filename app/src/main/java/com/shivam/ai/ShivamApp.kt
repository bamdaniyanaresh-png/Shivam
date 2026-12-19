package com.shivam.ai

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.shivam.ai.agent.Agent
import com.shivam.ai.agent.Approvals
import com.shivam.ai.agent.ToolBox
import com.shivam.ai.ai.OpenAiClient
import com.shivam.ai.data.AppDb
import com.shivam.ai.data.MemoryStore
import com.shivam.ai.data.SemanticIndex
import com.shivam.ai.data.Settings
import com.shivam.ai.data.Workspace
import com.shivam.ai.device.AppLauncher
import com.shivam.ai.device.AuditLog
import com.shivam.ai.device.PhoneControl
import com.shivam.ai.device.TermuxDispatcher
import com.shivam.ai.voice.VoiceController
import com.shivam.ai.web.WebResearch

class Graph(app: Application) {
    val settings = Settings(app)
    val db = Room.databaseBuilder(app, AppDb::class.java, "shivam.db").build()
    val workspace = Workspace(app, db.chunks())
    val approvals = Approvals()
    val audit = AuditLog(app)
    val termux = TermuxDispatcher(app, settings, audit, approvals)
    val launcher = AppLauncher(app, settings, audit)
    val phone = PhoneControl(settings, audit, approvals, launcher, app.packageName)
    val client = OpenAiClient(settings)
    val semantic = SemanticIndex(client, db.chunks(), settings)
    val memory = MemoryStore(db.memories(), db.chunks(), settings, semantic)
    val web = WebResearch(settings, db.searches())
    val voice = VoiceController(app, settings)
    val toolbox = ToolBox(workspace, memory, settings, approvals, termux, launcher, audit, web, phone)
    val agent = Agent(client, toolbox, memory, settings)
}

class ShivamApp : Application() {
    lateinit var graph: Graph
    override fun onCreate() { super.onCreate(); graph = Graph(this) }
}

val Context.graph: Graph get() = (applicationContext as ShivamApp).graph
