package com.example.freezer

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import androidx.appcompat.content.res.AppCompatResources

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val isFrozen: Boolean,
    val isInFreezeList: Boolean
)

sealed class FreezeActionResult {
    data class Success(val packageName: String, val label: String, val isNowFrozen: Boolean) : FreezeActionResult()
    data class Error(val message: String) : FreezeActionResult()
}

data class BatchResult(
    val succeededCount: Int,
    val failedMessages: List<String>
)

sealed class RemoveOwnerResult {
    data object Success : RemoveOwnerResult()
    data class Error(val message: String) : RemoveOwnerResult()
}

class AppFreezeManager(private val context: Context) {

    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val packageManager = context.packageManager
    private val adminComponent: ComponentName = AdminReceiver.getComponentName(context)
    val storage = FreezeStorage(context)

    fun isDeviceOwner(): Boolean {
        return dpm.isDeviceOwnerApp(context.packageName)
    }

    fun loadApps(): List<AppEntry> {
        val isOwner = isDeviceOwner()
        val keyboardPkg = getCurrentKeyboardPackage()
        val launcherPkgs = getProtectedLauncherPackages()
        val savedFrozen = storage.getFrozenApps()
        val freezeList = storage.getFreezeList()

        val installedApps = getInstalledApplicationsCompat()
        val appMap = LinkedHashMap<String, ApplicationInfo>()

        for (info in installedApps) {
            if (info.packageName == context.packageName) continue
            if (info.packageName == keyboardPkg) continue
            if (info.packageName in launcherPkgs) continue
            if (isSystemApp(info)) continue
            appMap[info.packageName] = info
        }

        // Re-attach persisted frozen or freeze-list packages if hidden from normal queries
        val persistedPackages = (savedFrozen.keys + freezeList.keys).distinct()
        for (pkg in persistedPackages) {
            if (pkg == context.packageName || pkg == keyboardPkg || pkg in launcherPkgs) continue
            if (!appMap.containsKey(pkg)) {
                val info = getApplicationInfoCompat(pkg)
                if (info != null && !isSystemApp(info)) {
                    appMap[pkg] = info
                }
            }
        }

        val entries = mutableListOf<AppEntry>()
        val handledPackages = HashSet<String>()

        for ((pkg, info) in appMap) {
            handledPackages.add(pkg)
            val label = info.loadLabel(packageManager)
                ?.toString()
                ?.takeIf { it.isNotBlank() }
                ?: savedFrozen[pkg]
                ?: freezeList[pkg]
                ?: pkg

            val icon = try {
                info.loadIcon(packageManager)
            } catch (_: Exception) {
                AppCompatResources.getDrawable(context, R.drawable.ic_snowflake)
            }

            val isFrozen = if (isOwner) {
                try {
                    val hidden = dpm.isApplicationHidden(adminComponent, pkg)
                    if (hidden) {
                        storage.saveFrozenApp(pkg, label)
                    } else {
                        storage.removeFrozenApp(pkg)
                    }
                    hidden
                } catch (_: Exception) {
                    savedFrozen.containsKey(pkg)
                }
            } else {
                savedFrozen.containsKey(pkg)
            }

            entries.add(
                AppEntry(
                    packageName = pkg,
                    label = label,
                    icon = icon,
                    isFrozen = isFrozen,
                    isInFreezeList = freezeList.containsKey(pkg)
                )
            )
        }

        // Fallback for any saved frozen app whose ApplicationInfo is unavailable after reboot
        for ((pkg, savedLabel) in savedFrozen) {
            if (pkg in handledPackages) continue
            if (pkg == context.packageName || pkg == keyboardPkg || pkg in launcherPkgs) continue

            val stillFrozen = if (isOwner) {
                try {
                    dpm.isApplicationHidden(adminComponent, pkg)
                } catch (_: Exception) {
                    true
                }
            } else {
                true
            }

            if (stillFrozen) {
                entries.add(
                    AppEntry(
                        packageName = pkg,
                        label = savedLabel,
                        icon = AppCompatResources.getDrawable(context, R.drawable.ic_snowflake),
                        isFrozen = true,
                        isInFreezeList = freezeList.containsKey(pkg)
                    )
                )
            } else {
                storage.removeFrozenApp(pkg)
            }
        }

        return entries.sortedWith(
            compareByDescending<AppEntry> { it.isFrozen }
                .thenBy { it.label.lowercase() }
        )
    }

    fun setAppFrozen(packageName: String, label: String, freeze: Boolean): FreezeActionResult {
        if (!isDeviceOwner()) {
            return FreezeActionResult.Error("App Freezer is not activated as Device Owner.")
        }

        if (freeze) {
            val protectedReason = getProtectedReason(packageName)
            if (protectedReason != null) {
                return FreezeActionResult.Error(protectedReason)
            }
        }

        return try {
            val updated = dpm.setApplicationHidden(adminComponent, packageName, freeze)
            val actualHidden = dpm.isApplicationHidden(adminComponent, packageName)

            if (updated && actualHidden == freeze) {
                if (freeze) {
                    storage.saveFrozenApp(packageName, label)
                } else {
                    storage.removeFrozenApp(packageName)
                }
                FreezeActionResult.Success(packageName, label, actualHidden)
            } else {
                val verb = if (freeze) "freeze" else "unfreeze"
                FreezeActionResult.Error(
                    "Android did not confirm $verb for $label ($packageName)."
                )
            }
        } catch (e: SecurityException) {
            FreezeActionResult.Error("Device Owner permission was denied by Android.")
        } catch (e: IllegalArgumentException) {
            FreezeActionResult.Error("Package $packageName is invalid or cannot be modified.")
        } catch (e: Exception) {
            FreezeActionResult.Error(e.localizedMessage ?: "Failed to update $packageName.")
        }
    }

    fun freezeAllInList(): BatchResult {
        if (!isDeviceOwner()) {
            return BatchResult(0, listOf("App Freezer is not activated as Device Owner."))
        }

        val freezeList = storage.getFreezeList()
        if (freezeList.isEmpty()) {
            return BatchResult(0, emptyList())
        }

        var succeeded = 0
        val failures = mutableListOf<String>()

        for ((pkg, savedLabel) in freezeList) {
            val alreadyHidden = try {
                dpm.isApplicationHidden(adminComponent, pkg)
            } catch (_: Exception) {
                false
            }
            if (alreadyHidden) {
                storage.saveFrozenApp(pkg, savedLabel)
                continue
            }

            when (val res = setAppFrozen(pkg, savedLabel, true)) {
                is FreezeActionResult.Success -> succeeded++
                is FreezeActionResult.Error -> failures.add("$savedLabel: ${res.message}")
            }
        }

        return BatchResult(succeeded, failures)
    }

    fun unfreezeAll(): BatchResult {
        if (!isDeviceOwner()) {
            return BatchResult(0, listOf("App Freezer is not activated as Device Owner."))
        }

        val candidates = LinkedHashMap<String, String>()
        for ((pkg, label) in storage.getFrozenApps()) {
            candidates[pkg] = label
        }

        for (info in getInstalledApplicationsCompat()) {
            val pkg = info.packageName
            if (pkg == context.packageName) continue
            val isHidden = try {
                dpm.isApplicationHidden(adminComponent, pkg)
            } catch (_: Exception) {
                false
            }
            if (isHidden && !candidates.containsKey(pkg)) {
                val label = info.loadLabel(packageManager)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                candidates[pkg] = label
            }
        }

        if (candidates.isEmpty()) {
            return BatchResult(0, emptyList())
        }

        var succeeded = 0
        val failures = mutableListOf<String>()

        for ((pkg, label) in candidates) {
            when (val res = setAppFrozen(pkg, label, false)) {
                is FreezeActionResult.Success -> succeeded++
                is FreezeActionResult.Error -> failures.add("$label: ${res.message}")
            }
        }

        return BatchResult(succeeded, failures)
    }

    @Suppress("DEPRECATION")
    fun removeOwnerRights(): RemoveOwnerResult {
        if (!isDeviceOwner()) {
            return RemoveOwnerResult.Error("App Freezer is not currently Device Owner.")
        }

        val unfreezeResult = unfreezeAll()
        if (unfreezeResult.failedMessages.isNotEmpty()) {
            val detail = unfreezeResult.failedMessages.joinToString("\n")
            return RemoveOwnerResult.Error(
                "Aborted removing owner rights because some apps could not be unfrozen:\n$detail"
            )
        }

        return try {
            storage.clearFrozenApps()
            dpm.clearDeviceOwnerApp(context.packageName)
            if (isDeviceOwner()) {
                RemoveOwnerResult.Error("Android did not clear Device Owner rights.")
            } else {
                RemoveOwnerResult.Success
            }
        } catch (e: SecurityException) {
            RemoveOwnerResult.Error("Permission denied while clearing Device Owner rights.")
        } catch (e: Exception) {
            RemoveOwnerResult.Error(e.localizedMessage ?: "Failed to remove Device Owner rights.")
        }
    }

    fun getProtectedReason(packageName: String): String? {
        if (packageName == context.packageName) {
            return "Cannot freeze App Freezer itself."
        }
        val currentKeyboard = getCurrentKeyboardPackage()
        if (currentKeyboard != null && packageName == currentKeyboard) {
            return "Cannot freeze the current keyboard ($packageName)."
        }
        val protectedLaunchers = getProtectedLauncherPackages()
        if (packageName in protectedLaunchers) {
            return "Cannot freeze the current home launcher ($packageName)."
        }
        val info = getApplicationInfoCompat(packageName)
        if (info != null && isSystemApp(info)) {
            return "Cannot freeze system app ($packageName)."
        }
        return null
    }

    private fun getCurrentKeyboardPackage(): String? {
        val imeId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ) ?: return null
        return ComponentName.unflattenFromString(imeId)?.packageName
            ?: imeId.substringBefore('/').takeIf { it.isNotBlank() }
    }

    private fun getProtectedLauncherPackages(): Set<String> {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        val resolved = resolveActivityCompat(homeIntent)
        val resolvedPkg = resolved?.activityInfo?.packageName
        if (resolvedPkg != null && resolvedPkg != "android") {
            return setOf(resolvedPkg)
        }
        return queryIntentActivitiesCompat(homeIntent)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()
    }

    private fun isSystemApp(info: ApplicationInfo): Boolean {
        val systemMask = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        return (info.flags and systemMask) != 0
    }

    private fun getInstalledApplicationsCompat(): List<ApplicationInfo> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getInstalledApplications(
                    PackageManager.ApplicationInfoFlags.of(
                        PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong()
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun getApplicationInfoCompat(packageName: String): ApplicationInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(
                        PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong()
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveActivityCompat(intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.resolveActivity(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }

    private fun queryIntentActivitiesCompat(intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
}
