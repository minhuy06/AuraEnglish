package com.example.auraenglish.dashboard.data

/**
 * Cấu hình VietQR — điền thông tin tài khoản nhận tiền trước khi bán thật.
 *
 * Cách lấy:
 * 1. Mở https://vietqr.io → chọn ngân hàng → copy BIN / mã ngân hàng (vd: VCB, MB, TCB).
 * 2. Nhập số tài khoản nhận và tên chủ TK (không dấu, viết HOA khuyến nghị).
 * 3. Template: compact2 (QR + thông tin) hoặc qr_only.
 *
 * URL sinh QR: https://img.vietqr.io/image/{BANK}-{ACCOUNT}-{TEMPLATE}.png?...
 *
 * Học viên bấm "Tôi đã chuyển khoản" chỉ → WAITING_CONFIRM (không mở khóa).
 * Mở khóa: webhook SePay/Casso khớp transferContent rồi gọi OrderRepository.markOrderPaid,
 * hoặc admin xác nhận đơn trong Firestore/admin tool.
 */
object VietQrConfig {
    /** Mã ngân hàng VietQR (BIN hoặc short name). Ví dụ: VCB, MB, TCB, VPB, ACB */
    const val BANK_ID = "MB"

    /** Số tài khoản nhận tiền */
    const val ACCOUNT_NO = "0914428918"

    /** Tên chủ tài khoản hiển thị trên QR */
    const val ACCOUNT_NAME = "PHAM DUY HUNG"

    /** compact2 | compact | qr_only | print */
    const val TEMPLATE = "compact2"

    fun buildQrImageUrl(amountVnd: Long, transferContent: String): String {
        val amount = amountVnd.coerceAtLeast(0L)
        val info = java.net.URLEncoder.encode(transferContent, Charsets.UTF_8.name())
        val name = java.net.URLEncoder.encode(ACCOUNT_NAME, Charsets.UTF_8.name())
        return "https://img.vietqr.io/image/$BANK_ID-$ACCOUNT_NO-$TEMPLATE.png" +
            "?amount=$amount&addInfo=$info&accountName=$name"
    }
}
