package com.mdovideo.share
import org.junit.Test
import org.junit.Assert.*
class WifiJoinQrTest {
    @Test fun normal(){assertEquals("WIFI:T:WPA;S:Share;P:password123;H:false;;",WifiJoinQr.encode("Share","password123"))}
    @Test fun reserved(){assertEquals("WIFI:T:WPA;S:a\\;b\\:c;P:d\\\\e\\,f\\\"g;H:false;;",WifiJoinQr.encode("a;b:c","d\\e,f\"g"))}
}
