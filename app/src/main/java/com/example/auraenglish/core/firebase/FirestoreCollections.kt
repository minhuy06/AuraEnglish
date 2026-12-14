package com.example.auraenglish.core.firebase

object FirestoreCollections {
    // Quốc Khánh: Auth, Goal, Admin Stats & Students
    const val USERS = "users"
    const val PLACEMENT_QUESTIONS = "placement_questions"
    const val USER_ASSESSMENTS = "user_assessments"
    const val SYSTEM_STATS = "system_stats"
    const val ADMIN_AUDIT_LOGS = "admin_audit_logs"

    // Minh Huy: Profile, Vocab, Grammar, Room Exam, Admin Courses
    const val CUSTOM_TOPICS = "custom_topics"
    const val WORDS = "words"                  // sub-collection trong custom_topics
    const val GRAMMAR_EXAMS = "grammar_exams"
    const val GRAMMAR_ATTEMPTS = "grammar_attempts"
    const val ROOMS = "rooms"
    const val ROOM_MEMBERS = "members"         // sub-collection trong rooms
    const val COURSES = "courses"

    // Phạm Duy Hưng: Dashboard/Store, TOEIC, Listening, Ranking, Admin Exam Shop
    const val TOEIC_EXAMS = "toeic_exams"
    const val QUESTIONS = "questions"          // sub-collection trong toeic_exams / grammar_exams
    const val LISTENING_EXAMS = "listening_exams"
    const val EXAM_ATTEMPTS = "exam_attempts"
    const val EXAM_DRAFTS = "exam_drafts"
    const val USER_BOOKMARKS = "user_bookmarks"
    const val ORDERS = "orders"
    const val PURCHASED_EXAMS = "purchased_exams" // sub-collection trong users
    const val DAILY_PROGRESS = "daily_progress"   // sub-collection trong users (docId = yyyy-MM-dd)
    const val COURSE_PROGRESS = "course_progress" // sub-collection trong users
    const val SCORE_LOGS = "score_logs"
}