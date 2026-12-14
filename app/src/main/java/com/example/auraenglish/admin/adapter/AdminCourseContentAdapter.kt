package com.example.auraenglish.admin.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.auraenglish.databinding.ItemAdminCourseContentBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.visibleIf

data class AdminCourseContentRow(
    val id: String,
    val indexLabel: String,
    val title: String,
    val badge: String,
    val subtitle: String
)

class AdminCourseContentAdapter(
    private val onEditClick: (AdminCourseContentRow) -> Unit,
    private val onDeleteClick: (AdminCourseContentRow) -> Unit
) : ListAdapter<AdminCourseContentRow, AdminCourseContentAdapter.ContentViewHolder>(Diff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ContentViewHolder {
        val binding = ItemAdminCourseContentBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ContentViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ContentViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ContentViewHolder(
        private val binding: ItemAdminCourseContentBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AdminCourseContentRow) = with(binding) {
            tvContentIndex.text = item.indexLabel
            tvContentItemTitle.text = item.title
            tvContentBadge.text = item.badge
            tvContentBadge.visibleIf(item.badge.isNotBlank())
            tvContentItemSubtitle.text = item.subtitle

            btnEditContentItem.setOnClickDebounced { onEditClick(item) }
            btnDeleteContentItem.setOnClickDebounced { onDeleteClick(item) }
        }
    }

    private object Diff : DiffUtil.ItemCallback<AdminCourseContentRow>() {
        override fun areItemsTheSame(
            oldItem: AdminCourseContentRow,
            newItem: AdminCourseContentRow
        ): Boolean = oldItem.id == newItem.id

        override fun areContentsTheSame(
            oldItem: AdminCourseContentRow,
            newItem: AdminCourseContentRow
        ): Boolean = oldItem == newItem
    }
}
