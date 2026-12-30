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
    private class Xor32(private var state:Int) {
        private fun next():Int { state=state xor (state shl 13); state=state xor (state ushr 17); state=state xor (state shl 5); return state }
        fun index()=(next() and Int.MAX_VALUE)%384
        fun sign()=if((next() and 1)!=0)0.125f else -0.125f
    }
    private fun fixtureVector(note:Int,chunk:Int):FloatArray {
        val values=FloatArray(384)
        fun fill(random:Xor32,n:Int) { repeat(n){var j:Int; do{j=random.index()}while(values[j]!=0f);values[j]=random.sign()} }
        fill(Xor32(((note-1)%128+1)*0x9E3779B9.toInt()),48)
        val seed=note*0x85EBCA6B.toInt()+(chunk+1)*0xC2B2AE35.toInt()
        fill(Xor32(if(seed==0)1 else seed),16)
        return values
    }
    private fun graphDigest():String {
        val md=java.security.MessageDigest.getInstance("SHA-256")
        graphFile().inputStream().use{stream->
            val buf=ByteArray(1024*1024)
            while(true){val n=stream.read(buf);if(n<0)break;md.update(buf,0,n)}
        }
        return md.digest().joinToString(""){"%02x".format(it)}
    }
    private fun graphFile() = File(ctx.filesDir, HnswIndex.fileName(mv))
    private fun stamp() = HnswIndex.readStatsFile(graphFile())!!
    private fun out(msg: String) { Log.i("HnswRegression", msg); println("HnswRegression: $msg") }
    @Test fun seed(): Unit = runBlocking {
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
        val actual = checkNotNull(embedder.embed(topics.first()))
        assertEquals(descriptor.embeddingDim,actual.size)
        assertTrue(actual.all{it.isFinite()})
        // Verify cross-language fixture bytes exactly against the host builder.
        inst.context.assets.open("fixture-samples.bin").use { stream ->
            val sample=ByteBuffer.wrap(stream.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            for((n,c) in arrayOf(1 to 0,12345 to 3,42000 to 5)) {
                for(value in fixtureVector(n,c)) assertEquals(value.toRawBits(),sample.float.toRawBits())
            }
            assertFalse(sample.hasRemaining())
        }
        embedder.close()
        val db = VaultDb.get(ctx)
        check(db.notes().countNotes() == 0) { "Fixture must use a clean emulator only" }
        val sql = db.openHelper.writableDatabase
        val note = sql.compileStatement("INSERT INTO notes(id,uri,relPath,name,title,folder,content,lastModified,size,lastOpened,lastScroll,favourite,fileType) VALUES(?,?,?,?,?,?,?,?,?,0,0,0,'md')")
        val vector = sql.compileStatement("INSERT INTO note_embeddings(noteId,modelVersion,chunkIndex,dim,vector,sourceLastModified,createdAt) VALUES(?,?,?,?,?,?,?)")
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
                        val values=fixtureVector(i,c)
                        val bytes=ByteBuffer.allocate(4*d).order(ByteOrder.LITTLE_ENDIAN)
                        values.forEach { bytes.putFloat(it) }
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
        // The 277,477-node production native graph was already built on Android
        // in the original test. Reuse an identical-format full graph generated
        // on the CI host to avoid rebuilding for each independent diagnostic.
        val startCopy=android.os.SystemClock.elapsedRealtime()
        val payload=File(ctx.filesDir,"fixture-payload.tmp")
        inst.context.assets.open("graph-fixture.bin").use { input -> payload.outputStream().use{input.copyTo(it)} }
        val generation=123456789L
        java.io.DataOutputStream(graphFile().outputStream().buffered()).use { output ->
            output.writeInt(HnswIndex.FILE_VERSION);output.writeUTF(mv);output.writeInt(d)
            output.writeInt(16);output.writeInt(vectorCount);output.writeLong(100000L)
            output.writeInt(vectorCount);output.writeLong(100000L);output.writeLong(generation);output.writeLong(payload.length())
            payload.inputStream().use {it.copyTo(output)}
        }
        assertTrue(payload.delete())
        val stats=stamp()
        assertEquals(vectorCount,stats.numVectors)
        assertEquals(descriptor.embeddingDim,stats.dim)
        assertEquals(vectorCount,stats.embeddingCountAtBuild)
        assertEquals(100000L,stats.embeddingWatermark)
        val index=HnswIndex(ctx)
        assertTrue(index.prepare(mv))
        val matched=checkNotNull(index.findCandidatesDetailed(actual,mv,600,null))
        assertTrue(matched.ids.size>=200)
        assertFalse(matched.exhaustiveRecovery)
        out("Native validated persisted graph count="+stats.numVectors+" dim="+stats.dim+" candidates="+matched.ids.size+" elapsed="+matched.elapsedMs)
        index.unload()
        File(ctx.filesDir,"fixture-generation.txt").writeText(stats.generation.toString())
        File(ctx.filesDir,"fixture-graph-sha.txt").writeText(graphDigest())
        out("persisted full fixture graph loaded "+(android.os.SystemClock.elapsedRealtime()-startCopy)+"ms generation="+stats.generation+" bytes="+graphFile().length())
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

    @Test fun cleanQueries(): Unit = runBlocking {
        val generation=File(ctx.filesDir,"fixture-generation.txt").readText().toLong()
        assertEquals(generation,stamp().generation)
        assertEquals(File(ctx.filesDir,"fixture-graph-sha.txt").readText(),graphDigest())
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
            assertFalse(first.timingSummary.contains("Full vector scan"))
            assertFalse(remaining.timingSummary.contains("Full vector scan"))
            assertEquals(generation,stamp().generation)
            assertEquals(File(ctx.filesDir,"fixture-graph-sha.txt").readText(),graphDigest())
            assertFalse(EmbeddingProgressBus.isRunning.value)
            val hits=listOf(baseline,warm,first,remaining).map{r->r.hits.map{it.id}.joinToString(",")}.joinToString("\n")
            val ref=File(ctx.filesDir,"fixture-baseline-results.txt")
            val signature=generation.toString()+"\n"+hits
            if(ref.exists() && ref.readText().substringBefore('\n')==generation.toString())
                assertEquals("Ranking changed on identical persisted graph across upgrade",ref.readText(),signature)
            else ref.writeText(signature)
        } finally { collect.cancelAndJoin(); scenario.close() }
    }
    @Test fun maintenanceOrder(): Unit = runBlocking {
        val dao=VaultDb.get(ctx).notes()
        val sql=VaultDb.get(ctx).openHelper.writableDatabase
        val index=AnnIndex(ctx)
        val oldGraph=stamp()
        val oldCount=dao.embeddingCount(mv)
        val ivfFile=File(ctx.filesDir,"ann_ivf_"+mv.replace(Regex("[^a-zA-Z0-9_-]"),"_")+".bin")
        val real=Embedder(ctx,descriptor)
        val centers=topics.map{checkNotNull(real.embed(it))}; real.close()
        // 454 valid clusters mapped to synthetic topic centers. Repeated centers
        // intentionally model redundant buckets, just for this maintenance-order
        // fixture; nothing is inferred about real IVF recall or k-means.
        val clusterCount=454
        val oldTime=System.currentTimeMillis()-1000L
        val slots=Array(topics.size){topic->(topic until clusterCount step topics.size).toList()}
        val membership=Array(clusterCount){ArrayList<Int>()}
        for(i in 1..noteCount) {
            val topic=(i-1)%topics.size
            val possible=slots[topic]
            membership[possible[((i-1)/topics.size)%possible.size]].add(i)
        }
        java.io.DataOutputStream(ivfFile.outputStream().buffered()).use { output ->
            output.writeInt(1);output.writeUTF(mv);output.writeInt(descriptor.embeddingDim);output.writeInt(clusterCount)
            output.writeInt(oldCount);output.writeLong(oldTime);output.writeInt(oldCount)
            for(c in 0 until clusterCount) centers[c%topics.size].forEach{output.writeFloat(it)}
            for(c in 0 until clusterCount) {
                val members=membership[c]
                output.writeInt(members.size); members.forEach{output.writeLong(it.toLong())}
            }
        }
        assertEquals(clusterCount,index.stats(mv)!!.numClusters)
        assertEquals(oldCount,index.stats(mv)!!.embeddingCountAtBuild)
        val now=System.currentTimeMillis()
        sql.execSQL("UPDATE note_embeddings SET createdAt=? WHERE noteId=1 AND modelVersion=? AND chunkIndex=0",arrayOf(now,mv))
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        lateinit var vm:AppViewModel
        scenario.onActivity { vm=ViewModelProvider(it)[AppViewModel::class.java] }
        val collect=launch { vm.results.collect() }
        try {
            withTimeout(30000) { vm.libraryReady.first{it}; vm.modelAvailable.first{it}; vm.hnswSearchEnabled.first{it}; vm.semanticEnabled.first{it}; vm.liveSearchEnabled.first{!it} }
            delay(1000)
            val started=android.os.SystemClock.elapsedRealtime()
            withContext(Dispatchers.Main){vm.buildAllEmbeddings()}
            withTimeout(30000L){EmbeddingProgressBus.isRunning.first{it}}
            var hnswReadyAt:Long?=null
            var ivfReadyAt:Long?=null
            withTimeout(300000L) {
                while(hnswReadyAt==null || ivfReadyAt==null) {
                    if(hnswReadyAt==null && stamp().embeddingWatermark>=now) {
                        hnswReadyAt=android.os.SystemClock.elapsedRealtime()-started
                        out("HNSW fresh after "+hnswReadyAt+"ms; IVF fresh="+((index.stats(mv)?.buildTimestamp?:0L)>=now))
                    }
                    if(ivfReadyAt==null && (index.stats(mv)?.buildTimestamp?:0L)>=now) {
                        ivfReadyAt=android.os.SystemClock.elapsedRealtime()-started
                        out("IVF fresh after "+ivfReadyAt+"ms; HNSW fresh="+(stamp().embeddingWatermark>=now))
                    }
                    delay(25)
                }
            }
            out("Maintenance order: HNSW="+hnswReadyAt+"ms IVF="+ivfReadyAt+"ms")
            withTimeout(300000L){EmbeddingProgressBus.isRunning.first{!it}}
            assertNotEquals(oldGraph.generation,stamp().generation)
            File(ctx.filesDir,"fixture-generation.txt").writeText(stamp().generation.toString())
            File(ctx.filesDir,"fixture-graph-sha.txt").writeText(graphDigest())
            assertEquals(oldCount,dao.embeddingCount(mv))
            assertEquals(oldCount,stamp().embeddingCountAtBuild)
            assertEquals(oldCount,index.stats(mv)!!.embeddingCountAtBuild)
            val result=measure(vm,"all","coastal agriculture","post-maintenance")
            assertTrue(result.hnswUsed); assertFalse(result.timingSummary.contains("Full vector scan"))
            val ref=File(ctx.filesDir,"fixture-maintenance-order.txt")
            if(ref.exists()){
                assertTrue("Selected HNSW must become fresh before inactive IVF",hnswReadyAt!!<=ivfReadyAt!!)
                out("Prior exact build order="+ref.readText())
            }else ref.writeText("HNSW="+hnswReadyAt+"ms IVF="+ivfReadyAt+"ms")
            withContext(Dispatchers.Main){vm.setAnnSearchEnabled(true)}
            withTimeout(30000L){vm.annSearchEnabled.first{it};vm.hnswSearchEnabled.first{!it}}
            val prev=vm.lastSavedSearchSessionId.value
            withContext(Dispatchers.Main){vm.query.value="forest water cycle";vm.submitSearch()}
            val id=withTimeout(180000L){vm.lastSavedSearchSessionId.filterNotNull().first{it!=prev}}
            withTimeout(180000L){vm.searchBusy.first{!it}}
            val ivf=SavedSearchStore.load(ctx,id)!!
            assertTrue(ivf.annUsed);assertFalse(ivf.hnswUsed);assertFalse(ivf.llmUsed);assertFalse(ivf.rerankApplied)
            out("IVF actual search duration="+ivf.durationMs+" timing="+ivf.timingSummary)
            withContext(Dispatchers.Main){vm.setHnswSearchEnabled(true);vm.setSemanticScope("all")}
            withTimeout(30000L){vm.hnswSearchEnabled.first{it}}
        } finally {collect.cancelAndJoin();scenario.close()}
    }
    @Test fun staleQueries(): Unit = runBlocking {
        val generation=stamp().generation
        val dao=VaultDb.get(ctx).notes()
        val sql=VaultDb.get(ctx).openHelper.writableDatabase
        val oldCreatedAt = sql.query("SELECT createdAt FROM note_embeddings WHERE noteId=1 AND modelVersion=? AND chunkIndex=0",arrayOf(mv)).use{row->check(row.moveToFirst());row.getLong(0)}
        sql.execSQL("UPDATE note_embeddings SET createdAt=? WHERE noteId=1 AND modelVersion=? AND chunkIndex=0",arrayOf(stamp().embeddingWatermark+1,mv))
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
            val snapshot=File(ctx.filesDir,"fixture-stale-results.txt")
            val ids=result.hits.map{it.id}.joinToString(",")
            if(snapshot.exists()) assertEquals(snapshot.readText(),ids) else snapshot.writeText(ids)
        } finally { collect.cancelAndJoin(); scenario.close(); sql.execSQL("UPDATE note_embeddings SET createdAt=? WHERE noteId=1 AND modelVersion=? AND chunkIndex=0",arrayOf(oldCreatedAt,mv)) }
    }
}
