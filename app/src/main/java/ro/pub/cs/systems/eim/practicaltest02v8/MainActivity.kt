package ro.pub.cs.systems.eim.practicaltest02v8

import android.os.Bundle
import android.app.Activity
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URL


data class CachedResponse(val body: String)

class ServerThread(private val port: Int) : Thread() {

    private var serverSocket: ServerSocket? = null
    private val data = HashMap<String, CachedResponse>()

    override fun run() {
        try {
            serverSocket = ServerSocket(port)
            Log.d("ServerThread", "Server started on port $port")

            while (!isInterrupted) {
                val socket = try {
                    serverSocket?.accept()
                } catch (e: IOException) {
                    break
                }

                if (socket != null) {
                    CommunicationThread(this, socket).start()
                }
            }
        } catch (e: Exception) {
            Log.e("ServerThread", "An exception has occurred: ${e.message}")
        } finally {
            try { serverSocket?.close() } catch (_: Exception) {}
        }
    }

    @Synchronized
    fun setData(key: String, info: CachedResponse) {
        data[key] = info
    }

    @Synchronized
    fun getData(key: String): CachedResponse? = data[key]

    fun stopServer() {
        interrupt()
        try {
            serverSocket?.close()
        } catch (e: IOException) {
            Log.e("ServerThread", "Error closing server socket: ${e.message}")
        }
    }
}


class CommunicationThread(
    private val serverThread: ServerThread,
    private val socket: Socket
) : Thread() {

    override fun run() {
        try {
            Log.d("CommThread", "Connection accepted from ${socket.inetAddress}")

            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val writer = PrintWriter(socket.getOutputStream(), true)

            val urlStr = reader.readLine()?.trim()
            if (urlStr.isNullOrEmpty()) {
                writer.println("ERROR: empty URL")
                socket.close()
                return
            }

            Log.d("CommThread", "URL received: $urlStr")

            // firewall rule
            if (urlStr.contains("bad", ignoreCase = true)) {
                writer.println("URL blocked by firewall")
                socket.close()
                return
            }

            // cache
            val cached = serverThread.getData(urlStr)
            if (cached != null) {
                writer.print(cached.body)
                writer.flush()
                socket.close()
                return
            }

            // fetch HTTP body
            val body = fetchHttpBody(urlStr)

            // cache + send
            serverThread.setData(urlStr, CachedResponse(body))
            writer.print(body)
            writer.flush()

            socket.close()
        } catch (e: Exception) {
            Log.e("CommThread", "Eroare: ${e.message}")
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun fetchHttpBody(urlStr: String): String {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 7000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "EIM-SimpleFirewall/1.0")
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val br = BufferedReader(InputStreamReader(stream))

            val sb = StringBuilder()
            var line: String?
            while (br.readLine().also { line = it } != null) {
                sb.append(line).append("\n")
            }
            sb.toString()
        } catch (e: Exception) {
            "ERROR fetching URL: ${e.message}\n"
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }
}

class ClientThread(
    private val address: String,
    private val port: Int,
    private val input: String,
    private val resultTextView: TextView
) : Thread() {

    override fun run() {
        try {
            val socket = Socket(address, port)

            val writer = PrintWriter(socket.getOutputStream(), true)
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))

            writer.println(input)

            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.append(line).append("\n")
            }

            resultTextView.post { resultTextView.text = sb.toString() }
            socket.close()
        } catch (e: Exception) {
            Log.e("ClientThread", "Eroare: ${e.message}")
            resultTextView.post { resultTextView.text = "ERROR: ${e.message}" }
        }
    }
}

class MainActivity : Activity() {

    private lateinit var serverPort: EditText
    private lateinit var serverButton: Button
    private lateinit var clientAddress: EditText
    private lateinit var clientPort: EditText
    private lateinit var clientInput: EditText // URL
    private lateinit var clientButton: Button
    private lateinit var clientView: TextView

    private var serverThread: ServerThread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_practical_test02v8_main)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        serverPort = findViewById(R.id.serverPort)
        serverButton = findViewById(R.id.serverButton)

        clientAddress = findViewById(R.id.clientAddres)
        clientPort = findViewById(R.id.clientPort)
        clientInput = findViewById(R.id.clientCity)
        clientButton = findViewById(R.id.clientButton)

        clientView = findViewById(R.id.clientView)

        serverButton.setOnClickListener {
            val portStr = serverPort.text.toString().trim()
            if (portStr.isEmpty()) {
                Toast.makeText(this, "Completează câmpul port!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val port = portStr.toInt()
            serverThread?.stopServer()
            serverThread = ServerThread(port).also { it.start() }

            Toast.makeText(this, "Server started on port $port", Toast.LENGTH_SHORT).show()
        }

        clientButton.setOnClickListener {
            val addressStr = clientAddress.text.toString().trim()
            val portStr = clientPort.text.toString().trim()
            val urlStr = clientInput.text.toString().trim()

            if (addressStr.isEmpty() || portStr.isEmpty() || urlStr.isEmpty()) {
                Toast.makeText(this, "Completeaza toate campurile!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val port = portStr.toInt()
            ClientThread(addressStr, port, urlStr, clientView).start()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serverThread?.stopServer()
    }
}
