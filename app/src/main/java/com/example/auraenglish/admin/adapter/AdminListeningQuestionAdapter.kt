package com.example.auraenglish.admin.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.auraenglish.admin.data.AdminListeningQuestion
import com.example.auraenglish.databinding.ItemAdminListeningQuestionBinding

class AdminListeningQuestionAdapter(
    private val onEdit: (Int, AdminListeningQuestion) -> Unit,
    private val onDelete: (Int, AdminListeningQuestion) -> Unit
) : ListAdapter<AdminListeningQuestion, AdminListeningQuestionAdapter.VH>(Diff) {

    object Diff : DiffUtil.ItemCallback<AdminListeningQuestion>() {
        override fun areItemsTheSame(
            oldItem: AdminListeningQuestion,
            newItem: AdminListeningQuestion
        ): Boolean = oldItem.number == newItem.number

        override fun areContentsTheSame(
            oldItem: AdminListeningQuestion,
            newItem: AdminListeningQuestion
        ): Boolean = oldItem == newItem
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemAdminListeningQuestionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(position, getItem(position))
    }

    inner class VH(
        private val binding: ItemAdminListeningQuestionBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(index: Int, item: AdminListeningQuestion) = with(binding) {
            tvNumber.text = "Câu ${item.number}"
            tvAudio.text = item.audioUrl.ifBlank { "Chưa có audio" }
            tvAnswer.text = item.answerText
            btnEdit.setOnClickListener { onEdit(index, item) }
            btnDelete.setOnClickListener { onDelete(index, item) }
        }
    }
}
