package com.kooritea.fcmfix

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.kooritea.fcmfix.ui.FcmFixApp
import com.kooritea.fcmfix.ui.MainViewModel
import com.kooritea.fcmfix.ui.data.AppLanguage
import com.kooritea.fcmfix.ui.theme.FcmFixTheme
import com.kooritea.fcmfix.util.IceboxUtils

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[GET_INSTALLED_APPS_PERMISSION] == true) {
            viewModel.scanApps()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requestMissingPermissions()
        setContent {
            FcmFixTheme {
                FcmFixApp(viewModel)
            }
        }
    }

    /**
     * Request ColorOS's runtime app-list permission (when declared as dangerous) and Ice Box's
     * optional SDK permission without launching the permission controller on devices lacking them.
     */
    private fun requestMissingPermissions() {
        val missing = ArrayList<String>()
        try {
            val info = packageManager.getPermissionInfo(GET_INSTALLED_APPS_PERMISSION, 0)
            if (info.protection == PermissionInfo.PROTECTION_DANGEROUS &&
                checkSelfPermission(GET_INSTALLED_APPS_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
                missing += GET_INSTALLED_APPS_PERMISSION
            }
        } catch (_: PackageManager.NameNotFoundException) {
            // Only defined on ColorOS / CN ROMs that gate installed-app queries.
        } catch (_: SecurityException) {
            // A restricted profile may not be able to query or request the permission.
        }
        try {
            val permission = packageManager.getPermissionInfo(IceboxUtils.SDK_PERMISSION, 0)
            if (permission.packageName == IceboxUtils.PACKAGE_NAME &&
                checkSelfPermission(IceboxUtils.SDK_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
                missing += IceboxUtils.SDK_PERMISSION
            }
        } catch (_: PackageManager.NameNotFoundException) {
            // Ice Box is optional.
        } catch (_: SecurityException) {
            // A restricted profile may not be able to query or request the permission.
        }
        if (missing.isEmpty()) return
        try {
            permissionLauncher.launch(missing.toTypedArray())
        } catch (_: SecurityException) {
            // Ignore when the system refuses to show the permission prompt.
        }
    }

    private companion object {
        const val GET_INSTALLED_APPS_PERMISSION = "com.android.permission.GET_INSTALLED_APPS"
    }
}
