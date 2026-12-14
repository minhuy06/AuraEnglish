package com.example.auraenglish.auth.data

import com.example.auraenglish.core.firebase.FirebaseErrorMapper
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.model.UserProfile
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import kotlin.random.Random

/**
 * Ngoại lệ riêng khi người dùng đăng nhập nhưng chưa xác minh email.
 */
class EmailNotVerifiedException(val email: String) :
    Exception("Tài khoản chưa xác minh email. Vui lòng kiểm tra hộp thư để xác nhận.")

/**
 * Ngoại lệ khi tài khoản bị Admin khóa.
 */
class AccountLockedException :
    Exception("Tài khoản của bạn đã bị khóa. Vui lòng liên hệ Quản trị viên.")

/**
 * Repository xử lý toàn bộ nghiệp vụ Auth (Firebase Authentication) và hồ sơ người dùng (Cloud Firestore).
 */
class AuthRepository {
    private val auth get() = FirebaseProvider.auth
    private val usersCollection get() = FirebaseProvider.db.collection(FirestoreCollections.USERS)

    suspend fun registerWithEmail(
        fullName: String,
        email: String,
        password: String
    ): Result<UserProfile> {
        return try {
            val trimmedEmail = email.trim()
            val trimmedName = fullName.trim()

            val authResult = auth.createUserWithEmailAndPassword(trimmedEmail, password).await()
            val firebaseUser = authResult.user
                ?: return Result.failure(IllegalStateException("Không thể tạo tài khoản người dùng."))

            if (trimmedName.isNotBlank()) {
                val profileUpdate = UserProfileChangeRequest.Builder()
                    .setDisplayName(trimmedName)
                    .build()
                firebaseUser.updateProfile(profileUpdate).await()
            }

            val username = generateUniqueUsername(trimmedEmail)
            val userProfile = UserProfile(
                uid = firebaseUser.uid,
                username = username,
                email = trimmedEmail,
                fullName = trimmedName,
                avatarUrl = firebaseUser.photoUrl?.toString().orEmpty(),
                role = UserProfile.ROLE_USER,
                status = UserProfile.STATUS_ACTIVE,
                isVerified = firebaseUser.isEmailVerified,
                onboardingCompleted = false,
                createdAt = Timestamp.now()
            )

            usersCollection.document(firebaseUser.uid).set(userProfile.toMap()).await()
            firebaseUser.sendEmailVerification().await()

            Result.success(userProfile)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Đăng ký thất bại.")))
        }
    }

    suspend fun loginWithEmail(email: String, password: String): Result<UserProfile> {
        return try {
            val trimmedEmail = email.trim()
            val authResult = auth.signInWithEmailAndPassword(trimmedEmail, password).await()
            val firebaseUser = authResult.user
                ?: return Result.failure(IllegalStateException("Không thể đăng nhập."))

            firebaseUser.reload().await()
            val profile = fetchOrCreateUserProfile(firebaseUser, isGoogleSignIn = false)

            if (profile.isLocked()) {
                auth.signOut()
                return Result.failure(AccountLockedException())
            }

            if (!profile.isVerified && !profile.isAdmin()) {
                return Result.failure(EmailNotVerifiedException(profile.email.ifBlank { trimmedEmail }))
            }

            Result.success(profile)
        } catch (e: AccountLockedException) {
            Result.failure(e)
        } catch (e: EmailNotVerifiedException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Đăng nhập thất bại.")))
        }
    }

    /**
     * Đăng nhập Admin và tự động seed tài khoản Admin mặc định lên Firebase Auth + Firestore nếu chưa tồn tại.
     */
    suspend fun loginOrSeedDefaultAdmin(): Result<UserProfile> {
        val adminEmail = AuthAccountData.ADMIN_ACCOUNT.email
        val adminPassword = AuthAccountData.ADMIN_ACCOUNT.password
        return try {
            val firebaseUser = try {
                auth.signInWithEmailAndPassword(adminEmail, adminPassword).await().user
            } catch (e: Exception) {
                if (e is FirebaseAuthInvalidUserException || e is FirebaseAuthInvalidCredentialsException) {
                    try {
                        auth.createUserWithEmailAndPassword(adminEmail, adminPassword).await().user
                    } catch (_: FirebaseAuthUserCollisionException) {
                        return Result.failure(
                            IllegalArgumentException(
                                "Mật khẩu Admin mặc định không còn đúng. Nếu bạn đã đổi mật khẩu, hãy đăng nhập bằng mật khẩu mới."
                            )
                        )
                    }
                } else {
                    throw e
                }
            } ?: return Result.failure(IllegalStateException("Không thể khởi tạo tài khoản Admin."))

            val docRef = usersCollection.document(firebaseUser.uid)
            val snapshot = docRef.get().await()
            val profile = if (snapshot.exists()) {
                val existing = snapshot.toObject(UserProfile::class.java)?.copy(uid = firebaseUser.uid)
                if (existing != null && !existing.isAdmin()) {
                    docRef.update(
                        mapOf(
                            "role" to UserProfile.ROLE_ADMIN,
                            "isVerified" to true,
                            "onboardingCompleted" to true
                        )
                    ).await()
                    existing.copy(
                        role = UserProfile.ROLE_ADMIN,
                        isVerified = true,
                        onboardingCompleted = true
                    )
                } else {
                    existing ?: createDefaultAdminProfile(firebaseUser.uid).also {
                        docRef.set(it.toMap()).await()
                    }
                }
            } else {
                createDefaultAdminProfile(firebaseUser.uid).also {
                    docRef.set(it.toMap()).await()
                }
            }

            if (profile.isLocked()) {
                auth.signOut()
                return Result.failure(AccountLockedException())
            }

            Result.success(profile)
        } catch (e: AccountLockedException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Đăng nhập Admin thất bại.")))
        }
    }

    private fun createDefaultAdminProfile(uid: String): UserProfile = UserProfile(
        uid = uid,
        username = "admin",
        email = AuthAccountData.ADMIN_ACCOUNT.email,
        fullName = AuthAccountData.ADMIN_ACCOUNT.fullName,
        role = UserProfile.ROLE_ADMIN,
        status = UserProfile.STATUS_ACTIVE,
        isVerified = true,
        onboardingCompleted = true,
        createdAt = Timestamp.now()
    )

    suspend fun loginWithGoogle(idToken: String): Result<UserProfile> {
        return try {
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            val authResult = auth.signInWithCredential(credential).await()
            val firebaseUser = authResult.user
                ?: return Result.failure(IllegalStateException("Không thể xác thực tài khoản Google."))

            val profile = fetchOrCreateUserProfile(firebaseUser, isGoogleSignIn = true)
            if (profile.isLocked()) {
                auth.signOut()
                return Result.failure(AccountLockedException())
            }

            Result.success(profile)
        } catch (e: AccountLockedException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Đăng nhập Google thất bại.")))
        }
    }

    suspend fun checkAndSyncEmailVerification(): Result<UserProfile?> {
        return try {
            val firebaseUser = auth.currentUser ?: return Result.success(null)
            firebaseUser.reload().await()
            if (!firebaseUser.isEmailVerified) {
                return Result.success(null)
            }

            val profile = fetchOrCreateUserProfile(firebaseUser, isGoogleSignIn = false)
            if (profile.isLocked()) {
                auth.signOut()
                return Result.failure(AccountLockedException())
            }
            Result.success(profile.copy(isVerified = true))
        } catch (e: AccountLockedException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể kiểm tra trạng thái xác minh.")))
        }
    }

    suspend fun resendVerificationEmail(): Result<Unit> {
        return try {
            val firebaseUser = auth.currentUser
                ?: return Result.failure(IllegalStateException("Phiên đăng ký đã hết hạn. Vui lòng đăng nhập lại."))
            firebaseUser.sendEmailVerification().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể gửi lại email xác minh.")))
        }
    }

    suspend fun sendPasswordResetEmail(email: String): Result<Unit> {
        return try {
            auth.sendPasswordResetEmail(email.trim()).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể gửi email đặt lại mật khẩu.")))
        }
    }

    suspend fun fetchCurrentUserProfile(): Result<UserProfile?> {
        return try {
            val firebaseUser = auth.currentUser ?: return Result.success(null)
            firebaseUser.reload().await()
            val profile = fetchOrCreateUserProfile(firebaseUser, isGoogleSignIn = false)

            if (profile.isLocked()) {
                auth.signOut()
                return Result.failure(AccountLockedException())
            }
            Result.success(profile)
        } catch (e: AccountLockedException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải thông tin tài khoản.")))
        }
    }

    fun logout() {
        auth.signOut()
    }

    private suspend fun fetchOrCreateUserProfile(
        firebaseUser: FirebaseUser,
        isGoogleSignIn: Boolean
    ): UserProfile {
        val docRef = usersCollection.document(firebaseUser.uid)
        val snapshot = docRef.get().await()
        if (snapshot.exists()) {
            val existing = snapshot.toObject(UserProfile::class.java)?.copy(uid = firebaseUser.uid)
            if (existing != null) {
                val shouldVerify = firebaseUser.isEmailVerified || isGoogleSignIn
                if (shouldVerify && !existing.isVerified) {
                    docRef.set(mapOf("isVerified" to true), SetOptions.merge()).await()
                    return existing.copy(isVerified = true)
                }
                return existing
            }
        }

        val email = firebaseUser.email.orEmpty()
        val username = generateUniqueUsername(email.ifBlank { "user" })
        val created = UserProfile(
            uid = firebaseUser.uid,
            username = username,
            email = email,
            fullName = firebaseUser.displayName.orEmpty().ifBlank { username },
            avatarUrl = firebaseUser.photoUrl?.toString().orEmpty(),
            role = UserProfile.ROLE_USER,
            status = UserProfile.STATUS_ACTIVE,
            isVerified = firebaseUser.isEmailVerified || isGoogleSignIn,
            onboardingCompleted = false,
            createdAt = Timestamp.now()
        )
        docRef.set(created.toMap()).await()
        return created
    }

    private suspend fun generateUniqueUsername(email: String): String {
        val rawPrefix = email.substringBefore("@").lowercase()
        val sanitized = rawPrefix.replace(Regex("[^a-z0-9_]"), "_").trim('_')
        val base = sanitized.ifBlank { "user" }.take(18)

        val existsBase = usersCollection.whereEqualTo("username", base).limit(1).get().await()
        if (existsBase.isEmpty) {
            return base
        }

        repeat(5) {
            val candidate = "${base}_${Random.nextInt(100, 9999)}"
            val exists = usersCollection.whereEqualTo("username", candidate).limit(1).get().await()
            if (exists.isEmpty) {
                return candidate
            }
        }
        return "${base}_${System.currentTimeMillis() % 100000}"
    }
}
