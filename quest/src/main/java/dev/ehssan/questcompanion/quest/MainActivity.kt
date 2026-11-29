package dev.ehssan.questcompanion.quest

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.app.Activity

/** Minimal 2D panel UI: no Compose dependency needed on the headset side. */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var codeView: TextView
    private lateinit var feedBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }
        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 24f
            setPadding(0, 0, 0, 24)
        }
        status = TextView(this).apply { textSize = 16f; setPadding(0, 0, 0, 16) }
        val enableBtn = Button(this).apply {
            text = getString(R.string.enable_service)
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val pairBtn = Button(this).apply {
            text = getString(R.string.new_code)
            setOnClickListener { refreshCode() }
        }
        codeView = TextView(this).apply {
            textSize = 40f
            setPadding(0, 24, 0, 24)
        }
        val feedTitle = TextView(this).apply {
            text = getString(R.string.feed_title)
            textSize = 18f
            setPadding(0, 32, 0, 8)
        }
        feedBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        root.addView(title)
        root.addView(status)
        root.addView(enableBtn)
        root.addView(pairBtn)
        root.addView(codeView)
        root.addView(feedTitle)
        root.addView(ScrollView(this).apply { addView(feedBox) })
        setContentView(root)

        Host.onChange = { runOnUiThread { refresh() } }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refreshCode() {
        codeView.text = Host.newCode()
    }

    private fun serviceEnabled(): Boolean {
        val am = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_GENERIC)
            .any { it.resolveInfo.serviceInfo.packageName == packageName }
    }

    private fun refresh() {
        status.text = if (!serviceEnabled()) {
            getString(R.string.status_off)
        } else {
            val who = Host.connectedFrom
            buildString {
                append(getString(R.string.status_on, Host.ip, Host.port))
                if (who.isNotEmpty()) {
                    append("\n")
                    append(getString(R.string.status_connected, who))
                }
            }
        }

        feedBox.removeAllViews()
        for (item in Host.feed.take(50)) {
            val row = TextView(this).apply {
                text = DateUtils.getRelativeTimeSpanString(item.at) .toString() + "  —  " + item.text
                textSize = 16f
                setPadding(0, 12, 0, 12)
                if (item.isLink) {
                    setOnClickListener {
                        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.text))) } catch (e: Exception) {}
                    }
                }
            }
            feedBox.addView(row)
        }
    }
}
