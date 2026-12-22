package io.github.hcen229.hyperosfcmfix.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledFcmApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val installed: Boolean,
)

object InstalledApps {
    suspend fun load(context: Context, savedPackages: Collection<String>): List<InstalledFcmApp> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val discovered = pm.queryBroadcastReceivers(
                Intent("com.google.android.c2dm.intent.RECEIVE"),
                PackageManager.MATCH_ALL,
            ).mapNotNull { it.activityInfo?.packageName }.toMutableSet()
            discovered += savedPackages
            discovered -= context.packageName
            discovered -= "android"
            discovered.mapNotNull { packageName ->
                runCatching {
                    val info = pm.getApplicationInfo(packageName, 0)
                    if (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) {
                        return@mapNotNull null
                    }
                    InstalledFcmApp(
                        packageName = packageName,
                        label = pm.getApplicationLabel(info).toString(),
                        icon = runCatching { pm.getApplicationIcon(info).toBitmap(ICON_SIZE) }.getOrNull(),
                        installed = true,
                    )
                }.getOrElse {
                    InstalledFcmApp(
                        packageName = packageName,
                        label = packageName,
                        icon = null,
                        installed = false,
                    )
                }
            }
        }

    private fun Drawable.toBitmap(size: Int): ImageBitmap {
        (this as? BitmapDrawable)?.bitmap?.let { source ->
            return Bitmap.createScaledBitmap(source, size, size, true).asImageBitmap()
        }
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        setBounds(0, 0, size, size)
        draw(canvas)
        return bitmap.asImageBitmap()
    }

    private const val ICON_SIZE = 112
}
