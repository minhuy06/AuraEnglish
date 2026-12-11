package com.example.auraenglish.admin.helper

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.Window
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.example.auraenglish.R
import com.example.auraenglish.admin.data.ExamSetUiModel
import com.example.auraenglish.databinding.DialogConfirmDeleteBinding
import com.example.auraenglish.databinding.DialogConfirmStopSellingBinding
import com.example.auraenglish.databinding.DialogCreateExamSetBinding
import com.example.auraenglish.databinding.DialogEditExamSetBinding
import com.example.auraenglish.databinding.DialogEditPriceBinding
import com.example.auraenglish.databinding.DialogImportQuestionsJsonBinding

// Dialog CRUD bộ đề admin
class AdminExamDialogs(private val activity: AppCompatActivity) {

    fun showCreateExamSet(
        onCreated: (title: String, isPaid: Boolean, price: Long, examCount: Int, description: String) -> Unit
    ) {
        val binding = DialogCreateExamSetBinding.inflate(LayoutInflater.from(activity))
        val dialog = createDialog(binding.root)
        var paidSelected = true

        fun selectPaid(isPaid: Boolean) {
            paidSelected = isPaid
            binding.optionPaid.isSelected = isPaid
            binding.optionFree.isSelected = !isPaid
            binding.optionPaid.setTextColor(
                activity.getColor(if (isPaid) R.color.admin_primary else R.color.admin_text_muted)
            )
            binding.optionFree.setTextColor(
                activity.getColor(if (!isPaid) R.color.admin_primary else R.color.admin_text_muted)
            )
            binding.priceRow.isVisible = isPaid
        }

        selectPaid(true)
        binding.optionPaid.setOnClickListener { selectPaid(true) }
        binding.optionFree.setOnClickListener { selectPaid(false) }
        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnConfirm.setOnClickListener {
            val name = binding.etExamName.text?.toString()?.trim().orEmpty()
            if (name.isEmpty()) {
                Toast.makeText(activity, R.string.hint_exam_name, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val rawPrice = binding.etPrice.text?.toString()?.trim().orEmpty()
            val price = if (paidSelected) rawPrice.toLongOrNull() ?: 0L else 0L
            if (paidSelected && price <= 0L) {
                Toast.makeText(activity, R.string.hint_price, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val count = binding.etExamCount.text?.toString()?.trim()?.toIntOrNull() ?: 0
            val desc = binding.etDescription.text?.toString()?.trim().orEmpty()
            onCreated(name, paidSelected, price, count, desc)
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showEditPrice(
        item: ExamSetUiModel,
        onSaved: (price: Long, description: String) -> Unit
    ) {
        val binding = DialogEditPriceBinding.inflate(LayoutInflater.from(activity))
        val dialog = createDialog(binding.root)
        binding.tvExamName.text = item.title
        binding.etPrice.setText(if (item.price > 0) item.price.toString() else "")
        binding.etDescription.setText(item.description)
        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnConfirm.setOnClickListener {
            val price = binding.etPrice.text?.toString()?.trim()?.toLongOrNull()
            if (price == null || price < 0L) {
                Toast.makeText(activity, R.string.hint_price, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val desc = binding.etDescription.text?.toString()?.trim().orEmpty()
            onSaved(price, desc)
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showEditExam(
        item: ExamSetUiModel,
        onSaved: (title: String, examCount: Int, description: String) -> Unit
    ) {
        val binding = DialogEditExamSetBinding.inflate(LayoutInflater.from(activity))
        val dialog = createDialog(binding.root)
        binding.etExamName.setText(item.title)
        binding.etExamCount.setText(item.examCount.takeIf { it > 0 }?.toString().orEmpty())
        binding.etDescription.setText(item.description)
        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnConfirm.setOnClickListener {
            val name = binding.etExamName.text?.toString()?.trim().orEmpty()
            if (name.isEmpty()) {
                Toast.makeText(activity, R.string.hint_exam_name, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val count = binding.etExamCount.text?.toString()?.trim()?.toIntOrNull() ?: item.examCount
            val desc = binding.etDescription.text?.toString()?.trim().orEmpty()
            onSaved(name, count, desc)
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showStopSelling(item: ExamSetUiModel, onConfirmed: () -> Unit) {
        val binding = DialogConfirmStopSellingBinding.inflate(LayoutInflater.from(activity))
        val dialog = createDialog(binding.root)
        binding.tvMessage.text = activity.getString(R.string.popup_stop_selling_message, item.title)
        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnConfirm.setOnClickListener {
            onConfirmed()
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showDelete(item: ExamSetUiModel, onConfirmed: () -> Unit) {
        val binding = DialogConfirmDeleteBinding.inflate(LayoutInflater.from(activity))
        val dialog = createDialog(binding.root)
        binding.tvMessage.text = activity.getString(R.string.popup_delete_message, item.title)
        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnConfirm.setOnClickListener {
            onConfirmed()
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showImportQuestionsJson(item: ExamSetUiModel, onImport: (String) -> Unit) {
        val binding = DialogImportQuestionsJsonBinding.inflate(LayoutInflater.from(activity))
        val dialog = createDialog(binding.root)
        binding.tvExamTitle.text = item.title
        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnConfirm.setOnClickListener {
            val raw = binding.etJsonInput.text?.toString()?.trim().orEmpty()
            if (raw.isEmpty()) {
                Toast.makeText(activity, "Vui lòng dán mảng JSON câu hỏi", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            onImport(raw)
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun createDialog(content: android.view.View): Dialog {
        return Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(content)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setLayout(
                (activity.resources.displayMetrics.widthPixels * 0.9f).toInt(),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }
}
