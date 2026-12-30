package com.android.launcher3.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import com.android.launcher3.LauncherPrefs

class SecretCodeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_SECRET_CODE &&
            intent.action != "android.provider.Telephony.SECRET_CODE"
        ) return
        val uri = intent.data ?: return
        if (uri.scheme != "android_secret_code") return
        val expectedCode = LauncherPrefs.get(context).get(LauncherPrefs.DIALER_SECRET_CODE)
        if (expectedCode.isEmpty() || uri.encodedSchemeSpecificPart != "//$expectedCode") return

        val hiddenAppsIntent = Intent(context, HiddenAppsActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        context.startActivity(hiddenAppsIntent)
    }
}
