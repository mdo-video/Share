package com.mdovideo.share
import org.junit.Test
import org.junit.Assert.*
import java.io.ByteArrayInputStream
import java.io.IOException

class WebHttpTest {
    private fun req(s:String)=WebHttp.request(ByteArrayInputStream(s.toByteArray()))
    @Test fun parsesRequest(){
        val r=req("POST /secret/upload?name=test HTTP/1.1\r\nHost: 192.168.1.1:1234\r\nContent-Length: 3\r\nX-MDO-Web: 1\r\n\r\nabc")
        assertEquals("POST",r.method);assertEquals("3",r.headers["content-length"]);assertEquals("1",r.headers["x-mdo-web"])
    }
    @Test fun rejectsDuplicateLength(){
        try{req("POST /a HTTP/1.1\r\nContent-Length: 3\r\nContent-Length: 7\r\n\r\n");fail("ambiguous request accepted")}catch(_:IOException){}
    }
    @Test fun rejectsChunked(){
        try{req("POST /a HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n");fail("chunked accepted")}catch(_:IOException){}
    }
    @Test fun rejectsOversizedHeaders(){
        try{req("GET /a HTTP/1.1\r\nX-Test: "+"x".repeat(17000)+"\r\n\r\n");fail("oversized header accepted")}catch(_:IOException){}
    }
    @Test fun directQrIsSnapshotBoundAndProgressIsHonest(){
        val ids=listOf("00000000-0000-0000-0000-000000000001","00000000-0000-0000-0000-000000000002")
        assertNull(WebHttp.directPath(emptyList()))
        assertEquals("download-now?batch="+WebHttp.batchId(ids),WebHttp.directPath(ids))
        assertNotEquals(WebHttp.directPath(ids),WebHttp.directPath(ids.take(1)))
        val staged=BrowserProgress("sending",100L,100L,1000L,2,true)
        assertTrue(staged.active);assertTrue(staged.fraction<1f)
        assertEquals(1f,staged.copy(state="sent").fraction,0f)
        assertFalse(staged.copy(state="error").active)
        assertTrue(staged.copy(state="partial",full=false).fraction<1f)
    }
    @Test fun batchIdSupportsLargeListsAndRejectsChanges(){
        val ids=(0 until 1000).map{"00000000-0000-0000-0000-"+it.toString().padStart(12,'0')}
        val token=WebHttp.batchId(ids)
        assertEquals(64,token.length)
        assertEquals(token,WebHttp.batchId(ids.toList()))
        assertNotEquals(token,WebHttp.batchId(ids.dropLast(1)))
        assertNotEquals(token,WebHttp.batchId(ids.reversed()))
    }
    @Test fun namesAndRanges(){
        assertEquals("video 01.mov",WebHttp.name("name=video%2001.mov"))
        assertEquals(0L..999L,WebHttp.range(null,1000))
        assertEquals(100L..199L,WebHttp.range("bytes=100-199",1000))
        assertEquals(900L..999L,WebHttp.range("bytes=-100",1000))
        assertEquals(990L..999L,WebHttp.range("bytes=990-",1000))
        assertNull(WebHttp.range("bytes=1000-",1000));assertNull(WebHttp.range("bytes=9-3",1000))
        assertNull(WebHttp.range("bytes=0-1,4-5",1000))
        assertTrue(WebHttp.range(null,0)!!.isEmpty())
    }
}
