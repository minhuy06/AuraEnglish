package com.example.auraenglish.dashboard.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.auraenglish.R
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.dashboard.data.OrderRepository
import com.example.auraenglish.dashboard.data.OrderStatus
import com.example.auraenglish.dashboard.data.VietQrConfig
import com.example.auraenglish.databinding.ActivityDashboardCheckoutBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

// Thanh toán bộ đề qua VietQR — chờ admin/webhook xác minh mới mở khóa
class DashboardCheckoutActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_EXAM_ID = "extra_checkout_exam_id"
        const val EXTRA_EXAM_TITLE = "extra_checkout_exam_title"
        const val EXTRA_AMOUNT = "extra_checkout_amount"
    }

    private lateinit var binding: ActivityDashboardCheckoutBinding
    private val orders = OrderRepository()
    private var orderId: String = ""
    private var orderListener: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityDashboardCheckoutBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val examId = intent.getStringExtra(EXTRA_EXAM_ID).orEmpty()
        val title = intent.getStringExtra(EXTRA_EXAM_TITLE).orEmpty()
        val amount = intent.getLongExtra(EXTRA_AMOUNT, 0L)
        if (examId.isBlank() || amount <= 0L) {
            Toast.makeText(this, "Thiếu thông tin bộ đề", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.tvExamTitle.text = title
        binding.tvAmount.text = getString(R.string.dash_checkout_amount, formatPrice(amount))
        binding.tvBank.text = getString(
            R.string.dash_checkout_bank,
            VietQrConfig.BANK_ID,
            VietQrConfig.ACCOUNT_NO
        )
        binding.btnBack.setOnClickDebounced { finish() }
        binding.btnConfirmPaid.setOnClickDebounced { confirmPaid() }

        createOrder(examId, title, amount)
    }

    private fun createOrder(examId: String, title: String, amount: Long) {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            val result = orders.createPendingOrder(uid, examId, title, amount)
            result.onSuccess { order ->
                orderId = order.id
                binding.tvTransfer.text =
                    getString(R.string.dash_checkout_transfer, order.transferContent)
                Glide.with(this@DashboardCheckoutActivity)
                    .load(order.qrImageUrl)
                    .into(binding.ivQr)
                watchOrder(order.id)
            }.onFailure {
                Toast.makeText(
                    this@DashboardCheckoutActivity,
                    it.message ?: "Không tạo được đơn",
                    Toast.LENGTH_LONG
                ).show()
                finish()
            }
        }
    }

    private fun watchOrder(id: String) {
        orderListener?.remove()
        orderListener = orders.observeOrder(
            orderId = id,
            onUpdate = { order ->
                when (order.status) {
                    OrderStatus.PAID -> {
                        Toast.makeText(
                            this,
                            R.string.dash_checkout_done,
                            Toast.LENGTH_SHORT
                        ).show()
                        finish()
                    }
                    OrderStatus.WAITING_CONFIRM -> {
                        binding.btnConfirmPaid.text = getString(R.string.dash_checkout_waiting_btn)
                        binding.btnConfirmPaid.isEnabled = false
                    }
                    else -> Unit
                }
            },
            onError = { }
        )
    }

    private fun confirmPaid() {
        if (orderId.isBlank()) return
        binding.btnConfirmPaid.isEnabled = false
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            val result = orders.confirmUserPaid(uid, orderId)
            result.onSuccess { order ->
                if (order.status == OrderStatus.PAID) {
                    Toast.makeText(
                        this@DashboardCheckoutActivity,
                        R.string.dash_checkout_done,
                        Toast.LENGTH_SHORT
                    ).show()
                    finish()
                    return@onSuccess
                }
                Toast.makeText(
                    this@DashboardCheckoutActivity,
                    R.string.dash_checkout_waiting,
                    Toast.LENGTH_LONG
                ).show()
                binding.btnConfirmPaid.text = getString(R.string.dash_checkout_waiting_btn)
                binding.btnConfirmPaid.isEnabled = false
            }.onFailure {
                binding.btnConfirmPaid.isEnabled = true
                Toast.makeText(
                    this@DashboardCheckoutActivity,
                    it.message ?: "Xác nhận thất bại",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onDestroy() {
        orderListener?.remove()
        super.onDestroy()
    }

    private fun formatPrice(amount: Long): String =
        amount.coerceAtLeast(0L).toString().reversed().chunked(3).joinToString(".").reversed()
}
