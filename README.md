# AuraEnglish

Ứng dụng học tiếng Anh trên nền tảng Android (**Kotlin**, XML Views, Material 3, ViewBinding, kiến trúc **MVVM**) tích hợp đầy đủ 2 phân hệ **Học viên (User)** và **Quản trị viên (Admin)** trong cùng một ứng dụng, sử dụng **Firebase Authentication**, **Cloud Firestore (NoSQL)** và **Cloudinary**.

---

## 1. Công nghệ & Kiến trúc

- **Ngôn ngữ & UI:** Kotlin, Android XML Views, Material Design 3, ViewBinding.
- **Kiến trúc:** MVVM (`ViewModel`, `LiveData`, `Repository`, Kotlin Coroutines).
- **Xác thực & CSDL:** Firebase Authentication (Email/Password + xác minh Email, Google Sign-In), Cloud Firestore (NoSQL + đồng bộ Realtime qua `addSnapshotListener`).
- **Media & Tiện ích:** Cloudinary (lưu trữ ảnh/âm thanh), Glide (tải ảnh), OkHttp (gọi API tra từ & tự động dịch Anh → Việt), Android TextToSpeech (phát âm từ vựng).
- **Cấu hình build:** Gradle `9.5.0`, Android Gradle Plugin `9.3.3`, `minSdk = 26` (Android 8.0+), `compileSdk = 37`, `targetSdk = 37`, Java `11`.

---

## 2. Tính năng chính

### Phân hệ Học viên (`role = "USER"`)
- **Xác thực & Đánh giá đầu vào:** Đăng ký/đăng nhập Email, xác minh email, đăng nhập Google, bài test đánh giá trình độ CEFR (A1–C2) và chọn lộ trình học.
- **Trang chủ & Gợi ý học tập:** Theo dõi mục tiêu hằng ngày, chuỗi ngày học (streak), tiến độ tuần, đề xuất bài học phù hợp theo trình độ CEFR.
- **Kho từ vựng cá nhân & Flashcard:** Tạo/sửa/xóa chủ đề từ vựng, thêm từ kèm tính năng **tự động dịch nghĩa tiếng Việt, phiên âm IPA & từ loại**, học Flashcard kèm phát âm TextToSpeech.
- **Luyện tập đa kỹ năng:** Luyện đề TOEIC (7 Parts), Nghe chép chính tả (Dictation), Luyện đề Ngữ pháp, đánh dấu (bookmark) câu hỏi và xem lịch sử làm bài.
- **Thi đấu theo phòng nhóm Realtime:** Tạo/tham gia phòng bằng mã 6 ký tự, mời bạn bằng `@username`, đồng bộ trạng thái sẵn sàng/làm bài/bảng xếp hạng phòng theo thời gian thực qua Firestore.
- **Cửa hàng bộ đề & Bảng xếp hạng:** Mua bộ đề TOEIC trả phí qua mã VietQR, theo dõi bảng xếp hạng XP theo Ngày / Tháng.
- **Hồ sơ & Cài đặt:** Chỉnh sửa thông tin cá nhân, sao chép `@username`, đổi lộ trình học, cài đặt nhắc nhở.

### Phân hệ Quản trị viên (`role = "ADMIN"`)
- **Quản lý khóa học & nội dung:** Thêm/sửa/xóa khóa học Từ vựng và Ngữ pháp, **import nội dung bài học từ file JSON** kèm xem trước.
- **Quản lý bộ đề TOEIC & Listening:** Tạo/cập nhật bộ đề bằng import JSON, bật/tắt trạng thái bán bộ đề.
- **Quản lý học viên:** Xem danh sách tài khoản, khóa/mở khóa tài khoản (đồng bộ cưỡng chế đăng xuất realtime qua `AccountLockWatcher`).
- **Quản lý đơn hàng & Thống kê:** Duyệt xác nhận đơn hàng thanh toán VietQR, thống kê doanh thu, người dùng và lượt làm bài.

---

## 3. Cấu trúc thư mục dự án

```text
AuraEnglish/
├── app/
│   ├── google-services.json          # Cấu hình Firebase (xem hướng dẫn cài đặt bên dưới)
│   ├── build.gradle.kts              # Cấu hình module ứng dụng & dependencies
│   └── src/
│       ├── main/
│       │   ├── java/com/example/auraenglish/
│       │   │   ├── admin/            # Phân hệ Quản trị viên (khóa học, bộ đề, học viên, đơn hàng, thống kê)
│       │   │   ├── auth/             # Đăng nhập, đăng ký, Google Sign-In, xác minh Email
│       │   │   ├── core/             # FirebaseProvider, Cloudinary, Session, AccountLockWatcher...
│       │   │   ├── dashboard/        # Trang chủ, cửa hàng bộ đề, thanh toán VietQR
│       │   │   ├── goal/             # Đánh giá đầu vào CEFR & chọn mục tiêu học tập
│       │   │   ├── grammar/          # Luyện đề ngữ pháp & lịch sử làm bài
│       │   │   ├── listening/        # Luyện nghe chép chính tả
│       │   │   ├── practice/         # Danh mục luyện tập & luyện thi TOEIC
│       │   │   ├── profile/          # Hồ sơ cá nhân & cài đặt
│       │   │   ├── ranking/          # Bảng xếp hạng XP Ngày / Tháng
│       │   │   ├── room/             # Thi đấu phòng nhóm Realtime
│       │   │   └── vocab/            # Kho từ vựng, Flashcard, TTS & tự động dịch
│       │   └── res*/                 # Tài nguyên giao diện XML tách riêng theo từng module
│       └── test/                     # Unit tests (JUnit)
├── sample-data/                      # File JSON mẫu để import bộ đề TOEIC, Từ vựng, Ngữ pháp
├── scripts/
│   └── upload_cloudinary_media.py    # Script Python hỗ trợ upload ảnh/audio lên Cloudinary
├── gradle/libs.versions.toml         # Quản lý phiên bản thư viện (Version Catalog)
└── README.md
```

---

## 4. Hướng dẫn cài đặt & chạy dự án

### Yêu cầu môi trường
- **Android Studio** phiên bản mới hỗ trợ AGP `9.3.3` & Gradle `9.5.0`.
- **JDK 17** trở lên (Android Studio thường đi kèm sẵn Embedded JDK).
- **Android SDK Platform API 37** (tải trong *Tools → SDK Manager*).
- Thiết bị Android thật hoặc máy ảo (Emulator) chạy **Android 8.0 (API 26)+** có **Google Play Services** và kết nối Internet.

### Bước 1: Lấy mã nguồn
- Giải nén file `.zip` mã nguồn (hoặc clone từ GitHub):
  ```bash
  git clone https://github.com/minhuy06/AuraEnglish.git
  ```
- **Lưu ý trên Windows:** Nên đặt thư mục dự án ở đường dẫn **không chứa ký tự tiếng Việt có dấu** (ví dụ `C:\Projects\AuraEnglish`) để tránh lỗi `Unable to access jarfile gradle-wrapper.jar`.

### Bước 2: Cấu hình Firebase (`google-services.json`)
- File `app/google-services.json` được khai báo trong `.gitignore` để bảo mật trên GitHub (nhưng cần có khi build ứng dụng).
- Nếu bạn giải nén từ **file `.zip` nộp đồ án**, hãy đảm bảo file `app/google-services.json` đã nằm trong thư mục `app/`.
- Nếu tự kết nối với Firebase Project mới của riêng bạn:
  1. Tạo project trên [Firebase Console](https://console.firebase.google.com/), bật **Authentication** (Email/Password & Google) và **Cloud Firestore**.
  2. Đăng ký Android app với package name `com.example.auraenglish`.
  3. Lấy mã **SHA-1** debug của máy bằng lệnh:
     ```powershell
     .\gradlew.bat :app:signingReport
     ```
     rồi thêm mã SHA-1 đó vào Firebase Project Settings (bắt buộc để dùng Google Sign-In).
  4. Tải file `google-services.json` và đặt vào đường dẫn `app/google-services.json`.

### Bước 3: Mở và chạy ứng dụng
1. Mở **Android Studio** → **File → Open** → chọn thư mục `AuraEnglish`.
2. Đợi Android Studio tải dependency và hoàn tất **Gradle Sync**.
3. Chọn máy ảo (Emulator) hoặc thiết bị thật rồi nhấn **Run (`Shift + F10`)**.

Hoặc build và chạy Unit Test bằng dòng lệnh trong thư mục gốc dự án:
```powershell
# Build bản Debug APK
.\gradlew.bat assembleDebug

# Chạy toàn bộ Unit Test
.\gradlew.bat testDebugUnitTest
```

### Bước 4: Build file Android App Bundle (`.aab`)
- **Bản Signed Release (khuyên dùng):** Trong Android Studio, vào **Build → Generate Signed App Bundle / APK... → Android App Bundle** → tạo/chọn keystore `.jks` → chọn biến thể `release`. File kết quả nằm tại `app/release/app-release.aab`.
- **Bản Debug `.aab` nhanh:** Chạy `.\gradlew.bat bundleDebug` → file kết quả nằm tại `app/build/outputs/bundle/debug/app-debug.aab`.

### Bước 5: Phân quyền Admin & Import dữ liệu mẫu
- **Đăng nhập quyền Admin:** Ứng dụng tự động phân quyền dựa trên trường `role` trong document `users/{uid}` trên Cloud Firestore:
  - `role = "USER"` → giao diện Học viên.
  - `role = "ADMIN"` → giao diện Quản trị viên.
- **Import bộ đề / khóa học mẫu:** Trong màn hình Admin (**Quản lý khóa học** hoặc **Quản lý bộ đề**), chọn chức năng **Import JSON** và sử dụng các file mẫu có sẵn trong thư mục `sample-data/`:
  - `sample-data/course_vocab_sample.json` (khóa học Từ vựng)
  - `sample-data/course_grammar_sample.json` (khóa học Ngữ pháp)
  - `sample-data/toeic_exam_1_part5.json`, `toeic_exam_2_business.json`, `toeic_full_7parts_sample.json` (đề TOEIC)

---

## 5. Cấu trúc Cơ sở dữ liệu NoSQL (Cloud Firestore)

> Dự án sử dụng **Cloud Firestore (NoSQL)** thay cho cơ sở dữ liệu SQL truyền thống. Toàn bộ các collection sẽ được tự động khởi tạo khi dữ liệu được ghi từ ứng dụng hoặc import từ màn hình Admin.

### Sơ đồ cây Collection – Document

```text
AuraEnglish (Cloud Firestore - Database: default)
│
├── 📁 users/                                     [Người dùng & Phân quyền - Quốc Khánh / Minh Huy]
│   └── 📄 {uid}                                  (Trùng UID của Firebase Authentication)
│       ├── uid, username (unique), email, fullName, avatarUrl
│       ├── role ("USER" | "ADMIN"), status ("ACTIVE" | "LOCKED"), isVerified
│       ├── onboardingCompleted, targetGoal, cefrLevel ("A1".."C2")
│       ├── dailyGoalMinutes, reminderTime, streakDays, totalPoints
│       ├── lastStudyDate, createdAt
│       └── 📂 purchased_exams/                   (Sub-collection: Bộ đề user đã mua)
│           └── 📄 {examId}                       ──▶ tham chiếu toeic_exams/{examId}
│               └── examTitle, purchasedAt, pricePaid
│
├── 📁 placement_questions/                       [Câu hỏi đánh giá đầu vào - Quốc Khánh]
│   └── 📄 {questionId}
│       └── content, options[], correctIndex, levelWeight, order
│
├── 📁 user_assessments/                          [Kết quả đánh giá năng lực - Quốc Khánh]
│   └── 📄 {assessmentId}
│       └── uid (──▶ users), score, totalQuestions, cefrLevel, createdAt
│
├── 📁 system_stats/                              [Thống kê tổng quan Admin - Quốc Khánh]
│   └── 📄 {periodKey}                            (VD: "overall", "2026-12-10", "2026-12")
│       └── totalUsers, activeUsers, totalAttempts, totalRevenue, updatedAt
│
├── 📁 custom_topics/                             [Chủ đề từ vựng tự tạo - Minh Huy]
│   └── 📄 {topicId}
│       ├── uid (──▶ users), name, description, wordCount, learnedCount, createdAt
│       └── 📂 words/                             (Sub-collection: Từ vựng trong chủ đề)
│           └── 📄 {wordId}
│               └── word, phonetic, meaning, example, isLearned, srsLevel, nextReviewAt
│
├── 📁 grammar_exams/                             [Bộ đề luyện ngữ pháp - Minh Huy]
│   └── 📄 {examId}
│       ├── title, level, durationMinutes, questionCount, isPublished
│       └── 📂 questions/                         (Sub-collection: Câu hỏi ngữ pháp)
│           └── 📄 {questionId}
│               └── content, options[], correctIndex, explanation
│
├── 📁 grammar_attempts/                          [Lịch sử làm bài ngữ pháp - Minh Huy]
│   └── 📄 {attemptId}
│       └── uid (──▶ users), examId (──▶ grammar_exams), score, total, answersMap, createdAt
│
├── 📁 rooms/                                     [Thi theo phòng nhóm Realtime - Minh Huy]
│   └── 📄 {roomCode}                             (Document ID = mã phòng 6 ký tự, VD: "AURA92")
│       ├── hostUid (──▶ users), topicType ("VOCAB" | "GRAMMAR"), topicName
│       ├── status ("WAITING" | "IN_PROGRESS" | "FINISHED"), maxMembers (4)
│       ├── questionIds[], startedAt, createdAt
│       └── 📂 members/                           (Sub-collection: Thành viên trong phòng, tối đa 4)
│           └── 📄 {uid}
│               └── username, fullName, avatarUrl, isHost, isReady, score, finishedAt
│
├── 📁 courses/                                   [Khóa học & Quản lý khóa học Admin - Minh Huy]
│   └── 📄 {courseId}
│       └── title, description, level, lessonCount, isPublished, createdAt, updatedAt
│
├── 📁 toeic_exams/                               [Đề TOEIC & Cửa hàng bộ đề - Phạm Duy Hưng]
│   └── 📄 {examId}
│       ├── title, part ("Part 1".."Part 7"), durationMinutes, questionCount
│       ├── isFree, price, isSelling (Admin bật/tắt bán), purchaseCount
│       └── 📂 questions/                         (Sub-collection: Câu hỏi TOEIC)
│           └── 📄 {questionId}
│               └── part, content, options[], correctIndex, explanation, vocabHighlights[]
│
├── 📁 listening_exams/                           [Nghe chép chính tả - Phạm Duy Hưng]
│   └── 📄 {examId}
│       └── title, level, audioUrl (Cloudinary), transcript, segments[], durationSeconds
│
├── 📁 exam_attempts/                             [Lịch sử thi TOEIC & Listening - Phạm Duy Hưng]
│   └── 📄 {attemptId}
│       └── uid (──▶ users), examId, examType ("TOEIC" | "LISTENING"), score, total, answersMap, createdAt
│
├── 📁 user_bookmarks/                            [Câu hỏi đã đánh dấu - Phạm Duy Hưng]
│   └── 📄 {uid}                                  (Document ID = uid người dùng)
│       └── 📂 questions/                         (Sub-collection: Danh sách câu đã bookmark)
│           └── 📄 {questionId}
│               └── examId, part, content, correctAnswer, explanation, savedAt
│
├── 📁 orders/                                    [Lịch sử giao dịch cửa hàng - Phạm Duy Hưng]
│   └── 📄 {orderId}
│       └── uid (──▶ users), examId (──▶ toeic_exams), amount, status ("PAID"), createdAt
│
└── 📁 score_logs/                                [Lịch sử tích điểm & Bảng xếp hạng - Phạm Duy Hưng]
    └── 📄 {logId}
        ├── uid (──▶ users), username, fullName, avatarUrl
        ├── points, source ("VOCAB" | "GRAMMAR" | "TOEIC" | "LISTENING" | "ROOM")
        └── dayKey ("2026-12-10"), weekKey ("2026-W50"), monthKey ("2026-12"), createdAt
```

### Chú thích ký hiệu
- `📁`: **Root Collection** — tập hợp gốc ở cấp cao nhất (tương đương bảng độc lập).
- `📂`: **Sub-collection** — tập hợp con lồng trực tiếp trong một Document cha (biểu diễn quan hệ `1 - N`).
- `📄 {id}`: **Document ID** — khóa định danh duy nhất của mỗi tài liệu.
- `──▶`: **Tham chiếu logic** bằng Document ID sang Collection khác.

### Phân công quản lý Collection theo thành viên
| Thành viên | Collection phụ trách |
| :--- | :--- |
| **Quốc Khánh** | `users`, `placement_questions`, `user_assessments`, `system_stats` |
| **Minh Huy** | `users` (hồ sơ), `custom_topics` (`words`), `grammar_exams` (`questions`), `grammar_attempts`, `rooms` (`members`), `courses` |
| **Phạm Duy Hưng** | `users/purchased_exams`, `toeic_exams` (`questions`), `listening_exams`, `exam_attempts`, `user_bookmarks` (`questions`), `orders`, `score_logs` |
