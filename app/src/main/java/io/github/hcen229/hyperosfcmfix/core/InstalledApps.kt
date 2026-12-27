package io.github.hcen229.hyperosfcmfix.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledFcmApp(
    val packageName: String,
    val label: String,
    val installed: Boolean,
    val hasFcm: Boolean = true,
)

object AppIconCache {
    private const val MAX_ENTRIES = 48
    private const val ICON_SIZE = 96

    private val cache = LruCache<String, ImageBitmap>(MAX_ENTRIES)

    fun get(packageName: String): ImageBitmap? = cache.get(packageName)

    suspend fun load(context: Context, packageName: String): ImageBitmap? {
        cache.get(packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(packageName)?.let { return@withContext it }
            val loaded = runCatching {
                val pm = context.packageManager
                val info = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationIcon(info).toBitmap(ICON_SIZE)
            }.getOrNull()
            if (loaded != null) {
                cache.put(packageName, loaded)
            }
            loaded
        }
    }

    fun clear() {
        cache.evictAll()
    }

    private fun Drawable.toBitmap(size: Int): ImageBitmap {
        (this as? BitmapDrawable)?.bitmap?.let { source ->
            val scaled = if (source.width == size && source.height == size) {
                source
            } else {
                Bitmap.createScaledBitmap(source, size, size, true)
            }
            return scaled.asImageBitmap()
        }
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        setBounds(0, 0, size, size)
        draw(canvas)
        return bitmap.asImageBitmap()
    }
}

object InstalledApps {
    fun isFcmApp(context: Context, packageName: String): Boolean {
        if (packageName.isBlank() ||
            packageName == context.packageName ||
            packageName == "android" ||
            packageName == "com.google.android.gms"
        ) {
            return false
        }
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull() ?: return false
        val isSystem = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (isSystem) return false
        val hasReceiver = pm.queryBroadcastReceivers(
            Intent("com.google.android.c2dm.intent.RECEIVE").setPackage(packageName),
            PackageManager.MATCH_ALL,
        ).isNotEmpty()
        if (hasReceiver) return true
        return pm.queryIntentServices(
            Intent("com.google.firebase.MESSAGING_EVENT").setPackage(packageName),
            PackageManager.MATCH_ALL,
        ).isNotEmpty()
    }

    fun appLabel(context: Context, packageName: String): String = runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationLabel(info).toString()
    }.getOrDefault(packageName)

    suspend fun load(
        context: Context,
        savedPackages: Collection<String>,
        includeAllUserApps: Boolean = false,
    ): List<InstalledFcmApp> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val fcmPackages = mutableSetOf<String>()
            fcmPackages += pm.queryBroadcastReceivers(
                Intent("com.google.android.c2dm.intent.RECEIVE"),
                PackageManager.MATCH_ALL,
            ).mapNotNull { it.activityInfo?.packageName }
            fcmPackages += pm.queryIntentServices(
                Intent("com.google.firebase.MESSAGING_EVENT"),
                PackageManager.MATCH_ALL,
            ).mapNotNull { it.serviceInfo?.packageName }

            val discovered = fcmPackages.toMutableSet()
            if (includeAllUserApps) {
                val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                discovered += pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                    .mapNotNull { it.activityInfo?.packageName }
            }
            discovered += savedPackages
            discovered -= context.packageName
            discovered -= "android"
            discovered.mapNotNull { packageName ->
                runCatching {
                    val info = pm.getApplicationInfo(packageName, 0)
                    val isSystem = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    if (isSystem && packageName !in savedPackages) {
                        return@mapNotNull null
                    }
                    InstalledFcmApp(
                        packageName = packageName,
                        label = pm.getApplicationLabel(info).toString(),
                        installed = true,
                        hasFcm = packageName in fcmPackages,
                    )
                }.getOrElse {
                    InstalledFcmApp(
                        packageName = packageName,
                        label = packageName,
                        installed = false,
                        hasFcm = packageName in fcmPackages,
                    )
                }
            }
        }
}
