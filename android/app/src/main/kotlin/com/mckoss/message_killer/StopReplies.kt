package com.mckoss.message_killer

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.SmsManager
import android.util.Log

/**
 * Sends opt-out replies ("STOP", "END") to mass texters. Sent while Message
 * Killer holds the SMS role during a cleanup, which grants SEND_SMS; as the
 * default app it doesn't write them to the Messages threads.
 */
object StopReplies {
    /** [originalBody]/[originalTime]: the text that prompted it, kept as evidence. */
    data class Reply(
        val address: String, val keyword: String,
        val originalBody: String? = null, val originalTime: Long? = null,
    )

    /** Sends one reply per sender; returns how many were handed to the radio. */
    fun send(context: Context, replies: List<Reply>, onProgress: (String) -> Unit = {}): Int {
        if (replies.isEmpty()) return 0
        val store = SpamStore.get(context)
        val sms = smsManager(context) ?: return 0
        var sent = 0
        replies.distinctBy { Classifier.normalizeSender(it.address) }.forEachIndexed { i, reply ->
            onProgress("Replying ${reply.keyword}… ${i + 1} of ${replies.size}")
            if (!Classifier.canReplyTo(reply.address)) return@forEachIndexed
            store.recordStop(reply.address, reply.keyword, reply.originalBody, reply.originalTime)
            val result = PendingIntent.getBroadcast(
                context, i,
                Intent(context, StopSentReceiver::class.java).putExtra(EXTRA_ADDRESS, reply.address),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            try {
                sms.sendTextMessage(reply.address, null, reply.keyword, result, null)
                sent++
            } catch (e: Exception) {
                Log.w("MessageKiller", "Could not send ${reply.keyword} to ${reply.address}", e)
                store.setStopStatus(reply.address, SpamStore.STOP_FAILED)
            }
        }
        return sent
    }

    @Suppress("DEPRECATION")
    private fun smsManager(context: Context): SmsManager? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(SmsManager::class.java)
        else SmsManager.getDefault()
    } catch (e: Exception) {
        null
    }

    const val EXTRA_ADDRESS = "address"
}

/** Marks a STOP reply sent or failed once the radio reports back. */
class StopSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val address = intent.getStringExtra(StopReplies.EXTRA_ADDRESS) ?: return
        val status = if (resultCode == Activity.RESULT_OK) SpamStore.STOP_SENT else SpamStore.STOP_FAILED
        SpamStore.get(context).setStopStatus(address, status)
    }
}
