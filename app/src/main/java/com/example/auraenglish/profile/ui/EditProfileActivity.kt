package com.example.auraenglish.profile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.bumptech.glide.Glide
import com.example.auraenglish.R
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.databinding.ActivityEditProfileBinding
import com.example.auraenglish.practice.utils.gone
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast
import com.example.auraenglish.practice.utils.visible
import com.example.auraenglish.profile.data.UserProfileUiModel
import com.example.auraenglish.profile.validator.ProfileFormValidator
import com.example.auraenglish.profile.viewmodel.ProfileViewModel

class EditProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityEditProfileBinding
    private val viewModel: ProfileViewModel by viewModels()
    private var selectedAvatarUri: String? = null
    private var hasSeededForm: Boolean = false
    private var currentUsername: String = ""

    private val pickAvatarLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            selectedAvatarUri = it.toString()
            Glide.with(this)
                .load(it)
                .circleCrop()
                .into(binding.imgEditAvatarPhoto)
            binding.imgEditAvatarPhoto.visible()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityEditProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)

        selectedAvatarUri = savedInstanceState?.getString(KEY_AVATAR_URI)
        hasSeededForm = savedInstanceState != null

        setupViews()
        observeViewModel()
        setupRealtimeErrorClearing()
        setupListeners()
        viewModel.loadProfileFromFirebase()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_AVATAR_URI, selectedAvatarUri)
    }

    private fun setupViews() = with(binding) {
        ViewCompat.setOnApplyWindowInsetsListener(rootEditProfile) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        // Email đăng nhập Firebase Auth không đổi trực tiếp tại form này
        edtEmail.isEnabled = false
        edtEmail.alpha = 0.7f

        val goals = listOf(
            "Công việc / TOEIC",
            "Giao tiếp hàng ngày",
            "Du học / IELTS",
            "Tiếng Anh chuyên ngành IT"
        )
        val adapter = ArrayAdapter(
            this@EditProfileActivity,
            android.R.layout.simple_dropdown_item_1line,
            goals
        )
        actvLearningGoal.setAdapter(adapter)
    }

    private fun observeViewModel() {
        viewModel.userProfile.observe(this) { profile ->
            bindProfile(profile)
        }
        viewModel.actionState.observe(this) { state ->
            when (state) {
                is UiState.Idle -> Unit
                is UiState.Loading -> {
                    binding.btnSaveProfile.isEnabled = false
                    binding.btnSaveProfile.text = "Đang lưu..."
                    binding.btnChangeAvatar.isEnabled = false
                }
                is UiState.Success -> {
                    binding.btnSaveProfile.isEnabled = true
                    binding.btnSaveProfile.setText(R.string.profile_btn_save_changes)
                    binding.btnChangeAvatar.isEnabled = true
                    showToast(R.string.profile_toast_saved)
                    viewModel.resetActionState()
                    finish()
                }
                is UiState.Error -> {
                    binding.btnSaveProfile.isEnabled = true
                    binding.btnSaveProfile.setText(R.string.profile_btn_save_changes)
                    binding.btnChangeAvatar.isEnabled = true
                    showToast(state.message)
                    viewModel.resetActionState()
                }
            }
        }
    }

    private fun bindProfile(profile: UserProfileUiModel) = with(binding) {
        tvEditAvatarInitials.text = profile.initials
        tvEditCardName.text = profile.fullName
        tvEditCardLevel.text = "Trình độ ${profile.levelBadge}"

        currentUsername = profile.username.trim()
        edtUsername.setText(currentUsername)

        if (!hasSeededForm) {
            edtFullName.setText(profile.fullName)
            edtEmail.setText(profile.email)
            edtPhone.setText(profile.phone)
            actvLearningGoal.setText(profile.learningGoal, false)
            hasSeededForm = true
        } else if (edtEmail.text.isNullOrBlank() && profile.email.isNotBlank()) {
            edtEmail.setText(profile.email)
        }

        val avatarSource = selectedAvatarUri ?: profile.avatarUriString
        if (!avatarSource.isNullOrBlank()) {
            Glide.with(this@EditProfileActivity)
                .load(avatarSource)
                .circleCrop()
                .into(imgEditAvatarPhoto)
            imgEditAvatarPhoto.visible()
        } else {
            imgEditAvatarPhoto.gone()
        }
    }

    private fun setupRealtimeErrorClearing() = with(binding) {
        edtFullName.doAfterTextChanged { tilFullName.error = null }
        edtEmail.doAfterTextChanged { tilEmail.error = null }
        edtPhone.doAfterTextChanged { tilPhone.error = null }
    }

    private fun setupListeners() = with(binding) {
        btnBackEditProfile.setOnClickListener { finish() }
        tvCancelEditProfile.setOnClickListener { finish() }

        edtUsername.setOnClickListener {
            if (currentUsername.isNotBlank()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("username", currentUsername))
                showToast(getString(R.string.profile_username_copied_toast, currentUsername))
            }
        }

        btnChangeAvatar.setOnClickDebounced {
            pickAvatarLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        btnSaveProfile.setOnClickDebounced {
            if (validateFormCumulatively()) {
                viewModel.updateProfile(
                    appContext = applicationContext,
                    fullName = edtFullName.text?.toString().orEmpty(),
                    phone = edtPhone.text?.toString().orEmpty(),
                    learningGoal = actvLearningGoal.text?.toString().orEmpty(),
                    selectedAvatarUri = selectedAvatarUri?.toUri()
                )
            }
        }
    }

    private fun validateFormCumulatively(): Boolean = with(binding) {
        var isFormValid = true
        var firstErrorView: View? = null

        val nameRes = ProfileFormValidator.validateFullName(edtFullName.text?.toString())
        if (!nameRes.isValid) {
            tilFullName.error = nameRes.errorMessageRes?.let(::getString)
            isFormValid = false
            if (firstErrorView == null) firstErrorView = edtFullName
        }

        val phoneRes = ProfileFormValidator.validateVietnamPhone(edtPhone.text?.toString())
        if (!phoneRes.isValid) {
            tilPhone.error = phoneRes.errorMessageRes?.let(::getString)
            isFormValid = false
            if (firstErrorView == null) firstErrorView = edtPhone
        }

        firstErrorView?.requestFocus()
        return isFormValid
    }

    companion object {
        private const val KEY_AVATAR_URI = "key_selected_avatar_uri"
    }
}
