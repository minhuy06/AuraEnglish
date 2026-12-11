# Hướng dẫn Hệ thống Auth, Firestore Users & Google Sign-In

Tài liệu này giải thích chi tiết cách hoạt động của tầng **Core Database / Auth** và **Google Sign-In** trong dự án **AuraEnglish**.

---

## 1. Tổng quan kiến trúc Backend (Firebase Auth + Cloud Firestore)

Dự án sử dụng 2 dịch vụ chính của Firebase:
1. **Firebase Authentication (`FirebaseProvider.auth`)**:
   - Quản lý đăng ký, đăng nhập (Email/Mật khẩu và Google), mã hóa mật khẩu, gửi email xác minh, gửi email đặt lại mật khẩu và duy trì phiên đăng nhập.
2. **Cloud Firestore (`FirebaseProvider.db`)**:
   - Lưu thông tin chi tiết của người dùng trong collection `users/{uid}` theo mô hình `UserProfile` (`core/model/UserProfile.kt`), gồm: `uid`, `username`, `email`, `fullName`, `avatarUrl`, `role` (`USER` / `ADMIN`), `status` (`ACTIVE` / `LOCKED`), `isVerified`, `onboardingCompleted`, điểm số, mục tiêu học,...
3. **SessionManager (`core/session/SessionManager.kt`)**:
   - Lưu nhanh thông tin phiên đăng nhập vào `SharedPreferences` trên thiết bị để các màn hình khác đọc `uid`, `username`, `role`, `onboardingCompleted` mà không phải gọi mạng liên tục.

---

## 2. Luồng hoạt động của từng chức năng Auth

### A. Đăng ký tài khoản (`RegisterActivity` → `VerifyEmailActivity`)
1. Người dùng nhập **Họ tên**, **Email**, **Mật khẩu** và đồng ý điều khoản.
2. `AuthRepository.registerWithEmail(...)` gọi `auth.createUserWithEmailAndPassword(email, password)`.
3. Hệ thống **tự động sinh `username` duy nhất** từ phần tên trước `@` của email (kiểm tra trùng trong collection `users`, nếu trùng tự thêm số hậu tố).
4. Tạo document `users/{uid}` trên Cloud Firestore với `role = "USER"`, `status = "ACTIVE"`, `isVerified = false`, `onboardingCompleted = false`.
5. Gọi `firebaseUser.sendEmailVerification()` để Firebase gửi **email chứa đường link xác nhận** tới hộp thư của người dùng.
6. Chuyển sang `VerifyEmailActivity`:
   - Khi người dùng mở email, bấm link xác nhận và quay lại app, `onResume()` (hoặc nút **"Tôi đã xác minh email"**) sẽ gọi `firebaseUser.reload()`.
   - Nếu `isEmailVerified == true`, app cập nhật `isVerified = true` lên Firestore và chuyển sang `GoalSelectionActivity`.
   - Nút **"Gửi lại email"** có bộ đếm ngược 45 giây để tránh spam.

### B. Đăng nhập & Phân quyền (`LoginActivity` + `AuthNavigator`)
1. **Tài khoản Admin tạm thời**: Giữ nguyên kiểm tra `AuthAccountData.isAdmin(...)` để nhóm test nhanh màn hình Admin (`AdminCourseManageActivity`) và lưu `SessionManager` với `ROLE_ADMIN`.
2. **Tài khoản User thật**: Gọi `auth.signInWithEmailAndPassword(email, password)` → tải document `users/{uid}` từ Firestore:
   - Nếu `status == "LOCKED"` → đăng xuất ngay và báo lỗi tài khoản bị khóa.
   - Nếu chưa xác minh email (`!isVerified`) → điều hướng sang `VerifyEmailActivity`.
   - Nếu hợp lệ → `AuthNavigator.navigateAfterAuth(...)` lưu `SessionManager` và điều hướng:
     - `role == "ADMIN"` → `AdminCourseManageActivity`
     - `onboardingCompleted == false` → `GoalSelectionActivity`
     - `onboardingCompleted == true` → `DashboardHomeActivity`

### C. Quên mật khẩu (`ForgotPasswordActivity` → `ResetSuccessActivity`)
1. Người dùng nhập email đã đăng ký.
2. `AuthRepository.sendPasswordResetEmail(email)` gọi `auth.sendPasswordResetEmail(email)`.
3. Firebase gửi email chứa **link đặt lại mật khẩu** về hộp thư.
4. App chuyển sang `ResetSuccessActivity` hướng dẫn người dùng mở mail đổi mật khẩu rồi đăng nhập lại.

---

## 3. Cách hoạt động của Google Sign-In

Khi người dùng bấm **"Tiếp tục với Google"** trên `LoginActivity`:
1. App lấy `default_web_client_id` (được plugin `google-services` tự sinh từ `app/google-services.json`).
2. Mở hộp thoại chọn tài khoản Google qua `GoogleSignIn.getClient(...)`.
3. Sau khi người dùng chọn tài khoản, Google trả về một **`idToken`** (mã xác thực tạm thời).
4. App gửi `idToken` này cho Firebase qua `GoogleAuthProvider.getCredential(idToken, null)` và `auth.signInWithCredential(credential)`.
5. Firebase xác thực thành công → `AuthRepository.loginWithGoogle(...)` kiểm tra `users/{uid}` trên Firestore:
   - Nếu là **lần đầu đăng nhập Google**: tự động tạo hồ sơ `users/{uid}` với `isVerified = true`, `avatarUrl` lấy từ ảnh Google và `username` tự sinh từ email.
   - Nếu **đã có tài khoản**: kiểm tra `status != "LOCKED"` rồi cho vào app theo đúng `AuthNavigator`.

---

## 4. Lưu ý cấu hình trên Firebase Console để Google Sign-In chạy được

Hiện tại file `app/google-services.json` mới chỉ có cấu hình cơ bản (chưa có `oauth_client` cho Google Sign-In). Để nút Google Sign-In hoạt động trên máy thật/máy ảo, nhóm cần làm 3 bước trên Firebase Console:
1. Vào **Firebase Console → Project Settings → Your apps (Android)**, thêm mã **SHA-1** của máy build (lấy bằng lệnh `./gradlew signingReport` trong thư mục `AuraEnglish`).
2. Vào **Authentication → Sign-in method → Google**, bật **Enable** và chọn email hỗ trợ rồi lưu lại.
3. Tải lại file **`google-services.json`** mới nhất từ Firebase Console và chép đè vào `app/google-services.json`.
