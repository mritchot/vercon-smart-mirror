package me.ritchot.mirror

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The last successful fetch, kept on disk so a fresh process shows yesterday's
 * calendar at once instead of a blank column for the minute the feeds take.
 */
object CalendarCache {
    class Cached(val events: List<Event>, val savedAt: ZonedDateTime)

    private fun file(context: Context) = File(context.filesDir, "events.json")

    fun save(context: Context, events: List<Event>) {
        try {
            val arr = JSONArray()
            for (e in events) {
                arr.put(JSONObject()
                    .put("s", e.start.toInstant().toEpochMilli()).put("e", e.end.toInstant().toEpochMilli())
                    .put("z", e.start.zone.id).put("t", e.summary).put("a", e.allDay).put("c", e.cal.name))
            }
            val root = JSONObject().put("saved", System.currentTimeMillis()).put("events", arr)
            val tmp = File(file(context).path + ".tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(file(context))
        } catch (e: Exception) {
            Log.w("Mirror", "event cache write failed: ${e.javaClass.simpleName}")
        }
    }

    fun load(context: Context): Cached? {
        val f = file(context)
        if (!f.exists()) return null
        return try {
            val root = JSONObject(f.readText())
            val arr = root.getJSONArray("events")
            val events = ArrayList<Event>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val zone = ZoneId.of(o.getString("z"))
                events.add(Event(
                    ZonedDateTime.ofInstant(Instant.ofEpochMilli(o.getLong("s")), zone),
                    ZonedDateTime.ofInstant(Instant.ofEpochMilli(o.getLong("e")), zone),
                    o.getString("t"), o.getBoolean("a"), Cal.valueOf(o.getString("c")),
                ))
            }
            Cached(events, ZonedDateTime.ofInstant(Instant.ofEpochMilli(root.getLong("saved")), ZoneId.systemDefault()))
        } catch (e: Exception) {
            // Only the class: org.json's message quotes the whole file, event titles included.
            Log.w("Mirror", "event cache read failed: ${e.javaClass.simpleName}")
            null
        }
    }
}
