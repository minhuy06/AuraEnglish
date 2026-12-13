package com.example.auraenglish.admin.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.R
import com.example.auraenglish.admin.adapter.AdminPaymentOrderAdapter
import com.example.auraenglish.dashboard.data.OrderRepository
import com.example.auraenglish.databinding.ActivityAdminPaymentOrdersBinding
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

/** Admin đối soát VietQR: xác nhận đã nhận tiền → mở khóa bộ đề. */
class AdminPaymentOrdersActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminPaymentOrdersBinding
    private lateinit var adapter: AdminPaymentOrderAdapter
    private val orders = OrderRepository()
    private var listener: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAdminPaymentOrdersBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        adapter = AdminPaymentOrderAdapter { order -> confirmOrder(order.id) }
        binding.rvOrders.layoutManager = LinearLayoutManager(this)
        binding.rvOrders.adapter = adapter
        binding.btnBack.setOnClickListener { finish() }

        listener = orders.observeOrdersNeedingReview(
            onUpdate = { list ->
                adapter.submitList(list)
                binding.tvEmpty.isVisible = list.isEmpty()
                binding.rvOrders.isVisible = list.isNotEmpty()
            },
            onError = {
                Toast.makeText(this, it.message ?: "Không tải được đơn", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun confirmOrder(orderId: String) {
        lifecycleScope.launch {
            val result = orders.markOrderPaid(orderId, verifiedBy = "admin")
            result.onSuccess {
                Toast.makeText(
                    this@AdminPaymentOrdersActivity,
                    R.string.admin_payment_confirmed,
                    Toast.LENGTH_SHORT
                ).show()
            }.onFailure {
                Toast.makeText(
                    this@AdminPaymentOrdersActivity,
                    it.message ?: "Xác nhận thất bại",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onDestroy() {
        listener?.remove()
        super.onDestroy()
    }
}
