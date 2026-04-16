package com.example.doorlock

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricPrompt
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.*
import java.util.concurrent.Executor

@SuppressLint("MissingPermission")
class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvLockStatus: TextView
    private lateinit var btnUnlock: Button
    private lateinit var btnReconnect: Button

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var bluetoothGatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null

    // ĐIỀN TÊN MẠCH BLE CỦA BẠN VÀO ĐÂY
    private val TARGET_DEVICE_NAME = "HC-05"

    private val SERVICE_UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
    private val CHAR_UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")

    private lateinit var executor: Executor
    private lateinit var biometricPrompt: BiometricPrompt
    private lateinit var promptInfo: BiometricPrompt.PromptInfo

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvLockStatus = findViewById(R.id.tvLockStatus)
        btnUnlock = findViewById(R.id.btnUnlock)
        btnReconnect = findViewById(R.id.btnReconnect)

        // Ban đầu ẩn nút Mở khóa đi
        btnUnlock.visibility = View.GONE

        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        // Gắn sự kiện cho nút kết nối lại
        btnReconnect.setOnClickListener {
            tvStatus.text = "Đang thử kết nối lại..."
            bluetoothGatt?.disconnect()
            bluetoothGatt?.close()
            startBleScan()
        }

        // Khởi tạo Vân tay
        setupBiometricAuth()

        // Ghi đè sự kiện click để gọi vân tay mỗi khi mở khóa
        btnUnlock.setOnClickListener {
            val unlockPrompt = BiometricPrompt(this@MainActivity, executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        super.onAuthenticationSucceeded(result)
                        sendCommand("1") // Chỉ gửi lệnh khi xác thực vân tay thành công
                    }

                    override fun onAuthenticationFailed() {
                        super.onAuthenticationFailed()
                        Toast.makeText(applicationContext, "Vân tay sai", Toast.LENGTH_SHORT).show()
                    }
                })
            unlockPrompt.authenticate(promptInfo)
        }
    }

    private fun setupBiometricAuth() {
        executor = ContextCompat.getMainExecutor(this)

        biometricPrompt = BiometricPrompt(this, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    Toast.makeText(applicationContext, "Lỗi: $errString", Toast.LENGTH_SHORT).show()
                }

                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    btnUnlock.visibility = View.VISIBLE // Vân tay đúng -> Hiện nút Mở Khóa
                    requestBlePermissions() // Bắt đầu quét sóng
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    Toast.makeText(applicationContext, "Vân tay sai", Toast.LENGTH_SHORT).show()
                }
            })

        promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Khóa Thông Minh")
            .setSubtitle("Chạm vân tay để hệ thống quét Bluetooth")
            .setNegativeButtonText("Hủy")
            .build()

        biometricPrompt.authenticate(promptInfo)
    }

    private fun requestBlePermissions() {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        ActivityCompat.requestPermissions(this, permissions.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startBleScan()
        } else {
            tvStatus.text = "Lỗi: Chưa cấp quyền Định vị/Bluetooth"
        }
    }

    private fun startBleScan() {
        tvStatus.text = "Đang quét mạch $TARGET_DEVICE_NAME..."
        val scanner = bluetoothAdapter?.bluetoothLeScanner
        scanner?.startScan(object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val deviceName = result.device.name
                if (deviceName == TARGET_DEVICE_NAME) {
                    scanner.stopScan(this)
                    connectToDevice(result.device)
                }
            }
        })
    }

    private fun connectToDevice(device: BluetoothDevice) {
        tvStatus.text = "Đang ghép nối..."
        bluetoothGatt = device.connectGatt(this, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    runOnUiThread { tvStatus.text = "🟢 Đã kết nối an toàn!" }
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    runOnUiThread { tvStatus.text = "🔴 Mất kết nối! Hãy bấm tải lại." }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    val service = gatt.getService(SERVICE_UUID)
                    writeCharacteristic = service?.getCharacteristic(CHAR_UUID)
                }
            }
        })
    }

    @Suppress("DEPRECATION")
    private fun sendCommand(command: String) {
        if (bluetoothGatt != null && writeCharacteristic != null) {
            val payload = command.toByteArray()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                bluetoothGatt!!.writeCharacteristic(
                    writeCharacteristic!!,
                    payload,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                )
            } else {
                writeCharacteristic!!.value = payload
                bluetoothGatt!!.writeCharacteristic(writeCharacteristic!!)
            }

            // Đồng bộ hiệu ứng chữ với 3 giây tự động khóa của Arduino
            if (command == "1") {
                tvLockStatus.text = "Trạng thái chốt: 🔓 ĐÃ MỞ"
                tvLockStatus.setTextColor(Color.parseColor("#4CAF50")) // Màu xanh lá

                // Đếm ngược 3 giây (3000ms) để nhảy về trạng thái khóa
                Handler(Looper.getMainLooper()).postDelayed({
                    tvLockStatus.text = "Trạng thái chốt: 🔒 ĐÃ KHÓA"
                    tvLockStatus.setTextColor(Color.parseColor("#D32F2F")) // Màu đỏ
                }, 3000)
            }

        } else {
            Toast.makeText(this, "Chưa kết nối phần cứng", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bluetoothGatt?.close()
    }
}