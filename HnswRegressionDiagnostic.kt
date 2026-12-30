package com.tebogo.markvault

import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.ViewModelProvider
import com.tebogo.markvault.data.*
import com.tebogo.markvault.search.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class HnswRegressionDiagnostic {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val descriptor = ModelCatalog.MINI_LM_L6_V2
    private val mv = descriptor.id + "::chunked-v1"
    private val noteCount = 42000
    private val vectorCount = 277477
    private val topics = listOf("coastal agriculture", "forest water cycle", "engineering materials", "ancient pottery", "public transport", "school library", "plant biology", "freshwater fish", "space astronomy", "volcanic mountains", "historic architecture", "medical laboratories", "community energy", "mountain weather", "modern painting", "historical navigation")
    private fun graphFile() = File(ctx.filesDir, HnswIndex.fileName(mv))
    private fun stamp() = HnswIndex.readStatsFile(graphFile())!!
    private fun out(msg: String) { Log.i("HnswRegression", msg); println("HnswRegression: $msg") }
    @Test fun seed() = runBlocking {
        val prefs = Prefs(ctx)
        prefs.setActiveModelId(descriptor.id); prefs.setHnswSearchEnabled(true); prefs.setHnswAutoBuild(true)
        prefs.setSemanticEnabled(true); prefs.setSemanticScope("all"); prefs.setSemanticDualMode(false)
        prefs.setRerankEnabled(false); prefs.setAiLlmSearchEnabled(false); prefs.setQuestionAwarenessEnabled(false)
        prefs.setLiveSearchEnabled(false); prefs.setTopicVersion(Topics.VERSION); prefs.setLinksVersion(Wikilinks.VERSION)
        val model = File(ctx.filesDir, descriptor.localFilename)
        inst.context.assets.open(descriptor.localFilename).use { input -> model.outputStream().use { input.copyTo(it) } }
        for(asset in descriptor.extraFiles) inst.context.assets.open(asset.localFilename).use { input -> File(ctx.filesDir,asset.localFilename).outputStream().use { input.copyTo(it) } }
        val embedder = Embedder(ctx, descriptor)
        assertTrue(embedder.isModelAvailable())
        val centers = topics.map { checkNotNull(embedder.embed(it)) }
        assertEquals(descriptor.embeddingDim, centers.first().size)
        embedder.close()
        val db = VaultDb.get(ctx)
        check(db.notes().countNotes() == 0) { "Fixture must use a clean emulator only" }
        val sql = db.openHelper.writableDatabase
        val note = sql.compileStatement("INSERT INTO notes(id,uri,relPath,name,title,folder,content,lastModified,size,lastOpened,lastScroll,favourite,fileType) VALUES(?,?,?,?,?,?,?,?,?,0,0,0,'md')")
        val vector = sql.compileStatement("INSERT INTO note_embeddings(noteId,modelVersion,chunkIndex,dim,vector,sourceLastModified,createdAt) VALUES(?,?,?,?,?,?,?)")
        val rand = Random(27864)
        val begin = android.os.SystemClock.elapsedRealtime()
        val d = descriptor.embeddingDim
        for (start in 1..noteCount step 500) {
            sql.beginTransaction()
            try {
                for (i in start..minOf(start+499,noteCount)) {
                    val topic = topics[(i-1)%topics.size]
                    val title = "$topic reference $i"
                    val content = "$topic. " + (1..24).joinToString(" ") { "Documents discuss observations and comparisons about $topic in chapter $it." }
                    note.bindLong(1,i.toLong()); note.bindString(2,"content://fixture/$i"); note.bindString(3,"$i.md"); note.bindString(4,"$i.md")
                    note.bindString(5,title); note.bindString(6,"fixture"); note.bindString(7,content); note.bindLong(8,i.toLong()); note.bindLong(9,content.length.toLong()); note.executeInsert()
                    val chunks = 6 + if(i<=vectorCount - 6*noteCount) 1 else 0
                    for(c in 0 until chunks) {
                        val values = FloatArray(d) { centers[(i-1)%topics.size][it] + (rand.nextFloat()-0.5f)*0.10f }
                        val norm=sqrt(values.sumOf { (it*it).toDouble() }).toFloat()
                        val bytes=ByteBuffer.allocate(4*d).order(ByteOrder.LITTLE_ENDIAN)
                        values.forEach { bytes.putFloat(it/norm) }
                        vector.bindLong(1,i.toLong()); vector.bindString(2,mv); vector.bindLong(3,c.toLong())
                        vector.bindLong(4,d.toLong()); vector.bindBlob(5,bytes.array()); vector.bindLong(6,i.toLong()); vector.bindLong(7,100000L); vector.executeInsert()
                    }
                }
                sql.setTransactionSuccessful()
            } finally { sql.endTransaction() }
        }
        note.close(); vector.close()
        assertEquals(noteCount,db.notes().countNotes())
        assertEquals(vectorCount,db.notes().embeddingCount(mv))
        out("seed "+(android.os.SystemClock.elapsedRealtime()-begin)+"ms notes=$noteCount vectors=$vectorCount")
        val index=HnswIndex(ctx)
        val build=android.os.SystemClock.elapsedRealtime()
        val stats=index.synchronizeModel(db.notes(),mv,d)
        index.unload()
        assertEquals(vectorCount,stats.numVectors)
        File(ctx.filesDir,"fixture-generation.txt").writeText(stats.generation.toString())
        out("fixture graph built "+(android.os.SystemClock.elapsedRealtime()-build)+"ms generation="+stats.generation+" bytes="+graphFile().length())
    }

    private suspend fun measure(vm:AppViewModel, scope:String, query:String, label:String):SavedSearchSession {
        val previous=vm.lastSavedSearchSessionId.value
        withContext(Dispatchers.Main) { vm.setSemanticScope(scope); vm.query.value=query; vm.submitSearch() }
        val id=withTimeout(180000L) { vm.lastSavedSearchSessionId.filterNotNull().first{it!=previous} }
        withTimeout(180000L) { vm.searchBusy.first { !it } }
        val result=checkNotNull(SavedSearchStore.load(ctx,id))
        assertEquals(scope,result.scope); assertTrue(result.semanticEnabled); assertTrue(result.hnswEnabled)
        assertFalse(result.llmUsed); assertFalse(result.rerankApplied)
        val ids=result.hits.map{it.id}
        assertTrue("Search returned results",ids.isNotEmpty())
        out("$label scope=$scope duration="+result.durationMs+" hnsw="+result.hnswUsed+" ids="+ids.take(15)+" timing="+result.timingSummary)
        return result
    }

    @Test fun cleanQueries() = runBlocking {
        val generation=File(ctx.filesDir,"fixture-generation.txt").readText().toLong()
        assertEquals(generation,stamp().generation)
        assertEquals(vectorCount,VaultDb.get(ctx).notes().embeddingCount(mv))
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        lateinit var vm:AppViewModel
        scenario.onActivity { vm=ViewModelProvider(it)[AppViewModel::class.java] }
        val collect=launch { vm.results.collect() }
        try {
            withTimeout(30000) { vm.libraryReady.first{it}; vm.modelAvailable.first{it}; vm.hnswSearchEnabled.first{it}; vm.semanticEnabled.first{it}; vm.liveSearchEnabled.first{!it} }
            delay(1000)
            val baseline = measure(vm,"all","coastal agriculture","cold")
            assertTrue(baseline.hnswUsed)
            assertFalse(baseline.timingSummary.contains("Full vector scan"))
            val warm=measure(vm,"all","forest water cycle","warm")
            assertTrue(warm.hnswUsed)
            assertFalse(warm.timingSummary.contains("Full vector scan"))
            val first=measure(vm,"first20k","coastal agriculture","first partition")
            val remaining=measure(vm,"second20k","forest water cycle","second partition")
            assertTrue(first.hnswUsed); assertTrue(remaining.hnswUsed)
            assertEquals(generation,stamp().generation)
            assertFalse(EmbeddingProgressBus.isRunning.value)
            val hits=listOf(baseline,warm,first,remaining).map{r->r.hits.map{it.id}.joinToString(",")}.joinToString("\n")
            val ref=File(ctx.filesDir,"fixture-baseline-results.txt")
            if(ref.exists()) assertEquals("Ranking changed across upgrade",ref.readText(),hits) else ref.writeText(hits)
        } finally { collect.cancelAndJoin(); scenario.close() }
    }
    @Test fun staleQueries() = runBlocking {
        val generation=stamp().generation
        val dao=VaultDb.get(ctx).notes()
        val sql=VaultDb.get(ctx).openHelper.writableDatabase
        sql.execSQL("UPDATE note_embeddings SET createdAt=100001 WHERE noteId=1 AND modelVersion=? AND chunkIndex=0",arrayOf(mv))
        assertEquals(vectorCount,dao.embeddingCount(mv)); assertTrue(dao.latestEmbeddingCreatedAt(mv)>stamp().embeddingWatermark)
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        lateinit var vm:AppViewModel
        scenario.onActivity{ vm=ViewModelProvider(it)[AppViewModel::class.java] }
        val collect=launch { vm.results.collect() }
        try {
            withTimeout(30000) { vm.libraryReady.first{it}; vm.modelAvailable.first{it}; vm.hnswSearchEnabled.first{it}; vm.semanticEnabled.first{it}; vm.liveSearchEnabled.first{!it} }
            delay(1000)
            val result=measure(vm,"all","coastal agriculture","stale watermark")
            assertFalse(result.hnswUsed); assertTrue(result.timingSummary.contains("Full vector scan"))
            assertEquals(generation,stamp().generation)
        } finally { collect.cancelAndJoin(); scenario.close(); sql.execSQL("UPDATE note_embeddings SET createdAt=100000 WHERE noteId=1 AND modelVersion=? AND chunkIndex=0",arrayOf(mv)) }
    }
}
