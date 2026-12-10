# AuraEnglish

Ứng dụng học tiếng Anh trên nền tảng Android (Kotlin, XML Views, Material 3, ViewBinding, MVVM) sử dụng **Firebase Authentication** và **Cloud Firestore (NoSQL)**.

---

## Cấu trúc Cơ sở dữ liệu NoSQL (Cloud Firestore)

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
