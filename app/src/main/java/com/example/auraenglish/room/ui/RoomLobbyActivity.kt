package com.example.auraenglish.room.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.R
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.databinding.ActivityRoomLobbyBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast
import com.example.auraenglish.practice.utils.visibleIf
import com.example.auraenglish.room.adapter.RoomMemberAdapter
import com.example.auraenglish.room.data.RoomSessionConfig
import com.example.auraenglish.room.data.RoomTopic
import com.example.auraenglish.room.helper.RoomInviteDialogHelper
import com.example.auraenglish.room.repository.RoomRepository
import com.example.auraenglish.room.viewmodel.RoomLobbyEvent
import com.example.auraenglish.room.viewmodel.RoomViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class RoomLobbyActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRoomLobbyBinding
    private val viewModel: RoomViewModel by viewModels()
    private var roomCode: String = ""

    private val memberAdapter by lazy {
        RoomMemberAdapter(
            onEmptySlotClick = { openInviteDialog() },
            onKickClick = { member -> viewModel.removeMember(member) }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityRoomLobbyBinding.inflate(layoutInflater)
        setContentView(binding.root)

        roomCode = intent.getStringExtra(EXTRA_ROOM_CODE).orEmpty().trim().uppercase()
        if (roomCode.isBlank()) {
            showToast("Không tìm thấy mã phòng thi.")
            finish()
            return
        }

        setupInsets()
        setupRecyclerView()
        observeViewModel()
        setupListeners()
        registerBackHandler()

        binding.tvLobbyRoomCode.text = roomCode
        viewModel.startObservingLobby(roomCode)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val incomingCode = intent.getStringExtra(EXTRA_ROOM_CODE).orEmpty().trim().uppercase()
        if (incomingCode.isNotBlank()) {
            roomCode = incomingCode
            binding.tvLobbyRoomCode.text = roomCode
            viewModel.startObservingLobby(roomCode)
        }
    }

    private fun setupInsets() = with(binding) {
        val baseLeft = rootRoomLobby.paddingLeft
        val baseTop = rootRoomLobby.paddingTop
        val baseRight = rootRoomLobby.paddingRight
        val baseBottom = rootRoomLobby.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(rootRoomLobby) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom
            )
            insets
        }
    }

    private fun setupRecyclerView() = with(binding.rvRoomMembers) {
        layoutManager = LinearLayoutManager(this@RoomLobbyActivity)
        setHasFixedSize(true)
        adapter = memberAdapter
    }

    private fun bindRoomInfo(room: RoomSessionConfig) = with(binding) {
        tvLobbyRoomName.text = room.roomName
        tvLobbyTopicBadge.setText(
            when (room.topic) {
                RoomTopic.VOCAB -> R.string.room_topic_vocab
                RoomTopic.GRAMMAR -> R.string.room_topic_grammar
            }
        )
        tvLobbyConfigMeta.setText(
            if (room.questionCount <= 5) R.string.room_hub_config_quick
            else R.string.room_hub_config_standard
        )
        tvLobbyRoomCode.text = room.code
    }

    private fun observeViewModel() = with(binding) {
        viewModel.roomConfig.observe(this@RoomLobbyActivity) { room ->
            bindRoomInfo(room)
        }

        viewModel.lobbySlots.observe(this@RoomLobbyActivity) { slots ->
            memberAdapter.submitList(slots)
        }

        viewModel.memberCount.observe(this@RoomLobbyActivity) { count ->
            tvMembersHeader.text = getString(R.string.room_lobby_members_header_fmt, count)
        }

        viewModel.isRoomFull.observe(this@RoomLobbyActivity) {
            updateRoleControls()
        }

        viewModel.isCurrentUserHost.observe(this@RoomLobbyActivity) { isHost ->
            memberAdapter.updateViewerIsHost(isHost)
            updateRoleControls()
        }

        viewModel.isCurrentUserReady.observe(this@RoomLobbyActivity) {
            updateRoleControls()
        }

        viewModel.lobbyEvent.observe(this@RoomLobbyActivity) { event ->
            when (event) {
                is RoomLobbyEvent.NavigateToExam -> {
                    viewModel.consumeLobbyEvent()
                    startActivity(
                        Intent(this@RoomLobbyActivity, RoomExamActivity::class.java)
                            .putExtra(RoomExamActivity.EXTRA_ROOM_CODE, event.roomCode)
                    )
                    finish()
                }
                is RoomLobbyEvent.RoomClosedOrKicked -> {
                    viewModel.consumeLobbyEvent()
                    showToast(event.message)
                    finish()
                }
                null -> Unit
            }
        }

        viewModel.actionState.observe(this@RoomLobbyActivity) { state ->
            when (state) {
                is UiState.Loading -> {
                    btnStartRoomExam.isEnabled = false
                }
                is UiState.Success -> {
                    btnStartRoomExam.isEnabled = true
                    showToast(state.data)
                    viewModel.resetActionState()
                }
                is UiState.Error -> {
                    btnStartRoomExam.isEnabled = true
                    showToast(state.message)
                    viewModel.resetActionState()
                }
                UiState.Idle -> {
                    btnStartRoomExam.isEnabled = true
                }
            }
        }
    }

    private fun updateRoleControls() = with(binding) {
        val isHost = viewModel.isCurrentUserHost.value == true
        val isFull = viewModel.isRoomFull.value == true
        val isReady = viewModel.isCurrentUserReady.value == true

        btnInviteMember.visibleIf(isHost)
        if (isHost) {
            btnInviteMember.isEnabled = !isFull
            btnInviteMember.alpha = if (isFull) 0.5f else 1f
            tvRoomFullHint.setText(
                if (isFull) R.string.room_lobby_room_full
                else R.string.room_lobby_need_more_members
            )
            btnStartRoomExam.setText(R.string.room_lobby_btn_start)
            btnStartRoomExam.setBackgroundResource(R.drawable.bg_room_btn_primary)
            btnStartRoomExam.setTextColor(ContextCompat.getColor(this@RoomLobbyActivity, R.color.white))
        } else {
            tvRoomFullHint.setText(
                if (isReady) R.string.room_lobby_guest_hint_ready
                else R.string.room_lobby_guest_hint_not_ready
            )
            if (isReady) {
                btnStartRoomExam.setText(R.string.room_lobby_btn_cancel_ready)
                btnStartRoomExam.setBackgroundResource(R.drawable.bg_room_btn_outlined)
                btnStartRoomExam.setTextColor(
                    ContextCompat.getColor(this@RoomLobbyActivity, R.color.room_primary_royal)
                )
            } else {
                btnStartRoomExam.setText(R.string.room_lobby_btn_ready)
                btnStartRoomExam.setBackgroundResource(R.drawable.bg_room_btn_primary)
                btnStartRoomExam.setTextColor(ContextCompat.getColor(this@RoomLobbyActivity, R.color.white))
            }
        }
    }

    private fun setupListeners() = with(binding) {
        btnBackLobby.setOnClickListener { confirmLeaveRoom() }
        btnLeaveRoom.setOnClickDebounced { confirmLeaveRoom() }

        btnCopyRoomCode.setOnClickDebounced {
            val code = viewModel.roomConfig.value?.code ?: roomCode
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(getString(R.string.room_lobby_code_label), code)
            clipboard.setPrimaryClip(clip)
            showToast(getString(R.string.room_lobby_copied_toast, code))
        }

        btnInviteMember.setOnClickDebounced { openInviteDialog() }

        btnStartRoomExam.setOnClickDebounced {
            if (viewModel.isCurrentUserHost.value == true) {
                if (!viewModel.canHostStartExam()) {
                    showToast(R.string.room_lobby_wait_all_ready_toast)
                    return@setOnClickDebounced
                }
                viewModel.startExamAsHost()
            } else {
                viewModel.toggleCurrentUserReady()
            }
        }
    }

    private fun registerBackHandler() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    confirmLeaveRoom()
                }
            }
        )
    }

    private fun openInviteDialog() {
        if (viewModel.isCurrentUserHost.value != true) return
        val currentCount = viewModel.memberCount.value ?: 0
        val remainingSlots = RoomRepository.MAX_MEMBERS - currentCount
        if (remainingSlots <= 0) {
            showToast(R.string.room_lobby_room_full)
            return
        }
        val code = viewModel.roomConfig.value?.code ?: roomCode
        RoomInviteDialogHelper.showInviteDialog(
            activity = this,
            roomCode = code,
            remainingSlots = remainingSlots,
            onInviteSubmit = { rawName, onResult ->
                viewModel.inviteMember(rawName, onResult)
            },
            onInvitedSuccess = { member ->
                showToast(getString(R.string.room_toast_invited_fmt, member.name))
            }
        )
    }

    private fun confirmLeaveRoom() {
        val code = viewModel.roomConfig.value?.code ?: roomCode
        val messageRes = if (viewModel.isCurrentUserHost.value == true) {
            R.string.room_lobby_leave_msg
        } else {
            R.string.room_lobby_leave_msg_guest
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.room_lobby_leave_title)
            .setMessage(getString(messageRes, code))
            .setPositiveButton(R.string.room_lobby_btn_leave) { _, _ ->
                viewModel.leaveRoom {
                    if (!isFinishing && !isDestroyed) {
                        finish()
                    }
                }
            }
            .setNegativeButton(R.string.room_invite_btn_cancel, null)
            .show()
    }

    companion object {
        const val EXTRA_ROOM_CODE = "extra_room_code"
    }
}
