package com.example.auraenglish.admin.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.auraenglish.R
import com.example.auraenglish.dashboard.data.ExamOrder
import com.example.auraenglish.databinding.ItemAdminPaymentOrderBinding

class AdminPaymentOrderAdapter(
    private val onConfirm: (ExamOrder) -> Unit
) : ListAdapter<ExamOrder, AdminPaymentOrderAdapter.VH>(Diff) {

    object Diff : DiffUtil.ItemCallback<ExamOrder>() {
        override fun areItemsTheSame(a: ExamOrder, b: ExamOrder) = a.id == b.id
        override fun areContentsTheSame(a: ExamOrder, b: ExamOrder) = a == b
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemAdminPaymentOrderBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VH(binding, onConfirm)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    class VH(
        private val binding: ItemAdminPaymentOrderBinding,
        private val onConfirm: (ExamOrder) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: ExamOrder) = with(binding) {
            val ctx = root.context
            tvTitle.text = item.examTitle.ifBlank { item.examId }
            tvMeta.text = ctx.getString(
                R.string.admin_payment_meta,
                formatPrice(item.amount),
                item.transferContent,
                item.status.name
            )
            tvUid.text = "UID: ${item.uid}"
            btnConfirm.setOnClickListener { onConfirm(item) }
        }

        private fun formatPrice(amount: Long): String =
            amount.coerceAtLeast(0L).toString().reversed().chunked(3).joinToString(".").reversed()
    }
}
