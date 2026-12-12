package com.example.auraenglish.admin.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.auraenglish.admin.data.AdminListeningExam
import com.example.auraenglish.databinding.ItemAdminListeningExamBinding

class AdminListeningExamAdapter(
    private val onOpen: (AdminListeningExam) -> Unit,
    private val onDelete: (AdminListeningExam) -> Unit
) : ListAdapter<AdminListeningExam, AdminListeningExamAdapter.VH>(Diff) {

    object Diff : DiffUtil.ItemCallback<AdminListeningExam>() {
        override fun areItemsTheSame(oldItem: AdminListeningExam, newItem: AdminListeningExam): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: AdminListeningExam, newItem: AdminListeningExam): Boolean =
            oldItem == newItem
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemAdminListeningExamBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class VH(
        private val binding: ItemAdminListeningExamBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AdminListeningExam) = with(binding) {
            tvTitle.text = item.title
            tvMeta.text = item.meta
            btnOpen.setOnClickListener { onOpen(item) }
            btnDelete.setOnClickListener { onDelete(item) }
            root.setOnClickListener { onOpen(item) }
        }
    }
}
