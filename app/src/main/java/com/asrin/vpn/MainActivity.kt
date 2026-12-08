package com.asrin.vpn

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private var serverList: List<ServerNode> = emptyList()
    private var selectedIndex = 0
    private var pendingConfigJson: String? = null

    private lateinit var btnScan: Button
    private lateinit var spinnerServers: Spinner
    private lateinit var btnSwitch: Button
    private lateinit var btnConnect: Button
    private lateinit var txtStatus: TextView

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && pendingConfigJson != null) {
            launchVpnService(pendingConfigJson!!)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(48, 80, 48, 48)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val title = TextView(this).apply {
            text = "Asrin VPN"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "جستجوی خودکار سرور و اتصال پرسرعت"
            textSize = 13f
            setTextColor(Color.parseColor("#8B949E"))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 50)
        }
        root.addView(subtitle)

        btnScan = Button(this).apply {
            text = "جستجو و تست خودکار بهترین سرورها"
            setBackgroundColor(Color.parseColor("#238636"))
            setTextColor(Color.WHITE)
            setPadding(24, 32, 24, 32)
        }
        root.addView(btnScan)

        spinnerServers = Spinner(this).apply {
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(16, 24, 16, 24)
        }
        val spinnerParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 40, 0, 20) }
        root.addView(spinnerServers, spinnerParams)

        btnSwitch = Button(this).apply {
            text = "تغییر به سرور بعدی (Switch)"
            setBackgroundColor(Color.parseColor("#21262D"))
            setTextColor(Color.parseColor("#C9D1D9"))
        }
        root.addView(btnSwitch)

        txtStatus = TextView(this).apply {
            text = "وضعیت: قطع است"
            textSize = 16f
            setTextColor(Color.parseColor("#F85149"))
            gravity = Gravity.CENTER
            setPadding(0, 70, 0, 40)
        }
        root.addView(txtStatus)

        btnConnect = Button(this).apply {
            text = "اتصال به شبکه آزاد"
            textSize = 17f
            setBackgroundColor(Color.parseColor("#1F6FEB"))
            setTextColor(Color.WHITE)
            setPadding(32, 40, 32, 40)
        }
        val connectParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        root.addView(btnConnect, connectParams)

        setContentView(root)
        setupListeners()
    }

    private fun setupListeners() {
        btnScan.setOnClickListener {
            btnScan.isEnabled = false
            btnScan.text = "در حال دریافت و تست سرورها..."
            txtStatus.text = "در حال اسکن سرورهای پرسرعت..."
            txtStatus.setTextColor(Color.parseColor("#D29922"))

            lifecycleScope.launch {
                serverList = LinkScraper.fetchAndTestServers()
                if (serverList.isNotEmpty()) {
                    val labels = serverList.mapIndexed { idx, node ->
                        "#${idx + 1} (${node.pingMs}ms) | ${node.title}"
                    }
                    val adapter = ArrayAdapter(
                        this@MainActivity,
                        android.R.layout.simple_spinner_dropdown_item,
                        labels
                    )
                    spinnerServers.adapter = adapter
                    selectedIndex = 0
                    txtStatus.text = "${serverList.size} سرور سالم آماده اتصال است"
                    txtStatus.setTextColor(Color.parseColor("#3FB950"))
                } else {
                    txtStatus.text = "سروری یافت نشد، دوباره تلاش کنید"
                    txtStatus.setTextColor(Color.parseColor("#F85149"))
                }
                btnScan.isEnabled = true
                btnScan.text = "بروزرسانی و جستجوی مجدد"
            }
        }

        spinnerServers.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, pos: Int, id: Long) {
                selectedIndex = pos
                if (AsrinVpnService.isRunning && serverList.isNotEmpty()) {
                    connectSelectedServer()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        btnSwitch.setOnClickListener {
            if (serverList.isEmpty()) return@setOnClickListener
            selectedIndex = (selectedIndex + 1) % serverList.size
            spinnerServers.setSelection(selectedIndex)
            if (AsrinVpnService.isRunning) {
                connectSelectedServer()
            }
        }

        btnConnect.setOnClickListener {
            if (AsrinVpnService.isRunning) {
                val stopIntent = Intent(this, AsrinVpnService::class.java).apply {
                    action = AsrinVpnService.ACTION_DISCONNECT
                }
                startService(stopIntent)
                txtStatus.text = "وضعیت: قطع است"
                txtStatus.setTextColor(Color.parseColor("#F85149"))
                btnConnect.text = "اتصال به شبکه آزاد"
                btnConnect.setBackgroundColor(Color.parseColor("#1F6FEB"))
            } else {
                connectSelectedServer()
            }
        }
    }

    private fun connectSelectedServer() {
        if (serverList.isEmpty()) {
            Toast.makeText(this, "ابتدا دکمه جستجوی سرور را بزنید", Toast.LENGTH_SHORT).show()
            return
        }
        val chosen = serverList[selectedIndex]
        val jsonConfig = LinkScraper.buildXrayJson(chosen.rawLink)
        pendingConfigJson = jsonConfig

        val intent = VpnService.prepare(this)
        if (intent != null) {
            vpnPermissionLauncher.launch(intent)
        } else {
            launchVpnService(jsonConfig)
        }
    }

    private fun launchVpnService(configJson: String) {
        val intent = Intent(this, AsrinVpnService::class.java).apply {
            action = AsrinVpnService.ACTION_CONNECT
            putExtra("CONFIG_JSON", configJson)
        }
        startForegroundService(intent)
        txtStatus.text = "وضعیت: متصل به ${serverList[selectedIndex].title}"
        txtStatus.setTextColor(Color.parseColor("#3FB950"))
        btnConnect.text = "قطع اتصال"
        btnConnect.setBackgroundColor(Color.parseColor("#DA3633"))
    }
}
