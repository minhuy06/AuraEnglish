package com.example.auraenglish.practice.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.auraenglish.R
import com.example.auraenglish.databinding.ItemPracticeExamBinding
import com.example.auraenglish.practice.data.ExamStatus
import com.example.auraenglish.practice.data.PracticeSubExam

class PracticeSubExamAdapter(
    private val onClick: (PracticeSubExam) -> Unit
) : ListAdapter<PracticeSubExam, PracticeSubExamAdapter.VH>(Diff) {

    object Diff : DiffUtil.ItemCallback<PracticeSubExam>() {
        override fun areItemsTheSame(a: PracticeSubExam, b: PracticeSubExam) =
            a.setId == b.setId && a.subExamId == b.subExamId

        override fun areContentsTheSame(a: PracticeSubExam, b: PracticeSubExam) = a == b
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemPracticeExamBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding, onClick)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    class VH(
        private val binding: ItemPracticeExamBinding,
        private val onClick: (PracticeSubExam) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: PracticeSubExam) = with(binding) {
            tvTitle.text = item.title
            tvMeta.text = item.meta
            val ctx = root.context
            when (item.status) {
                ExamStatus.DONE -> {
                    tvStatus.text = ctx.getString(R.string.practice_status_done, item.score)
                    tvStatus.setBackgroundResource(R.drawable.bg_practice_status_done)
                    tvStatus.setTextColor(ctx.getColor(R.color.practice_chip_done_text))
                    tvEta.text = ""
                }
                ExamStatus.DOING -> {
                    tvStatus.text = ctx.getString(R.string.practice_status_doing, item.answeredCount)
                    tvStatus.setBackgroundResource(R.drawable.bg_practice_status_doing)
                    tvStatus.setTextColor(ctx.getColor(R.color.practice_chip_progress_text))
                    tvEta.text = ""
                }
                else -> {
                    tvStatus.text = ctx.getString(R.string.practice_status_todo)
                    tvStatus.setBackgroundResource(R.drawable.bg_practice_status_todo)
                    tvStatus.setTextColor(ctx.getColor(R.color.practice_text_secondary))
                    tvEta.text = if (item.durationMinutes > 0) "~${item.durationMinutes} phút" else ""
                }
            }
            root.setOnClickListener { onClick(item) }
        }
    }
}
