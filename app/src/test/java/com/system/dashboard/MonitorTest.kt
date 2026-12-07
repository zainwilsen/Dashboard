package com.system.dashboard

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class MonitorTest {
    @Test fun thermalUnits() {
        assertEquals("CPU|cpu-1-4-1  42.2 °C", thermalReading("cpu-1-4-1", 42200))
        assertEquals("Battery|batt_therm  38.497 °C", thermalReading("batt_therm", 38497))
        for (name in listOf("vbat", "pm7550ba-ibat-lvl1", "pmxr2230-bcl-lvl1", "unknown")) {
            assertTrue(thermalReading(name, 3986).startsWith("Unverified / electrical|"))
            assertFalse(thermalReading(name, 3986).contains("°C"))
        }
        assertFalse(thermalReading("cpu-0", 999999).contains("°C"))
    }
    @Test fun memoryParsing() {
        val m = parseMeminfo("MemTotal: 12000000 kB\nMemAvailable: 5000000 kB\nHugePages_Total: 0")
        assertEquals(12000000L, m["MemTotal"])
        assertEquals(5000000L, m["MemAvailable"])
        assertFalse(m.containsKey("HugePages_Total"))
        assertEquals(4096L, parseZram("10000 2000 4096 0 0"))
        assertNull(parseZram("bad"))
        val rows = parsePss("Total PSS by process:\n  1,024K: system_server (pid 42)\n  512K: app (pid 50 / activities)\nTotal PSS by OOM adjustment:\n  999K: ignored (pid 99)")
        assertEquals(listOf(PssRow(42, 1024, "system_server"), PssRow(50, 512, "app")), rows)
        assertEquals(rows.first(), decodePss("42|1024|system_server"))
        assertNull(decodePss("bad"))
    }
    @Test fun cpu() {
        val a = ticks("cpu 20 0 10 70 3 0 0 0 19 0\ncpu2 1 2 3 4\ncpu3 ? 2 3 4")
        val b = ticks("cpu 30 0 10 80 3 0 0 0 29 0\ncpu2 2 2 3 4")
        assertEquals(.5, b.getValue("cpu").busy(a["cpu"])!!, 0.0)
        assertEquals(1.0, b.getValue("cpu2").busy(a["cpu2"])!!, 0.0)
        assertFalse(a.containsKey("cpu3"))
        assertNull(a.getValue("cpu").busy(b["cpu"]))
        assertNull(a.getValue("cpu").busy(a["cpu"]))
        assertEquals(listOf(0,1,2,5), coreIds("0-2,5"))
    }
    @Test fun capacitiesAndUnits() {
        assertEquals(75L, Capacity.of(100,25)!!.used)
        assertNull(Capacity.of(0,0)); assertNull(Capacity.of(1,2))
        assertEquals(0.0, Capacity.of(10,10)!!.fraction, 0.0)
        assertEquals(50.0, rate(0,100,2000)!!, 0.0)
        assertNull(rate(10,5,1000)); assertNull(rate(-1,0,1)); assertNull(rate(1,1,0))
        assertEquals(31.5, degrees(315)!!, 0.0); assertNull(degrees(null))
        assertEquals(-25.0, milliamps(-25000)!!, 0.0); assertNull(milliamps(Int.MIN_VALUE))
        assertEquals(40L, sleepMillis(100,60)); assertNull(sleepMillis(40,100))
    }
    @Test fun concurrentAppsMidnightAndScreenOff() {
        val t = Timeline(listOf(100,200,300))
        t.accept(Event(90,Kind.ENTER,"a","1")); t.accept(Event(150,Kind.ENTER,"b","2"))
        t.accept(Event(190,Kind.OFF)); t.accept(Event(220,Kind.ON))
        t.accept(Event(220,Kind.ENTER,"a","1")); t.accept(Event(220,Kind.ENTER,"b","2"))
        t.accept(Event(240,Kind.LEAVE,"a","1")); t.accept(Event(250,Kind.LEAVE,"b","2"))
        val r = t.finish()
        assertEquals(listOf(90L,30L), r.daily)
        assertEquals(mapOf("a" to 110L,"b" to 70L), r.apps); assertEquals(3,r.sessions)
    }
    @Test fun missingAndReboot() {
        val t = Timeline(listOf(10,100))
        t.accept(Event(11,Kind.LEAVE,"unknown")); t.accept(Event(20,Kind.ENTER,"a"))
        t.accept(Event(80,Kind.RESET,activity="boot"))
        val r = t.finish(); assertNull(r.sessions); assertTrue(r.partial); assertEquals(listOf(null),r.daily)
    }
    @Test fun stoppedLauncherDoesNotCarryIntoToday() {
        val t = Timeline(listOf(100, 200))
        t.accept(Event(20, Kind.ENTER, "launcher", "home"))
        t.accept(Event(70, Kind.STOP, "launcher", "home"))
        t.accept(Event(120, Kind.ENTER, "video", "main"))
        t.accept(Event(150, Kind.LEAVE, "video", "main"))
        assertEquals(mapOf("video" to 30L), t.finish().apps)
    }
    @Test fun lockAndNormalFilter() {
        val t = Timeline(listOf(100, 200)) { it != "launcher" }
        t.accept(Event(100, Kind.ON))
        t.accept(Event(105, Kind.ENTER, "launcher"))
        t.accept(Event(110, Kind.ENTER, "video"))
        t.accept(Event(130, Kind.LOCK))
        t.accept(Event(150, Kind.UNLOCK))
        t.accept(Event(160, Kind.ENTER, "video"))
        t.accept(Event(170, Kind.STOP, "video"))
        val result = t.finish()
        assertEquals(listOf(30L), result.daily)
        assertEquals(mapOf("video" to 30L), result.apps)
        assertEquals(2, result.sessions)
    }
    @Test fun processParsing() {
        val p = parseProcess("123 10001 S bg 2048 00:00:03 com.example:worker")!!
        assertEquals(123, p.pid)
        assertTrue(p.background)
        assertEquals(2048L, p.rss)
        assertEquals("00:00:03", p.cpuTime)
        assertNull(parseProcess("invalid"))
        assertFalse(parseProcess("124 10001 S fg 0 00:00:00 system")!!.background)
    }
    @Test fun calendarDays() {
        val zone = ZoneId.of("America/New_York")
        val now = Instant.parse("2025-03-10T12:00:00Z").toEpochMilli()
        val b = dayBounds(now,2,zone)
        assertEquals(23*3600000L,b[1]-b[0])
        assertNotEquals(b,dayBounds(now,2,ZoneOffset.UTC))
    }
    @Test fun advancedStates() {
        assertEquals(Mode.ADVANCED,mode(true,true,true))
        assertEquals(Mode.BASIC,mode(false,true,true))
        assertEquals(Mode.CAN_REQUEST,mode(true,false,true))
        assertEquals(Mode.BASIC,mode(true,true,false))
    }
}
