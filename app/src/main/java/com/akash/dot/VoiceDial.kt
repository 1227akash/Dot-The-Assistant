package com.akash.dot

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.telecom.TelecomManager
import com.akash.dot.skydive.GeminiToolMapper

/** Main-thread dispatch shared by Live, Quick Commands and a foreground wake session. */
internal object VoiceDial {
    private var lastNumber: String? = null
    private var lastAt = 0L

    @SuppressLint("MissingPermission")
    fun start(context: Context, spoken: String, match: GeminiToolMapper.ContactEntry?, review: Boolean = false): StepResult {
        fun fail(reason: String) = StepResult(reason,Outcome.FAILED)
        if (!context.canAct()) return fail("Unlock the phone to call")
        if (match == null) return fail("No recent match. Check Call history access in Quick Commands.")
        val number = GeminiToolMapper.phone(match.phone) ?: return fail("Invalid phone number")
        val direct = !review && GeminiToolMapper.directMatch(spoken,match) &&
            !context.studio.getBoolean("protective",false) && !context.studio.getBoolean("private",false) &&
            context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val uri = Uri.fromParts("tel",number,null)
        val now = SystemClock.elapsedRealtime()
        val key = CallRanking.number(number)
        if (lastNumber == key && now-lastAt < 5000) return fail("Duplicate call request ignored")
        val telecom = context.getSystemService(TelecomManager::class.java)
        if (!direct || number.removePrefix("+").length < 7 || telecom == null) {
            return runCatching {
                context.startActivity(Intent(Intent.ACTION_DIAL,uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                StepResult("Review in dialer · " + match.name,Outcome.OPENED)
            }.getOrElse { fail("Open Quick Commands and allow direct calls") }
        }
        return try {
            telecom.placeCall(uri,Bundle())
            lastNumber = key
            lastAt = now
            StepResult("Call requested · " + match.name,Outcome.OPENED)
        } catch (_: SecurityException) {
            fail("Allow Phone permission for direct calls")
        } catch (_: RuntimeException) {
            fail("Call request failed. Check the default SIM and phone app.")
        }
    }
}
