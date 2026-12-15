package com.kooritea.fcmfix

import android.content.pm.PackageManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kooritea.fcmfix.ui.FcmFixApp
import com.kooritea.fcmfix.ui.data.AppLanguage
import com.kooritea.fcmfix.ui.theme.FcmFixTheme
import com.kooritea.fcmfix.util.IceboxUtils

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requestIceBoxPermission()
        setContent {
            FcmFixTheme {
                FcmFixApp(viewModel())
            }
        }
    }

    /** Avoid launching the permission controller on phones without the Ice Box SDK. */
    private fun requestIceBoxPermission() {
        try {
            val permission = packageManager.getPermissionInfo(IceboxUtils.SDK_PERMISSION, 0)
            if (permission.packageName == IceboxUtils.PACKAGE_NAME &&
                checkSelfPermission(IceboxUtils.SDK_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(IceboxUtils.SDK_PERMISSION), IceboxUtils.REQUEST_CODE)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            // Ice Box is optional.
        } catch (_: SecurityException) {
            // A restricted profile may not be able to query or request the permission.
        }
    }
}
