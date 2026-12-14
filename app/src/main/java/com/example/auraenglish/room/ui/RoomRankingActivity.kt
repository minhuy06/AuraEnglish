package com.example.auraenglish.room.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.R
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.dashboard.ui.DashboardHomeActivity
import com.example.auraenglish.databinding.ActivityRoomRankingBinding
import com.example.auraenglish.practice.utils.gone
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast
import com.example.auraenglish.practice.utils.visible
import com.example.auraenglish.practice.utils.visibleIf
import com.example.auraenglish.room.adapter.RoomRankingAdapter
import com.example.auraenglish.room.data.RoomRankEntryUiModel
import com.example.auraenglish.room.viewmodel.RoomViewModel

class RoomRankingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRoomRankingBinding
    private val viewModel: RoomViewModel by viewModels()
    private val rankingAdapter = RoomRankingAdapter()

    private val roomCode: String by lazy {
        intent.getStringExtra(EXTRA_ROOM_CODE).orEmpty().trim().uppercase()
    }
    private val extraXpBonus: Int by lazy {
        intent.getIntExtra(EXTRA_XP_BONUS, -1)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityRoomRankingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (roomCode.isBlank()) {
            finish()
            return
        }

        setupViews()
        observeViewModel()
        setupListeners()

        viewModel.startObservingRanking(roomCode)
    }

    private fun setupViews() = with(binding) {
        val basePadding = resources.getDimensionPixelSize(R.dimen.room_screen_padding)
        ViewCompat.setOnApplyWindowInsetsListener(rootRoomRanking) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                basePadding + bars.left,
                basePadding + bars.top,
                basePadding + bars.right,
                basePadding + bars.bottom
            )
            insets
        }

        rvRoomRankings.layoutManager = LinearLayoutManager(this@RoomRankingActivity)
        rvRoomRankings.setHasFixedSize(true)
        rvRoomRankings.adapter = rankingAdapter
    }

    private fun observeViewModel() {
        viewModel.roomConfig.observe(this) { room ->
            binding.tvRoomRankSubtitle.text = getString(
                R.string.room_ranking_subtitle_fmt,
                room.code,
                room.topic.label
            )
        }

        viewModel.rankingEntries.observe(this) { rankings ->
            bindCurrentUserSummary(rankings)
            bindPodium(rankings)
            rankingAdapter.submitList(rankings)
        }

        viewModel.rematchState.observe(this) { state ->
            when (state) {
                is UiState.Loading -> {
                    binding.btnRoomRematch.isEnabled = false
                }
                is UiState.Success -> {
                    val code = state.data
                    viewModel.resetRematchState()
                    val intent = Intent(this, RoomLobbyActivity::class.java).apply {
                        putExtra(RoomLobbyActivity.EXTRA_ROOM_CODE, code)
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    startActivity(intent)
                    finish()
                }
                is UiState.Error -> {
                    binding.btnRoomRematch.isEnabled = true
                    showToast(state.message)
                    viewModel.resetRematchState()
                }
                UiState.Idle -> {
                    binding.btnRoomRematch.isEnabled = true
                }
            }
        }

        viewModel.actionState.observe(this) { state ->
            if (state is UiState.Error) {
                showToast(state.message)
                viewModel.resetActionState()
            }
        }
    }

    private fun bindCurrentUserSummary(rankings: List<RoomRankEntryUiModel>) = with(binding) {
        val currentUserEntry = rankings.firstOrNull { it.member.isCurrentUser && it.hasSubmitted }
        if (currentUserEntry != null) {
            val xpBonus = if (extraXpBonus >= 0) extraXpBonus else (currentUserEntry.score / 10 + 50)
            tvYourRankSummary.visible()
            tvYourRankSummary.text = getString(
                R.string.room_ranking_your_summary_fmt,
                currentUserEntry.rank,
                currentUserEntry.correctCount,
                currentUserEntry.totalQuestions,
                currentUserEntry.formattedTime,
                xpBonus
            )
        } else {
            tvYourRankSummary.gone()
        }
    }

    private fun bindPodium(rankings: List<RoomRankEntryUiModel>) = with(binding) {
        val submitted = rankings.filter { it.hasSubmitted }
        layoutPodium.visibleIf(submitted.isNotEmpty())

        val first = submitted.getOrNull(0)
        podiumFirst.visibleIf(first != null)
        first?.let {
            tvPodium1Name.text = it.member.name
            tvPodium1Score.text = getString(R.string.room_ranking_score_fmt, it.score)
        }

        val second = submitted.getOrNull(1)
        podiumSecond.visibleIf(second != null)
        second?.let {
            tvPodium2Name.text = it.member.name
            tvPodium2Score.text = getString(R.string.room_ranking_score_fmt, it.score)
        }

        val third = submitted.getOrNull(2)
        podiumThird.visibleIf(third != null)
        third?.let {
            tvPodium3Name.text = it.member.name
            tvPodium3Score.text = getString(R.string.room_ranking_score_fmt, it.score)
        }
    }

    private fun setupListeners() = with(binding) {
        btnRoomRematch.setOnClickDebounced {
            viewModel.requestRematch(roomCode)
        }

        btnRoomBackHome.setOnClickDebounced {
            viewModel.leaveRoom {
                if (!isFinishing && !isDestroyed) {
                    val intent = Intent(this@RoomRankingActivity, DashboardHomeActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    startActivity(intent)
                    finish()
                }
            }
        }
    }

    companion object {
        const val EXTRA_ROOM_CODE = "extra_room_code"
        const val EXTRA_XP_BONUS = "extra_room_xp_bonus"
    }
}
