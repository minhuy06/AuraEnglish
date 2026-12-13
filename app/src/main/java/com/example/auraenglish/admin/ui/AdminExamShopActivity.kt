package com.example.auraenglish.admin.ui

import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.R
import com.example.auraenglish.admin.adapter.AdminExamShopAdapter
import com.example.auraenglish.admin.data.ExamShopFilter
import com.example.auraenglish.admin.helper.AdminExamDialogs
import com.example.auraenglish.admin.helper.AdminNavHelper
import com.example.auraenglish.admin.helper.AdminTab
import com.example.auraenglish.admin.viewmodel.AdminExamShopViewModel
import com.example.auraenglish.databinding.ActivityAdminExamShopBinding

// Admin cửa hàng bộ đề — kết nối Firestore realtime qua AdminExamShopViewModel
class AdminExamShopActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminExamShopBinding
    private lateinit var dialogs: AdminExamDialogs
    private lateinit var adapter: AdminExamShopAdapter
    private val viewModel: AdminExamShopViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAdminExamShopBinding.inflate(layoutInflater)
        setContentView(binding.root)
        dialogs = AdminExamDialogs(this)
        AdminNavHelper.bind(this, binding.bottomNavInclude, AdminTab.EXAMS)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setupRecyclerView()
        setupSearch()
        setupFilters()
        setupActions()
        observeViewModel()
    }

    private fun setupRecyclerView() {
        adapter = AdminExamShopAdapter(
            onManageQuestions = { item ->
                startActivity(
                    android.content.Intent(this, AdminExamDetailActivity::class.java)
                        .putExtra(AdminExamDetailActivity.EXTRA_SET_ID, item.id)
                        .putExtra(AdminExamDetailActivity.EXTRA_SET_TITLE, item.title)
                )
            },
            onEditPrice = { item ->
                dialogs.showEditPrice(item) { price, desc ->
                    viewModel.updatePriceAndInfo(item.id, price, desc)
                }
            },
            onToggleSelling = { item ->
                if (item.isSelling) {
                    dialogs.showStopSelling(item) {
                        viewModel.toggleSellingStatus(item)
                    }
                } else {
                    viewModel.toggleSellingStatus(item)
                }
            },
            onEditFreeExam = { item ->
                dialogs.showEditExam(item) { title, count, desc ->
                    viewModel.updateFreeExam(item.id, title, count, desc)
                }
            },
            onDeleteExam = { item ->
                dialogs.showDelete(item) {
                    viewModel.deleteExamSet(item)
                }
            }
        )
        binding.rvExamSets.apply {
            layoutManager = LinearLayoutManager(this@AdminExamShopActivity)
            adapter = this@AdminExamShopActivity.adapter
        }
    }

    private fun setupSearch() {
        binding.etSearch.doAfterTextChanged { editable ->
            viewModel.setSearchQuery(editable?.toString().orEmpty())
        }
    }

    private fun setupFilters() {
        val chipMap = listOf(
            binding.chipAll to ExamShopFilter.ALL,
            binding.chipShop to ExamShopFilter.SHOP_PAID,
            binding.chipFree to ExamShopFilter.FREE,
            binding.chipSelling to ExamShopFilter.SELLING,
            binding.chipStopped to ExamShopFilter.STOPPED
        )
        chipMap.forEach { (chip, filter) ->
            chip.setOnClickListener {
                viewModel.setFilter(filter)
                selectChip(chip, chipMap.map { it.first })
            }
        }
    }

    private fun selectChip(selected: TextView, all: List<TextView>) {
        all.forEach { chip ->
            val active = chip == selected
            chip.setBackgroundResource(
                if (active) R.drawable.bg_admin_chip_active else R.drawable.bg_admin_chip_inactive
            )
            chip.setTextColor(
                getColor(if (active) R.color.white else R.color.admin_text_muted)
            )
            chip.setTypeface(
                null,
                if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
            )
        }
    }

    private fun setupActions() {
        binding.btnPaymentOrders.setOnClickListener {
            startActivity(
                android.content.Intent(this, AdminPaymentOrdersActivity::class.java)
            )
        }
        binding.btnCreateExamSet.setOnClickListener {
            dialogs.showCreateExamSet { title, isPaid, price, count, desc ->
                viewModel.createExamSet(title, isPaid, price, count, desc)
            }
        }
    }

    private fun observeViewModel() {
        viewModel.uiState.observe(this) { state ->
            if (!state.isAdminAuthorized) {
                Toast.makeText(
                    this,
                    state.errorMessage ?: "Không có quyền Admin",
                    Toast.LENGTH_LONG
                ).show()
                finish()
                return@observe
            }

            binding.chipAll.text = getString(R.string.admin_course_filter_all_fmt, state.totalCount)
            adapter.submitList(state.items)
            binding.tvEmptyState.isVisible = !state.isLoading && state.items.isEmpty()

            state.errorMessage?.let { msg ->
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }

        viewModel.toastEvent.observe(this) { message ->
            if (!message.isNullOrBlank()) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                viewModel.clearToast()
            }
        }
    }
}
