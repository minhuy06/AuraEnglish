package com.example.auraenglish.ranking.ui

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.R
import com.example.auraenglish.databinding.ActivityRankingBinding
import com.example.auraenglish.practice.helper.PracticeNavHelper
import com.example.auraenglish.practice.helper.PracticeTab
import com.example.auraenglish.ranking.adapter.RankingAdapter
import com.example.auraenglish.ranking.data.RankEntry
import com.example.auraenglish.ranking.data.RankPeriod
import com.example.auraenglish.ranking.data.RankingData
import com.example.auraenglish.ranking.helper.RankAvatarHelper
import com.example.auraenglish.ranking.viewmodel.RankUiState
import com.example.auraenglish.ranking.viewmodel.RankingViewModel

class RankingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRankingBinding
    private val viewModel: RankingViewModel by viewModels()
    private lateinit var rankAdapter: RankingAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityRankingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupWindowInsets()
        setupViews()
        setupListeners()
        observeData()
        playEntrance()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun setupViews() {
        rankAdapter = RankingAdapter()
        binding.rankListCard.clipToOutline = true
        binding.rankList.apply {
            layoutManager = LinearLayoutManager(this@RankingActivity)
            adapter = rankAdapter
            setHasFixedSize(true)
            clipToPadding = true
            clipChildren = true
        }
        binding.chipWeek.isVisible = false
        binding.chipYear.isVisible = false
        PracticeNavHelper.bind(this, binding.bottomNavInclude, PracticeTab.RANK)
    }

    private fun setupListeners() {
        val chips = listOf(
            binding.chipDay to RankPeriod.DAY,
            binding.chipMonth to RankPeriod.MONTH
        )
        chips.forEach { (chip, value) ->
            chip.setOnClickListener {
                viewModel.setPeriod(value)
                selectChip(chip, chips.map { it.first })
            }
        }
    }

    private fun observeData() {
        viewModel.uiState.observe(this) { state ->
            bindUi(state)
            selectChipForPeriod(state.period)
            state.error?.let {
                Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bindUi(state: RankUiState) = with(binding) {
        val top = state.podium
        bindPodium(top.getOrNull(0), avatar1, name1, xp1, R.color.rank_medal_gold)
        bindPodium(top.getOrNull(1), avatar2, name2, xp2, R.color.rank_medal_silver)
        bindPodium(top.getOrNull(2), avatar3, name3, xp3, R.color.rank_medal_bronze)

        // Clear empty podium slots
        if (top.getOrNull(0) == null) clearPodium(avatar1, name1, xp1)
        if (top.getOrNull(1) == null) clearPodium(avatar2, name2, xp2)
        if (top.getOrNull(2) == null) clearPodium(avatar3, name3, xp3)

        rankAdapter.submitList(state.listRows)

        val me = state.me
        if (me == null || me.rank <= 0 && me.xp <= 0) {
            tvStickyRank.text = "—"
            tvStickyName.text = me?.name ?: "Bạn"
            if (me != null) {
                RankAvatarHelper.bind(tvStickyAvatar, me, R.color.rank_sticky)
            } else {
                tvStickyAvatar.text = "HV"
                tintAvatar(tvStickyAvatar, android.R.color.white)
            }
            tvStickyXp.text = getString(R.string.rank_xp, "0")
            tvStickyGap.text = getString(R.string.rank_title)
            return@with
        }
        val above = state.aboveMe
        tvStickyRank.text = me.rank.toString()
        RankAvatarHelper.bind(
            tvStickyAvatar,
            me.copy(avatarColorRes = android.R.color.white),
            R.color.rank_sticky
        )
        tvStickyName.text = me.name
        tvStickyXp.text = getString(R.string.rank_xp, RankingData.formatXp(me.xp))
        tvStickyGap.text = if (above != null) {
            getString(
                R.string.rank_gap,
                (above.xp - me.xp).coerceAtLeast(0),
                above.rank
            )
        } else {
            getString(R.string.rank_title)
        }
    }

    private fun clearPodium(avatar: TextView, name: TextView, xp: TextView) {
        RankAvatarHelper.bindOrClear(avatar, null, R.color.rank_avatar_dh)
        name.text = "—"
        xp.text = getString(R.string.rank_xp, "0")
    }

    private fun selectChipForPeriod(period: RankPeriod) {
        val selected = when (period) {
            RankPeriod.DAY -> binding.chipDay
            RankPeriod.MONTH -> binding.chipMonth
        }
        selectChip(selected, listOf(binding.chipDay, binding.chipMonth))
    }

    private fun selectChip(selected: TextView, all: List<TextView>) {
        all.forEach { chip ->
            val active = chip == selected
            chip.setBackgroundResource(
                if (active) R.drawable.bg_practice_chip_active else R.drawable.bg_practice_chip_inactive
            )
            chip.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (active) R.color.white else R.color.practice_primary
                )
            )
            chip.setTypeface(
                null,
                if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
            )
            chip.elevation = if (active) 4f else 0f
        }
    }

    private fun bindPodium(
        entry: RankEntry?,
        avatar: TextView,
        name: TextView,
        xp: TextView,
        medalColorRes: Int
    ) {
        if (entry == null) return
        RankAvatarHelper.bind(avatar, entry, R.color.practice_primary)
        if (entry.avatarUrl.isNullOrBlank()) {
            tintPodiumRing(avatar, entry.avatarColorRes, medalColorRes)
        }
        name.text = entry.name
        xp.text = getString(R.string.rank_xp, RankingData.formatXp(entry.xp))
    }

    private fun tintPodiumRing(view: TextView, fillColorRes: Int, strokeColorRes: Int) {
        val stroke = (3f * resources.displayMetrics.density).toInt().coerceAtLeast(3)
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@RankingActivity, fillColorRes))
            setStroke(stroke, ContextCompat.getColor(this@RankingActivity, strokeColorRes))
        }
    }

    private fun tintAvatar(view: TextView, colorRes: Int) {
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@RankingActivity, colorRes))
        }
    }

    private fun playEntrance() {
        val targets = listOf<View>(binding.podiumRow, binding.rankListCard, binding.stickyRank)
        val animators = targets.mapIndexed { index, view ->
            view.alpha = 0f
            view.translationY = 18f
            AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f),
                    ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, 18f, 0f)
                )
                duration = 220L
                startDelay = index * 70L
                interpolator = DecelerateInterpolator()
            }
        }
        AnimatorSet().apply {
            playTogether(animators)
            start()
        }
    }
}
