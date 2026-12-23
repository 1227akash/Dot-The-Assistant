package com.akash.dot

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.view.View
import android.view.WindowManager
import android.widget.Toast

internal class AppGate(private val host: Activity) {
    private var prompt: CancellationSignal? = null
    var locked = false
        private set
    fun enter(ready: () -> Unit) {
        if (!host.studio.getBoolean("lock",false)) {
            locked = false
            host.findViewById<View>(android.R.id.content).visibility = View.VISIBLE
            return ready()
        }
        locked = true
        host.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        host.findViewById<View>(android.R.id.content).visibility = View.INVISIBLE
        val signal = CancellationSignal()
        prompt = signal
        runCatching {
            BiometricPrompt.Builder(host).setTitle("Unlock Dot")
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
                .build().authenticate(signal,host.mainExecutor,object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        if(prompt !== signal) return
                        prompt = null
                        locked = false
                        host.findViewById<View>(android.R.id.content).visibility = View.VISIBLE
                        ready()
                    }
                    override fun onAuthenticationError(code: Int, message: CharSequence?) {
                        if (prompt === signal) {
                            Toast.makeText(host,message,Toast.LENGTH_SHORT).show()
                            host.finish()
                        }
                    }
                })
        }.onFailure { host.finish() }
    }
    fun leave() {
        val previous = prompt
        prompt = null
        previous?.cancel()
        locked = host.studio.getBoolean("lock",false)
        if (locked) host.findViewById<View>(android.R.id.content).visibility = View.INVISIBLE
    }
}

internal fun protectedApp(pkg: String, extra: String): Boolean {
    if (pkg.isBlank()) return false
    return listOf(
        "bank", "paytm", "phonepe", "wallet", "gpay", "tez", "paypal", "npci",
        "hdfc", "icici", "sbi", "axis", "kotak", "pnb", "canara", "mobikwik", "freecharge",
        "password", "authenticator", "authy", "bitwarden", "keepass", "1password", "lastpass", "dashlane",
        "cred.club", "bhim", "yono", "pay.google", "keychain"
    ).any { pkg.contains(it, true) } ||
        extra.split(',').any { it.isNotBlank() && pkg.equals(it.trim(), true) }
}
