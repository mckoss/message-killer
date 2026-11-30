package com.mckoss.message_killer

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.provider.Telephony
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.util.concurrent.Executors

class MainActivity : FlutterActivity() {
    // A pool, so quick calls (status, Spam folder list, export) aren't stuck
    // behind a long scan or delete. Cleanup serializes scans and deletes itself.
    private val worker = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())
    private var pendingRoleResult: MethodChannel.Result? = null
    private var pendingPermissionResult: MethodChannel.Result? = null
    private var launchAction: String? = null

    private val settings by lazy { AppSettings(this) }
    private val store by lazy { SpamStore.get(this) }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        launchAction = intent?.getStringExtra(Notifications.EXTRA_ACTION)
        DailyCleanupJob.schedule(this, settings.dailyCleanup)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL)
            .setMethodCallHandler(::onMethodCall)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Notifications.EXTRA_ACTION)?.let { launchAction = it }
    }

    private fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "getStatus" -> background(result) { status() }
            "scanProgress" -> result.success(Cleanup.progress)
            "takeLaunchAction" -> result.success(launchAction.also { launchAction = null })
            "requestPermissions" -> requestPermissions(result)
            "openNotificationAccessSettings" -> {
                val intent = if (Build.VERSION.SDK_INT >= 30) {
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        ComponentName(this, MessageNotificationListener::class.java).flattenToString(),
                    )
                } else {
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                }
                result.success(launch(intent) || launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)))
            }
            "openAppSettings" -> result.success(launch(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            ))
            "openDefaultAppsSettings" -> result.success(
                launch(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) || launch(Intent(Settings.ACTION_SETTINGS))
            )
            "requestDefaultSmsRole" -> requestDefaultSmsRole(result)
            "openUrl" -> result.success(
                call.argument<String>("url")?.let { launch(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } ?: false
            )
            "composeSms" -> result.success(launch(
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + (call.argument<String>("to") ?: "")))
                    .putExtra("sms_body", call.argument<String>("body") ?: "")
            ))
            "openMessagingApp" -> result.success(openMessagingApp())
            "scanInbox" -> background(result) {
                val scan = Cleanup.scan(this, forceFull = call.argument<Boolean>("full") == true)
                val stats = Cleanup.lastStats
                mapOf(
                    "scanned" to scan.scanned, "newlyFiled" to scan.newlyFiled, "pending" to scan.pending,
                    "texts" to (stats?.texts ?: 0), "pictureMessages" to (stats?.pictureMessages ?: 0),
                    "full" to (stats?.full ?: true),
                )
            }
            "lastScanDebug" -> background(result) { ScanDebug.read(this) }
            "exportScanDebug" -> background(result) {
                val r = ScanDebug.export(this)
                mapOf("count" to r.count, "files" to r.files)
            }
            "deletePending" -> background(result) {
                val stops = (call.argument<List<Map<String, Any?>>>("stops") ?: emptyList()).mapNotNull {
                    val address = it["address"] as? String ?: return@mapNotNull null
                    StopReplies.Reply(
                        address, it["keyword"] as? String ?: "STOP",
                        it["originalBody"] as? String, (it["originalTime"] as? Number)?.toLong(),
                    )
                }
                val (deleted, failed) = Cleanup.deletePending(this, stops)
                if (failed == 0) Notifications.cancelCleanupReady(this)
                mapOf("deleted" to deleted, "failed" to failed)
            }
            "listSpam" -> background(result) {
                val stopped = store.stoppedSenders()
                store.list().map { e ->
                    e.toMap() + mapOf(
                        "stopKeyword" to Classifier.stopKeyword(e.body)?.takeIf { Classifier.canReplyTo(e.sender) },
                        "stopSentAt" to stopped[Classifier.normalizeSender(e.sender)],
                    )
                }
            }
            "listStopRequests" -> background(result) {
                store.stopRequests().map {
                    mapOf(
                        "sender" to it.sender, "address" to it.address, "keyword" to it.keyword,
                        "sentAt" to it.sentAt, "status" to it.status, "statusAt" to it.statusAt,
                        "originalBody" to it.originalBody, "originalTime" to it.originalTime,
                        "violations" to it.violations, "earlyTexts" to it.earlyTexts,
                        "lastViolation" to it.lastViolation, "graceEndsAt" to it.graceEndsAt,
                    )
                }
            }
            "listViolations" -> background(result) {
                store.violations(call.argument<String>("sender") ?: "").map { (time, body) ->
                    mapOf("time" to time, "body" to body)
                }
            }
            "monthlyStops" -> background(result) {
                store.monthlyStops().map { (month, stops, violators) ->
                    mapOf("month" to month, "stops" to stops, "violators" to violators)
                }
            }
            "prunePreview" -> background(result) {
                Cleanup.prunePreview(this).map {
                    mapOf(
                        "sender" to it.sender, "count" to it.count, "oldest" to it.oldest,
                        "newest" to it.newest, "sample" to it.sample,
                    )
                }
            }
            "prune" -> background(result) {
                val (deleted, failed) = Cleanup.prune(this, call.argument<List<String>>("senders") ?: emptyList())
                mapOf("deleted" to deleted, "failed" to failed)
            }
            "monthlyStats" -> background(result) {
                store.monthlyCounts().map { (month, category, count) ->
                    mapOf("month" to month, "category" to category, "count" to count)
                }
            }
            "listRestorable" -> background(result) { Cleanup.restorable(this).map { it.toMap() } }
            // Separate from getStatus: re-checks every deleted entry, so the home
            // screen shows first and this count fills in after.
            "countRestorable" -> background(result) { Cleanup.restorable(this).size }
            "confirmSpam" -> background(result) {
                store.confirm((call.argument<List<Number>>("ids") ?: emptyList()).map { it.toLong() })
                null
            }
            "restore" -> background(result) {
                val ids = (call.argument<List<Number>>("ids") ?: emptyList()).map { it.toLong() }
                mapOf("restored" to Cleanup.restore(this, ids), "requested" to ids.size)
            }
            "listFlagged" -> background(result) {
                store.flaggedSenders().map { mapOf("sender" to it.sender, "addedAt" to it.addedAt, "messages" to it.messages) }
            }
            "unflagSender" -> background(result) {
                val sender = call.argument<String>("sender") ?: ""
                store.untaint(sender)
                // Texts waiting to be deleted only because this sender was flagged stay in the inbox.
                val normalized = Classifier.normalizeSender(sender)
                store.removePendingWhere {
                    Classifier.normalizeSender(it.sender) == normalized && Classifier.TAINTED_REASON in it.reasons
                }
            }
            "exportFlagged" -> background(result) {
                val export = SpamExporter.exportSenderReport(this)
                mapOf("count" to export.count, "files" to export.files)
            }
            "exportSpam" -> background(result) {
                val export = SpamExporter.export(this, pendingOnly = call.argument<Boolean>("pendingOnly") == true)
                mapOf("count" to export.count, "files" to export.files)
            }
            "removeSpam" -> background(result) {
                val id = call.argument<Number>("id")!!.toLong()
                if (call.argument<Boolean>("allowSender") == true) {
                    store.get(id)?.let {
                        settings.allowSender(it.sender)
                        store.untaint(it.sender)
                    }
                }
                store.remove(id)
                null
            }
            "allowSender" -> background(result) {
                val sender = call.argument<String>("sender") ?: ""
                settings.allowSender(sender)
                store.untaint(sender)
                val normalized = Classifier.normalizeSender(sender)
                store.removePendingWhere { Classifier.normalizeSender(it.sender) == normalized }
            }
            "getSettings" -> background(result) { mapOf(
                "liveFilter" to settings.liveFilter,
                "dailyCleanup" to settings.dailyCleanup,
                "customKeywords" to settings.customKeywords,
                "allowedSenders" to settings.allowedSenders,
                "categories" to settings.enabledCategories.map { it.key },
                "ownerNames" to settings.ownerNames,
                "sendStopReplies" to settings.sendStopReplies,
                "suggestedName" to ownerFirstName(),
            ) }
            "updateSettings" -> {
                call.argument<Boolean>("liveFilter")?.let { settings.liveFilter = it }
                call.argument<Boolean>("dailyCleanup")?.let {
                    settings.dailyCleanup = it
                    DailyCleanupJob.schedule(this, it)
                }
                call.argument<List<String>>("customKeywords")?.let { settings.customKeywords = it }
                call.argument<List<String>>("allowedSenders")?.let { settings.allowedSenders = it }
                call.argument<List<String>>("ownerNames")?.let { settings.ownerNames = it }
                call.argument<Boolean>("sendStopReplies")?.let { settings.sendStopReplies = it }
                call.argument<List<String>>("categories")?.let { keys ->
                    settings.enabledCategories = keys.mapNotNull { Classifier.Category.fromKey(it) }.toSet()
                }
                result.success(null)
            }
            "classify" -> {
                val r = settings.liveClassifier().classify(
                    call.argument<String>("text") ?: "", call.argument<String>("sender"),
                )
                result.success(mapOf(
                    "score" to r.score, "spam" to r.isSpam, "category" to r.category?.key, "reasons" to r.reasons,
                ))
            }
            else -> result.notImplemented()
        }
    }

    private fun status(): Map<String, Any?> {
        store.purgeExpired()
        val defaultSms = Telephony.Sms.getDefaultSmsPackage(this)
        val previous = settings.previousDefaultSmsPackage
        return mapOf(
            "smsPermission" to Cleanup.hasSmsPermission(this),
            "notificationAccess" to hasNotificationAccess(),
            "contactsPermission" to ContactsChecker(this).hasPermission,
            "isDefaultSmsApp" to Cleanup.isDefaultSmsApp(this),
            "defaultSmsApp" to appLabel(defaultSms),
            "previousDefaultSmsApp" to appLabel(previous),
            "liveFilter" to settings.liveFilter,
            "dailyCleanup" to settings.dailyCleanup,
            "counts" to store.counts(),
            "version" to versionInfo(),
            "retentionDays" to SpamStore.RETENTION_DAYS,
        )
    }

    /** "0.16.0 (build 42)" from the installed package. */
    /** First name from the phone owner's profile card ("Me"), if there is one. */
    private fun ownerFirstName(): String? = try {
        contentResolver.query(
            android.provider.ContactsContract.Profile.CONTENT_URI,
            arrayOf(android.provider.ContactsContract.Profile.DISPLAY_NAME), null, null, null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?.trim()?.split(Regex("""\s+"""))?.firstOrNull()?.takeIf { it.length >= 2 }
    } catch (e: Exception) {
        null
    }

    private fun versionInfo(): String = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        "${info.versionName} (build ${info.longVersionCode})"
    } catch (e: PackageManager.NameNotFoundException) {
        "unknown"
    }

    private fun hasNotificationAccess(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(this, MessageNotificationListener::class.java)
        return enabled.split(':').mapNotNull { ComponentName.unflattenFromString(it) }.any { it == me }
    }

    private fun appLabel(pkg: String?): String? {
        if (pkg == null) return null
        return try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            pkg
        }
    }

    private fun requestPermissions(result: MethodChannel.Result) {
        val wanted = buildList {
            add(Manifest.permission.READ_SMS)
            add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isEmpty()) {
            result.success(true)
            return
        }
        pendingPermissionResult?.success(false)
        pendingPermissionResult = result
        requestPermissions(wanted.toTypedArray(), REQUEST_PERMISSIONS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS) {
            pendingPermissionResult?.success(Cleanup.hasSmsPermission(this))
            pendingPermissionResult = null
        }
    }

    private fun requestDefaultSmsRole(result: MethodChannel.Result) {
        if (Cleanup.isDefaultSmsApp(this)) {
            result.success(true)
            return
        }
        // Remember the real messaging app so we can forward to it and send the user back.
        Telephony.Sms.getDefaultSmsPackage(this)?.let { settings.previousDefaultSmsPackage = it }
        val roleManager = getSystemService(RoleManager::class.java)
        if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
            result.success(false)
            return
        }
        pendingRoleResult?.success(false)
        pendingRoleResult = result
        @Suppress("DEPRECATION")
        startActivityForResult(roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS), REQUEST_SMS_ROLE)
    }

    /**
     * Opens the user's messaging app so it can ask for the SMS role back.
     * Only the app that wants a role can show the one-tap system dialog
     * (RoleManager), and Google Messages offers "Set default SMS app" when it
     * isn't the default. (The legacy Telephony ACTION_CHANGE_DEFAULT intent
     * that names another app is blocked for apps targeting Android 10+.)
     * Returns false if no messaging app could be opened.
     */
    private fun openMessagingApp(): Boolean {
        val candidates = listOfNotNull(AppSettings(this).previousDefaultSmsPackage) +
            MessageNotificationListener.KNOWN_MESSAGING_APPS
        for (pkg in candidates.distinct()) {
            if (pkg == packageName || !isInstalled(pkg)) continue
            val intent = packageManager.getLaunchIntentForPackage(pkg) ?: continue
            if (launch(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return true
        }
        return false
    }

    private fun isInstalled(pkg: String) = try {
        packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SMS_ROLE) {
            pendingRoleResult?.success(resultCode == RESULT_OK || Cleanup.isDefaultSmsApp(this))
            pendingRoleResult = null
        }
    }

    private fun launch(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }

    private fun background(result: MethodChannel.Result, block: () -> Any?) {
        worker.execute {
            try {
                val value = block()
                main.post { result.success(value) }
            } catch (e: Exception) {
                main.post { result.error("native_error", e.message, null) }
            }
        }
    }

    companion object {
        private const val CHANNEL = "message_killer/native"
        private const val REQUEST_SMS_ROLE = 7001
        private const val REQUEST_PERMISSIONS = 7002
    }
}
