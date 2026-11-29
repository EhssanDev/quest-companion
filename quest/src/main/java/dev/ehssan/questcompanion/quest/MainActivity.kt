package dev.ehssan.questcompanion.quest

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Minimal 2D panel UI: no Compose dependency needed on the headset side. */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var target: TextView
    private lateinit var codeView: TextView
    private lateinit var feedBox: LinearLayout
    private lateinit var feedEmpty: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun card(bg: Int = Color.parseColor("#1C1F2B")): LinearLayout {
        val d = GradientDrawable().apply {
            setColor(bg)
            cornerRadius = dp(16).toFloat()
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = d
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.decorView.setBackgroundColor(Color.parseColor("#0F1117"))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(56), dp(56), dp(56), dp(56))
        }
        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 28f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(20))
        }

        val statusCard = card()
        status = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.parseColor("#E6E8F0"))
        }
        target = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#8FD3A3"))
            setPadding(0, dp(10), 0, 0)
            visibility = android.view.View.GONE
        }
        statusCard.addView(status)
        statusCard.addView(target)

        val enableBtn = Button(this).apply {
            text = getString(R.string.enable_service)
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val enableHint = TextView(this).apply {
            text = getString(R.string.enable_hint)
            textSize = 13f
            setTextColor(Color.parseColor("#8A8FA3"))
            setPadding(0, dp(8), 0, 0)
        }

        val pairCard = card()
        val pairRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val pairBtn = Button(this).apply {
            text = getString(R.string.new_code)
            setOnClickListener { refreshCode() }
        }
        codeView = TextView(this).apply {
            textSize = 44f
            setTextColor(Color.parseColor("#7DB8FF"))
            setPadding(dp(24), 0, 0, 0)
            letterSpacing = 0.15f
        }
        pairRow.addView(pairBtn)
        pairRow.addView(codeView)
        pairCard.addView(pairRow)

        val feedTitle = TextView(this).apply {
            text = getString(R.string.feed_title)
            textSize = 20f
            setTextColor(Color.WHITE)
            setPadding(0, dp(28), 0, dp(10))
        }
        val clearFeedBtn = Button(this).apply {
            text = getString(R.string.clear_feed)
            setOnClickListener {
                Host.feed.clear()
                refresh()
            }
        }
        val feedHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(feedTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(clearFeedBtn)
        }
        feedEmpty = TextView(this).apply {
            text = getString(R.string.feed_empty)
            textSize = 15f
            setTextColor(Color.parseColor("#8A8FA3"))
            setPadding(0, dp(4), 0, 0)
        }
        feedBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        root.addView(title)
        root.addView(statusCard)
        root.addView(enableBtn, matchTop())
        root.addView(enableHint)
        root.addView(pairCard, matchTop())
        root.addView(feedHeader, matchTop())
        root.addView(feedEmpty)
        root.addView(ScrollView(this).apply { addView(feedBox) })
        setContentView(root)

        Host.onChange = { runOnUiThread { refresh() } }
    }

    private fun matchTop(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(16)
        }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refreshCode() {
        codeView.text = Host.newCode()
        Toast.makeText(this, getString(R.string.code_ready), Toast.LENGTH_SHORT).show()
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
            if (who.isNotEmpty()) getString(R.string.status_connected, who) else getString(R.string.status_on, Host.ip, Host.port)
        }

        if (Host.targetLabel.isNotEmpty() && Host.connectedFrom.isNotEmpty()) {
            target.visibility = android.view.View.VISIBLE
            target.text = getString(R.string.target_app, Host.targetLabel)
        } else {
            target.visibility = android.view.View.GONE
        }

        feedEmpty.visibility = if (Host.feed.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        feedBox.removeAllViews()
        for (item in Host.feed.take(50)) {
            val row = card(if (item.isLink) Color.parseColor("#17324F") else Color.parseColor("#1C1F2B")).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            val time = TextView(this).apply {
                text = DateUtils.getRelativeTimeSpanString(item.at)
                textSize = 12f
                setTextColor(Color.parseColor("#8A8FA3"))
            }
            val body = TextView(this).apply {
                text = item.text
                textSize = 16f
                setTextColor(if (item.isLink) Color.parseColor("#7DB8FF") else Color.parseColor("#E6E8F0"))
                setPadding(0, dp(4), 0, 0)
            }
            row.addView(time)
            row.addView(body)
            if (item.isLink) {
                row.setOnClickListener {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.text))) } catch (e: Exception) {}
                }
            }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(10)
            feedBox.addView(row, lp)
        }
    }
}
