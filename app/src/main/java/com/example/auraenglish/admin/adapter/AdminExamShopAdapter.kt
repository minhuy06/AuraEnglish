package com.example.auraenglish.admin.adapter

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.auraenglish.R
import com.example.auraenglish.admin.data.ExamSetUiModel
import com.example.auraenglish.databinding.ItemExamSetFreeBinding
import com.example.auraenglish.databinding.ItemExamSetPaidBinding

// Adapter hiển thị danh sách bộ đề (trả phí & miễn phí) ở màn Admin
class AdminExamShopAdapter(
    private val onManageQuestions: (ExamSetUiModel) -> Unit,
    private val onEditPrice: (ExamSetUiModel) -> Unit,
    private val onToggleSelling: (ExamSetUiModel) -> Unit,
    private val onEditFreeExam: (ExamSetUiModel) -> Unit,
    private val onDeleteExam: (ExamSetUiModel) -> Unit
) : ListAdapter<ExamSetUiModel, RecyclerView.ViewHolder>(Diff) {

    object Diff : DiffUtil.ItemCallback<ExamSetUiModel>() {
        override fun areItemsTheSame(oldItem: ExamSetUiModel, newItem: ExamSetUiModel): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: ExamSetUiModel, newItem: ExamSetUiModel): Boolean =
            oldItem == newItem
    }

    override fun getItemViewType(position: Int): Int =
        if (getItem(position).isPaid) TYPE_PAID else TYPE_FREE

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_PAID) {
            PaidVH(ItemExamSetPaidBinding.inflate(inflater, parent, false))
        } else {
            FreeVH(ItemExamSetFreeBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        when (holder) {
            is PaidVH -> holder.bind(item)
            is FreeVH -> holder.bind(item)
        }
    }

    inner class PaidVH(
        private val binding: ItemExamSetPaidBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ExamSetUiModel) = with(binding) {
            val ctx = root.context
            tvTitle.text = item.title
            tvMeta.text = item.meta
            tvPrice.text = item.priceLabel

            if (item.isSelling) {
                tvStatus.text = ctx.getString(R.string.admin_status_selling, item.revenueLabel)
                tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.admin_success))
                btnStopSelling.text = ctx.getString(R.string.admin_course_action_hide)
                btnStopSelling.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.admin_danger_soft))
                btnStopSelling.setTextColor(ContextCompat.getColor(ctx, R.color.admin_danger))
            } else {
                tvStatus.text = ctx.getString(R.string.admin_status_stopped)
                tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.admin_text_muted))
                btnStopSelling.text = ctx.getString(R.string.admin_course_action_publish)
                btnStopSelling.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.admin_primary))
                btnStopSelling.setTextColor(ContextCompat.getColor(ctx, R.color.white))
            }

            btnManage.text = if (item.examCount > 0) {
                ctx.getString(R.string.admin_action_manage_exams, item.examCount)
            } else {
                ctx.getString(R.string.admin_action_manage_questions)
            }

            btnManage.setOnClickListener { onManageQuestions(item) }
            btnEditPrice.setOnClickListener { onEditPrice(item) }
            btnStopSelling.setOnClickListener { onToggleSelling(item) }
            btnDeletePaid.setOnClickListener { onDeleteExam(item) }
        }
    }

    inner class FreeVH(
        private val binding: ItemExamSetFreeBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ExamSetUiModel) = with(binding) {
            val ctx = root.context
            tvTitle.text = item.title
            tvMeta.text = item.meta
            if (item.isSelling) {
                tvStatus.text = ctx.getString(
                    R.string.admin_status_attempts,
                    "${item.attemptCount} lượt",
                    "${item.avgScore}/990"
                )
                btnDelete.text = ctx.getString(R.string.admin_course_action_hide)
                btnDelete.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.admin_danger_soft))
                btnDelete.setTextColor(ContextCompat.getColor(ctx, R.color.admin_danger))
            } else {
                tvStatus.text = ctx.getString(R.string.admin_status_stopped)
                btnDelete.text = ctx.getString(R.string.admin_course_action_publish)
                btnDelete.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.admin_primary))
                btnDelete.setTextColor(ContextCompat.getColor(ctx, R.color.white))
            }

            btnQuestions.setOnClickListener { onManageQuestions(item) }
            btnEdit.setOnClickListener { onEditFreeExam(item) }
            btnDelete.setOnClickListener { onToggleSelling(item) }
            btnDeleteTop.setOnClickListener { onDeleteExam(item) }
        }
    }

    companion object {
        private const val TYPE_PAID = 1
        private const val TYPE_FREE = 2
    }
}
