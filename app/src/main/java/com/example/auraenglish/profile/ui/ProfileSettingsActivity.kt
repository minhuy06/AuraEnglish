package com.example.auraenglish.profile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide
import com.example.auraenglish.R
import com.example.auraenglish.auth.utils.AuthNavigator
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.dashboard.ui.DashboardStoreActivity
import com.example.auraenglish.databinding.ActivityProfileSettingsBinding
import com.example.auraenglish.goal.ui.GoalSelectionActivity
import com.example.auraenglish.practice.helper.PracticeNavHelper
import com.example.auraenglish.practice.helper.PracticeTab
import com.example.auraenglish.practice.utils.gone
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast
import com.example.auraenglish.practice.utils.visible
import com.example.auraenglish.profile.data.LearningGoalConfigUiModel
import com.example.auraenglish.profile.data.UserProfileUiModel
import com.example.auraenglish.profile.helper.ProfileLogoutDialogHelper
import com.example.auraenglish.profile.viewmodel.ProfileViewModel

class ProfileSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfileSettingsBinding
    private val viewModel: ProfileViewModel by viewModels()
    private var isBindingGoalConfig: Boolean = false
    private var currentUsername: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityProfileSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupViews()
        observeViewModel()
        setupListeners()
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadProfileFromFirebase()
    }

    private fun setupViews() = with(binding) {
        ViewCompat.setOnApplyWindowInsetsListener(rootProfileSettings) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        PracticeNavHelper.bind(this@ProfileSettingsActivity, includeBottomNav, PracticeTab.SETTINGS)
    }

    private fun observeViewModel() {
        viewModel.userProfile.observe(this) { profile ->
            bindProfileData(profile)
        }
        viewModel.goalConfig.observe(this) { config ->
            bindGoalConfig(config)
        }
        viewModel.loadState.observe(this) { state ->
            if (state is UiState.Error) {
                showToast(state.message)
                viewModel.resetLoadState()
            }
        }
    }

    private fun bindProfileData(profile: UserProfileUiModel) = with(binding) {
        tvProfileName.text = profile.fullName
        tvAvatarInitials.text = profile.initials
        tvProfileLevelBadge.text = profile.levelBadge
        tvProfileEmail.text = profile.email
        tvProfileStreakXp.text = profile.streakXpSummary
        badgeRoute.text = profile.cefrCode
        tvRouteSub.text = profile.routeSummary

        currentUsername = profile.username.trim()
        if (currentUsername.isNotBlank()) {
            tvProfileUsername.text = getString(R.string.profile_username_fmt, currentUsername)
            tvProfileUsername.visible()
        } else {
            tvProfileUsername.gone()
        }

        val avatarSource = profile.avatarUriString
        if (!avatarSource.isNullOrBlank()) {
            Glide.with(this@ProfileSettingsActivity)
                .load(avatarSource)
                .circleCrop()
                .into(imgAvatarPhoto)
            imgAvatarPhoto.visible()
        } else {
            imgAvatarPhoto.gone()
        }
    }

    private fun bindGoalConfig(config: LearningGoalConfigUiModel) = with(binding) {
        tvGoalRowSub.text = config.toSummarySubtitle()
        isBindingGoalConfig = true
        if (swAutoPronounce.isChecked != config.autoPronounceFlashcard) {
            swAutoPronounce.isChecked = config.autoPronounceFlashcard
        }
        isBindingGoalConfig = false
    }

    private fun setupListeners() = with(binding) {
        val openEditProfile: () -> Unit = {
            startActivity(Intent(this@ProfileSettingsActivity, EditProfileActivity::class.java))
        }

        cardProfileSummary.setOnClickDebounced { openEditProfile() }
        tvProfileUsername.setOnClickListener {
            if (currentUsername.isNotBlank()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("username", currentUsername))
                showToast(getString(R.string.profile_username_copied_toast, currentUsername))
            }
        }
        rowPersonalInfo.setOnClickDebounced { openEditProfile() }

        rowGoalReminder.setOnClickDebounced {
            startActivity(Intent(this@ProfileSettingsActivity, GoalReminderActivity::class.java))
        }

        rowChangePassword.setOnClickDebounced {
            startActivity(Intent(this@ProfileSettingsActivity, ChangePasswordActivity::class.java))
        }

        rowCurrentRoute.setOnClickDebounced {
            startActivity(
                Intent(this@ProfileSettingsActivity, GoalSelectionActivity::class.java)
                    .putExtra(GoalSelectionActivity.EXTRA_FROM_PROFILE, true)
            )
        }

        rowPurchasedExams.setOnClickDebounced {
            startActivity(Intent(this@ProfileSettingsActivity, DashboardStoreActivity::class.java))
        }

        btnSettingsCart.setOnClickDebounced {
            startActivity(Intent(this@ProfileSettingsActivity, DashboardStoreActivity::class.java))
        }

        btnSettingsBell.setOnClickDebounced {
            startActivity(Intent(this@ProfileSettingsActivity, GoalReminderActivity::class.java))
        }

        swAutoPronounce.setOnCheckedChangeListener { _, isChecked ->
            if (!isBindingGoalConfig) {
                viewModel.setAutoPronounce(isChecked)
            }
        }

        cardLogout.setOnClickDebounced {
            ProfileLogoutDialogHelper.showLogoutConfirmDialog(this@ProfileSettingsActivity) {
                viewModel.logout(SessionManager(this@ProfileSettingsActivity))
                showToast(R.string.profile_toast_logged_out)
                AuthNavigator.logoutAndNavigateToWelcome(this@ProfileSettingsActivity)
            }
        }
    }
}
