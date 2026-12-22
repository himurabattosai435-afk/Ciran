package com.example.ciran
import android.app.Activity
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pInfo
import java.net.ServerSocket
import java.net.Socket
import java.net.InetSocketAddress
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.view.View
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.RadioGroup
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.util.concurrent.ConcurrentHashMap

class MainActivity : Activity() {

    private val bg = Color.rgb(13, 17, 23)
    private val accent = Color.rgb(0, 210, 170)
    private val white = Color.WHITE
    private val muted = Color.rgb(160, 170, 180)
    private val panel = Color.rgb(28, 35, 44)

    private var selectedLanguage = "ku"
    private var selectedPhoto: Uri? = null
    private var savedNickname = ""
    private var savedGender = ""
    private val ciranUsers = ConcurrentHashMap<String, Pair<String, String>>()

    @Volatile
    private var chatSocket: Socket? = null

    @Volatile
    private var chatServerSocket: ServerSocket? = null

    @Volatile
    private var chatReader: BufferedReader? = null

    @Volatile
    private var chatWriter: PrintWriter? = null

    @Volatile
    private var selectedChatNickname = ""

    @Volatile
    private var isChatConnected = false

    @Volatile
    private var chatSocketStartInProgress = false

    @Volatile
    private var chatPeerAddress = ""

    @Volatile
    private var chatPeerNickname = ""

    @Volatile
    private var chatPeerGender = ""

    @Volatile
    private var reconnectAttempts = 0

    private val reconnectHandler = Handler(Looper.getMainLooper())
    private var reconnectRunnable: Runnable? = null

    private var chatMessagesContainer: LinearLayout? = null
    private var chatInput: EditText? = null
    private var chatStatusView: TextView? = null
    private var ciranServiceRequest: WifiP2pDnsSdServiceRequest? = null
    private val CIRAN_SERVICE_TYPE = "_ciran._tcp"
    private var savedBio = ""
    private var currentTab = "nearby"
    private var currentScreen = "welcome"
    private var editingProfile = false

    private lateinit var nicknameInput: EditText
    private lateinit var bioInput: EditText
    private lateinit var photoView: ImageView

    private val wifiPermissionRequest = 202
    private var backCallback: OnBackInvokedCallback? = null

    private var wifiP2pManager: WifiP2pManager? = null
    private var wifiP2pChannel: WifiP2pManager.Channel? = null

    private var wifiReceiver: BroadcastReceiver? = null
    private var wifiReceiverRegistered = false
    private var wifiDiscoveryRunning = false
    private var nearbyStatusView: TextView? = null
    private var scanProgressView: ProgressBar? = null
    private var scanButtonView: TextView? = null
    private var nearbyAvatarContainer: LinearLayout? = null

    private fun installCrashLogger() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val logFile = java.io.File(
                    getExternalFilesDir(null) ?: filesDir,
                    "ciran_crash.txt"
                )

                logFile.appendText(
                    "\n\n--- CÎRAN CRASH ---\n" +
                        "Tarih: ${java.util.Date()}\n" +
                        "Thread: ${thread.name}\n" +
                        android.util.Log.getStackTraceString(throwable)
                )
            } catch (_: Exception) {
            }

            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashLogger()
        try {
            java.io.File(
                getExternalFilesDir(null) ?: filesDir,
                "ciran_crash.txt"
            ).appendText("\n--- onCreate başladı: ${java.util.Date()} ---\n")
        } catch (_: Exception) {
        }
        super.onCreate(savedInstanceState)

        window.statusBarColor = bg
        window.navigationBarColor = bg

        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(true)
        }

        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        )

        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = OnBackInvokedCallback {
                handleBackNavigation()
            }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                backCallback!!
            )
        }

        try {
            loadProfile()
            showWelcomeScreen()
        } catch (e: Exception) {
            setContentView(
                TextView(this).apply {
                    text = "Açılış hatası:\n${e.javaClass.simpleName}\n${e.message}"
                    textSize = 18f
                    setTextColor(Color.WHITE)
                    setPadding(24, 24, 24, 24)
                    setBackgroundColor(bg)
                }
            )
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun makeRoot(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(28))
            setBackgroundColor(bg)
        }

    private fun makeText(
        value: String,
        size: Float,
        color: Int = white,
        bold: Boolean = false
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun space(parent: LinearLayout, height: Int) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height)))
    }

    private fun makeButton(value: String) =
        makeText(value, 16f, Color.rgb(5, 25, 25), true).apply {
            setPadding(dp(18), dp(15), dp(18), dp(15))
            background = rounded(accent, 30)
        }

    // PROFİL KAYIT / YÜKLEME

    private fun saveProfile() {
        getSharedPreferences("ciran_prefs", MODE_PRIVATE).edit().apply {
            putString("nickname", savedNickname)
            putString("bio", savedBio)
            putString("gender", savedGender)
            putString("language", selectedLanguage)
            putString("photo", selectedPhoto?.toString())
            apply()
        }
    }

    private fun loadProfile() {
        val prefs = getSharedPreferences("ciran_prefs", MODE_PRIVATE)
        savedNickname = prefs.getString("nickname", "") ?: ""
        savedBio = prefs.getString("bio", "") ?: ""
        savedGender = prefs.getString("gender", "") ?: ""
        selectedLanguage = prefs.getString("language", "ku") ?: "ku"
        selectedPhoto = prefs.getString("photo", null)?.let { Uri.parse(it) }
    }

    // GERİ BUTONU

    private fun addBackButton(
        parent: LinearLayout,
        onClick: () -> Unit
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }

        val back = makeText(backButtonText(), 20f, accent, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(10), dp(22), dp(10))
            background = rounded(panel, 14)
        }

        row.addView(
            back,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(52)
            )
        )

        parent.addView(
            row,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(60)
            )
        )

        back.setOnClickListener { onClick() }
    }

    private fun backButtonText() = when (selectedLanguage) {
        "ku" -> "VEGERE"
        "en" -> "BACK"
        "ar" -> "رجوع"
        else -> "GERİ"
    }

    // WI-FI DIRECT

    private fun initializeWifiDirect() {
        try {
            wifiP2pManager =
                getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager

            wifiP2pChannel = wifiP2pManager?.initialize(
                this,
                mainLooper,
                null
            )
        } catch (e: Exception) {
            wifiP2pManager = null
            wifiP2pChannel = null
            nearbyStatusView?.text =
                "Wi-Fi Direct başlatılamadı: ${e.message ?: "Bilinmeyen hata"}"
        }
    }

    private fun hasWifiPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            checkSelfPermission(
                Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            checkSelfPermission(
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestWifiPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            Manifest.permission.ACCESS_FINE_LOCATION
        }

        requestPermissions(arrayOf(permission), wifiPermissionRequest)
    }

    private fun startWifiDirectDiscovery() {
        registerWifiReceiver()
        ciranUsers.clear()

        nearbyStatusView?.text = "Yakındaki cihazlar aranıyor..."

        if (!hasWifiPermission()) {
            nearbyStatusView?.text = "Wi-Fi izni bekleniyor..."
            requestWifiPermission()
            return
        }

        if (wifiP2pManager == null || wifiP2pChannel == null) {
            initializeWifiDirect()
        }

        val manager = wifiP2pManager ?: return
        val channel = wifiP2pChannel ?: return

        if (wifiDiscoveryRunning) {
            nearbyStatusView?.text = "Tarama zaten devam ediyor..."
            return
        }

        publishCiranService()
        discoverCiranServices()

        try {
            manager.discoverPeers(
                channel,
                object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        wifiDiscoveryRunning = true
                        nearbyStatusView?.text =
                            "Tarama başlatıldı. Cihazlar aranıyor..."
                    }

                    override fun onFailure(reason: Int) {
                        wifiDiscoveryRunning = false
                        nearbyStatusView?.text =
                            "Tarama başlatılamadı. Tekrar deneyin."
                    }
                }
            )
        } catch (_: SecurityException) {
            wifiDiscoveryRunning = false
            nearbyStatusView?.text = "Wi-Fi izni gerekli."
        }
    }

    private fun publishCiranService() {
        if (!hasWifiPermission()) return

        val manager = wifiP2pManager ?: return
        val channel = wifiP2pChannel ?: return

        try {
            val serviceInfo = WifiP2pDnsSdServiceInfo.newInstance(
                "CIRAN",
                CIRAN_SERVICE_TYPE,
                mapOf(
                    "app" to "ciran",
                    "version" to "1",
                    "nickname" to savedNickname,
                    "gender" to savedGender
                )
            )

            manager.addLocalService(
                channel,
                serviceInfo,
                object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        nearbyStatusView?.text = "CÎRAN tanıtımı yayınlanıyor."
                    }

                    override fun onFailure(reason: Int) {
                        nearbyStatusView?.text = "CÎRAN tanıtımı başlatılamadı."
                    }
                }
            )
        } catch (e: SecurityException) {
            nearbyStatusView?.text = "Wi-Fi izni gerekli."
        } catch (e: Exception) {
            nearbyStatusView?.text =
                "CÎRAN tanıtımı başlatılamadı: ${e.message ?: "Bilinmeyen hata"}"
        }
    }

    private fun discoverCiranServices() {
        if (!hasWifiPermission()) return

        val manager = wifiP2pManager ?: return
        val channel = wifiP2pChannel ?: return

        try {
            manager.setDnsSdResponseListeners(
                channel,
                { instanceName, registrationType, device ->
                    if (instanceName == "CIRAN") {
                        if (!ciranUsers.containsKey(device.deviceAddress)) {
                            ciranUsers[device.deviceAddress] =
                                Pair("CÎRAN kullanıcısı", "")
                        }
                    }
                },
                { fullDomain, txtRecord, device ->
                    if (txtRecord["app"] == "ciran") {
                        val nickname = txtRecord["nickname"] ?: "CÎRAN kullanıcısı"
                        val gender = txtRecord["gender"] ?: ""
                        ciranUsers[device.deviceAddress] = Pair(nickname, gender)
                        runOnUiThread {
                            requestWifiPeers()
                            nearbyStatusView?.text =
                                "CÎRAN kullanıcıları:\n" +
                                ciranUsers.values.joinToString("\n") { "${it.first} - ${it.second}" }
                        }
                    }
                }
            )

            val serviceRequest =
                WifiP2pDnsSdServiceRequest.newInstance()

            ciranServiceRequest = serviceRequest

            manager.addServiceRequest(
                channel,
                serviceRequest,
                object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        manager.discoverServices(
                            channel,
                            object : WifiP2pManager.ActionListener {
                                override fun onSuccess() {
                                    nearbyStatusView?.text =
                                        "CÎRAN kullanıcıları aranıyor..."
                                }

                                override fun onFailure(reason: Int) {
                                    nearbyStatusView?.text =
                                        "CÎRAN araması başlatılamadı."
                                }
                            }
                        )
                    }

                    override fun onFailure(reason: Int) {
                        nearbyStatusView?.text =
                            "CÎRAN servis isteği eklenemedi."
                    }
                }
            )
        } catch (e: SecurityException) {
            nearbyStatusView?.text = "Wi-Fi izni gerekli."
        } catch (e: Exception) {
            nearbyStatusView?.text =
                "CÎRAN araması başlatılamadı: ${e.message ?: "Bilinmeyen hata"}"
        }
    }

    private fun connectToCiranUser(deviceAddress: String, nickname: String) {
        if (!hasWifiPermission()) {
            requestWifiPermission()
            return
        }

        val manager = wifiP2pManager ?: return
        val channel = wifiP2pChannel ?: return

        selectedChatNickname = nickname
        chatPeerAddress = deviceAddress
        chatPeerNickname = nickname
        chatPeerGender = ciranUsers[deviceAddress]?.second.orEmpty()
        reconnectAttempts = 0

        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            groupOwnerIntent = 15
        }

        manager.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                nearbyStatusView?.text = "$nickname kişisine bağlanılıyor..."
                chatStatusView?.text = "Bağlanılıyor..."
            }

            override fun onFailure(reason: Int) {
                val reasonText = when (reason) {
                    WifiP2pManager.BUSY -> "Cihaz meşgul"
                    WifiP2pManager.ERROR -> "Bilinmeyen hata"
                    WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct desteklenmiyor"
                    else -> "Hata: $reason"
                }
                nearbyStatusView?.text =
                    "$nickname kişisine bağlanılamadı: $reasonText"
                chatStatusView?.text = "Bağlantı kurulamadı"
                scheduleChatReconnect()
            }
        })
    }

    private fun scheduleChatReconnect() {
        if (currentScreen != "chat" || chatPeerAddress.isBlank()) return
        reconnectRunnable?.let(reconnectHandler::removeCallbacks)

        reconnectAttempts = (reconnectAttempts + 1).coerceAtMost(12)
        val delay = (minOf(reconnectAttempts, 6) * 1000L)

        chatStatusView?.text = "Bağlantı kesildi · yeniden bağlanılıyor..."
        reconnectRunnable = Runnable {
            if (
                currentScreen != "chat" ||
                isChatConnected ||
                chatPeerAddress.isBlank()
            ) return@Runnable

            val manager = wifiP2pManager ?: run {
                initializeWifiDirect()
                wifiP2pManager
            } ?: return@Runnable
            val channel = wifiP2pChannel ?: run {
                initializeWifiDirect()
                wifiP2pChannel
            } ?: return@Runnable

            if (!hasWifiPermission()) {
                requestWifiPermission()
                return@Runnable
            }

            val config = WifiP2pConfig().apply {
                deviceAddress = chatPeerAddress
                groupOwnerIntent = 15
            }

            try {
                manager.connect(
                    channel,
                    config,
                    object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            chatStatusView?.text = "Bağlanılıyor..."
                        }

                        override fun onFailure(reason: Int) {
                            chatStatusView?.text =
                                "Bağlantı kesildi · yeniden bağlanılıyor..."
                            scheduleChatReconnect()
                        }
                    }
                )
            } catch (_: Exception) {
                scheduleChatReconnect()
            }
        }

        reconnectHandler.postDelayed(reconnectRunnable!!, delay)
    }

    private fun cancelChatReconnect() {
        reconnectRunnable?.let(reconnectHandler::removeCallbacks)
        reconnectRunnable = null
        reconnectAttempts = 0
    }

    private fun startChatSocket(info: WifiP2pInfo) {
        if (isChatConnected || chatSocketStartInProgress) return
        chatSocketStartInProgress = true

        Thread {
            try {
                if (info.isGroupOwner) {
                    val server = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(8988))
                        soTimeout = 30000
                    }
                    chatServerSocket = server
                    chatSocket = server.accept()
                } else {
                    val groupOwnerAddress =
                        info.groupOwnerAddress
                            ?.hostAddress
                            ?.takeIf { it.isNotBlank() }

                    if (groupOwnerAddress == null) {
                        throw java.io.IOException("Grup sahibi adresi bulunamadı")
                    }

                    val clientSocket = Socket()
                    clientSocket.connect(
                        InetSocketAddress(groupOwnerAddress, 8988),
                        10000
                    )
                    clientSocket.soTimeout = 30000
                    chatSocket = clientSocket
                }

                val socket = chatSocket ?: return@Thread

                chatReader = BufferedReader(
                    InputStreamReader(socket.getInputStream())
                )

                chatWriter = PrintWriter(
                    socket.getOutputStream(),
                    true
                )

                isChatConnected = true
                chatSocketStartInProgress = false
                reconnectAttempts = 0
                cancelChatReconnect()

                runOnUiThread {
                    if (currentScreen != "chat") {
                        showChatScreen(
                            chatPeerNickname.ifBlank {
                                selectedChatNickname.ifBlank { "Sohbet" }
                            }
                        )
                    }
                    chatStatusView?.text = "Çevrimiçi"
                }

                while (true) {
                    val message = chatReader?.readLine() ?: break

                    runOnUiThread {
                        addChatMessage(
                            selectedChatNickname,
                            message,
                            false
                        )
                    }
                }

                isChatConnected = false
                if (chatSocketStartInProgress) {
                    chatSocketStartInProgress = false
                }
                runOnUiThread {
                    chatStatusView?.text =
                        "Bağlantı kesildi · yeniden bağlanılıyor..."
                    scheduleChatReconnect()
                }
            } catch (e: Exception) {
                isChatConnected = false
                chatSocketStartInProgress = false
                runOnUiThread {
                    chatStatusView?.text =
                        "Bağlantı kesildi · yeniden bağlanılıyor..."
                    Toast.makeText(
                        this@MainActivity,
                        "Sohbet bağlantısı kurulamadı.",
                        Toast.LENGTH_SHORT
                    ).show()
                    scheduleChatReconnect()
                }
            }
        }.start()
    }

    private fun requestWifiPeers() {
        if (!hasWifiPermission()) return

        val manager = wifiP2pManager ?: return
        val channel = wifiP2pChannel ?: return

        try {
            val users = ciranUsers.entries
                .filter { it.value.first.isNotBlank() }

            if (users.isEmpty()) {
                nearbyStatusView?.text =
                    "Henüz CÎRAN kullanıcısı bulunamadı."
                nearbyAvatarContainer?.removeAllViews()
            } else {
                scanProgressView?.visibility = View.GONE
                scanButtonView?.text = scanPeopleText()
                nearbyStatusView?.text = "Yakındaki CÎRAN kullanıcıları:"
                nearbyAvatarContainer?.removeAllViews()

                users.forEach { entry ->
                    val deviceAddress = entry.key
                    val user = entry.value
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                    }

                    val avatar = ImageView(this).apply {
                        setImageResource(
                            when (user.second) {
                                "female" -> R.drawable.ciran_kadin_avatar
                                "male" -> R.drawable.ciran_erkek_avatar
                                else -> android.R.drawable.sym_def_app_icon
                            }
                        )
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }

                    row.addView(
                        avatar,
                        LinearLayout.LayoutParams(dp(56), dp(56))
                    )

                    val nickname = makeText(user.first, 16f, Color.WHITE)

                    val textParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginStart = dp(12)
                    }

                    row.addView(nickname, textParams)

                    row.setOnClickListener {
                        connectToCiranUser(deviceAddress, user.first)
                    }

                    nearbyAvatarContainer?.addView(row)
                }
            }
        } catch (_: SecurityException) {
            nearbyStatusView?.text = "Wi-Fi izni gerekli."
        }

        wifiDiscoveryRunning = false
    }

    private fun sendChatMessage() {
        val message = chatInput?.text?.toString()?.trim().orEmpty()

        if (message.isEmpty()) return

        val writer = chatWriter
        val socket = chatSocket

        if (!isChatConnected || writer == null || socket == null || socket.isClosed) {
            Toast.makeText(
                this,
                "Sohbet bağlantısı henüz kurulmadı.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        Thread {
            try {
                synchronized(writer) {
                    writer.println(message)
                    writer.flush()
                }

                if (writer.checkError()) {
                    throw java.io.IOException("Mesaj gönderilemedi")
                }

                runOnUiThread {
                    if (currentScreen != "chat") return@runOnUiThread

                    addChatMessage(
                        savedNickname,
                        message,
                        true
                    )

                    chatInput?.text?.clear()
                    hideKeyboard()
                }
            } catch (_: Exception) {
                isChatConnected = false
                runOnUiThread {
                    if (currentScreen == "chat") {
                        Toast.makeText(
                            this@MainActivity,
                            "Mesaj gönderilemedi.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }.start()
    }

    private fun hideKeyboard() {
        val view = currentFocus ?: chatInput
        val inputManager =
            getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        inputManager?.hideSoftInputFromWindow(
            view?.windowToken,
            0
        )
    }

    private fun addChatMessage(
        sender: String,
        message: String,
        isMine: Boolean
    ) {
        val container = chatMessagesContainer ?: return

        val messageView = TextView(this).apply {
            text = message
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(
                if (isMine) Color.rgb(0, 122, 105)
                else Color.rgb(38, 45, 54),
                16
            )
        }

        val bubbleParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = if (isMine) Gravity.END else Gravity.START
            bottomMargin = dp(6)
            marginStart = if (isMine) dp(48) else dp(8)
            marginEnd = if (isMine) dp(8) else dp(48)
            weight = 0f
        }

        container.addView(messageView, bubbleParams)

        messageView.post {
            val scrollView = container.parent as? ScrollView
            scrollView?.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun registerWifiReceiver() {
        if (wifiReceiverRegistered) return

        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }

        wifiReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        requestWifiPeers()
                    }

                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        if (!hasWifiPermission()) return

                        val manager = wifiP2pManager ?: return
                        val channel = wifiP2pChannel ?: return

                        manager.requestConnectionInfo(channel) { info ->
                            if (info.groupFormed) {
                                startChatSocket(info)
                            } else if (currentScreen == "chat") {
                                isChatConnected = false
                                chatStatusView?.text =
                                    "Bağlantı kesildi · yeniden bağlanılıyor..."
                                scheduleChatReconnect()
                            }
                        }
                    }

                    WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                        val state = intent.getIntExtra(
                            WifiP2pManager.EXTRA_WIFI_STATE,
                            -1
                        )

                        if (
                            state == WifiP2pManager.WIFI_P2P_STATE_ENABLED &&
                            savedNickname.isNotEmpty()
                        ) {
                            wifiDiscoveryRunning = false
                            startWifiDirectDiscovery()
                        }
                    }
                }
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(
                    wifiReceiver,
                    filter,
                    Context.RECEIVER_EXPORTED
                )
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(wifiReceiver, filter)
            }

            wifiReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterWifiReceiver() {
        if (!wifiReceiverRegistered) return

        try {
            unregisterReceiver(wifiReceiver)
        } catch (_: Exception) {
        }

        wifiReceiverRegistered = false
    }

    override fun onResume() {
        super.onResume()
        registerWifiReceiver()
    }

    override fun onPause() {
        unregisterWifiReceiver()
        super.onPause()
    }

    override fun onDestroy() {
        unregisterWifiReceiver()
        cancelChatReconnect()
        chatPeerAddress = ""
        chatPeerNickname = ""

        val manager = wifiP2pManager
        val channel = wifiP2pChannel
        if (manager != null && channel != null) {
            try {
                ciranServiceRequest?.let {
                    manager.removeServiceRequest(channel, it, null)
                }
                manager.clearLocalServices(channel, null)
                manager.clearServiceRequests(channel, null)
                manager.stopPeerDiscovery(channel, null)
                wifiP2pChannel?.close()
            } catch (_: Exception) {
            }
        }

        try { chatReader?.close() } catch (_: Exception) {}
        try { chatWriter?.close() } catch (_: Exception) {}
        try { chatSocket?.close() } catch (_: Exception) {}
        try { chatServerSocket?.close() } catch (_: Exception) {}

        ciranServiceRequest = null
        wifiP2pChannel = null
        wifiP2pManager = null
        chatReader = null
        chatWriter = null
        chatSocket = null
        chatServerSocket = null
        isChatConnected = false

        if (Build.VERSION.SDK_INT >= 33) {
            backCallback?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
            backCallback = null
        }

        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == wifiPermissionRequest) {
            if (
                grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                startWifiDirectDiscovery()
            } else {
                Toast.makeText(
                    this,
                    wifiPermissionErrorText(),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // GERİ TUŞU

    private fun handleBackNavigation() {
        when (currentScreen) {
            "chat" -> {
                cancelChatReconnect()
                showHomeScreen()
            }
            "chats", "profile" -> showHomeScreen()

            "profileForm" -> {
                if (editingProfile) {
                    editingProfile = false
                    showMyProfile()
                } else {
                    showWelcomeScreen()
                }
            }

            "home" -> showWelcomeScreen()

            "welcome" -> {
                Toast.makeText(
                    this,
                    if (selectedLanguage == "en") "You are on the home screen"
                    else if (selectedLanguage == "ar") "أنت في الشاشة الرئيسية"
                    else if (selectedLanguage == "ku") "Tu li ser ekranê sereke yî"
                    else "Ana ekrandasın",
                    Toast.LENGTH_SHORT
                ).show()
            }

            else -> showHomeScreen()
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT < 33) {
            handleBackNavigation()
        }
    }

    // KLAVYE AYARLARINI NORMAL EKRANLARA DÖNDÜR

    private fun restoreNormalWindow() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(true)
        }

        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        )
    }

    // KARŞILAMA EKRANI

    private fun showWelcomeScreen() {
        restoreNormalWindow()
        currentScreen = "welcome"

        val root = makeRoot()
        root.layoutDirection = View.LAYOUT_DIRECTION_LTR

        val scroll = ScrollView(this)
        scroll.setFillViewport(true)

        val content = makeRoot()
        content.layoutDirection = View.LAYOUT_DIRECTION_LTR

        space(content, 55)
        content.addView(makeText("CÎRAN", 42f, accent, true))
        space(content, 12)

        val welcome = makeText("", 23f, white, true)
        content.addView(welcome)
        space(content, 8)

        val slogan = makeText("", 15f, muted)
        content.addView(slogan)
        space(content, 45)

        val choose = makeText("", 17f, white, true)
        content.addView(choose)
        space(content, 20)

        val languages = listOf(
            Triple("Kurmancî", "ku", "kurdish"),
            Triple("English", "en", "🇬🇧"),
            Triple("العربية", "ar", "🇸🇦"),
            Triple("Türkçe", "tr", "🇹🇷")
        )

        val rows = mutableListOf<LinearLayout>()
        val continueButton = makeButton(continueText())

        for ((name, code, flag) in languages) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), dp(13), dp(18), dp(13))
                background = rounded(panel, 14)
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }

            if (flag == "kurdish") {
                row.addView(
                    KurdishFlagView(this),
                    LinearLayout.LayoutParams(dp(35), dp(23))
                )
            } else {
                row.addView(
                    makeText(flag, 23f),
                    LinearLayout.LayoutParams(dp(42), dp(30))
                )
            }

            row.addView(
                makeText(name, 17f, white, true),
                LinearLayout.LayoutParams(0, dp(30), 1f)
            )

            content.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(54)
                ).apply { bottomMargin = dp(11) }
            )

            rows.add(row)

            row.setOnClickListener {
                selectedLanguage = code
                saveProfile()
                updateLanguageRows(rows, languages.map { it.second })
                updateWelcomeTexts(welcome, slogan, choose)
                continueButton.text = continueText()
            }
        }

        space(content, 20)

        content.addView(
            continueButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(54)
            )
        )

        continueButton.setOnClickListener {
            editingProfile = false
            showProfileScreen()
        }

        space(content, 30)
        scroll.addView(content)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)
        updateLanguageRows(rows, languages.map { it.second })
        updateWelcomeTexts(welcome, slogan, choose)
    }

    private fun updateLanguageRows(
        rows: List<LinearLayout>,
        codes: List<String>
    ) {
        for (i in rows.indices) {
            rows[i].background = rounded(
                if (codes[i] == selectedLanguage) Color.rgb(0, 75, 67)
                else panel,
                14
            )
        }
    }

    private fun updateWelcomeTexts(
        welcome: TextView,
        slogan: TextView,
        choose: TextView
    ) {
        when (selectedLanguage) {
            "ku" -> {
                welcome.text = "Bi xêr hatî!"
                slogan.text = "Nêzîkbûn sînor nas nake."
                choose.text = "Zimanê xwe hilbijêre"
            }
            "en" -> {
                welcome.text = "Welcome!"
                slogan.text = "Closeness knows no borders."
                choose.text = "Choose your language"
            }
            "ar" -> {
                welcome.text = "أهلاً وسهلاً بك!"
                slogan.text = "القرب لا يعرف الحدود."
                choose.text = "اختر لغتك"
            }
            else -> {
                welcome.text = "Hoş geldin!"
                slogan.text = "Yakınlık sınır tanımaz."
                choose.text = "Dilini seç"
            }
        }
    }

    private fun continueText() = when (selectedLanguage) {
        "ku" -> "Berdewam bike"
        "en" -> "Continue"
        "ar" -> "متابعة"
        else -> "Devam et"
    }

    // PROFİL OLUŞTURMA VE DÜZENLEME

    private fun showProfileScreen() {
        currentScreen = "profileForm"

        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        }

        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            clipToPadding = false
            layoutDirection = if (selectedLanguage == "ar") {
                View.LAYOUT_DIRECTION_RTL
            } else {
                View.LAYOUT_DIRECTION_LTR
            }
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isSmoothScrollingEnabled = false
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, dp(10), 0, dp(20))
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isFocusable = false
            isFocusableInTouchMode = false
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(18), dp(24), dp(70))
            setBackgroundColor(bg)
            layoutDirection = root.layoutDirection
        }

        addBackButton(content) {
            if (editingProfile) {
                editingProfile = false
                showMyProfile()
            } else {
                showWelcomeScreen()
            }
        }

        space(content, 8)
        content.addView(makeText("CÎRAN", 34f, accent, true))
        space(content, 25)
        content.addView(makeText(profileTitle(), 23f, white, true))
        space(content, 28)

        photoView = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_camera)
            setColorFilter(accent)
            background = rounded(Color.rgb(35, 45, 54), 60)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
        }

        if (selectedPhoto != null) {
            photoView.setImageURI(selectedPhoto)
            photoView.clearColorFilter()
        }

        val photoFrame = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }

        photoFrame.addView(
            photoView,
            FrameLayout.LayoutParams(
                dp(112),
                dp(112)
            )
        )

        val genderBadge = GenderAvatarView(
            this,
            savedGender.ifEmpty { "none" }
        )

        photoFrame.addView(
            genderBadge,
            FrameLayout.LayoutParams(
                dp(36),
                dp(36),
                Gravity.TOP or Gravity.RIGHT
            )
        )

        content.addView(
            photoFrame,
            LinearLayout.LayoutParams(dp(112), dp(112))
        )

        space(content, 12)

        val photoButton = makeText(photoButtonText(), 15f, accent, true)
        content.addView(photoButton)
        photoButton.setOnClickListener { openGallery() }
        photoView.setOnClickListener { openGallery() }

        space(content, 30)

        val nicknameLabel = makeText(nicknameLabelText(), 16f, white, true)
        nicknameLabel.gravity = Gravity.START

        content.addView(
            nicknameLabel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(30)
            )
        )

        space(content, 8)

        nicknameInput = EditText(this).apply {
            hint = nicknameHint()
            textSize = 16f
            setTextColor(white)
            setHintTextColor(muted)
            setSingleLine(true)
            setPadding(dp(15), dp(12), dp(15), dp(12))
            background = rounded(panel, 12)
            isFocusable = true
            isFocusableInTouchMode = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
        }

        if (editingProfile) {
            nicknameInput.setText(savedNickname)
        }

        content.addView(
            nicknameInput,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(54)
            )
        )

        val genderLabel = makeText(
            when (selectedLanguage) {
                "ku" -> "Zayend"
                "en" -> "Gender"
                "ar" -> "الجنس"
                else -> "Cinsiyet"
            },
            16f,
            white,
            true
        )

        genderLabel.gravity = Gravity.START
        content.addView(genderLabel)

        space(content, 8)

        var selectedGender = savedGender

        val genderGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }

        val genderOptions = listOf(
            "male" to when (selectedLanguage) {
                "ku" -> "Mêr"
                "en" -> "Male"
                "ar" -> "ذكر"
                else -> "Erkek"
            },
            "female" to when (selectedLanguage) {
                "ku" -> "Jin"
                "en" -> "Female"
                "ar" -> "أنثى"
                else -> "Kadın"
            },
            "none" to when (selectedLanguage) {
                "ku" -> "Na dixwazim bibêjim"
                "en" -> "Prefer not to say"
                "ar" -> "أفضل عدم الإفصاح"
                else -> "Belirtmek istemiyorum"
            }
        )

        genderOptions.forEach { option ->
            val radio = RadioButton(this).apply {
                id = View.generateViewId()
                text = option.second
                tag = option.first
                setTextColor(white)
                textSize = 15f
            }

            genderGroup.addView(radio)

            if (savedGender == option.first) {
                genderGroup.check(radio.id)
            }
        }

        genderGroup.setOnCheckedChangeListener { group, checkedId ->
            val selected = group.findViewById<RadioButton>(checkedId)
            selectedGender = selected?.tag?.toString() ?: ""
            genderBadge.setGender(selectedGender)
        }

        content.addView(genderGroup)
        space(content, 22)

        val bioLabel = makeText(bioLabelText(), 16f, white, true)
        bioLabel.gravity = Gravity.START

        content.addView(
            bioLabel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(30)
            )
        )

        space(content, 8)

        bioInput = EditText(this).apply {
            hint = bioHint()
            textSize = 15f
            setTextColor(white)
            setHintTextColor(muted)
            gravity = Gravity.TOP or Gravity.START
            minLines = 3
            maxLines = 4
            setPadding(dp(15), dp(12), dp(15), dp(12))
            background = rounded(panel, 12)
            isFocusable = true
            isFocusableInTouchMode = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }

        if (editingProfile) {
            bioInput.setText(savedBio)
        }

        content.addView(
            bioInput,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(110)
            )
        )

        fun moveInputIntoView(input: View) {
            if (!input.hasFocus()) return

            scroll.post {
                if (!input.hasFocus()) return@post
                if (scroll.height <= 0 || input.height <= 0) return@post

                val rect = Rect(
                    0,
                    0,
                    input.width,
                    input.height
                )

                scroll.offsetDescendantRectToMyCoords(input, rect)

                val visibleTop = scroll.scrollY + scroll.paddingTop
                val visibleBottom =
                    scroll.scrollY + scroll.height - scroll.paddingBottom

                var targetY = scroll.scrollY

                if (rect.bottom > visibleBottom) {
                    targetY += rect.bottom - visibleBottom + dp(24)
                } else if (rect.top < visibleTop) {
                    targetY -= visibleTop - rect.top + dp(12)
                }

                if (targetY != scroll.scrollY) {
                    scroll.scrollTo(0, maxOf(0, targetY))
                }
            }
        }

        nicknameInput.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus) {
                view.postDelayed({
                    moveInputIntoView(view)
                }, 250)
            }
        }

        bioInput.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus) {
                view.postDelayed({
                    moveInputIntoView(view)
                }, 250)
            }
        }

        nicknameInput.setOnClickListener {
            nicknameInput.postDelayed({
                moveInputIntoView(nicknameInput)
            }, 200)
        }

        bioInput.setOnClickListener {
            bioInput.postDelayed({
                moveInputIntoView(bioInput)
            }, 200)
        }

        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->

                val systemBars = insets.getInsets(
                    WindowInsets.Type.systemBars()
                )

                val imeInsets = insets.getInsets(
                    WindowInsets.Type.ime()
                )

                val imeVisible = insets.isVisible(
                    WindowInsets.Type.ime()
                )

                val bottomInset = if (imeVisible) {
                    maxOf(imeInsets.bottom, systemBars.bottom)
                } else {
                    systemBars.bottom
                }

                view.setPadding(
                    systemBars.left,
                    systemBars.top,
                    systemBars.right,
                    bottomInset
                )

                if (imeVisible) {
                    scroll.postDelayed({
                        val focused = currentFocus

                        if (
                            focused === nicknameInput ||
                            focused === bioInput
                        ) {
                            focused?.let {
                                moveInputIntoView(it)
                            }
                        }
                    }, 180)
                }

                insets
            }
        }

        space(content, 30)

        val createButton = makeButton(
            if (editingProfile) saveProfileText()
            else createButtonText()
        )

        content.addView(
            createButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(54)
            )
        )

        createButton.setOnClickListener {
            val nickname = nicknameInput.text.toString().trim()

            if (nickname.isEmpty()) {
                nicknameInput.error = emptyNicknameError()
                nicknameInput.requestFocus()
                moveInputIntoView(nicknameInput)
            } else {
                savedNickname = nickname
                savedBio = bioInput.text.toString().trim()
                savedGender = selectedGender
                editingProfile = false
                saveProfile()

                if (hasWifiPermission()) {
                    startWifiDirectDiscovery()
                } else {
                    requestWifiPermission()
                }

                showHomeScreen()
            }
        }

        space(content, 25)

        scroll.addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)

        if (Build.VERSION.SDK_INT >= 30) {
            root.requestApplyInsets()
        }
    }

    // ANA EKRAN

    private fun showHomeScreen() {
        restoreNormalWindow()
        currentScreen = "home"
        currentTab = "nearby"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            layoutDirection = if (selectedLanguage == "ar") {
                View.LAYOUT_DIRECTION_RTL
            } else {
                View.LAYOUT_DIRECTION_LTR
            }
        }

        val scroll = ScrollView(this)
        scroll.setFillViewport(true)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(20))
            setBackgroundColor(bg)
        }

        addBackButton(content) {
            showWelcomeScreen()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val logo = makeText("CÎRAN", 29f, accent, true)
        logo.gravity = Gravity.START

        header.addView(
            logo,
            LinearLayout.LayoutParams(0, dp(45), 1f)
        )

        header.addView(makeText("●", 17f, accent, true))

        content.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            )
        )

        space(content, 15)

        val greeting = makeText(homeGreeting(), 22f, white, true)
        greeting.gravity = Gravity.START
        content.addView(greeting)

        space(content, 7)

        val subtitle = makeText(homeSubtitle(), 14f, muted)
        subtitle.gravity = Gravity.START
        content.addView(subtitle)

        space(content, 28)

        val scanButton = makeButton(scanPeopleText())
        scanButtonView = scanButton

        content.addView(
            scanButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(58)
            )
        )

        scanProgressView = ProgressBar(this).apply {
            isIndeterminate = true
            visibility = View.GONE
        }

        content.addView(
            scanProgressView,
            LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                gravity = Gravity.CENTER
            }
        )

        space(content, 12)

        nearbyStatusView = makeText(
            "Henüz tarama yapılmadı.",
            14f,
            muted
        )

        nearbyAvatarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        content.addView(
            nearbyStatusView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )

        scanButton.setOnClickListener {
            scanProgressView?.visibility = View.VISIBLE
            scanButton.text = "Taranıyor..."
            startWifiDirectDiscovery()
        }

        space(content, 30)

        val sectionTitle = makeText(nearbyTitle(), 19f, white, true)
        sectionTitle.gravity = Gravity.START
        content.addView(sectionTitle)

        space(content, 14)
        content.addView(nearbyAvatarContainer)

        space(content, 20)
        scroll.addView(content)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(9), dp(5), dp(9))
            setBackgroundColor(Color.rgb(22, 28, 36))
        }

        addTab(bottomBar, "chats", chatsTabText())
        addTab(bottomBar, "nearby", nearbyTabText())
        addTab(bottomBar, "profile", profileTabText())

        root.addView(
            bottomBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(68)
            )
        )

        setContentView(root)
    }

    // ALT MENÜ

    private fun addTab(
        bar: LinearLayout,
        tab: String,
        label: String
    ) {
        val active = currentTab == tab

        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(3), dp(5), dp(3))
        }

        val symbol = when (tab) {
            "chats" -> "✉"
            "nearby" -> "⌖"
            else -> "●"
        }

        item.addView(
            makeText(
                symbol,
                21f,
                if (active) accent else muted,
                true
            )
        )

        item.addView(
            makeText(
                label,
                11f,
                if (active) accent else muted,
                active
            )
        )

        bar.addView(
            item,
            LinearLayout.LayoutParams(0, dp(50), 1f)
        )

        item.setOnClickListener {
            when (tab) {
                "nearby" -> showHomeScreen()
                "profile" -> showMyProfile()
                "chats" -> showChatsScreen()
            }
        }
    }

    // PROFİL

    private fun showMyProfile() {
        restoreNormalWindow()
        currentScreen = "profile"
        currentTab = "profile"

        val root = makeRoot()
        root.setPadding(dp(22), dp(25), dp(22), dp(10))

        addBackButton(root) {
            showHomeScreen()
        }

        space(root, 10)

        val title = makeText(profileTabText(), 24f, white, true)
        title.gravity = Gravity.START
        root.addView(title)

        space(root, 30)

        val avatarFrame = FrameLayout(this)

        if (selectedPhoto != null) {
            val avatar = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                background = rounded(panel, 60)
                setImageURI(selectedPhoto)
            }

            avatarFrame.addView(
                avatar,
                FrameLayout.LayoutParams(
                    dp(115),
                    dp(115)
                )
            )

            val genderBadge = GenderAvatarView(
                this,
                savedGender.ifEmpty { "none" }
            )

            avatarFrame.addView(
                genderBadge,
                FrameLayout.LayoutParams(
                    dp(36),
                    dp(36),
                    Gravity.TOP or Gravity.RIGHT
                )
            )
        } else {
            avatarFrame.addView(
                GenderAvatarView(
                    this,
                    savedGender.ifEmpty { "none" }
                ),
                FrameLayout.LayoutParams(
                    dp(115),
                    dp(115)
                )
            )
        }

        root.addView(
            avatarFrame,
            LinearLayout.LayoutParams(dp(115), dp(115))
        )

        space(root, 18)
        root.addView(makeText(savedNickname, 23f, white, true))
        space(root, 10)

        root.addView(
            makeText(
                if (savedBio.isEmpty()) emptyBioText() else savedBio,
                15f,
                muted
            )
        )

        space(root, 25)

        val editButton = makeButton(editProfileText())

        root.addView(
            editButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(54)
            )
        )

        editButton.setOnClickListener {
            editingProfile = true
            showProfileScreen()
        }

        setContentView(root)
    }

    // SOHBETLER

    private fun showChatScreen(nickname: String) {
        restoreNormalWindow()
        currentScreen = "chat"

        val root = makeRoot().apply {
            setPadding(0, dp(28), 0, 0)
            setBackgroundColor(Color.rgb(18, 23, 27))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(12), dp(8))
            setBackgroundColor(Color.rgb(28, 35, 44))
        }

        val back = makeText("‹", 32f, accent, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(2), dp(12), dp(2))
            setOnClickListener {
                cancelChatReconnect()
                showHomeScreen()
            }
        }
        header.addView(back)

        val avatar = ImageView(this).apply {
            setImageResource(
                when (chatPeerGender) {
                    "female" -> R.drawable.ciran_kadin_avatar
                    "male" -> R.drawable.ciran_erkek_avatar
                    else -> android.R.drawable.sym_def_app_icon
                }
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(panel, 28)
            clipToOutline = true
        }
        header.addView(
            avatar,
            LinearLayout.LayoutParams(dp(48), dp(48))
        )

        val peerText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        peerText.addView(makeText(nickname, 18f, white, true).apply {
            gravity = Gravity.START
        })
        chatStatusView = makeText(
            if (isChatConnected) "Çevrimiçi" else "Bağlantı kuruluyor...",
            13f,
            muted
        ).apply {
            gravity = Gravity.START
        }
        peerText.addView(chatStatusView)
        header.addView(
            peerText,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )
        root.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            setPadding(dp(4), dp(8), dp(4), dp(8))
            setBackgroundColor(Color.rgb(18, 23, 27))
        }

        chatMessagesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
        }

        scrollView.addView(chatMessagesContainer)

        root.addView(
            scrollView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        space(root, 8)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setBackgroundColor(Color.rgb(28, 35, 44))
        }

        chatInput = EditText(this).apply {
            hint = "Mesaj yaz..."
            setTextColor(Color.WHITE)
            setHintTextColor(muted)
            textSize = 16f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(22).toFloat()
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    sendChatMessage()
                    true
                } else {
                    false
                }
            }
        }

        inputRow.addView(
            chatInput,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        val sendButton = Button(this).apply {
            text = "Gönder"
            setTextColor(Color.rgb(5, 25, 25))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(accent, 22)
            setOnClickListener {
                sendChatMessage()
            }
        }

        inputRow.addView(sendButton)

        root.addView(inputRow)

        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val systemBars = insets.getInsets(
                    WindowInsets.Type.systemBars()
                )
                val ime = insets.getInsets(
                    WindowInsets.Type.ime()
                )
                val imeVisible = insets.isVisible(
                    WindowInsets.Type.ime()
                )
                val bottomInset = if (imeVisible) {
                    ime.bottom
                } else {
                    maxOf(dp(28), systemBars.bottom)
                }

                view.setPadding(
                    0,
                    dp(28),
                    0,
                    bottomInset
                )

                if (imeVisible) {
                    scrollView.postDelayed({
                        scrollView.fullScroll(View.FOCUS_DOWN)
                    }, 120)
                }

                insets
            }
        }

        setContentView(root)
    }

    private fun showChatsScreen() {
        restoreNormalWindow()
        currentScreen = "chats"
        currentTab = "chats"

        val root = makeRoot()

        addBackButton(root) {
            showHomeScreen()
        }

        space(root, 10)

        val title = makeText(chatsTabText(), 25f, white, true)
        title.gravity = Gravity.START
        root.addView(title)

        space(root, 30)
        root.addView(makeText("✉", 45f, accent, true))
        space(root, 15)
        root.addView(makeText(noChatsText(), 18f, white, true))
        space(root, 8)
        root.addView(makeText(noChatsDescription(), 14f, muted))

        setContentView(root)
    }

    // GALERİ

    private fun openGallery() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }

        startActivityForResult(intent, 100)
    }

    @Deprecated("Deprecated for compatibility")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == 100 && resultCode == RESULT_OK) {
            val uri = data?.data

            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }

                selectedPhoto = uri
                saveProfile()

                if (::photoView.isInitialized) {
                    photoView.setImageURI(uri)
                    photoView.clearColorFilter()
                }
            }
        }
    }

    // ÇEVİRİLER

    private fun profileTitle() = when (selectedLanguage) {
        "ku" -> "Profîla xwe ava bike"
        "en" -> "Create your profile"
        "ar" -> "أنشئ ملفك الشخصي"
        else -> "Profilini oluştur"
    }

    private fun photoButtonText() = when (selectedLanguage) {
        "ku" -> "+ Wêne zêde bike"
        "en" -> "+ Add photo"
        "ar" -> "+ أضف صورة"
        else -> "+ Fotoğraf ekle"
    }

    private fun nicknameLabelText() = when (selectedLanguage) {
        "ku" -> "Navê xwe yê bikarhêner"
        "en" -> "Nickname"
        "ar" -> "الاسم المستعار"
        else -> "Takma ad"
    }

    private fun nicknameHint() = when (selectedLanguage) {
        "ku" -> "Navê xwe binivîse"
        "en" -> "Enter your nickname"
        "ar" -> "اكتب اسمك المستعار"
        else -> "Takma adını yaz"
    }

    private fun bioLabelText() = when (selectedLanguage) {
        "ku" -> "Derbarê xwe de"
        "en" -> "About you"
        "ar" -> "نبذة عنك"
        else -> "Kendini tanıt"
    }

    private fun bioHint() = when (selectedLanguage) {
        "ku" -> "Hinekî xwe nas bike..."
        "en" -> "Tell us a little about yourself..."
        "ar" -> "أخبرنا قليلاً عن نفسك..."
        else -> "Kendinden biraz bahset..."
    }

    private fun createButtonText() = when (selectedLanguage) {
        "ku" -> "Profîlê biafirîne"
        "en" -> "Create profile"
        "ar" -> "إنشاء الملف الشخصي"
        else -> "Profil oluştur"
    }

    private fun saveProfileText() = when (selectedLanguage) {
        "ku" -> "Tomar bike"
        "en" -> "Save profile"
        "ar" -> "حفظ الملف"
        else -> "Profili kaydet"
    }

    private fun emptyNicknameError() = when (selectedLanguage) {
        "ku" -> "Ji kerema xwe navê xwe binivîse"
        "en" -> "Please enter a nickname"
        "ar" -> "يرجى كتابة اسم مستعار"
        else -> "Lütfen bir takma ad yaz"
    }

    private fun profileTabText() = when (selectedLanguage) {
        "ku" -> "Profîl"
        "en" -> "Profile"
        "ar" -> "الملف"
        else -> "Profil"
    }

    private fun nearbyTabText() = when (selectedLanguage) {
        "ku" -> "Nêzîk"
        "en" -> "Nearby"
        "ar" -> "بالقرب"
        else -> "Yakındakiler"
    }

    private fun chatsTabText() = when (selectedLanguage) {
        "ku" -> "Peyam"
        "en" -> "Chats"
        "ar" -> "الدردشات"
        else -> "Sohbetler"
    }

    private fun homeGreeting() = when (selectedLanguage) {
        "ku" -> "Silav, $savedNickname!"
        "en" -> "Hello, $savedNickname!"
        "ar" -> "مرحباً، $savedNickname!"
        else -> "Merhaba, $savedNickname!"
    }

    private fun homeSubtitle() = when (selectedLanguage) {
        "ku" -> "Bi mirovan re nêzîk bibin."
        "en" -> "Discover people around you."
        "ar" -> "اكتشف الأشخاص من حولك."
        else -> "Çevrendeki insanları keşfet."
    }

    private fun scanPeopleText() = when (selectedLanguage) {
        "ku" -> "Kesên li derdorê bigere"
        "en" -> "Scan people nearby"
        "ar" -> "ابحث عن الأشخاص القريبين"
        else -> "Etraftaki kişileri Tara"
    }

    private fun nearbyTitle() = when (selectedLanguage) {
        "ku" -> "Kesên nêzîk"
        "en" -> "People nearby"
        "ar" -> "الأشخاص القريبون"
        else -> "Yakındaki kişiler"
    }

    private fun editProfileText() = when (selectedLanguage) {
        "ku" -> "Profîlê biguherîne"
        "en" -> "Edit profile"
        "ar" -> "تعديل الملف الشخصي"
        else -> "Profili düzenle"
    }

    private fun backToNearbyText() = when (selectedLanguage) {
        "ku" -> "Vegere kesên nêzîk"
        "en" -> "Back to nearby"
        "ar" -> "العودة إلى القريبين"
        else -> "Yakındakilere dön"
    }

    private fun emptyBioText() = when (selectedLanguage) {
        "ku" -> "Agahî tune"
        "en" -> "No bio yet"
        "ar" -> "لا توجد نبذة بعد"
        else -> "Henüz biyografi eklenmedi"
    }

    private fun noChatsText() = when (selectedLanguage) {
        "ku" -> "Tu peyam tune"
        "en" -> "No conversations yet"
        "ar" -> "لا توجد محادثات بعد"
        else -> "Henüz sohbetin yok"
    }

    private fun noChatsDescription() = when (selectedLanguage) {
        "ku" -> "Dema ku bi kesekî re biaxivî, dê li vir xuya bibe."
        "en" -> "Your conversations will appear here."
        "ar" -> "ستظهر محادثاتك هنا."
        else -> "Konuşmaların burada görünecek."
    }

    private fun galleryTitle() = when (selectedLanguage) {
        "ku" -> "Wêneyek hilbijêre"
        "en" -> "Choose a photo"
        "ar" -> "اختر صورة"
        else -> "Fotoğraf seç"
    }

    private fun wifiPermissionErrorText() = when (selectedLanguage) {
        "ku" -> "Destûra Wi-Fi nehat dayîn."
        "en" -> "Wi-Fi permission was not granted."
        "ar" -> "لم يتم منح إذن الواي فاي."
        else -> "Wi-Fi izni verilmedi."
    }

    private fun noNearbyText() = when (selectedLanguage) {
        "ku" -> "Hê kesek nehat dîtin."
        "en" -> "No one found yet."
        "ar" -> "لم يتم العثور على أحد بعد."
        else -> "Henüz kimse bulunamadı"
    }

    // CÎRAN MODERN CİNSİYET AVATARI

    private class GenderAvatarView(
        context: Context,
        private var gender: String
    ) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun setGender(value: String) {
            gender = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            val cx = width / 2f
            val cy = height / 2f
            val r = minOf(width, height) / 2f

            val female = gender == "female"
            val neutral = gender.isEmpty() || gender == "none"

            paint.color = when {
                female -> Color.rgb(145, 75, 210)
                neutral -> Color.rgb(120, 130, 145)
                else -> Color.rgb(0, 155, 210)
            }

            canvas.drawCircle(cx, cy, r, paint)

            paint.color = Color.WHITE
            canvas.drawCircle(cx, cy - r * 0.18f, r * 0.25f, paint)

            paint.color = when {
                female -> Color.rgb(75, 35, 100)
                neutral -> Color.rgb(70, 75, 85)
                else -> Color.rgb(25, 45, 65)
            }

            canvas.drawOval(
                cx - r * 0.42f,
                cy + r * 0.12f,
                cx + r * 0.42f,
                cy + r * 0.85f,
                paint
            )

            if (!female && !neutral) {
                paint.color = Color.rgb(35, 25, 20)
                canvas.drawOval(
                    cx - r * 0.22f,
                    cy - r * 0.08f,
                    cx + r * 0.22f,
                    cy + r * 0.08f,
                    paint
                )
            }
        }
    }

    // KÜRT BAYRAĞI

    private class KurdishFlagView(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            if (width <= 0 || height <= 0) return

            val h = height.toFloat() / 3f

            paint.color = Color.rgb(0, 150, 70)
            canvas.drawRect(0f, 0f, width.toFloat(), h, paint)

            paint.color = Color.rgb(220, 30, 45)
            canvas.drawRect(0f, h, width.toFloat(), h * 2f, paint)

            paint.color = Color.rgb(250, 210, 0)
            canvas.drawRect(
                0f,
                h * 2f,
                width.toFloat(),
                height.toFloat(),
                paint
            )

            val cx = width / 2f
            val cy = height / 2f
            val sunR = height * 0.22f

            paint.color = Color.rgb(250, 210, 0)
            canvas.drawCircle(cx, cy, sunR, paint)

            paint.color = Color.rgb(220, 30, 45)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = height * 0.02f
            for (i in 0 until 21) {
                val angle = Math.toRadians(i * 360.0 / 21 - 90)
                val x1 = cx + (sunR * 0.6 * Math.cos(angle)).toFloat()
                val y1 = cy + (sunR * 0.6 * Math.sin(angle)).toFloat()
                val x2 = cx + (sunR * 1.6 * Math.cos(angle)).toFloat()
                val y2 = cy + (sunR * 1.6 * Math.sin(angle)).toFloat()
                canvas.drawLine(x1, y1, x2, y2, paint)
            }
            paint.style = Paint.Style.FILL
        }
    }
}