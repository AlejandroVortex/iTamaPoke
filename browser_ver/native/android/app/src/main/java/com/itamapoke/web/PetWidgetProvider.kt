package com.itamapoke.web

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Base64
import android.widget.RemoteViews
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

class PetWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context)
        val pending = goAsync()
        WidgetEngine.enqueue(context.applicationContext, "refresh") { pending.finish() }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action?.removePrefix(PREFIX)
        if (intent.action?.startsWith(PREFIX) == true && action in ACTIONS) {
            val pending = goAsync()
            WidgetEngine.enqueue(context.applicationContext, action!!) { pending.finish() }
        } else super.onReceive(context, intent)
    }

    companion object {
        private const val PREFIX = "com.itamapoke.web.WIDGET."
        private val ACTIONS = setOf("feed", "care", "clean", "sleep", "refresh")
        private fun prefs(c: Context) = c.getSharedPreferences("widget", Context.MODE_PRIVATE)

        fun updateState(c: Context, json: String) {
            if (json.length > 500000) return
            try {
                JSONObject(json)
                prefs(c).edit().putString("state", json).putLong("updated", System.currentTimeMillis()).apply()
                render(c)
            } catch (_: Exception) { message(c, "Abre la app para actualizar") }
        }
        fun message(c: Context, message: String) {
            val state = try { JSONObject(prefs(c).getString("state", "{}") ?: "{}") }
                catch (_: Exception) { JSONObject() }
            state.put("message", message)
            prefs(c).edit().putString("state", state.toString()).apply()
            render(c)
        }
        fun render(c: Context) {
            val manager = AppWidgetManager.getInstance(c)
            val ids = manager.getAppWidgetIds(ComponentName(c, PetWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val state = try { JSONObject(prefs(c).getString("state", "{}") ?: "{}") }
                catch (_: Exception) { JSONObject() }
            val v = RemoteViews(c.packageName, R.layout.pet_widget)
            val title = state.optString("name", "iTamaPoke")
            v.setTextViewText(R.id.pet_name, title + if (state.optBoolean("egg") || !state.has("level")) "" else " · Nv. ${state.optInt("level")}")
            val updated = prefs(c).getLong("updated", 0)
            val message = state.optString("message").ifBlank {
                if (updated == 0L) "Abre la app para empezar" else
                    (if (state.optBoolean("asleep")) "Durmiendo · " else "") +
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(updated))
            }
            v.setTextViewText(R.id.pet_status, message)
            v.setTextViewText(R.id.sleep, if (state.optBoolean("asleep")) "Despertar" else "Dormir")
            v.setTextViewText(R.id.care, if (state.optBoolean("egg")) "Incubar" else "Mimos")
            val keys = listOf("food", "joy", "energy", "hygiene")
            val bars = listOf(R.id.food_bar, R.id.joy_bar, R.id.energy_bar, R.id.hygiene_bar)
            val labels = listOf(R.id.food_text, R.id.joy_text, R.id.energy_text, R.id.hygiene_text)
            val names = listOf("Comida", "Alegría", "Energía", "Higiene")
            for (i in keys.indices) {
                val n = state.optInt(keys[i], -1)
                v.setProgressBar(bars[i], 100, n.coerceIn(0, 100), false)
                v.setTextViewText(labels[i], names[i] + if (n >= 0) " $n%" else " —")
            }
            v.setImageViewResource(R.id.pet_image, R.drawable.widget_egg)
            val image = state.optString("image")
            if (image.isNotBlank()) try {
                val bytes = Base64.decode(image, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) v.setImageViewBitmap(R.id.pet_image, bmp)
            } catch (_: Exception) { }
            val open = PendingIntent.getActivity(c, 0,
                Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            v.setOnClickPendingIntent(R.id.pet_image, open)
            v.setOnClickPendingIntent(R.id.pet_name, open)
            for ((action, id) in listOf("feed" to R.id.feed, "care" to R.id.care,
                "clean" to R.id.clean, "sleep" to R.id.sleep, "refresh" to R.id.refresh)) {
                val intent = Intent(c, PetWidgetProvider::class.java).setAction(PREFIX + action)
                v.setOnClickPendingIntent(id, PendingIntent.getBroadcast(c, id, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            manager.updateAppWidget(ids, v)
        }
    }
}
