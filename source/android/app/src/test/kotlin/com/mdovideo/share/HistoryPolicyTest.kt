package com.mdovideo.share
import org.junit.Assert.*
import org.junit.Test
class HistoryPolicyTest {
    private val active=setOf("Preparazione","Connessione","Attesa conferma","In corso")
    private val done=Transfer("a","foto.jpg",10,10,true,"Browser web","Completato",files=listOf("content://example/file"))
    private val running=Transfer("b","video.mp4",100,5,true,"PC","In corso")
    @Test fun removalOnlyAffectsSelectedFinishedEntry(){
        val items=listOf(done,running)
        assertEquals(listOf(running),HistoryPolicy.remove(items,"a",active))
        assertEquals(items,HistoryPolicy.remove(items,"b",active))
        assertEquals(items,HistoryPolicy.remove(items,"missing",active))
        assertEquals(listOf("content://example/file"),done.files)
    }
}
