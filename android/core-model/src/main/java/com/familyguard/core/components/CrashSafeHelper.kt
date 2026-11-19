package com.familyguard.core.components

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.atomic.AtomicBoolean

object CrashSafeHelper {
    private const val TAG = "FamilyGuardBoot"
    private const val PREFS_RECOVERY = "familyguard_boot_recovery"
    private const val KEY_LAST_TRACE = "last_crash_trace"
    private val installed = AtomicBoolean(false)

    fun installUncaughtHandler(context: Context, launcherActivityClassName: String) {
        if (!installed.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val trace = formatTrace(thread.name, throwable)
            Log.e(TAG, "Uncaught exception during FamilyGuard execution:\n$trace")
            try {
                appCtx.getSharedPreferences(PREFS_RECOVERY, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_TRACE, trace)
                    .commit()
            } catch (_: Throwable) {
            }

            try {
                val recoveryIntent = Intent(appCtx, CrashRecoveryActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    putExtra(CrashRecoveryActivity.EXTRA_TRACE, trace)
                    putExtra(CrashRecoveryActivity.EXTRA_LAUNCHER_CLASS, launcherActivityClassName)
                }
                appCtx.startActivity(recoveryIntent)
                Process.killProcess(Process.myPid())
                System.exit(10)
            } catch (_: Throwable) {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun showInlineRecoveryView(
        activity: Activity,
        throwable: Throwable,
        launcherActivityClassName: String
    ) {
        val trace = formatTrace(Thread.currentThread().name, throwable)
        Log.e(TAG, "Caught startup error in onCreate:\n$trace")
        activity.setContentView(
            buildRecoveryView(
                activity = activity,
                trace = trace,
                launcherActivityClassName = launcherActivityClassName
            )
        )
    }

    fun formatTrace(threadName: String, throwable: Throwable): String {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        return buildString {
            append("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})\n")
            append("Thread: $threadName\n")
            append("Error: ${throwable::class.java.name}: ${throwable.message ?: "No message"}\n\n")
            append(sw.toString().take(4000))
        }
    }

    internal fun buildRecoveryView(
        activity: Activity,
        trace: String,
        launcherActivityClassName: String
    ): ScrollView {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = ScrollView(activity).apply {
            setBackgroundColor(Color.parseColor("#F2F6FC"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(36), dp(20), dp(24))
        }

        val badge = TextView(activity).apply {
            text = "FAMILYGUARD DIAGNOSTIC RECOVERY"
            setTextColor(Color.parseColor("#9B1C1C"))
            textSize = 12f
            setTypeface(Typeface.DEFAULT_BOLD)
        }

        val title = TextView(activity).apply {
            text = "App Startup Interrupted"
            setTextColor(Color.parseColor("#173B70"))
            textSize = 22f
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(0, dp(6), 0, dp(8))
        }

        val subtitle = TextView(activity).apply {
            text = "Instead of closing silently, FamilyGuard captured the device diagnostic details below. You can reset local preferences and retry launching."
            setTextColor(Color.parseColor("#475569"))
            textSize = 14f
            setPadding(0, 0, 0, dp(16))
        }

        val copyBtn = Button(activity).apply {
            text = "Copy Diagnostic Log"
            setBackgroundColor(Color.parseColor("#2878D0"))
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener {
                try {
                    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("FamilyGuard Crash Log", trace))
                    Toast.makeText(activity, "Diagnostic log copied", Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {
                }
            }
        }

        val resetBtn = Button(activity).apply {
            text = "Reset Local Storage & Retry"
            setBackgroundColor(Color.parseColor("#173B70"))
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener {
                clearAllLocalPreferences(activity)
                relaunchMain(activity, launcherActivityClassName)
            }
        }

        val retryBtn = Button(activity).apply {
            text = "Retry Launch"
            setBackgroundColor(Color.parseColor("#E2E8F0"))
            setTextColor(Color.parseColor("#1E293B"))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener {
                relaunchMain(activity, launcherActivityClassName)
            }
        }

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(16))
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            addView(resetBtn, lp)
            addView(copyBtn, lp)
            addView(retryBtn, lp)
        }

        val traceView = TextView(activity).apply {
            text = trace
            setTextColor(Color.parseColor("#0F172A"))
            setBackgroundColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextIsSelectable(true)
        }

        container.addView(badge)
        container.addView(title)
        container.addView(subtitle)
        container.addView(btnRow)
        container.addView(traceView)
        root.addView(container)
        return root
    }

    private fun clearAllLocalPreferences(context: Context) {
        val names = listOf(
            "familyguard_parent_store",
            "familyguard_parent_secure_store",
            "familyguard_parent_fallback_store",
            "familyguard_child_store",
            "familyguard_child_secure_store",
            "familyguard_child_fallback_store",
            PREFS_RECOVERY
        )
        names.forEach { name ->
            try {
                context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
            } catch (_: Throwable) {
            }
        }
    }

    private fun relaunchMain(activity: Activity, launcherActivityClassName: String) {
        try {
            val intent = Intent().apply {
                setClassName(activity.packageName, launcherActivityClassName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            activity.startActivity(intent)
            activity.finish()
        } catch (_: Throwable) {
            activity.finish()
        }
    }
}

class CrashRecoveryActivity : Activity() {
    companion object {
        const val EXTRA_TRACE = "extra_crash_trace"
        const val EXTRA_LAUNCHER_CLASS = "extra_launcher_class"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trace = intent?.getStringExtra(EXTRA_TRACE) ?: "No trace recorded."
        val launcherClass = intent?.getStringExtra(EXTRA_LAUNCHER_CLASS)
            ?: "${packageName}.MainActivity"
        setContentView(
            CrashSafeHelper.buildRecoveryView(
                activity = this,
                trace = trace,
                launcherActivityClassName = launcherClass
            )
        )
    }
}
